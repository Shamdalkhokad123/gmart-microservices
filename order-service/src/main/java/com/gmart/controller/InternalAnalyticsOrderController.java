package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.CartItem;
import com.gmart.entity.OrderComplaint;
import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderRating;
import com.gmart.entity.OrderStatus;
import com.gmart.entity.ProductRating;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderComplaintRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.repository.OrderRatingRepository;
import com.gmart.repository.ProductRatingRepository;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service-to-service read-only analytics API (X-Internal-Token) used by assistant-service.
 * Callers must pass the authenticated user's scope (storeId / username / riderUsername).
 */
@RestController
@RequestMapping("/internal/analytics")
public class InternalAnalyticsOrderController {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final ZoneId ZONE = ZoneId.systemDefault();

    private final OrderDetailRepository orderRepository;
    private final CartItemRepository cartItemRepository;
    private OrderRatingRepository orderRatingRepository;
    private ProductRatingRepository productRatingRepository;
    private OrderComplaintRepository orderComplaintRepository;

    @Autowired(required = false)
    void setFeedbackRepos(OrderRatingRepository orderRatingRepository,
                          ProductRatingRepository productRatingRepository,
                          OrderComplaintRepository orderComplaintRepository) {
        this.orderRatingRepository = orderRatingRepository;
        this.productRatingRepository = productRatingRepository;
        this.orderComplaintRepository = orderComplaintRepository;
    }

