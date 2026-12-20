package com.gmart.llm;

import com.gmart.security.CurrentUser;
import com.gmart.service.BusinessAnalyticsService;
import com.gmart.service.GuideKnowledgeBase;
import com.gmart.service.IntentAnalyzer;
import com.gmart.service.PredictiveAnalyticsEngine;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Deterministic, offline-ready response builder used when GEMINI_API_KEY is not set
 * (or as a graceful fallback if the Gemini API call fails).
 * Formats real live metrics, comparisons, guides and data-backed recommendations.
 */
@Component
public class LocalSmartResponder {

    public String respond(CurrentUser user,
                          IntentAnalyzer.Analysis analysis,
                          BusinessAnalyticsService.AnalyticsSnapshot snapshot,
                          List<GuideKnowledgeBase.GuideEntry> guides,
                          String phase1ActionNote) {
        StringBuilder sb = new StringBuilder();

        if (analysis.mode() == IntentAnalyzer.Mode.GENERAL) {
            sb.append("Hello **").append(user.username()).append("**! I am the **GMart AI Business Assistant** (").append(friendlyRole(user)).append(" view).\n\n")
              .append("I can help you with:\n")
              .append("- **Business analysis** grounded in live GMart data (orders, revenue, products, stock, stores, deliveries).\n")
              .append("- **Step-by-step guides** for the pages and workflows available to your role.\n")
              .append("- *(Phase 1 is read-only; automated actions with confirmation cards are planned for Phase 2.)*");
            return sb.toString();
        }

        if (analysis.actionRequested() && phase1ActionNote != null) {
            sb.append(phase1ActionNote).append("\n");
        }

        if (analysis.mode() == IntentAnalyzer.Mode.GUIDE || analysis.mode() == IntentAnalyzer.Mode.HYBRID) {
            if (!guides.isEmpty()) {
                for (GuideKnowledgeBase.GuideEntry g : guides) {
                    sb.append("### ").append(g.title()).append("\n").append(g.content()).append("\n\n");
                }
            } else if (analysis.mode() == IntentAnalyzer.Mode.GUIDE) {
                sb.append("I couldn't find an exact workflow guide for that query in your **").append(friendlyRole(user)).append("** view. Try asking about orders, products/stock, store setup, payments/refunds, or live tracking.");
            }
        }

        if (snapshot != null && (analysis.mode() == IntentAnalyzer.Mode.ANALYST || analysis.mode() == IntentAnalyzer.Mode.HYBRID)) {
            appendAnalytics(sb, user, analysis, snapshot);
        }

        return sb.toString().trim();
    }

