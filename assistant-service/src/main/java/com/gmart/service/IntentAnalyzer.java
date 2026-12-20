package com.gmart.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/**
 * Lightweight natural-language intent, topic and date-period parser.
 * Supports follow-ups (e.g. "compare with last month", "which products contributed?")
 * by reusing the previous turn's context when needed.
 */
public final class IntentAnalyzer {

    public enum Mode { ANALYST, GUIDE, HYBRID, GENERAL }

    public record DatePeriod(String label, LocalDate from, LocalDate to,
                             String prevLabel, LocalDate prevFrom, LocalDate prevTo,
                             boolean explicitComparison) {
    }

    public record Analysis(
            Mode mode,
            Set<String> topics,
            DatePeriod period,
            String rawQuery,
            String normalizedQuery,
            boolean actionRequested
    ) {
        public boolean hasTopic(String t) {
            return topics.contains(t);
        }
    }

    public static Analysis analyze(String message, String previousUserMessage, LocalDate today) {
        String raw = message == null ? "" : message.trim();
        String q = raw.toLowerCase(Locale.ROOT);
        String prev = previousUserMessage == null ? "" : previousUserMessage.toLowerCase(Locale.ROOT);

        boolean isAction = matchesAny(q,
                "\\badd (a )?(new )?(product|category)\\b",
                "\\bcreate (a )?(new )?(product|category)\\b",
                "\\bupdate (the )?(price|stock|order|status)\\b",
                "\\bchange (the )?(stock|price|commission)\\b",
                "\\bmark my store (as )?(closed|open)\\b",
                "\\b(approve|suspend|reject) (the )?store\\b",
                "\\baccept order\\b",
                "\\bcancel (my )?order\\b",
                "\\binitiate refund\\b",
                "\\bprocess refund\\b",
                "\\bdelete (my )?account\\b");

        boolean isGuide = matchesAny(q,
                "\\bhow (do|can|to) i\\b",
                "\\bhow (does|do|can|to)\\b",
                "\\bwhere (is|can|do)\\b",
                "\\bguide\\b", "\\bsteps?\\b", "\\bhelp me\\b", "\\bexplain\\b",
                "\\bwhat is\\b.*\\b(route|commission|fssai|gstin|cod|coupon|status)\\b",
                "\\bwalk me through\\b", "\\bhow does .* work\\b");

        Set<String> topics = extractTopics(q);
        boolean isCompareFollowUp = matchesAny(q, "compare", "vs\\b", "versus", "last month", "previous month", "last week", "yesterday");
        boolean isFollowUp = isCompareFollowUp || matchesAny(q, "^which\\b", "^what about\\b", "^and\\b", "contributed", "more details");

        if (topics.isEmpty() && isFollowUp && !prev.isBlank()) {
            topics = extractTopics(prev);
        }

        boolean isAnalyst = matchesAny(q,
                "revenue", "sales", "earn", "earning", "income", "business", "perform",
                "how many", "total", "count", "top", "best[- ]sell", "least[- ]sell", "worst",
                "lowest", "highest", "average order", "aov", "commission", "payout", "settlement",
                "refund", "cancel", "pending", "low stock", "out of stock", "inventory",
                "compare", "growth", "trend", "report", "summary", "overview", "dashboard",
                "insight", "recommend", "suggest", "metric", "analytics", "stat",
                "rating", "review", "star", "complaint", "ticket", "feedback", "dissatisfied", "satisfied",
                "forecast", "predict", "projection", "projected", "estimate", "expected", "future", "stockout", "run out", "shortage",
                "anomal", "unusual", "abnormal", "spike", "drop", "risk", "alert", "health check", "red flag",
                "chart", "graph", "visual", "plot", "breakdown",
                "who are my", "most valuable", "show my", "list my", "latest order", "my order",
                "assigned deliver", "my deliver", "failed payment", "payment failure");

        if (topics.isEmpty() && isAnalyst) {
            topics.add("overview");
        }

        // If the user explicitly asked for an action in Phase 1, guide them safely to the right screen
        Mode mode;
        if (isAction) {
            mode = Mode.GUIDE;
        } else if (isGuide && isAnalyst && !matchesAny(q, "\\bhow (do|can|to)\\b")) {
            mode = Mode.HYBRID;
        } else if (isGuide) {
            mode = Mode.GUIDE;
        } else if (isAnalyst || !topics.isEmpty()) {
            mode = Mode.ANALYST;
        } else if (matchesAny(q, "^(hi|hello|hey|good morning|good afternoon|good evening|namaste)\\b")) {
            mode = Mode.GENERAL;
        } else {
            mode = Mode.GUIDE;
        }

        DatePeriod period = parsePeriod(q, prev, today);
        return new Analysis(mode, topics, period, raw, q, isAction);
    }

