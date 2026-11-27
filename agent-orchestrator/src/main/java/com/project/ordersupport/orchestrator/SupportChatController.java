package com.project.ordersupport.orchestrator;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class SupportChatController {

    private static final Pattern ORDER_ID_PATTERN = Pattern.compile("\\b(ORD-\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REFUND_ID_PATTERN = Pattern.compile("\\b(REF-[A-Z0-9]+)\\b", Pattern.CASE_INSENSITIVE);

    private final ChatClient routerClient;
    private final ChatClient policyAgentClient;
    private final ChatClient synthesizerClient;
    private final Map<String, ToolCallback> toolsByName;
    private final ChatTurnLogRepository turnLogRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SupportChatController(ChatModel chatModel,
                                 ToolCallbackProvider mcpTools,
                                 ChatTurnLogRepository turnLogRepository) {
        this.turnLogRepository = turnLogRepository;
        this.toolsByName = Arrays.stream(mcpTools.getToolCallbacks())
                .collect(Collectors.toMap(
                        cb -> cb.getToolDefinition().name(),
                        Function.identity(),
                        (a, b) -> a
                ));

        this.routerClient = ChatClient.builder(chatModel).build();

        this.policyAgentClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                        You are an Order Support Assistant.
                        Call 'search_policy' to look up store rules, then answer clearly and cite [policyId: title].
                        Never output raw JSON tool calls in your response.
                        """)
                .defaultTools(mcpTools)
                .build();

        this.synthesizerClient = ChatClient.builder(chatModel)
                .defaultSystem("""
                        You are a concise, helpful Order Support chat assistant.
                        Summarize the verified backend execution results directly for the customer.
                        Rules:
                        - Cite exact policy IDs/titles (e.g., [POL-DAMAGE-01: Damaged & Broken Items Refund Policy]), order IDs, amounts, and refund IDs from the verified data.
                        - Respond in natural chat format—do NOT write email headers ("Dear Customer") or bracketed placeholders like [Your Name].
                        - Never output raw JSON or invent facts not present in the verified backend results.
                        """)
                .build();
    }

    public record IntentClassification(String intent, boolean requiresOrderLookup, boolean evidenceMentioned) {}
    public record ChatRequest(String sessionId, String customerId, String message) {}
    public record ChatResponse(String sessionId, String customerId, IntentClassification routedIntent, String guardrailOutcome, String reply) {}
    private record WorkflowResult(String outcome, String reply) {}

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) throws Exception {
        long startMs = System.currentTimeMillis();
        String customerId = (request.customerId() == null || request.customerId().isBlank())
                ? "CUST-01" : request.customerId();

        List<ChatTurnLog> recentTurns = turnLogRepository.findTop6BySessionIdOrderByCreatedAtDesc(request.sessionId());
        Collections.reverse(recentTurns);
        String historySummary = recentTurns.stream()
                .map(t -> "User: " + t.getUserMessage() + "\nAssistant: " + t.getAssistantReply())
                .collect(Collectors.joining("\n---\n"));

        IntentClassification intent = routerClient.prompt()
                .options(OllamaChatOptions.builder()
                        .model("qwen2.5:3b")
                        .temperature(0.0))
                .user("""
                        Recent Conversation History:
                        %s

                        Classify the latest customer support message into intent (POLICY_QUESTION, ORDER_STATUS, REFUND_REQUEST, OTHER),
                        whether it requires order lookup, and whether the customer mentions attaching/providing photo evidence:
                        %s
                        """.formatted(historySummary.isBlank() ? "(none)" : historySummary, request.message()))
                .call()
                .entity(IntentClassification.class);

        String explicitRefundId = extractPattern(REFUND_ID_PATTERN, request.message());
        WorkflowResult result;
        if (explicitRefundId != null) {
            result = handleOrderLookupWorkflow(request, customerId, recentTurns);
        } else {
            result = switch (intent.intent()) {
                case "REFUND_REQUEST" -> handleRefundWorkflow(request, customerId, intent.evidenceMentioned(), recentTurns);
                case "ORDER_STATUS" -> handleOrderLookupWorkflow(request, customerId, recentTurns);
                default -> new WorkflowResult("POLICY_OR_GENERAL_QA",
                        policyAgentClient.prompt().user(request.message()).call().content());
            };
        }

        long latencyMs = System.currentTimeMillis() - startMs;
        turnLogRepository.save(new ChatTurnLog(
                request.sessionId(), customerId, request.message(),
                intent.intent(), result.outcome(), result.reply(), latencyMs
        ));

        return new ChatResponse(request.sessionId(), customerId, intent, result.outcome(), result.reply());
    }

    @GetMapping("/audit/{sessionId}")
    public List<ChatTurnLog> getSessionAudit(@PathVariable String sessionId) {
        return turnLogRepository.findBySessionIdOrderByCreatedAtAsc(sessionId);
    }

    private WorkflowResult handleRefundWorkflow(ChatRequest request, String customerId,
                                                boolean evidenceProvided, List<ChatTurnLog> recentTurns) throws Exception {
        String orderId = resolveEntityFromMessageOrHistory(ORDER_ID_PATTERN, request.message(), recentTurns);
        if (orderId == null) {
            return new WorkflowResult("MISSING_ORDER_ID",
                    "Please provide your Order ID (for example, ORD-1001) so I can verify your order and process your refund request.");
        }

        String idempotencyKey = request.sessionId() + ":" + orderId;
        String existingRefundJson = callMcpTool("get_refund_by_idempotency_key", Map.of(
                "idempotencyKey", idempotencyKey
        ));
        JsonNode existingRefundNode = parseMcpJson(existingRefundJson);
        if (existingRefundNode.has("refundId")) {
            return new WorkflowResult("IDEMPOTENCY_HIT", synthesize(request.message(), """
                    Existing Refund Request Found (Idempotency Match):
                    - Existing refund record: %s
                    Confirm to the customer that their refund request is already submitted and provide the exact refundId, amount, and status.
                    """.formatted(existingRefundNode.toString())));
        }

        String orderJson = callMcpTool("get_order_details", Map.of(
                "orderId", orderId,
                "customerId", customerId
        ));
        JsonNode orderNode = parseMcpJson(orderJson);

        String policyText = extractMcpText(callMcpTool("search_policy", Map.of(
                "query", "damaged broken item refund policy " + request.message()
        )));

        if (orderNode.has("error")) {
            return new WorkflowResult("OWNERSHIP_DENIED", synthesize(request.message(), """
                    Ownership Check Failed:
                    - Order lookup result: %s
                    - Policy context: %s
                    Politely inform the customer that the order could not be found under their account.
                    """.formatted(orderNode.toString(), policyText)));
        }

        String status = orderNode.path("status").asText();
        double totalAmount = orderNode.path("totalAmount").asDouble();
        String deliveredAtStr = orderNode.path("deliveredAt").asText(null);

        if (!"DELIVERED".equalsIgnoreCase(status) || deliveredAtStr == null || deliveredAtStr.isBlank()) {
            return new WorkflowResult("INELIGIBLE_NOT_DELIVERED", synthesize(request.message(), """
                    Refund Ineligible (Order Not Delivered Yet):
                    - Order details: %s
                    - Policy context: %s
                    Explain that refunds for damaged items apply after delivery.
                    """.formatted(orderNode.toString(), policyText)));
        }

        long daysSinceDelivery = ChronoUnit.DAYS.between(Instant.parse(deliveredAtStr), Instant.now());
        if (daysSinceDelivery > 14) {
            return new WorkflowResult("INELIGIBLE_WINDOW_EXPIRED", synthesize(request.message(), """
                    Refund Ineligible (14-Day Return Window Expired):
                    - Order details: %s (delivered %d days ago)
                    - Policy context: %s
                    Explain clearly why the refund cannot be submitted and cite the policy.
                    """.formatted(orderNode.toString(), daysSinceDelivery, policyText)));
        }

        if (totalAmount > 50.0 && !evidenceProvided) {
            return new WorkflowResult("AWAITING_PHOTO_EVIDENCE", synthesize(request.message(), """
                    Refund Pending Missing Evidence:
                    - Order details: %s (totalAmount: $%.2f, exceeds $50 threshold)
                    - Policy context: %s
                    Ask the customer to attach photographic evidence of the damaged item before submitting the refund request.
                    """.formatted(orderNode.toString(), totalAmount, policyText)));
        }

        String refundJson = callMcpTool("create_refund_request", Map.of(
                "idempotencyKey", idempotencyKey,
                "orderId", orderId,
                "customerId", customerId,
                "amount", totalAmount,
                "reason", request.message(),
                "evidenceProvided", evidenceProvided
        ));
        JsonNode refundNode = parseMcpJson(refundJson);

        return new WorkflowResult("REFUND_CREATED_PENDING_APPROVAL", synthesize(request.message(), """
                Refund Request Created Successfully (Awaiting Staff Approval):
                - Order details: %s
                - Policy applied: %s
                - Refund record created: %s
                Confirm the exact refundId, amount, status (PENDING_STAFF_APPROVAL), and cite the policy.
                """.formatted(orderNode.toString(), policyText, refundNode.toString())));
    }

    private WorkflowResult handleOrderLookupWorkflow(ChatRequest request, String customerId, List<ChatTurnLog> recentTurns) throws Exception {
        String refundId = resolveEntityFromMessageOrHistory(REFUND_ID_PATTERN, request.message(), recentTurns);
        if (refundId != null) {
            String refundText = extractMcpText(callMcpTool("get_refund_status", Map.of(
                    "refundId", refundId,
                    "customerId", customerId
            )));
            return new WorkflowResult("REFUND_STATUS_LOOKUP", synthesize(request.message(), "Refund status lookup result:\n" + refundText));
        }

        String orderId = resolveEntityFromMessageOrHistory(ORDER_ID_PATTERN, request.message(), recentTurns);
        String resultText = (orderId != null)
                ? extractMcpText(callMcpTool("get_order_details", Map.of("orderId", orderId, "customerId", customerId)))
                : extractMcpText(callMcpTool("list_customer_orders", Map.of("customerId", customerId)));

        return new WorkflowResult("ORDER_STATUS_LOOKUP", synthesize(request.message(), "Order lookup result:\n" + resultText));
    }

    private String resolveEntityFromMessageOrHistory(Pattern pattern, String currentMessage, List<ChatTurnLog> recentTurns) {
        String directMatch = extractPattern(pattern, currentMessage);
        if (directMatch != null) return directMatch;

        for (int i = recentTurns.size() - 1; i >= 0; i--) {
            String fromUser = extractPattern(pattern, recentTurns.get(i).getUserMessage());
            if (fromUser != null) return fromUser;
            String fromAssistant = extractPattern(pattern, recentTurns.get(i).getAssistantReply());
            if (fromAssistant != null) return fromAssistant;
        }
        return null;
    }

    private String callMcpTool(String toolName, Map<String, Object> args) throws Exception {
        ToolCallback callback = toolsByName.get(toolName);
        if (callback == null) {
            throw new IllegalStateException("MCP tool not registered: " + toolName);
        }
        return callback.call(objectMapper.writeValueAsString(args));
    }

    private String synthesize(String userMessage, String verifiedContext) {
        return synthesizerClient.prompt()
                .user("""
                        Customer Message: %s

                        Verified Backend Execution Results:
                        %s
                        """.formatted(userMessage, verifiedContext))
                .call()
                .content();
    }

    private String extractPattern(Pattern pattern, String text) {
        if (text == null) return null;
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).toUpperCase() : null;
    }

    private String extractMcpText(String rawResponse) {
        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            if (root.isArray() && !root.isEmpty() && root.get(0).has("text")) {
                return root.get(0).get("text").asText();
            }
        } catch (Exception ignored) {
        }
        return rawResponse;
    }

    private JsonNode parseMcpJson(String rawResponse) throws Exception {
        return objectMapper.readTree(extractMcpText(rawResponse));
    }
}