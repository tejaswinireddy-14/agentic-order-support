package com.project.ordersupport.refund;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface RefundRepository extends JpaRepository<RefundRequest, String> {
    Optional<RefundRequest> findByIdempotencyKey(String idempotencyKey);
    Optional<RefundRequest> findByRefundIdAndCustomerId(String refundId, String customerId);
    List<RefundRequest> findByStatusOrderByCreatedAtDesc(String status);
}