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
import java.util.Date;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Service-to-service read-only payment analytics API (X-Internal-Token) using SQL GROUP BY aggregation. */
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

        Date fromDate = from == null ? null : Date.from(from.atStartOfDay(ZONE).toInstant());
        Date toDate = to == null ? null : Date.from(to.plusDays(1).atStartOfDay(ZONE).toInstant());

        Map<PaymentTransaction.Status, Long> counts = new EnumMap<>(PaymentTransaction.Status.class);
        Map<PaymentTransaction.Status, Long> paise = new EnumMap<>(PaymentTransaction.Status.class);
        List<Object[]> rows = paymentRepository.aggregateByStatus(storeId, fromDate, toDate);
        long total = 0;
        for (Object[] row : rows) {
            PaymentTransaction.Status st = (PaymentTransaction.Status) row[0];
            long c = ((Number) row[1]).longValue();
            long p = ((Number) row[2]).longValue();
            counts.put(st, c);
            paise.put(st, p);
            total += c;
        }

        long paid = counts.getOrDefault(PaymentTransaction.Status.PAID, 0L);
        long created = counts.getOrDefault(PaymentTransaction.Status.CREATED, 0L);
        long refunded = counts.getOrDefault(PaymentTransaction.Status.REFUNDED, 0L);
        long refundPending = counts.getOrDefault(PaymentTransaction.Status.REFUND_PENDING, 0L);
        long expired = counts.getOrDefault(PaymentTransaction.Status.EXPIRED, 0L);

        BigDecimal paidRupees = toRupees(paise.getOrDefault(PaymentTransaction.Status.PAID, 0L));
        BigDecimal refundedRupees = toRupees(paise.getOrDefault(PaymentTransaction.Status.REFUNDED, 0L));
        BigDecimal refundPendingRupees = toRupees(paise.getOrDefault(PaymentTransaction.Status.REFUND_PENDING, 0L));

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

    private static BigDecimal toRupees(long paise) {
        return BigDecimal.valueOf(paise).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }
}
