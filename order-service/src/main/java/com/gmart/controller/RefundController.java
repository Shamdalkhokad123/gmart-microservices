package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.OrderRefund;
import com.gmart.security.CurrentUser;
import com.gmart.service.RefundService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

/** Refunds of single items after delivery. RefundService checks who may do what. */
@RestController
@RequestMapping("/orders/{orderId}/refunds")
public class RefundController {

    private final RefundService refunds;

    public RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<RefundService.Summary>> summary(Authentication auth, @PathVariable Integer orderId) {
        return ResponseEntity.ok(ApiResponse.success("Refunds", refunds.summary(CurrentUser.of(auth), orderId)));
    }

    @PostMapping("/preview")
    public ResponseEntity<ApiResponse<Map<String, BigDecimal>>> preview(Authentication auth, @PathVariable Integer orderId,
                                                                        @RequestBody RefundService.RefundRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Refund amount",
                Map.of("amount", refunds.preview(CurrentUser.of(auth), orderId, request))));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<RefundService.RefundView>> refund(Authentication auth, @PathVariable Integer orderId,
                                                                        @RequestBody RefundService.RefundRequest request) {
        return result(refunds.refund(CurrentUser.of(auth), orderId, request));
    }

    @PostMapping("/{refundId}/retry")
    public ResponseEntity<ApiResponse<RefundService.RefundView>> retry(Authentication auth, @PathVariable Integer orderId,
                                                                       @PathVariable Long refundId) {
        return result(refunds.retry(CurrentUser.of(auth), orderId, refundId));
    }

    private static ResponseEntity<ApiResponse<RefundService.RefundView>> result(RefundService.RefundView r) {
        return ResponseEntity.ok(ApiResponse.success(r.status() == OrderRefund.Status.DONE ? "Refunded"
                : "The refund is saved, but the payment service hasn't confirmed it. We'll keep trying.", r));
    }
}
