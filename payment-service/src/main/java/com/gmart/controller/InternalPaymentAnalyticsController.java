package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.PaymentTransaction;
import com.gmart.repository.PaymentTransactionRepository;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Service-to-service read-only payment analytics API (X-Internal-Token) used by assistant-service. */
@RestController
@RequestMapping("/internal/analytics")
public class InternalPaymentAnalyticsController {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final ZoneId ZONE = ZoneId.systemDefault();

    private final PaymentTransactionRepository paymentRepository;

    public InternalPaymentAnalyticsController(PaymentTransactionRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    @GetMapping("/payments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> paymentAnalytics(
            @RequestParam(required = false) Integer storeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        List<PaymentTransaction> all = paymentRepository.findAll().stream()
                .filter(p -> storeId == null || storeId.equals(p.getStoreId()))
                .filter(p -> {
                    if (from == null && to == null) return true;
                    if (p.getCreatedAt() == null) return false;
                    LocalDate d = p.getCreatedAt().toInstant().atZone(ZONE).toLocalDate();
                    if (from != null && d.isBefore(from)) return false;
                    return to == null || !d.isAfter(to);
                })
                .toList();

        long paid = count(all, PaymentTransaction.Status.PAID);
        long created = count(all, PaymentTransaction.Status.CREATED);
        long refunded = count(all, PaymentTransaction.Status.REFUNDED);
        long refundPending = count(all, PaymentTransaction.Status.REFUND_PENDING);
        long expired = count(all, PaymentTransaction.Status.EXPIRED);

        BigDecimal paidRupees = sumRupees(all, PaymentTransaction.Status.PAID);
        BigDecimal refundedRupees = sumRupees(all, PaymentTransaction.Status.REFUNDED);
        BigDecimal refundPendingRupees = sumRupees(all, PaymentTransaction.Status.REFUND_PENDING);

        long total = all.size();
        long nonCompleted = expired + refundPending;
        BigDecimal failureRate = total == 0 ? BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(nonCompleted).multiply(HUNDRED).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalTransactions", total);
        result.put("paidCount", paid);
        result.put("createdCount", created);
        result.put("refundedCount", refunded);
        result.put("refundPendingCount", refundPending);
        result.put("expiredCount", expired);
        result.put("paidAmountRupees", paidRupees);
        result.put("refundedAmountRupees", refundedRupees);
        result.put("refundPendingAmountRupees", refundPendingRupees);
        result.put("failureRatePercent", failureRate);
        return ResponseEntity.ok(ApiResponse.success("Payment analytics", result));
    }

    private static long count(List<PaymentTransaction> list, PaymentTransaction.Status s) {
        return list.stream().filter(p -> p.getStatus() == s).count();
    }

    private static BigDecimal sumRupees(List<PaymentTransaction> list, PaymentTransaction.Status s) {
        long paise = list.stream()
                .filter(p -> p.getStatus() == s && p.getAmountPaise() != null)
                .mapToLong(PaymentTransaction::getAmountPaise)
                .sum();
        return BigDecimal.valueOf(paise).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }
}