    /** Zero-PII ratings & complaints summary for assistant-service. */
    @GetMapping("/feedback")
    public ResponseEntity<ApiResponse<Map<String, Object>>> feedbackAnalytics(
            @RequestParam(required = false) Integer storeId) {
        List<OrderRating> ors = orderRatingRepository == null ? List.of()
                : (storeId != null ? orderRatingRepository.findByStoreIdOrderByCreatedAtDesc(storeId)
                : orderRatingRepository.findAll());
        List<ProductRating> prs = productRatingRepository == null ? List.of()
                : (storeId != null ? productRatingRepository.findTop100ByStoreIdOrderByCreatedAtDesc(storeId)
                : productRatingRepository.findAll());
        List<OrderComplaint> cs = orderComplaintRepository == null ? List.of()
                : (storeId != null ? orderComplaintRepository.findByStoreIdOrderByCreatedAtDesc(storeId)
                : orderComplaintRepository.findAll());

        double avgStore = ors.stream().mapToInt(OrderRating::getStoreRating).average().orElse(0.0);
        double avgDel = ors.stream().filter(r -> r.getDeliveryRating() != null)
                .mapToInt(OrderRating::getDeliveryRating).average().orElse(0.0);

        long openC = cs.stream().filter(c -> c.getStatus() == OrderComplaint.Status.OPEN).count();
        long inProgC = cs.stream().filter(c -> c.getStatus() == OrderComplaint.Status.IN_PROGRESS).count();
        long resC = cs.stream().filter(c -> c.getStatus() == OrderComplaint.Status.RESOLVED).count();

        Map<String, Long> byCat = cs.stream()
                .collect(Collectors.groupingBy(c -> c.getCategory().name(), TreeMap::new, Collectors.counting()));

        Map<Integer, List<OrderRating>> byStore = ors.stream()
                .filter(r -> r.getStoreId() != null)
                .collect(Collectors.groupingBy(OrderRating::getStoreId));
        List<Map<String, Object>> storeRatings = byStore.entrySet().stream().map(e -> {
            List<OrderRating> list = e.getValue();
            double avg = list.stream().mapToInt(OrderRating::getStoreRating).average().orElse(0);
            String name = list.stream().map(OrderRating::getStoreName).filter(Objects::nonNull).findFirst()
                    .orElse("Store #" + e.getKey());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("storeId", e.getKey());
            m.put("storeName", name);
            m.put("avgRating", round1(avg));
            m.put("count", list.size());
            return m;
        }).sorted(Comparator.comparingDouble(m -> (Double) m.get("avgRating"))).toList();

        Map<Integer, List<ProductRating>> byProd = prs.stream()
                .collect(Collectors.groupingBy(ProductRating::getProductId));
        List<Map<String, Object>> prodSummaries = byProd.entrySet().stream().map(e -> {
            List<ProductRating> list = e.getValue();
            double avg = list.stream().mapToInt(ProductRating::getRating).average().orElse(0);
            String name = list.stream().map(ProductRating::getProductName).filter(Objects::nonNull).findFirst()
                    .orElse("Product #" + e.getKey());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("productId", e.getKey());
            m.put("productName", name);
            m.put("avgRating", round1(avg));
            m.put("count", list.size());
            return m;
        }).toList();

        List<Map<String, Object>> lowestProducts = prodSummaries.stream()
                .sorted(Comparator.comparingDouble(m -> (Double) m.get("avgRating")))
                .limit(5).toList();
        List<Map<String, Object>> topProducts = prodSummaries.stream()
                .sorted(Comparator.<Map<String, Object>>comparingDouble(m -> (Double) m.get("avgRating")).reversed())
                .limit(5).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("avgStoreRating", round1(avgStore));
        out.put("avgDeliveryRating", round1(avgDel));
        out.put("totalOrderRatings", ors.size());
        out.put("totalProductRatings", prs.size());
        out.put("openComplaints", openC);
        out.put("inProgressComplaints", inProgC);
        out.put("resolvedComplaints", resC);
        out.put("totalComplaints", cs.size());
        out.put("complaintsByCategory", byCat);
        out.put("storeRatings", storeRatings);
        out.put("lowestRatedProducts", lowestProducts);
        out.put("topRatedProducts", topProducts);
        return ResponseEntity.ok(ApiResponse.success("Feedback analytics", out));
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    public InternalAnalyticsOrderController(OrderDetailRepository orderRepository,
                                            CartItemRepository cartItemRepository) {
        this.orderRepository = orderRepository;
        this.cartItemRepository = cartItemRepository;
    }

    @GetMapping("/orders")
    public ResponseEntity<ApiResponse<Map<String, Object>>> orderAnalytics(
            @RequestParam(required = false) Integer storeId,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String riderUsername,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate prevFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate prevTo,
            @RequestParam(defaultValue = "true") boolean includeCustomers,
            @RequestParam(defaultValue = "true") boolean includeFinancials) {

        List<OrderDetail> scoped = loadScoped(storeId, username, riderUsername);
        List<OrderDetail> current = filterByDate(scoped, from, to);
        List<OrderDetail> previous = (prevFrom != null || prevTo != null)
                ? filterByDate(scoped, prevFrom, prevTo)
                : List.of();

        long totalOrders = current.size();
        long deliveredOrders = countStatus(current, OrderStatus.DELIVERED);
        long cancelledOrders = countStatus(current, OrderStatus.CANCELLED);
        long outForDeliveryOrders = countStatus(current, OrderStatus.OUT_FOR_DELIVERY);
        long pendingOrders = current.stream()
                .filter(o -> o.getStatus() != OrderStatus.DELIVERED && o.getStatus() != OrderStatus.CANCELLED)
                .count();
        long refundedOrders = current.stream()
                .filter(o -> "REFUNDED".equalsIgnoreCase(o.getPaymentStatus()))
                .count();

        List<OrderDetail> activeOrders = current.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .toList();

        BigDecimal revenue = sum(activeOrders, OrderDetail::getTotalAmount);
        BigDecimal itemTotal = sum(activeOrders, OrderDetail::getItemTotal);
        BigDecimal discountTotal = sum(activeOrders, OrderDetail::getDiscount);
        BigDecimal deliveryFeeTotal = sum(activeOrders, OrderDetail::getDeliveryFee);
        BigDecimal handlingFeeTotal = sum(activeOrders, OrderDetail::getHandlingFee);
        BigDecimal commissionEarned = activeOrders.stream()
                .map(InternalAnalyticsOrderController::commissionOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal avgOrderValue = activeOrders.isEmpty()
                ? ZERO
                : revenue.divide(BigDecimal.valueOf(activeOrders.size()), 2, RoundingMode.HALF_UP);

        long onlineOrders = current.stream().filter(o -> "razorpay".equalsIgnoreCase(o.getTrans())).count();
        long codOrders = current.stream().filter(o -> "cod".equalsIgnoreCase(o.getTrans())).count();
        BigDecimal paidAmount = sum(current.stream()
                .filter(o -> "PAID".equalsIgnoreCase(o.getPaymentStatus())).toList(), OrderDetail::getTotalAmount);
        BigDecimal pendingCodAmount = sum(activeOrders.stream()
                .filter(o -> "cod".equalsIgnoreCase(o.getTrans()) && !"PAID".equalsIgnoreCase(o.getPaymentStatus())).toList(),
                OrderDetail::getTotalAmount);
        BigDecimal refundedAmount = sum(current.stream()
                .filter(o -> "REFUNDED".equalsIgnoreCase(o.getPaymentStatus())).toList(), OrderDetail::getTotalAmount);

        List<OrderDetail> prevActive = previous.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .toList();
        BigDecimal prevRevenue = sum(prevActive, OrderDetail::getTotalAmount);
        long prevOrders = previous.size();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalOrders", totalOrders);
        result.put("activeOrders", activeOrders.size());
        result.put("deliveredOrders", deliveredOrders);
        result.put("pendingOrders", pendingOrders);
        result.put("outForDeliveryOrders", outForDeliveryOrders);
        result.put("cancelledOrders", cancelledOrders);
        result.put("refundedOrders", refundedOrders);
        result.put("cancellationRatePercent", percent(cancelledOrders, totalOrders));
        result.put("onlineOrders", onlineOrders);
        result.put("codOrders", codOrders);

        if (includeFinancials) {
            result.put("revenue", revenue);
            result.put("itemTotal", itemTotal);
            result.put("discountTotal", discountTotal);
            result.put("deliveryFeeTotal", deliveryFeeTotal);
            result.put("handlingFeeTotal", handlingFeeTotal);
            result.put("commissionEarned", commissionEarned);
            result.put("averageOrderValue", avgOrderValue);
            result.put("paidAmount", paidAmount);
            result.put("pendingCodAmount", pendingCodAmount);
            result.put("refundedAmount", refundedAmount);
            result.put("prevRevenue", prevRevenue);
            result.put("revenueGrowthPercent", growthPercent(revenue, prevRevenue));
        }
        result.put("prevOrders", prevOrders);
        result.put("orderGrowthPercent", growthPercent(BigDecimal.valueOf(totalOrders), BigDecimal.valueOf(prevOrders)));

        // Product performance from ordered cart_items
        Map<String, Object> productStats = computeProductStats(activeOrders, includeFinancials);
        result.put("topProducts", productStats.get("topProducts"));
        result.put("leastProducts", productStats.get("leastProducts"));

        // Store breakdown (only when not restricted to a single rider/customer)
        if (username == null && riderUsername == null) {
            result.put("storeBreakdown", computeStoreBreakdown(current, includeFinancials));
        }

        // Coupon usage
        result.put("couponUsage", computeCouponUsage(activeOrders, includeFinancials));

        // Delivery & rider performance
        result.put("deliveryMetrics", computeDeliveryMetrics(current, riderUsername == null && username == null));

        // Top customers (never include email/phone/address; only username + aggregate counts/spend)
        if (includeCustomers && includeFinancials && username == null && riderUsername == null) {
            result.put("topCustomers", computeTopCustomers(activeOrders));
            result.put("uniqueCustomers", activeOrders.stream()
                    .map(OrderDetail::getUsername).filter(Objects::nonNull).distinct().count());
        }

        // Daily trend
        result.put("dailyTrend", computeDailyTrend(activeOrders, includeFinancials));

        // Recent orders (safe summary)
        result.put("recentOrders", current.stream().limit(10).map(o -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orderId", o.getOrderId());
            m.put("storeName", o.getStoreName());
            m.put("status", o.getStatus() == null ? "PLACED" : o.getStatus().name());
            m.put("paymentStatus", o.getPaymentStatus());
            m.put("trans", o.getTrans());
            if (includeFinancials) {
                m.put("totalAmount", nz(o.getTotalAmount()));
            }
            m.put("orderDate", o.getOrderDate());
            return m;
        }).toList());

        return ResponseEntity.ok(ApiResponse.success("Order analytics", result));
    }

    private List<OrderDetail> loadScoped(Integer storeId, String username, String riderUsername) {
        if (riderUsername != null && !riderUsername.isBlank()) {
            return orderRepository.findByRiderUsernameOrderByOrderDateDesc(riderUsername);
        }
        if (username != null && !username.isBlank()) {
            return orderRepository.findByUsernameOrderByOrderDateDesc(username);
        }
        if (storeId != null) {
            return orderRepository.findByStoreIdOrderByOrderDateDesc(storeId);
        }
        return orderRepository.findAllByOrderByOrderDateDesc();
    }

    private static List<OrderDetail> filterByDate(List<OrderDetail> orders, LocalDate from, LocalDate to) {
        if (from == null && to == null) return orders;
        return orders.stream().filter(o -> {
            if (o.getOrderDate() == null) return false;
            LocalDate d = o.getOrderDate().toInstant().atZone(ZONE).toLocalDate();
            if (from != null && d.isBefore(from)) return false;
            return to == null || !d.isAfter(to);
        }).toList();
    }

    private Map<String, Object> computeProductStats(List<OrderDetail> activeOrders, boolean includeFinancials) {
        List<Integer> orderIds = activeOrders.stream()
                .map(OrderDetail::getOrderId).filter(Objects::nonNull).toList();
        if (orderIds.isEmpty()) {
            return Map.of("topProducts", List.of(), "leastProducts", List.of());
        }
        List<CartItem> items = cartItemRepository.findByOrderIdIn(orderIds);
        Map<String, long[]> qtyMap = new HashMap<>();
        Map<String, BigDecimal> revMap = new HashMap<>();
        for (CartItem ci : items) {
            String name = ci.getProductName() != null ? ci.getProductName() : ("Product #" + ci.getProductId());
            int q = ci.getQuantity() == null ? 0 : ci.getQuantity();
            qtyMap.computeIfAbsent(name, k -> new long[1])[0] += q;
            BigDecimal line = nz(ci.getPrice()).multiply(BigDecimal.valueOf(q));
            revMap.merge(name, line, BigDecimal::add);
        }
        BigDecimal totalProductRev = revMap.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Map<String, Object>> all = qtyMap.entrySet().stream().map(e -> {
            String name = e.getKey();
            long qty = e.getValue()[0];
            BigDecimal rev = revMap.getOrDefault(name, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("productName", name);
            row.put("quantitySold", qty);
            if (includeFinancials) {
                row.put("revenue", rev);
                row.put("salesPercent", totalProductRev.signum() == 0 ? ZERO
                        : rev.multiply(HUNDRED).divide(totalProductRev, 1, RoundingMode.HALF_UP));
            }
            return row;
        }).toList();

        List<Map<String, Object>> top = all.stream()
                .sorted(Comparator.<Map<String, Object>>comparingLong(m -> (Long) m.get("quantitySold")).reversed())
                .limit(10).toList();
        List<Map<String, Object>> least = all.stream()
                .sorted(Comparator.comparingLong(m -> (Long) m.get("quantitySold")))
                .limit(5).toList();
        return Map.of("topProducts", top, "leastProducts", least);
    }

    private static List<Map<String, Object>> computeStoreBreakdown(List<OrderDetail> orders, boolean includeFinancials) {
        Map<Integer, List<OrderDetail>> byStore = orders.stream()
                .filter(o -> o.getStoreId() != null)
                .collect(Collectors.groupingBy(OrderDetail::getStoreId));

        return byStore.entrySet().stream().map(e -> {
            List<OrderDetail> list = e.getValue();
            List<OrderDetail> active = list.stream().filter(o -> o.getStatus() != OrderStatus.CANCELLED).toList();
            long cancelled = countStatus(list, OrderStatus.CANCELLED);
            BigDecimal rev = sum(active, OrderDetail::getTotalAmount);
            BigDecimal comm = active.stream().map(InternalAnalyticsOrderController::commissionOf)
                    .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            String storeName = list.stream().map(OrderDetail::getStoreName).filter(Objects::nonNull).findFirst()
                    .orElse("Store #" + e.getKey());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("storeId", e.getKey());
            m.put("storeName", storeName);
            m.put("orders", list.size());
            m.put("delivered", countStatus(list, OrderStatus.DELIVERED));
            m.put("cancelled", cancelled);
            m.put("cancellationRatePercent", percent(cancelled, list.size()));
            if (includeFinancials) {
                m.put("revenue", rev);
                m.put("commission", comm);
                m.put("avgOrderValue", active.isEmpty() ? ZERO : rev.divide(BigDecimal.valueOf(active.size()), 2, RoundingMode.HALF_UP));
            }
            return m;
        }).sorted((a, b) -> {
            if (includeFinancials) {
                return ((BigDecimal) b.get("revenue")).compareTo((BigDecimal) a.get("revenue"));
            }
            return Integer.compare((Integer) b.get("orders"), (Integer) a.get("orders"));
        }).toList();
    }

    private static List<Map<String, Object>> computeCouponUsage(List<OrderDetail> activeOrders, boolean includeFinancials) {
        Map<String, List<OrderDetail>> byCoupon = activeOrders.stream()
                .filter(o -> o.getCouponCode() != null && !o.getCouponCode().isBlank())
                .collect(Collectors.groupingBy(o -> o.getCouponCode().toUpperCase(Locale.ROOT)));
        return byCoupon.entrySet().stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("couponCode", e.getKey());
            m.put("uses", e.getValue().size());
            if (includeFinancials) {
                m.put("totalDiscount", sum(e.getValue(), OrderDetail::getDiscount));
            }
            return m;
        }).sorted(Comparator.<Map<String, Object>>comparingInt(m -> (Integer) m.get("uses")).reversed()).toList();
    }

