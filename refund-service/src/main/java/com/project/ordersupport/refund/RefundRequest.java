package com.project.ordersupport.refund;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refund_requests", schema = "refund_schema",
        uniqueConstraints = @UniqueConstraint(name = "uk_refund_idempotency", columnNames = "idempotency_key"))
public class RefundRequest {

    @Id
    @Column(name = "refund_id", length = 40)
    private String refundId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 64)
    private String idempotencyKey;

    @Column(name = "order_id", nullable = false, length = 32)
    private String orderId;

    @Column(name = "customer_id", nullable = false, length = 32)
    private String customerId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(name = "evidence_provided", nullable = false)
    private boolean evidenceProvided;

    @Column(nullable = false, length = 32)
    private String status; // PENDING_STAFF_APPROVAL, APPROVED, REJECTED

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "reviewed_by", length = 64)
    private String reviewedBy;

    @Column(name = "reviewer_notes", length = 500)
    private String reviewerNotes;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    public RefundRequest() {}

    public RefundRequest(String idempotencyKey, String orderId, String customerId,
                         BigDecimal amount, String reason, boolean evidenceProvided) {
        this.refundId = "REF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        this.idempotencyKey = idempotencyKey;
        this.orderId = orderId;
        this.customerId = customerId;
        this.amount = amount;
        this.reason = reason;
        this.evidenceProvided = evidenceProvided;
        this.status = "PENDING_STAFF_APPROVAL";
        this.createdAt = Instant.now();
    }

    public void approve(String staffId, String notes) {
        this.status = "APPROVED";
        this.reviewedBy = staffId;
        this.reviewerNotes = notes;
        this.reviewedAt = Instant.now();
    }

    public void reject(String staffId, String notes) {
        this.status = "REJECTED";
        this.reviewedBy = staffId;
        this.reviewerNotes = notes;
        this.reviewedAt = Instant.now();
    }

    public String getRefundId() { return refundId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getOrderId() { return orderId; }
    public String getCustomerId() { return customerId; }
    public BigDecimal getAmount() { return amount; }
    public String getReason() { return reason; }
    public boolean isEvidenceProvided() { return evidenceProvided; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getReviewedBy() { return reviewedBy; }
    public String getReviewerNotes() { return reviewerNotes; }
    public Instant getReviewedAt() { return reviewedAt; }
}