    private void appendAnalytics(StringBuilder sb, CurrentUser user, IntentAnalyzer.Analysis analysis,
                                 BusinessAnalyticsService.AnalyticsSnapshot snap) {
        Map<String, Object> orders = snap.orders();
        String period = analysis.period().label();

        if (orders != null) {
            sb.append("### Facts (").append(period).append(")\n");
            if (user.isRider()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> dm = (Map<String, Object>) orders.get("deliveryMetrics");
                sb.append("- **Assigned deliveries:** ").append(val(orders, "totalOrders")).append("\n");
                sb.append("- **Completed:** ").append(val(orders, "deliveredOrders")).append("\n");
                sb.append("- **Pending / In transit:** ").append(val(orders, "pendingOrders"))
                  .append(" (").append(val(orders, "outForDeliveryOrders")).append(" out for delivery)\n");
                if (dm != null) {
                    sb.append("- **Average delivery time:** ").append(val(dm, "avgDeliveryMinutes")).append(" min\n");
                }
            } else if (!user.isSuperAdmin() && !user.isOwner() && !user.isStaff()) {
                // Customer
                sb.append("- **Your orders:** ").append(val(orders, "totalOrders"))
                  .append(" (Delivered: ").append(val(orders, "deliveredOrders"))
                  .append(", Pending: ").append(val(orders, "pendingOrders"))
                  .append(", Cancelled: ").append(val(orders, "cancelledOrders")).append(")\n");
                sb.append("- **Total spent (non-cancelled):** ").append(BusinessAnalyticsService.inr(orders.get("revenue"))).append("\n");
                sb.append("- **Average order value:** ").append(BusinessAnalyticsService.inr(orders.get("averageOrderValue"))).append("\n");
            } else {
                // Super admin / Store owner / Staff
                sb.append("- **Orders:** ").append(val(orders, "totalOrders"))
                  .append(" (Delivered: ").append(val(orders, "deliveredOrders"))
                  .append(", Pending: ").append(val(orders, "pendingOrders"))
                  .append(", Cancelled: ").append(val(orders, "cancelledOrders"))
                  .append(" — ").append(val(orders, "cancellationRatePercent")).append("%)\n");
                if (orders.containsKey("revenue")) {
                    sb.append("- **Revenue (non-cancelled):** ").append(BusinessAnalyticsService.inr(orders.get("revenue"))).append("\n");
                    sb.append("- **Average order value:** ").append(BusinessAnalyticsService.inr(orders.get("averageOrderValue"))).append("\n");
                    sb.append("- **Platform commission:** ").append(BusinessAnalyticsService.inr(orders.get("commissionEarned"))).append("\n");
                    sb.append("- **Online paid:** ").append(BusinessAnalyticsService.inr(orders.get("paidAmount")))
                      .append(" | **COD pending:** ").append(BusinessAnalyticsService.inr(orders.get("pendingCodAmount")))
                      .append(" | **Refunded:** ").append(BusinessAnalyticsService.inr(orders.get("refundedAmount"))).append("\n");
                }
                if (analysis.period().prevLabel() != null && (orders.containsKey("prevRevenue") || analysis.period().explicitComparison())) {
                    sb.append("\n### Comparison vs ").append(analysis.period().prevLabel()).append("\n");
                    if (orders.containsKey("prevRevenue")) {
                        sb.append("- **Revenue:** ").append(BusinessAnalyticsService.inr(orders.get("revenue")))
                          .append(" vs ").append(BusinessAnalyticsService.inr(orders.get("prevRevenue")))
                          .append(" (**").append(signedPct(orders.get("revenueGrowthPercent"))).append("**)\n");
                    }
                    sb.append("- **Orders:** ").append(val(orders, "totalOrders"))
                      .append(" vs ").append(val(orders, "prevOrders"))
                      .append(" (**").append(signedPct(orders.get("orderGrowthPercent"))).append("**)\n");
                }
                if (orders.containsKey("uniqueCustomers")) {
                    sb.append("- **Active ordering customers in period:** ").append(val(orders, "uniqueCustomers")).append("\n");
                }
            }
            sb.append("\n");
        }

        if (snap.catalog() != null) {
            sb.append("- **Catalog:** ").append(val(snap.catalog(), "totalProducts")).append(" products across ")
              .append(val(snap.catalog(), "categoryCount")).append(" categories (")
              .append(val(snap.catalog(), "outOfStockCount")).append(" out of stock, ")
              .append(val(snap.catalog(), "lowStockCount")).append(" low stock)\n");
        }

        if (snap.feedback() != null) {
            Map<String, Object> fb = snap.feedback();
            sb.append("- **Ratings:** Store ★ ").append(val(fb, "avgStoreRating"))
              .append(" | Delivery ★ ").append(val(fb, "avgDeliveryRating"))
              .append(" (").append(val(fb, "totalOrderRatings")).append(" order ratings, ")
              .append(val(fb, "totalProductRatings")).append(" product reviews)\n");
            sb.append("- **Complaints:** ").append(val(fb, "totalComplaints")).append(" total (Open: ")
              .append(val(fb, "openComplaints")).append(", In progress: ")
              .append(val(fb, "inProgressComplaints")).append(", Resolved: ")
              .append(val(fb, "resolvedComplaints")).append(")\n");
        }
        if (snap.stores() != null && user.isSuperAdmin()) {
            sb.append("- **Stores:** ").append(val(snap.stores(), "totalStores")).append(" total (")
              .append(val(snap.stores(), "approvedCount")).append(" approved, ")
              .append(val(snap.stores(), "openCount")).append(" open, ")
              .append(val(snap.stores(), "pendingCount")).append(" pending review, ")
              .append(val(snap.stores(), "suspendedCount")).append(" suspended)\n");
        }
        if (snap.users() != null && user.isSuperAdmin()) {
            sb.append("- **Registered accounts:** ").append(val(snap.users(), "totalUsers")).append(" (")
              .append(val(snap.users(), "customerCount")).append(" customers, ")
              .append(val(snap.users(), "storeOwnerCount")).append(" owners, ")
              .append(val(snap.users(), "staffCount")).append(" staff, ")
              .append(val(snap.users(), "riderCount")).append(" riders)\n");
        }
        if (snap.payments() != null && (user.isSuperAdmin() || user.isOwner())) {
            sb.append("- **Payments:** ").append(val(snap.payments(), "paidCount")).append(" paid, ")
              .append(val(snap.payments(), "refundedCount")).append(" refunded, ")
              .append(val(snap.payments(), "refundPendingCount")).append(" refund pending (failure/expired rate: ")
              .append(val(snap.payments(), "failureRatePercent")).append("%)\n");
        }

        if (snap.forecast() != null && (analysis.hasTopic("forecast") || analysis.hasTopic("overview") || analysis.hasTopic("revenue"))) {
            PredictiveAnalyticsEngine.ForecastResult f = snap.forecast();
            if (f.available()) {
                sb.append("\n### Forecast (Estimate — ").append(f.confidence()).append(" confidence)\n");
                sb.append("- **Projected next 7 days:** ")
                  .append(BusinessAnalyticsService.inr(f.projected7DayRevenue()))
                  .append(" (~").append(String.format(java.util.Locale.US, "%.1f", f.projected7DayOrders()))
                  .append(" orders, trend: **").append(f.trendDirection()).append("**)\n");
                sb.append("- **Projected next 30 days:** ")
                  .append(BusinessAnalyticsService.inr(f.projected30DayRevenue())).append("\n");
                sb.append("- **Observed daily average:** ")
                  .append(BusinessAnalyticsService.inr(f.avgDailyRevenue()))
                  .append("/day across ").append(f.observedDays()).append(" active day(s)\n");
                sb.append("- *Note:* ").append(f.basisNote()).append("\n");
            } else if (analysis.hasTopic("forecast")) {
                sb.append("\n### Forecast (Estimate)\n- ").append(f.basisNote()).append("\n");
            }
            if (!f.stockoutRisks().isEmpty()) {
                sb.append("\n### Stockout Risk Estimates\n");
                for (String sr : f.stockoutRisks()) {
                    sb.append("- ").append(sr).append("\n");
                }
            }
        }

        if (analysis.hasTopic("anomaly") || !snap.anomalies().isEmpty()) {
            if (!snap.anomalies().isEmpty() && (analysis.hasTopic("anomaly") || analysis.hasTopic("overview"))) {
                sb.append("\n### Anomaly Alerts (live checks)\n");
                for (PredictiveAnalyticsEngine.Anomaly a : snap.anomalies()) {
                    sb.append("- **[").append(a.severity()).append(" · ").append(a.category()).append("]** ")
                      .append(a.message()).append("\n");
                }
            } else if (analysis.hasTopic("anomaly")) {
                sb.append("\n### Anomaly Alerts\n- No critical anomalies detected across your current live metrics.\n");
            }
        }

        if (!snap.recommendations().isEmpty()) {
            sb.append("\n### Recommendations (based on live data)\n");
            for (String r : snap.recommendations()) {
                sb.append("- ").append(r).append("\n");
            }
        }
    }

    private static String friendlyRole(CurrentUser user) {
        if (user.isSuperAdmin()) return "Super Admin";
        if (user.isOwner()) return "Store Owner";
        if (user.isStaff()) return "Store Staff";
        if (user.isRider()) return "Rider";
        return "Customer";
    }

    private static String val(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? "0" : String.valueOf(v);
    }

    private static String signedPct(Object v) {
        if (v == null) return "0%";
        String s = String.valueOf(v);
        return s.startsWith("-") ? s + "%" : "+" + s + "%";
    }
}