    private static Map<String, Object> computeDeliveryMetrics(List<OrderDetail> orders, boolean includeRiderBreakdown) {
        long completed = countStatus(orders, OrderStatus.DELIVERED);
        long outForDelivery = countStatus(orders, OrderStatus.OUT_FOR_DELIVERY);
        long cancelled = countStatus(orders, OrderStatus.CANCELLED);
        List<Long> mins = orders.stream()
                .filter(o -> o.getStatus() == OrderStatus.DELIVERED && o.getOrderDate() != null && o.getDeliveredAt() != null)
                .map(o -> Math.max(0L, (o.getDeliveredAt().getTime() - o.getOrderDate().getTime()) / 60000L))
                .toList();
        double avgMins = mins.isEmpty() ? 0.0 : mins.stream().mapToLong(Long::longValue).average().orElse(0.0);

        Map<String, Object> dm = new LinkedHashMap<>();
        dm.put("totalDeliveries", orders.size());
        dm.put("completedDeliveries", completed);
        dm.put("inTransitDeliveries", outForDelivery);
        dm.put("cancelledDeliveries", cancelled);
        dm.put("avgDeliveryMinutes", BigDecimal.valueOf(avgMins).setScale(1, RoundingMode.HALF_UP));

        if (includeRiderBreakdown) {
            Map<String, List<OrderDetail>> byRider = orders.stream()
                    .filter(o -> o.getRiderUsername() != null && !o.getRiderUsername().isBlank())
                    .collect(Collectors.groupingBy(OrderDetail::getRiderUsername));
            List<Map<String, Object>> riderStats = byRider.entrySet().stream().map(e -> {
                long rDone = countStatus(e.getValue(), OrderStatus.DELIVERED);
                long rActive = countStatus(e.getValue(), OrderStatus.OUT_FOR_DELIVERY);
                Map<String, Object> rm = new LinkedHashMap<>();
                rm.put("riderUsername", e.getKey());
                rm.put("assigned", e.getValue().size());
                rm.put("completed", rDone);
                rm.put("inTransit", rActive);
                return rm;
            }).sorted(Comparator.<Map<String, Object>>comparingLong(m -> (Long) m.get("completed")).reversed()).toList();
            dm.put("riderStats", riderStats);
        }
        return dm;
    }

