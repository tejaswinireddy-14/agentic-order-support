package com.project.ordersupport.refund;

import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "http://localhost:8084")
@RestController
@RequestMapping("/api/refunds")
public class StaffRefundController {

    private final RefundRepository refundRepository;

    public StaffRefundController(RefundRepository refundRepository) {
        this.refundRepository = refundRepository;
    }

    public record ReviewDecision(String staffId, String notes) {}

    @GetMapping("/pending")
    public List<RefundRequest> listPendingRefunds() {
        return refundRepository.findByStatusOrderByCreatedAtDesc("PENDING_STAFF_APPROVAL");
    }

    @Transactional
    @PostMapping("/{refundId}/approve")
    public ResponseEntity<?> approveRefund(@PathVariable String refundId, @RequestBody ReviewDecision decision) {
        return refundRepository.findById(refundId)
                .<ResponseEntity<?>>map(req -> {
                    req.approve(decision.staffId(), decision.notes());
                    return ResponseEntity.ok(refundRepository.save(req));
                })
                .orElseGet(() -> ResponseEntity.status(404).body(Map.of("error", "REFUND_NOT_FOUND")));
    }

    @Transactional
    @PostMapping("/{refundId}/reject")
    public ResponseEntity<?> rejectRefund(@PathVariable String refundId, @RequestBody ReviewDecision decision) {
        return refundRepository.findById(refundId)
                .<ResponseEntity<?>>map(req -> {
                    req.reject(decision.staffId(), decision.notes());
                    return ResponseEntity.ok(refundRepository.save(req));
                })
                .orElseGet(() -> ResponseEntity.status(404).body(Map.of("error", "REFUND_NOT_FOUND")));
    }
}