    private static Set<String> extractTopics(String q) {
        Set<String> t = new LinkedHashSet<>();
        if (matchesAny(q, "revenue", "sales", "earn", "earning", "income", "aov", "average order", "business", "growth", "trend")) {
            t.add("revenue");
        }
        if (matchesAny(q, "product", "item", "best[- ]sell", "top.*sell", "least[- ]sell", "category", "categories", "selling")) {
            t.add("products");
        }
        if (matchesAny(q, "stock", "inventory", "out of stock", "low stock", "replenish")) {
            t.add("stock");
        }
        if (matchesAny(q, "store", "shop", "seller", "merchant", "application", "approved", "suspended", "commission")) {
            t.add("stores");
        }
        if (matchesAny(q, "customer", "user", "buyer", "valuable", "repeat", "retention", "registered")) {
            t.add("customers");
        }
        if (matchesAny(q, "deliver", "rider", "tracking", "gps", "delay", "dispatch", "transit")) {
            t.add("delivery");
        }
        if (matchesAny(q, "payment", "razorpay", "refund", "failed", "settlement", "payout", "cod", "route")) {
            t.add("payments");
        }
        if (matchesAny(q, "coupon", "discount", "offer", "promo")) {
            t.add("coupons");
        }
        if (matchesAny(q, "order", "cancel", "pending", "placed", "packed", "delivered", "latest")) {
            t.add("orders");
        }
        if (matchesAny(q, "rating", "review", "star", "complaint", "ticket", "feedback", "issue", "dissatisfied", "satisfied")) {
            t.add("feedback");
        }
        if (matchesAny(q, "overview", "summary", "dashboard", "report", "how is .* business", "performance")) {
            t.add("overview");
        }
        if (matchesAny(q, "recommend", "suggest", "improve", "advice", "insight")) {
            t.add("recommendations");
        }
        if (matchesAny(q, "forecast", "predict", "projection", "projected", "next month", "next week", "future", "stockout", "run out", "shortage", "expected")) {
            t.add("forecast");
        }
        if (matchesAny(q, "anomal", "unusual", "abnormal", "spike", "drop", "risk", "alert", "health check", "red flag")) {
            t.add("anomaly");
        }
        if (matchesAny(q, "chart", "graph", "visual", "plot", "breakdown")) {
            t.add("chart");
        }
        return t;
    }

    private static DatePeriod parsePeriod(String q, String prev, LocalDate today) {
        boolean compare = matchesAny(q, "compare", "vs\\b", "versus");
        if (q.contains("today") && q.contains("yesterday")) {
            return new DatePeriod("Today vs Yesterday", today, today,
                    "Yesterday", today.minusDays(1), today.minusDays(1), true);
        }
        if (q.contains("today")) {
            return new DatePeriod("Today", today, today,
                    "Yesterday", today.minusDays(1), today.minusDays(1), compare);
        }
        if (q.contains("yesterday")) {
            LocalDate y = today.minusDays(1);
            return new DatePeriod("Yesterday", y, y,
                    "Day before yesterday", y.minusDays(1), y.minusDays(1), compare);
        }
        if (q.contains("this week") || (q.contains("week") && compare && !q.contains("last week"))) {
            LocalDate start = today.with(DayOfWeek.MONDAY);
            return new DatePeriod("This Week", start, today,
                    "Last Week", start.minusWeeks(1), today.minusWeeks(1), compare);
        }
        if (q.contains("last week") && !compare) {
            LocalDate start = today.with(DayOfWeek.MONDAY).minusWeeks(1);
            LocalDate end = start.plusDays(6);
            return new DatePeriod("Last Week", start, end,
                    "Previous Week", start.minusWeeks(1), end.minusWeeks(1), false);
        }
        if (q.contains("this year") || (q.contains("year") && compare)) {
            LocalDate start = today.withDayOfYear(1);
            return new DatePeriod("This Year", start, today,
                    "Last Year", start.minusYears(1), today.minusYears(1), compare);
        }
        if (q.contains("last year") && !compare) {
            LocalDate start = today.withDayOfYear(1).minusYears(1);
            LocalDate end = start.withMonth(12).withDayOfMonth(31);
            return new DatePeriod("Last Year", start, end,
                    "Year before last", start.minusYears(1), end.minusYears(1), false);
        }
        if (q.contains("last month") && !compare) {
            LocalDate first = today.minusMonths(1).withDayOfMonth(1);
            LocalDate last = first.withDayOfMonth(first.lengthOfMonth());
            LocalDate prevFirst = first.minusMonths(1);
            LocalDate prevLast = prevFirst.withDayOfMonth(prevFirst.lengthOfMonth());
            return new DatePeriod("Last Month", first, last,
                    "Month before last", prevFirst, prevLast, false);
        }
        if (q.contains("all time") || q.contains("overall") || q.contains("ever")) {
            return new DatePeriod("All Time", null, null, null, null, null, false);
        }
        if (q.contains("this month") || compare || q.contains("month") || prev.contains("this month")) {
            LocalDate first = today.withDayOfMonth(1);
            LocalDate prevFirst = first.minusMonths(1);
            LocalDate prevLast = prevFirst.withDayOfMonth(prevFirst.lengthOfMonth());
            return new DatePeriod("This Month", first, today,
                    "Last Month", prevFirst, prevLast, compare || q.contains("last month"));
        }
        // Default: this month with previous month comparison available
        LocalDate first = today.withDayOfMonth(1);
        LocalDate prevFirst = first.minusMonths(1);
        LocalDate prevLast = prevFirst.withDayOfMonth(prevFirst.lengthOfMonth());
        return new DatePeriod("All Time", null, null,
                "Last Month", prevFirst, prevLast, false);
    }

    private static boolean matchesAny(String text, String... patterns) {
        for (String p : patterns) {
            if (java.util.regex.Pattern.compile(p).matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    private IntentAnalyzer() {
    }
}