    private static List<Map<String, Object>> computeTopCustomers(List<OrderDetail> activeOrders) {
        Map<String, List<OrderDetail>> byUser = activeOrders.stream()
                .filter(o -> o.getUsername() != null && !o.getUsername().isBlank())
                .collect(Collectors.groupingBy(OrderDetail::getUsername));
        return byUser.entrySet().stream().map(e -> {
            BigDecimal spent = sum(e.getValue(), OrderDetail::getTotalAmount);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("username", e.getKey());
            m.put("orderCount", e.getValue().size());
            m.put("totalSpent", spent);
            return m;
        }).sorted((a, b) -> ((BigDecimal) b.get("totalSpent")).compareTo((BigDecimal) a.get("totalSpent")))
                .limit(10).toList();
    }

    private static List<Map<String, Object>> computeDailyTrend(List<OrderDetail> activeOrders, boolean includeFinancials) {
        Map<LocalDate, List<OrderDetail>> byDay = activeOrders.stream()
                .filter(o -> o.getOrderDate() != null)
                .collect(Collectors.groupingBy(o -> o.getOrderDate().toInstant().atZone(ZONE).toLocalDate(), TreeMap::new, Collectors.toList()));
        return byDay.entrySet().stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", e.getKey().toString());
            m.put("orders", e.getValue().size());
            if (includeFinancials) {
                m.put("revenue", sum(e.getValue(), OrderDetail::getTotalAmount));
            }
            return m;
        }).toList();
    }

    private static long countStatus(List<OrderDetail> orders, OrderStatus status) {
        return orders.stream().filter(o -> o.getStatus() == status).count();
    }

    private static BigDecimal commissionOf(OrderDetail o) {
        BigDecimal items = nz(o.getItemTotal()).subtract(nz(o.getDiscount())).max(BigDecimal.ZERO);
        BigDecimal pct = o.getCommissionPercent() == null ? BigDecimal.ZERO : o.getCommissionPercent();
        return items.multiply(pct).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal sum(List<OrderDetail> list, java.util.function.Function<OrderDetail, BigDecimal> fn) {
        return list.stream().map(fn).map(InternalAnalyticsOrderController::nz)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal percent(long part, long total) {
        if (total <= 0) return ZERO;
        return BigDecimal.valueOf(part).multiply(HUNDRED).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal growthPercent(BigDecimal current, BigDecimal prev) {
        if (prev == null || prev.signum() == 0) {
            return current != null && current.signum() > 0 ? HUNDRED : ZERO;
        }
        return current.subtract(prev).multiply(HUNDRED).divide(prev, 1, RoundingMode.HALF_UP);
    }
}
