package com.project.ordersupport.refund;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.Map;

@Component
public class RefundMcpTools {

    private final RefundRepository refundRepository;

    public RefundMcpTools(RefundRepository refundRepository) {
        this.refundRepository = refundRepository;
    }

    @Transactional
    @McpTool(name = "create_refund_request",
            description = "Create an idempotent refund request awaiting staff approval. Always verify order ownership and policy rules first.")
    public RefundRequest createRefundRequest(
            @McpToolParam(description = "Unique idempotency key combining sessionId and orderId, e.g., sess-101:ORD-1001") String idempotencyKey,
            @McpToolParam(description = "Order ID, e.g., ORD-1001") String orderId,
            @McpToolParam(description = "Authenticated Customer ID, e.g., CUST-01") String customerId,
            @McpToolParam(description = "Refund amount in USD") double amount,
            @McpToolParam(description = "Reason for refund") String reason,
            @McpToolParam(description = "Whether customer confirmed photographic evidence is attached") boolean evidenceProvided) {

        return refundRepository.findByIdempotencyKey(idempotencyKey)
                .orElseGet(() -> refundRepository.save(new RefundRequest(
                        idempotencyKey,
                        orderId,
                        customerId,
                        BigDecimal.valueOf(amount),
                        reason,
                        evidenceProvided
                )));
    }

    @McpTool(name = "get_refund_status", description = "Check the status of an existing refund request for the authenticated customer.")
    public Object getRefundStatus(
            @McpToolParam(description = "Refund ID, e.g., REF-1234ABCD") String refundId,
            @McpToolParam(description = "Authenticated Customer ID, e.g., CUST-01") String customerId) {
        return refundRepository.findByRefundIdAndCustomerId(refundId, customerId)
                .<Object>map(req -> req)
                .orElse(Map.of(
                        "error", "REFUND_NOT_FOUND_OR_UNAUTHORIZED",
                        "message", "No refund found for refundId=" + refundId + " belonging to customerId=" + customerId
                ));
    }
    @McpTool(name = "get_refund_by_idempotency_key",
            description = "Check if a refund request already exists for a given idempotency key.")
    public Object getRefundByIdempotencyKey(
            @McpToolParam(description = "Idempotency key, e.g., sess-201:ORD-1001") String idempotencyKey) {
        return refundRepository.findByIdempotencyKey(idempotencyKey)
                .<Object>map(req -> req)
                .orElse(Map.of("found", false));
    }
}