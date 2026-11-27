package com.project.ordersupport.orchestrator;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "chat_turn_logs", schema = "orchestrator_schema")
public class ChatTurnLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_id", nullable = false, length = 64)
    private String sessionId;

    @Column(name = "customer_id", nullable = false, length = 32)
    private String customerId;

    @Column(name = "user_message", nullable = false, length = 2000)
    private String userMessage;

    @Column(name = "routed_intent", nullable = false, length = 32)
    private String routedIntent;

    @Column(name = "guardrail_outcome", nullable = false, length = 64)
    private String guardrailOutcome;

    @Column(name = "assistant_reply", nullable = false, length = 4000)
    private String assistantReply;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public ChatTurnLog() {}

    public ChatTurnLog(String sessionId, String customerId, String userMessage,
                       String routedIntent, String guardrailOutcome, String assistantReply, long latencyMs) {
        this.sessionId = sessionId;
        this.customerId = customerId;
        this.userMessage = userMessage;
        this.routedIntent = routedIntent;
        this.guardrailOutcome = guardrailOutcome;
        this.assistantReply = assistantReply;
        this.latencyMs = latencyMs;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getSessionId() { return sessionId; }
    public String getCustomerId() { return customerId; }
    public String getUserMessage() { return userMessage; }
    public String getRoutedIntent() { return routedIntent; }
    public String getGuardrailOutcome() { return guardrailOutcome; }
    public String getAssistantReply() { return assistantReply; }
    public long getLatencyMs() { return latencyMs; }
    public Instant getCreatedAt() { return createdAt; }
}