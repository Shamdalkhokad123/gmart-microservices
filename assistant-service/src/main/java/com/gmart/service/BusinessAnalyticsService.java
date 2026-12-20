package com.gmart.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.client.InternalClient;
import com.gmart.dto.AssistantDtos.ChartData;
import com.gmart.dto.AssistantDtos.DataTable;
import com.gmart.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.util.*;

/**
 * Fetches strictly role-scoped read-only analytics from the domain microservices
 * via InternalClient (X-Internal-Token). Never crosses tenant boundaries.
 */
@Service
public class BusinessAnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(BusinessAnalyticsService.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {};

    private final InternalClient userClient;
    private final InternalClient catalogClient;
    private final InternalClient orderClient;
    private final InternalClient paymentClient;
    private final InternalClient storeClient;

    public BusinessAnalyticsService(
            @Value("${gmart.services.user-url}") String userUrl,
            @Value("${gmart.services.catalog-url}") String catalogUrl,
            @Value("${gmart.services.order-url}") String orderUrl,
            @Value("${gmart.services.payment-url}") String paymentUrl,
            @Value("${gmart.services.store-url}") String storeUrl,
            @Value("${gmart.internal.token}") String internalToken,
            ObjectMapper objectMapper) {
        this.userClient = new InternalClient("user-service", userUrl, internalToken, objectMapper);
        this.catalogClient = new InternalClient("catalog-service", catalogUrl, internalToken, objectMapper);
        this.orderClient = new InternalClient("order-service", orderUrl, internalToken, objectMapper);
        this.paymentClient = new InternalClient("payment-service", paymentUrl, internalToken, objectMapper);
        this.storeClient = new InternalClient("store-service", storeUrl, internalToken, objectMapper);
    }

    public record AnalyticsSnapshot(
            Map<String, Object> orders,
            Map<String, Object> catalog,
            Map<String, Object> stores,
            Map<String, Object> users,
            Map<String, Object> payments,
            Map<String, Object> feedback,
            List<DataTable> tables,
            List<ChartData> charts,
            PredictiveAnalyticsEngine.ForecastResult forecast,
            List<PredictiveAnalyticsEngine.Anomaly> anomalies,
            List<String> recommendations,
            List<String> warnings,
            List<String> toolsUsed
    ) {
        public AnalyticsSnapshot(Map<String, Object> orders, Map<String, Object> catalog,
                                 Map<String, Object> stores, Map<String, Object> users,
                                 Map<String, Object> payments, List<DataTable> tables,
                                 List<String> recommendations, List<String> warnings,
                                 List<String> toolsUsed) {
            this(orders, catalog, stores, users, payments, null, tables, List.of(), null, List.of(), recommendations, warnings, toolsUsed);
        }

        public Map<String, Object> toContextMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            if (orders != null) m.put("orders", orders);
            if (catalog != null) m.put("catalog", catalog);
            if (stores != null) m.put("stores", stores);
            if (users != null) m.put("users", users);
            if (payments != null) m.put("payments", payments);
            if (feedback != null) m.put("feedback", feedback);
            if (forecast != null && forecast.available()) m.put("forecastEstimate", forecast.toMap());
            if (!anomalies.isEmpty()) m.put("detectedAnomalies", anomalies);
            if (!recommendations.isEmpty()) m.put("dataBackedRecommendations", recommendations);
            if (!warnings.isEmpty()) m.put("warnings", warnings);
            return m;
        }
    }

    public AnalyticsSnapshot gather(CurrentUser user, IntentAnalyzer.Analysis analysis) {
        List<String> tools = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        Map<String, Object> orders = fetchOrders(user, analysis.period(), tools, warnings);
        Map<String, Object> catalog = null;
        Map<String, Object> stores = null;
        Map<String, Object> users = null;
        Map<String, Object> payments = null;
        Map<String, Object> feedback = null;

        boolean wantsAdvanced = analysis.hasTopic("forecast") || analysis.hasTopic("anomaly");
        boolean wantsCatalog = analysis.hasTopic("products") || analysis.hasTopic("stock")
                || analysis.hasTopic("overview") || analysis.hasTopic("recommendations") || wantsAdvanced;
        boolean wantsStores = analysis.hasTopic("stores") || analysis.hasTopic("overview")
                || analysis.hasTopic("recommendations") || wantsAdvanced;
        boolean wantsUsers = analysis.hasTopic("customers") || analysis.hasTopic("overview");
        boolean wantsPayments = analysis.hasTopic("payments") || analysis.hasTopic("revenue")
                || analysis.hasTopic("overview") || wantsAdvanced;
        boolean wantsFeedback = analysis.hasTopic("feedback") || analysis.hasTopic("overview")
                || analysis.hasTopic("recommendations") || analysis.hasTopic("stores")
                || analysis.hasTopic("products") || wantsAdvanced;

        // Enforce strict RBAC before calling ANY internal service
        if ((user.isSuperAdmin() || user.isOwner() || user.isStaff()) && wantsCatalog) {
            Integer sid = user.isSuperAdmin() ? null : user.storeId();
            catalog = safeGet(catalogClient, buildUri("/internal/analytics/catalog", "storeId", sid),
                    "catalog.analytics", tools, warnings);
        }
        if (user.isSuperAdmin() && wantsStores) {
            stores = safeGet(storeClient, "/internal/analytics/stores",
                    "store.analytics", tools, warnings);
        }
        if (user.isSuperAdmin() && wantsUsers) {
            users = safeGet(userClient, "/internal/analytics/users",
                    "user.analytics", tools, warnings);
        }
        if ((user.isSuperAdmin() || user.isOwner()) && wantsPayments) {
            Integer sid = user.isSuperAdmin() ? null : user.storeId();
            String uri = UriComponentsBuilder.fromPath("/internal/analytics/payments")
                    .queryParamIfPresent("storeId", Optional.ofNullable(sid))
                    .queryParamIfPresent("from", Optional.ofNullable(analysis.period().from()))
                    .queryParamIfPresent("to", Optional.ofNullable(analysis.period().to()))
                    .toUriString();
            payments = safeGet(paymentClient, uri, "payment.analytics", tools, warnings);
        }
        if ((user.isSuperAdmin() || user.isOwner() || user.isStaff()) && wantsFeedback) {
            Integer sid = user.isSuperAdmin() ? null : user.storeId();
            feedback = safeGet(orderClient, buildUri("/internal/analytics/feedback", "storeId", sid),
                    "order.feedback", tools, warnings);
        }

        List<DataTable> tables = buildTables(user, analysis, orders, catalog, stores, payments, feedback);
        PredictiveAnalyticsEngine.ForecastResult forecast =
                (user.isSuperAdmin() || user.isOwner() || user.isStaff())
                        ? PredictiveAnalyticsEngine.forecast(orders, catalog)
                        : null;
        List<PredictiveAnalyticsEngine.Anomaly> anomalies =
                (user.isSuperAdmin() || user.isOwner() || user.isStaff())
                        ? PredictiveAnalyticsEngine.detectAnomalies(user, orders, catalog, payments, feedback)
                        : List.of();
        List<ChartData> charts = PredictiveAnalyticsEngine.buildCharts(user, analysis, orders, stores, payments, forecast);
        List<String> recommendations = buildRecommendations(user, orders, catalog, stores, payments, feedback);

        return new AnalyticsSnapshot(orders, catalog, stores, users, payments, feedback, tables, charts, forecast, anomalies, recommendations, warnings, tools);
    }

    private Map<String, Object> fetchOrders(CurrentUser user, IntentAnalyzer.DatePeriod period,
                                            List<String> tools, List<String> warnings) {
        UriComponentsBuilder b = UriComponentsBuilder.fromPath("/internal/analytics/orders");
        if (user.isSuperAdmin()) {
            b.queryParam("includeCustomers", true).queryParam("includeFinancials", true);
        } else if (user.isOwner()) {
            b.queryParam("storeId", user.storeId())
                    .queryParam("includeCustomers", true)
                    .queryParam("includeFinancials", true);
        } else if (user.isStaff()) {
            // Staff can view operational order & stock metrics, NOT commissions/top customer spend
            b.queryParam("storeId", user.storeId())
                    .queryParam("includeCustomers", false)
                    .queryParam("includeFinancials", false);
        } else if (user.isRider()) {
            b.queryParam("riderUsername", user.username())
                    .queryParam("includeCustomers", false)
                    .queryParam("includeFinancials", false);
        } else {
            // Customer: strictly own orders
            b.queryParam("username", user.username())
                    .queryParam("includeCustomers", false)
                    .queryParam("includeFinancials", true);
        }
        if (period.from() != null) b.queryParam("from", period.from());
        if (period.to() != null) b.queryParam("to", period.to());
        if (period.prevFrom() != null) b.queryParam("prevFrom", period.prevFrom());
        if (period.prevTo() != null) b.queryParam("prevTo", period.prevTo());

        return safeGet(orderClient, b.toUriString(), "order.analytics", tools, warnings);
    }

    private Map<String, Object> safeGet(InternalClient client, String uri, String toolName,
                                        List<String> tools, List<String> warnings) {
        tools.add(toolName);
        try {
            return client.get(uri, MAP_TYPE);
        } catch (Exception e) {
            log.warn("Analytics call {} failed: {}", toolName, e.getMessage());
            warnings.add(toolName + " is currently unavailable (" + e.getMessage() + ")");
            return null;
        }
    }

    private static String buildUri(String path, String param, Object value) {
        return UriComponentsBuilder.fromPath(path)
                .queryParamIfPresent(param, Optional.ofNullable(value))
                .toUriString();
    }

    @SuppressWarnings("unchecked")
    private List<DataTable> buildTables(CurrentUser user, IntentAnalyzer.Analysis analysis,
                                        Map<String, Object> orders, Map<String, Object> catalog,
                                        Map<String, Object> stores, Map<String, Object> payments,
                                        Map<String, Object> feedback) {
        List<DataTable> tables = new ArrayList<>();
        if (orders != null) {
            if (analysis.hasTopic("products") || analysis.hasTopic("revenue") || analysis.hasTopic("overview")) {
                List<Map<String, Object>> top = (List<Map<String, Object>>) orders.get("topProducts");
                if (top != null && !top.isEmpty()) {
                    boolean showFin = top.get(0).containsKey("revenue");
                    List<String> cols = showFin ? List.of("Product", "Qty Sold", "Revenue", "Share %") : List.of("Product", "Qty Sold");
                    List<List<String>> rows = top.stream().limit(5).map(r -> showFin
                            ? List.of(str(r.get("productName")), str(r.get("quantitySold")), inr(r.get("revenue")), str(r.get("salesPercent")) + "%")
                            : List.of(str(r.get("productName")), str(r.get("quantitySold")))
                    ).toList();
                    tables.add(new DataTable("Top Selling Products", cols, rows));
                }
            }

            if (user.isSuperAdmin() && (analysis.hasTopic("stores") || analysis.hasTopic("revenue") || analysis.hasTopic("overview"))) {
                List<Map<String, Object>> sb = (List<Map<String, Object>>) orders.get("storeBreakdown");
                if (sb != null && !sb.isEmpty()) {
                    List<String> cols = List.of("Store", "Orders", "Revenue", "Commission", "Cancel %");
                    List<List<String>> rows = sb.stream().limit(10).map(r -> List.of(
                            str(r.get("storeName")), str(r.get("orders")),
                            inr(r.get("revenue")), inr(r.get("commission")),
                            str(r.get("cancellationRatePercent")) + "%"
                    )).toList();
                    tables.add(new DataTable("Store Performance", cols, rows));
                }
            }

            if ((user.isSuperAdmin() || user.isOwner()) && analysis.hasTopic("customers")) {
                List<Map<String, Object>> tc = (List<Map<String, Object>>) orders.get("topCustomers");
                if (tc != null && !tc.isEmpty()) {
                    List<List<String>> rows = tc.stream().limit(5).map(r -> List.of(
                            str(r.get("username")), str(r.get("orderCount")), inr(r.get("totalSpent"))
                    )).toList();
                    tables.add(new DataTable("Top Customers (by spend)", List.of("Customer", "Orders", "Total Spent"), rows));
                }
            }

            if (analysis.hasTopic("orders") || (!user.isSuperAdmin() && !user.isOwner())) {
                List<Map<String, Object>> rec = (List<Map<String, Object>>) orders.get("recentOrders");
                if (rec != null && !rec.isEmpty()) {
                    boolean showAmt = rec.get(0).containsKey("totalAmount");
                    List<String> cols = showAmt
                            ? List.of("Order #", "Store", "Status", "Payment", "Amount")
                            : List.of("Order #", "Store", "Status", "Payment");
                    List<List<String>> rows = rec.stream().limit(5).map(r -> showAmt
                            ? List.of("#" + str(r.get("orderId")), str(r.get("storeName")), str(r.get("status")), str(r.get("paymentStatus")), inr(r.get("totalAmount")))
                            : List.of("#" + str(r.get("orderId")), str(r.get("storeName")), str(r.get("status")), str(r.get("paymentStatus")))
                    ).toList();
                    tables.add(new DataTable("Recent Orders", cols, rows));
                }
            }
        }

        if (catalog != null && (analysis.hasTopic("stock") || analysis.hasTopic("products"))) {
            List<Map<String, Object>> low = (List<Map<String, Object>>) catalog.get("lowStockProducts");
            List<Map<String, Object>> out = (List<Map<String, Object>>) catalog.get("outOfStockProducts");
            List<List<String>> rows = new ArrayList<>();
            if (out != null) {
                out.stream().limit(5).forEach(p -> rows.add(List.of(str(p.get("productName")), str(p.get("category")), "0 (OUT)", inr(p.get("price")))));
            }
            if (low != null) {
                low.stream().limit(5).forEach(p -> rows.add(List.of(str(p.get("productName")), str(p.get("category")), str(p.get("stock")), inr(p.get("price")))));
            }
            if (!rows.isEmpty()) {
                tables.add(new DataTable("Low & Out-of-Stock Products", List.of("Product", "Category", "Stock", "Price"), rows));
            }
        }

        if (stores != null && user.isSuperAdmin() && analysis.hasTopic("stores")) {
            List<Map<String, Object>> list = (List<Map<String, Object>>) stores.get("stores");
            if (list != null && !list.isEmpty()) {
                List<List<String>> rows = list.stream().limit(10).map(s -> List.of(
                        str(s.get("name")), str(s.get("status")),
                        Boolean.TRUE.equals(s.get("open")) ? "Open" : "Closed",
                        str(s.get("city")), str(s.get("commissionPercent")) + "%"
                )).toList();
                tables.add(new DataTable("Stores Overview", List.of("Store", "Status", "Availability", "City", "Commission"), rows));
            }
        }

        if (payments != null && (analysis.hasTopic("payments"))) {
            List<List<String>> rows = List.of(
                    List.of("Paid", str(payments.get("paidCount")), inr(payments.get("paidAmountRupees"))),
                    List.of("Refunded", str(payments.get("refundedCount")), inr(payments.get("refundedAmountRupees"))),
                    List.of("Refund Pending", str(payments.get("refundPendingCount")), inr(payments.get("refundPendingAmountRupees"))),
                    List.of("Expired / Unfinished", str(payments.get("expiredCount")), "-")
            );
            tables.add(new DataTable("Payment Transactions Summary", List.of("Status", "Count", "Amount"), rows));
        }

        if (feedback != null && (analysis.hasTopic("feedback") || analysis.hasTopic("stores") || analysis.hasTopic("products"))) {
            List<Map<String, Object>> srs = (List<Map<String, Object>>) feedback.get("storeRatings");
            if (srs != null && !srs.isEmpty() && user.isSuperAdmin()) {
                List<List<String>> rows = srs.stream().limit(10).map(r -> List.of(
                        str(r.get("storeName")), "★ " + str(r.get("avgRating")), str(r.get("count"))
                )).toList();
                tables.add(new DataTable("Store Ratings (lowest first)", List.of("Store", "Avg Rating", "Reviews"), rows));
            }
            List<Map<String, Object>> prs = (List<Map<String, Object>>) feedback.get("lowestRatedProducts");
            if (prs != null && !prs.isEmpty()) {
                List<List<String>> rows = prs.stream().limit(5).map(r -> List.of(
                        str(r.get("productName")), "★ " + str(r.get("avgRating")), str(r.get("count"))
                )).toList();
                tables.add(new DataTable("Product Ratings", List.of("Product", "Avg Rating", "Reviews"), rows));
            }
            Map<String, Object> byCat = (Map<String, Object>) feedback.get("complaintsByCategory");
            if (byCat != null && !byCat.isEmpty()) {
                List<List<String>> rows = byCat.entrySet().stream()
                        .map(e -> List.of(e.getKey().replace('_', ' '), str(e.getValue()))).toList();
                tables.add(new DataTable("Complaints by Category", List.of("Category", "Tickets"), rows));
            }
        }

        return tables;
    }

    @SuppressWarnings("unchecked")
    private List<String> buildRecommendations(CurrentUser user, Map<String, Object> orders,
                                              Map<String, Object> catalog, Map<String, Object> stores,
                                              Map<String, Object> payments, Map<String, Object> feedback) {
        List<String> recs = new ArrayList<>();
        if (catalog != null) {
            int outCount = intVal(catalog.get("outOfStockCount"));
            int lowCount = intVal(catalog.get("lowStockCount"));
            if (outCount > 0) {
                recs.add("Restock priority: " + outCount + " product(s) are currently out of stock, risking lost orders.");
            }
            if (lowCount > 0) {
                recs.add("Low inventory watch: " + lowCount + " product(s) have 5 or fewer units left — consider replenishing soon.");
            }
        }
        if (orders != null) {
            double cancelRate = doubleVal(orders.get("cancellationRatePercent"));
            if (cancelRate >= 10.0) {
                recs.add("Cancellation rate is " + cancelRate + "% — review stock accuracy and fulfilment speed.");
            }
            if (user.isSuperAdmin()) {
                List<Map<String, Object>> sb = (List<Map<String, Object>>) orders.get("storeBreakdown");
                if (sb != null) {
                    sb.stream()
                            .filter(s -> doubleVal(s.get("cancellationRatePercent")) >= 15.0 && intVal(s.get("orders")) >= 3)
                            .findFirst()
                            .ifPresent(s -> recs.add("Store attention: " + s.get("storeName")
                                    + " has a " + s.get("cancellationRatePercent") + "% cancellation rate — investigate fulfilment."));
                }
            }
        }
        if (stores != null && user.isSuperAdmin()) {
            int pendingStores = intVal(stores.get("pendingCount"));
            if (pendingStores > 0) {
                recs.add("Onboarding backlog: " + pendingStores + " store application(s) are pending review in Admin → Stores.");
            }
        }
        if (payments != null && (user.isSuperAdmin() || user.isOwner())) {
            int pendingRefunds = intVal(payments.get("refundPendingCount"));
            if (pendingRefunds > 0) {
                recs.add("Urgent refund alert: " + pendingRefunds + " payment(s) are stuck in REFUND_PENDING — check Admin → Payments and Razorpay Dashboard.");
            }
        }
        if (feedback != null) {
            int openComplaints = intVal(feedback.get("openComplaints"));
            if (openComplaints > 0) {
                recs.add("Customer support alert: " + openComplaints + " open complaint(s) awaiting review in Feedback & Complaints.");
            }
            double avgStore = doubleVal(feedback.get("avgStoreRating"));
            if (intVal(feedback.get("totalOrderRatings")) >= 3 && avgStore > 0 && avgStore < 3.5) {
                recs.add("Quality alert: average store rating is ★ " + avgStore + " — inspect recent complaints and fulfilment speed.");
            }
        }
        return recs;
    }

    public static String inr(Object v) {
        if (v == null) return "₹0.00";
        try {
            BigDecimal bd = new BigDecimal(String.valueOf(v));
            return "₹" + String.format(Locale.US, "%,.2f", bd);
        } catch (Exception e) {
            return "₹" + v;
        }
    }

    private static String str(Object v) {
        return v == null ? "-" : String.valueOf(v);
    }

    private static int intVal(Object v) {
        if (v instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(v)); } catch (Exception e) { return 0; }
    }

    private static double doubleVal(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return 0.0; }
    }
}
