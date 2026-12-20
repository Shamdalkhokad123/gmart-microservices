package com.gmart.service;

import com.gmart.dto.AssistantDtos.ChartData;
import com.gmart.dto.AssistantDtos.ChartPoint;
import com.gmart.security.CurrentUser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Pure, deterministic predictive analytics, anomaly detection, and inline chart builder
 * computed strictly from real role-scoped microservice snapshots.
 *
 * Every forecast is explicitly tagged with data window, confidence level, and limitations.
 * Never fabricates data and never triggers automatic write actions.
 */
public final class PredictiveAnalyticsEngine {

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM");

    public record Anomaly(String severity, String category, String message) {
        // severity: "HIGH" | "MEDIUM" | "INFO"
    }

    public record ForecastResult(
            boolean available,
            int observedDays,
            double avgDailyRevenue,
            double avgDailyOrders,
            double projected7DayRevenue,
            double projected30DayRevenue,
            double projected7DayOrders,
            String trendDirection,   // "UP" | "DOWN" | "FLAT"
            String confidence,       // "LOW" | "MEDIUM" | "HIGH"
            String basisNote,
            List<String> stockoutRisks,
            List<ChartPoint> revenueProjectionPoints
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("available", available);
            m.put("isEstimate", true);
            m.put("observedDays", observedDays);
            m.put("avgDailyRevenue", round2(avgDailyRevenue));
            m.put("avgDailyOrders", round1(avgDailyOrders));
            m.put("projected7DayRevenue", round2(projected7DayRevenue));
            m.put("projected30DayRevenue", round2(projected30DayRevenue));
            m.put("projected7DayOrders", round1(projected7DayOrders));
            m.put("trendDirection", trendDirection);
            m.put("confidence", confidence);
            m.put("basisNote", basisNote);
            if (!stockoutRisks.isEmpty()) m.put("stockoutRisks", stockoutRisks);
            return m;
        }
    }

    @SuppressWarnings("unchecked")
    public static ForecastResult forecast(Map<String, Object> orders, Map<String, Object> catalog) {
        if (orders == null || !orders.containsKey("revenue")) {
            return new ForecastResult(false, 0, 0, 0, 0, 0, 0, "FLAT", "LOW",
                    "Not enough revenue data in your current role scope to build a forecast.",
                    List.of(), List.of());
        }

        List<Map<String, Object>> trend = (List<Map<String, Object>>) orders.get("dailyTrend");
        if (trend == null || trend.isEmpty()) {
            return new ForecastResult(false, 0, 0, 0, 0, 0, 0, "FLAT", "LOW",
                    "No non-cancelled orders found in the selected period to project future demand.",
                    buildStockoutRisks(orders, catalog, 1), List.of());
        }

        List<LocalDate> dates = new ArrayList<>();
        List<Double> revs = new ArrayList<>();
        List<Double> ords = new ArrayList<>();
        for (Map<String, Object> row : trend) {
            try {
                LocalDate d = LocalDate.parse(String.valueOf(row.get("date")));
                dates.add(d);
                revs.add(doubleVal(row.get("revenue")));
                ords.add(doubleVal(row.get("orders")));
            } catch (Exception ignored) {
            }
        }
        int n = dates.size();
        if (n == 0) {
            return new ForecastResult(false, 0, 0, 0, 0, 0, 0, "FLAT", "LOW",
                    "No dated order records available for forecasting.",
                    buildStockoutRisks(orders, catalog, 1), List.of());
        }

        double totalRev = revs.stream().mapToDouble(Double::doubleValue).sum();
        double totalOrd = ords.stream().mapToDouble(Double::doubleValue).sum();
        double avgRev = totalRev / n;
        double avgOrd = totalOrd / n;

        // Damped ordinary least squares slope over observed days (avoids extreme projections on sparse data).
        double slopeRev = 0.0;
        if (n >= 3) {
            double xMean = (n - 1) / 2.0;
            double num = 0.0, den = 0.0;
            for (int i = 0; i < n; i++) {
                double dx = i - xMean;
                num += dx * (revs.get(i) - avgRev);
                den += dx * dx;
            }
            if (den > 0) {
                double rawSlope = num / den;
                // Cap daily slope to +/-15% of average daily revenue for safe, grounded estimates
                double maxSlope = Math.max(avgRev * 0.15, 0.0);
                slopeRev = Math.max(-maxSlope, Math.min(maxSlope, rawSlope)) * 0.5;
            }
        }

        String direction = slopeRev > Math.max(avgRev * 0.015, 1.0) ? "UP"
                : (slopeRev < -Math.max(avgRev * 0.015, 1.0) ? "DOWN" : "FLAT");

        String confidence = n >= 14 ? "HIGH" : (n >= 5 ? "MEDIUM" : "LOW");
        String basisNote = n < 5
                ? "Estimate only based on " + n + " active order day(s). Low confidence — accuracy improves significantly once 14+ days of live orders accumulate."
                : (n < 14
                    ? "Estimate based on " + n + " active order day(s) using damped moving-trend projection (medium confidence)."
                    : "Estimate based on " + n + " active order days using damped trend projection; excludes holidays/promotions.");

        // Build chart points: last up to 10 actual days + next 7 projected days
        List<ChartPoint> points = new ArrayList<>();
        int startIdx = Math.max(0, n - 10);
        for (int i = startIdx; i < n; i++) {
            points.add(new ChartPoint(dates.get(i).format(SHORT_DATE), round2(revs.get(i)), false));
        }

        LocalDate lastDate = dates.get(n - 1);
        double proj7Rev = 0.0;
        for (int day = 1; day <= 7; day++) {
            double est = Math.max(0.0, avgRev + slopeRev * day);
            proj7Rev += est;
            points.add(new ChartPoint(lastDate.plusDays(day).format(SHORT_DATE), round2(est), true));
        }
        double proj30Rev = Math.max(0.0, avgRev * 30.0 + slopeRev * 15.0 * 10.0);
        double proj7Ord = avgOrd * 7.0;

        // Compute calendar span for stockout velocity estimate
        long calendarSpan = Math.max(1L, java.time.temporal.ChronoUnit.DAYS.between(dates.get(0), lastDate) + 1L);
        List<String> stockoutRisks = buildStockoutRisks(orders, catalog, calendarSpan);

        return new ForecastResult(true, n, avgRev, avgOrd, proj7Rev, proj30Rev, proj7Ord,
                direction, confidence, basisNote, stockoutRisks, points);
    }

    @SuppressWarnings("unchecked")
    private static List<String> buildStockoutRisks(Map<String, Object> orders,
                                                     Map<String, Object> catalog,
                                                     long spanDays) {
        if (catalog == null) return List.of();
        List<String> risks = new ArrayList<>();

        Map<String, Double> dailyVelocity = new HashMap<>();
        List<Map<String, Object>> top = (List<Map<String, Object>>) orders.get("topProducts");
        if (top != null) {
            for (Map<String, Object> p : top) {
                String name = str(p.get("productName"));
                double qty = doubleVal(p.get("quantitySold"));
                if (qty > 0) dailyVelocity.put(name, qty / Math.max(1.0, spanDays));
            }
        }

        List<Map<String, Object>> out = (List<Map<String, Object>>) catalog.get("outOfStockProducts");
        if (out != null && !out.isEmpty()) {
            out.stream().limit(3).forEach(p ->
                    risks.add("**" + str(p.get("productName")) + "** is already **OUT OF STOCK** (0 units)."));
        }

        List<Map<String, Object>> low = (List<Map<String, Object>>) catalog.get("lowStockProducts");
        if (low != null) {
            for (Map<String, Object> p : low) {
                String name = str(p.get("productName"));
                int stock = intVal(p.get("stock"));
                double vel = dailyVelocity.getOrDefault(name, 0.0);
                if (vel > 0) {
                    int daysLeft = (int) Math.ceil(stock / vel);
                    if (daysLeft <= 7) {
                        risks.add("**" + name + "** (" + stock + " left): estimated stockout in **~" + daysLeft + " day(s)** at " + round1(vel) + "/day.");
                    }
                } else if (stock <= 3) {
                    risks.add("**" + name + "** has only **" + stock + " unit(s)** left — watch inventory.");
                }
                if (risks.size() >= 6) break;
            }
        }
        return risks;
    }

    @SuppressWarnings("unchecked")
    public static List<Anomaly> detectAnomalies(CurrentUser user,
                                                Map<String, Object> orders,
                                                Map<String, Object> catalog,
                                                Map<String, Object> payments,
                                                Map<String, Object> feedback) {
        List<Anomaly> anomalies = new ArrayList<>();

        if (orders != null) {
            int total = intVal(orders.get("totalOrders"));
            double cancelRate = doubleVal(orders.get("cancellationRatePercent"));
            if (total >= 2 && cancelRate >= 15.0) {
                anomalies.add(new Anomaly("HIGH", "Cancellations",
                        "High cancellation rate: " + cancelRate + "% across " + total + " order(s). Investigate stock availability and fulfilment times."));
            } else if (total >= 2 && cancelRate >= 8.0) {
                anomalies.add(new Anomaly("MEDIUM", "Cancellations",
                        "Elevated cancellation rate: " + cancelRate + "% across " + total + " order(s)."));
            }

            if (orders.containsKey("prevRevenue") && doubleVal(orders.get("prevRevenue")) > 0) {
                double growth = doubleVal(orders.get("revenueGrowthPercent"));
                if (growth <= -25.0) {
                    anomalies.add(new Anomaly("HIGH", "Revenue",
                            "Sharp revenue drop of " + growth + "% vs the previous period."));
                } else if (growth >= 50.0) {
                    anomalies.add(new Anomaly("INFO", "Revenue",
                            "Unusual revenue spike of +" + growth + "% vs the previous period — verify stock coverage for top items."));
                }
            }

            int refunded = intVal(orders.get("refundedOrders"));
            if (total >= 3 && (refunded * 100.0 / total) >= 10.0) {
                anomalies.add(new Anomaly("HIGH", "Refunds",
                        "Abnormal refund rate: " + refunded + " of " + total + " orders refunded (" + round1(refunded * 100.0 / total) + "%)."));
            }

            if (user.isSuperAdmin()) {
                List<Map<String, Object>> sb = (List<Map<String, Object>>) orders.get("storeBreakdown");
                if (sb != null) {
                    for (Map<String, Object> s : sb) {
                        int sOrders = intVal(s.get("orders"));
                        double sCancel = doubleVal(s.get("cancellationRatePercent"));
                        if (sOrders >= 3 && sCancel >= 15.0) {
                            anomalies.add(new Anomaly("HIGH", "Store",
                                    str(s.get("storeName")) + " has a " + sCancel + "% cancellation rate (" + sOrders + " orders)."));
                        }
                    }
                }
            }

            // Outlier day check on dailyTrend
            List<Map<String, Object>> trend = (List<Map<String, Object>>) orders.get("dailyTrend");
            if (trend != null && trend.size() >= 4) {
                double avgOrd = trend.stream().mapToDouble(r -> doubleVal(r.get("orders"))).average().orElse(0.0);
                for (Map<String, Object> r : trend) {
                    double dayOrd = doubleVal(r.get("orders"));
                    if (avgOrd >= 2.0 && dayOrd >= avgOrd * 2.2) {
                        anomalies.add(new Anomaly("INFO", "Demand",
                                "Order spike on " + str(r.get("date")) + ": " + (int) dayOrd + " orders (avg " + round1(avgOrd) + "/day)."));
                    } else if (avgOrd >= 3.0 && dayOrd <= avgOrd * 0.4) {
                        anomalies.add(new Anomaly("MEDIUM", "Demand",
                                "Order dip on " + str(r.get("date")) + ": " + (int) dayOrd + " orders (avg " + round1(avgOrd) + "/day)."));
                    }
                }
            }
        }

        if (payments != null && (user.isSuperAdmin() || user.isOwner())) {
            int refundPending = intVal(payments.get("refundPendingCount"));
            if (refundPending > 0) {
                anomalies.add(new Anomaly("HIGH", "Payments",
                        refundPending + " payment(s) stuck in REFUND_PENDING — check Admin → Payments and Razorpay Dashboard."));
            }
            double failRate = doubleVal(payments.get("failureRatePercent"));
            int paid = intVal(payments.get("paidCount"));
            if ((paid + intVal(payments.get("expiredCount"))) >= 3 && failRate >= 20.0) {
                anomalies.add(new Anomaly("HIGH", "Payments",
                        "High payment failure/expiry rate: " + failRate + "%."));
            } else if ((paid + intVal(payments.get("expiredCount"))) >= 3 && failRate >= 10.0) {
                anomalies.add(new Anomaly("MEDIUM", "Payments",
                        "Elevated payment failure/expiry rate: " + failRate + "%."));
            }
        }

        if (catalog != null && (user.isSuperAdmin() || user.isOwner() || user.isStaff())) {
            int totalProducts = Math.max(1, intVal(catalog.get("totalProducts")));
            int outCount = intVal(catalog.get("outOfStockCount"));
            int lowCount = intVal(catalog.get("lowStockCount"));
            if (outCount > 0 && (outCount * 100.0 / totalProducts) >= 10.0) {
                anomalies.add(new Anomaly("HIGH", "Inventory",
                        outCount + " of " + totalProducts + " products (" + round1(outCount * 100.0 / totalProducts) + "%) are out of stock."));
            } else if (outCount > 0) {
                anomalies.add(new Anomaly("MEDIUM", "Inventory",
                        outCount + " product(s) are currently out of stock."));
            }
            if (lowCount > 0 && (lowCount * 100.0 / totalProducts) >= 20.0) {
                anomalies.add(new Anomaly("MEDIUM", "Inventory",
                        lowCount + " product(s) are running low on stock (≤5 units)."));
            }
        }

        if (feedback != null && (user.isSuperAdmin() || user.isOwner() || user.isStaff())) {
            int openComplaints = intVal(feedback.get("openComplaints"));
            if (openComplaints >= 3) {
                anomalies.add(new Anomaly("HIGH", "Complaints",
                        openComplaints + " open customer complaint(s) require immediate resolution."));
            } else if (openComplaints > 0) {
                anomalies.add(new Anomaly("MEDIUM", "Complaints",
                        openComplaints + " open customer complaint(s) awaiting attention."));
            }
            int ratingCount = intVal(feedback.get("totalOrderRatings"));
            double avgRating = doubleVal(feedback.get("avgStoreRating"));
            if (ratingCount >= 2 && avgRating > 0 && avgRating < 3.5) {
                anomalies.add(new Anomaly("HIGH", "Ratings",
                        "Low average store rating: ★ " + avgRating + " across " + ratingCount + " order rating(s)."));
            }
        }

        return anomalies;
    }

    @SuppressWarnings("unchecked")
    public static List<ChartData> buildCharts(CurrentUser user,
                                              IntentAnalyzer.Analysis analysis,
                                              Map<String, Object> orders,
                                              Map<String, Object> stores,
                                              Map<String, Object> payments,
                                              ForecastResult forecast) {
        List<ChartData> charts = new ArrayList<>();
        if (orders == null) return charts;

        boolean wantsForecast = analysis.hasTopic("forecast");
        boolean wantsChart = analysis.hasTopic("chart");
        boolean wantsProducts = analysis.hasTopic("products") || analysis.hasTopic("overview") || wantsChart;
        boolean wantsRevenue = analysis.hasTopic("revenue") || analysis.hasTopic("overview") || wantsChart || wantsForecast;
        boolean wantsStores = analysis.hasTopic("stores") || analysis.hasTopic("overview") || wantsChart;
        boolean wantsOrders = analysis.hasTopic("orders") || analysis.hasTopic("overview") || analysis.hasTopic("delivery") || wantsChart;

        // 1. Forecast or Daily Revenue Trend (line chart)
        if (wantsForecast && forecast != null && forecast.available() && !forecast.revenueProjectionPoints().isEmpty()) {
            charts.add(new ChartData(
                    "Revenue Forecast (Next 7 Days — Estimate)",
                    "line",
                    "INR",
                    "Confidence: " + forecast.confidence() + " · " + forecast.observedDays() + " active day(s) observed",
                    forecast.revenueProjectionPoints()
            ));
        } else if (wantsRevenue && orders.containsKey("revenue")) {
            List<Map<String, Object>> trend = (List<Map<String, Object>>) orders.get("dailyTrend");
            if (trend != null && !trend.isEmpty()) {
                List<ChartPoint> pts = trend.stream().skip(Math.max(0, trend.size() - 10)).map(r -> {
                    String raw = str(r.get("date"));
                    String lbl = raw;
                    try { lbl = LocalDate.parse(raw).format(SHORT_DATE); } catch (Exception ignored) {}
                    return new ChartPoint(lbl, round2(doubleVal(r.get("revenue"))), false);
                }).toList();
                charts.add(new ChartData("Daily Revenue Trend", "line", "INR", analysis.period().label(), pts));
            }
        }

        // 2. Top Selling Products (bar chart)
        if (wantsProducts && (user.isSuperAdmin() || user.isOwner() || user.isStaff() || wantsChart)) {
            List<Map<String, Object>> top = (List<Map<String, Object>>) orders.get("topProducts");
            if (top != null && !top.isEmpty()) {
                boolean hasRev = top.get(0).containsKey("revenue");
                List<ChartPoint> pts = top.stream().limit(5).map(r -> new ChartPoint(
                        truncate(str(r.get("productName")), 18),
                        hasRev ? round2(doubleVal(r.get("revenue"))) : doubleVal(r.get("quantitySold")),
                        false
                )).toList();
                charts.add(new ChartData(
                        hasRev ? "Top Products by Revenue" : "Top Products by Qty Sold",
                        "bar",
                        hasRev ? "INR" : "COUNT",
                        analysis.period().label(),
                        pts
                ));
            }
        }

        // 3. Store Revenue Comparison (bar chart — Super Admin only)
        if (user.isSuperAdmin() && wantsStores) {
            List<Map<String, Object>> sb = (List<Map<String, Object>>) orders.get("storeBreakdown");
            if (sb != null && !sb.isEmpty()) {
                List<ChartPoint> pts = sb.stream().limit(5).map(r -> new ChartPoint(
                        truncate(str(r.get("storeName")), 18),
                        round2(doubleVal(r.get("revenue"))),
                        false
                )).toList();
                charts.add(new ChartData("Revenue by Store", "bar", "INR", analysis.period().label(), pts));
            }
        }

        // 4. Order Status Mix (donut chart)
        if (wantsOrders && intVal(orders.get("totalOrders")) > 0 && charts.size() < 3) {
            int delivered = intVal(orders.get("deliveredOrders"));
            int pending = intVal(orders.get("pendingOrders"));
            int cancelled = intVal(orders.get("cancelledOrders"));
            List<ChartPoint> pts = new ArrayList<>();
            if (delivered > 0) pts.add(new ChartPoint("Delivered", delivered, false));
            if (pending > 0) pts.add(new ChartPoint("Pending", pending, false));
            if (cancelled > 0) pts.add(new ChartPoint("Cancelled", cancelled, false));
            if (!pts.isEmpty()) {
                charts.add(new ChartData("Order Status Mix", "donut", "COUNT", analysis.period().label(), pts));
            }
        }

        // 5. Payment Status Mix (donut chart)
        if (payments != null && analysis.hasTopic("payments") && charts.size() < 3) {
            List<ChartPoint> pts = new ArrayList<>();
            int paid = intVal(payments.get("paidCount"));
            int refunded = intVal(payments.get("refundedCount"));
            int refPending = intVal(payments.get("refundPendingCount"));
            int expired = intVal(payments.get("expiredCount"));
            if (paid > 0) pts.add(new ChartPoint("Paid", paid, false));
            if (refunded > 0) pts.add(new ChartPoint("Refunded", refunded, false));
            if (refPending > 0) pts.add(new ChartPoint("Refund Pending", refPending, false));
            if (expired > 0) pts.add(new ChartPoint("Expired", expired, false));
            if (!pts.isEmpty()) {
                charts.add(new ChartData("Payment Status Mix", "donut", "COUNT", analysis.period().label(), pts));
            }
        }

        return charts.stream().limit(3).toList();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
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

    private static double round1(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private PredictiveAnalyticsEngine() {
    }
}
