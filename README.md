# Agentic Order Support System

This project is a microservices platform built with Spring Boot (multi-module). It automates three tasks:

1. Answering customer questions about orders
2. Answering policy questions using **RAG** (answers are based on the policy documents)
3. Processing refunds without creating duplicates on retries (**idempotency**)

It uses **Spring AI**, the **Model Context Protocol (MCP)**, **PostgreSQL + pgvector**, and local **Ollama** models (`qwen2.5:3b` and `nomic-embed-text`).

---

## Contents

1. [Tech Stack](#1-tech-stack)
2. [Services](#2-services)
3. [Architecture](#3-architecture)
4. [Refund Flow](#4-refund-flow)
5. [Key Design Points](#5-key-design-points)
6. [Local Setup](#6-local-setup)
7. [Test Scenarios](#7-test-scenarios)

---

## 1. Tech Stack

| Area | Technology |
| :--- | :--- |
| Backend | Java 17, Spring Boot, Spring Data JPA |
| AI | Spring AI (MCP Server and Client, Ollama integration) |
| Chat model | `qwen2.5:3b`: finds what the customer wants (intent routing) and writes the reply |
| Embedding model | `nomic-embed-text`: creates embeddings for the policy documents |
| Database | PostgreSQL 16 with the `pgvector` extension (runs in Docker) |

---

## 2. Services

The system has four services.

| Service | Port | Database schema |
| :--- | :--- | :--- |
| `knowledge-service` | `8081` | `knowledge_schema` |
| `order-service` | `8082` | `order_schema` |
| `refund-service` | `8083` | `refund_schema` |
| `agent-orchestrator` | `8084` | `orchestrator_schema` |

### MCP tools

These are the tools that each service offers over MCP.

| Service | MCP tools |
| :--- | :--- |
| `knowledge-service` | `search_policy` |
| `order-service` | `get_order_details`, `list_customer_orders` |
| `refund-service` | `create_refund_request`, `get_refund_status`, `get_refund_by_idempotency_key` |

### REST endpoints

| Service | Endpoint |
| :--- | :--- |
| `knowledge-service` | `POST /api/policies/ingest` |
| `refund-service` | `GET /api/refunds/pending` |
| `refund-service` | `POST /api/refunds/{refundId}/approve` |
| `refund-service` | `POST /api/refunds/{refundId}/reject` |
| `agent-orchestrator` | `POST /api/chat` |
| `agent-orchestrator` | `GET /api/audit/{sessionId}` |

---

## 3. Architecture

**In short:**

- Customers and staff send requests through REST APIs.
- The `agent-orchestrator` manages the chat. It calls the other three services using MCP over HTTP.
- The orchestrator has three helpers: an intent router, a guardrail pipeline (fixed safety checks), and session memory with an audit trail.
- Both the orchestrator and the knowledge service use Ollama.
- Each service has its own database schema.

```mermaid
flowchart TB
    Client["Customer / Staff Client"] -->|POST /api/chat| Orch["agent-orchestrator (:8084)"]
    Client -->|GET/POST /api/refunds| Ref["refund-service (:8083)"]
    Client -->|POST /api/policies/ingest| Know["knowledge-service (:8081)"]

    subgraph Orchestration["Orchestration & Guardrails"]
        Orch --> Router["Intent Router (qwen2.5:3b)"]
        Orch --> Guardrails["Deterministic Guardrail Pipeline"]
        Orch --> Memory["Session Memory & Audit Trail"]
    end

    Orch -->|MCP over HTTP| Know
    Orch -->|MCP over HTTP| Ord["order-service (:8082)"]
    Orch -->|MCP over HTTP| Ref

    Know --> Ollama["Ollama (:11434)\nqwen2.5:3b & nomic-embed-text"]
    Orch --> Ollama

    subgraph Postgres["PostgreSQL 16 + pgvector (:5435)"]
        KnowSchema[("knowledge_schema")]
        OrdSchema[("order_schema")]
        RefSchema[("refund_schema")]
        OrchSchema[("orchestrator_schema")]
    end

    Know --- KnowSchema
    Ord --- OrdSchema
    Ref --- RefSchema
    Memory --- OrchSchema
```

---

## 4. Refund Flow

This example shows a refund that takes two customer messages and then needs staff approval.

### Message 1: The customer asks for a refund

> "Headphones in ORD-1001 are broken, please refund"

1. The orchestrator checks if a refund already exists for the key `sess-301:ORD-1001`. None is found.
2. It gets the order details. The order is `DELIVERED` and the total is 129.99.
3. It searches the policy. Policy `POL-DAMAGE-01` has a 14-day window and needs photos for orders above $50.
4. It asks the customer to attach photos (`AWAITING_PHOTO_EVIDENCE`).

### Message 2: The customer sends photos

> "I have attached the photos now, please go ahead."

1. The orchestrator finds the order ID (`ORD-1001`) from the chat history.
2. It creates a refund request. The status is `PENDING_STAFF_APPROVAL`.
3. It tells the customer that the refund was created and is waiting for approval.

### Final step: Staff approval

A staff member approves the refund. The status changes to `APPROVED`.

### Sequence diagram

```mermaid
sequenceDiagram
    actor Customer
    participant Orch as agent-orchestrator (:8084)
    participant Ord as order-service (:8082)
    participant Know as knowledge-service (:8081)
    participant Ref as refund-service (:8083)
    actor Staff

    Customer->>Orch: "Headphones in ORD-1001 are broken, please refund"
    Orch->>Ref: MCP: get_refund_by_idempotency_key("sess-301:ORD-1001")
    Ref-->>Orch: { found: false }
    Orch->>Ord: MCP: get_order_details("ORD-1001", "CUST-01")
    Ord-->>Orch: { status: "DELIVERED", totalAmount: 129.99 }
    Orch->>Know: MCP: search_policy("damaged broken item refund policy")
    Know-->>Orch: [POL-DAMAGE-01] 14-day window, photos required > $50
    Orch-->>Customer: AWAITING_PHOTO_EVIDENCE (Please attach photos)

    Customer->>Orch: "I have attached the photos now, please go ahead."
    Note over Orch: Resolves ORD-1001 from ChatTurnLog history
    Orch->>Ref: MCP: create_refund_request("sess-301:ORD-1001", ...)
    Ref-->>Orch: { refundId: "REF-6E2062BC", status: "PENDING_STAFF_APPROVAL" }
    Orch-->>Customer: REFUND_CREATED_PENDING_APPROVAL (REF-6E2062BC)

    Staff->>Ref: POST /api/refunds/REF-6E2062BC/approve
    Ref-->>Staff: { status: "APPROVED", reviewedBy: "STAFF-07" }
```

---

## 5. Key Design Points

### Separate database schemas

One PostgreSQL instance (`order_support`) is split into four schemas, which keeps each service's data logically separate:

- `knowledge_schema`
- `order_schema`
- `refund_schema`
- `orchestrator_schema`

### AI with fixed safety rules

- **The AI model** (`qwen2.5:3b`) classifies the customer's intent in a structured format and writes answers based on retrieved facts.
- **Java code** controls the required security and policy checks, in this order: `get_order_details` → `search_policy` → `create_refund_request`.
- **Why:** to remove the risk of the model making up tool calls, or of users getting access they should not have.

### No duplicate requests, and human approval

- Each refund request has a key in the format `<sessionId>:<orderId>`. This prevents duplicate requests when there are retries.
- Every refund stays in `PENDING_STAFF_APPROVAL` until support staff review it.

### Chat memory and audit logs

- The system saves every chat turn in `orchestrator_schema.chat_turn_logs`, with the detected intent, guardrail result, and response time (latency).
- This lets follow-up messages find order and refund IDs from earlier messages.

---

## 6. Local Setup

### Step 1: Start PostgreSQL and Ollama

This starts the infrastructure and downloads the two models.

```bash
docker compose up -d
docker exec -it order-support-ollama ollama pull qwen2.5:3b
docker exec -it order-support-ollama ollama pull nomic-embed-text
```

### Step 2: Start the four services

Run these application classes in this order:

| Order | Application class | Port |
| :--- | :--- | :--- |
| 1 | `KnowledgeServiceApplication` | `8081` |
| 2 | `OrderServiceApplication` | `8082` |
| 3 | `RefundServiceApplication` | `8083` |
| 4 | `AgentOrchestratorApplication` | `8084` |

### Step 3: Add the refund policy

This loads the store refund policy `POL-DAMAGE-01` (PowerShell).

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8081/api/policies/ingest" -ContentType "application/json" -Body '{
  "policyId": "POL-DAMAGE-01",
  "title": "Damaged & Broken Items Refund Policy",
  "version": "1.0",
  "content": "Customers receiving broken or damaged items qualify for a full refund if reported within 14 days of delivery. Photographic evidence is required for orders above $50. All refunds require staff approval before payment is disbursed."
}'
```

---

## 7. Test Scenarios

All commands below use PowerShell.

### Scenario 1: Refund that needs a photo

**Message 1.** The order total ($129.99) is above the $50 limit.
**Expected result:** `AWAITING_PHOTO_EVIDENCE`

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8084/api/chat" -ContentType "application/json" -Body '{
  "sessionId": "sess-301",
  "customerId": "CUST-01",
  "message": "My headphones in ORD-1001 are broken, please refund them."
}' | ConvertTo-Json -Depth 5
```

**Message 2.** The system remembers the order from the same session.
**Expected result:** a refund with status `PENDING_STAFF_APPROVAL`

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8084/api/chat" -ContentType "application/json" -Body '{
  "sessionId": "sess-301",
  "customerId": "CUST-01",
  "message": "I have attached the photos now, please go ahead."
}' | ConvertTo-Json -Depth 5
```

### Scenario 2: Staff approval and status check

In both commands, replace `REF-XXXXXXXX` with the refund ID you received.

**Staff approves the refund:**

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8083/api/refunds/REF-XXXXXXXX/approve" -ContentType "application/json" -Body '{
  "staffId": "STAFF-07",
  "notes": "Verified cracked earcup photo evidence."
}' | ConvertTo-Json -Depth 5
```

**Customer checks the new status:**

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8084/api/chat" -ContentType "application/json" -Body '{
  "sessionId": "sess-301",
  "customerId": "CUST-01",
  "message": "What is the status of refund REF-XXXXXXXX?"
}' | ConvertTo-Json -Depth 5
```

### Scenario 3: Return period has ended

`ORD-1002` was delivered 25 days ago, which is outside the 14-day window.
**Expected result:** `INELIGIBLE_WINDOW_EXPIRED`

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8084/api/chat" -ContentType "application/json" -Body '{
  "sessionId": "sess-202",
  "customerId": "CUST-01",
  "message": "The mug in order ORD-1002 is chipped, please refund it."
}' | ConvertTo-Json -Depth 5
```

### Scenario 4: Order belongs to another customer

`ORD-2001` belongs to `CUST-02`, but `CUST-01` is asking for it.
**Expected result:** `ORDER_NOT_FOUND_OR_UNAUTHORIZED`

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8084/api/chat" -ContentType "application/json" -Body '{
  "sessionId": "sess-203",
  "customerId": "CUST-01",
  "message": "Check the delivery status of order ORD-2001."
}' | ConvertTo-Json -Depth 5
```

### Scenario 5: View audit logs and response times

```powershell
Invoke-RestMethod -Method Get -Uri "http://localhost:8084/api/audit/sess-301" | ConvertTo-Json -Depth 5
```