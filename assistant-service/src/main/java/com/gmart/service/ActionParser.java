package com.gmart.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic natural-language parser for Phase 2 GMart actions.
 * Returns null if the message does not look like an executable write command.
 */
public final class ActionParser {

    public enum ActionType {
        UPDATE_STOCK,
        UPDATE_PRICE,
        SET_STORE_OPEN,
        UPDATE_ORDER_STATUS,
        CANCEL_ORDER,
        CREATE_CATEGORY,
        APPROVE_STORE,
        SUSPEND_STORE,
        UPDATE_STORE_COMMISSION
    }

    public record ParsedAction(
            ActionType type,
            String targetName,
            Integer targetId,
            BigDecimal numericValue,
            Boolean boolValue,
            String textValue,
            String missingInfoHint
    ) {
    }

    public static ParsedAction parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String text = raw.trim();
        String q = text.toLowerCase(Locale.ROOT);

        // Do not hijack "how do I ..." guide questions
        if (q.startsWith("how ") || q.startsWith("where ") || q.startsWith("what ")) return null;

        // 1. Store open / closed
        if (q.matches(".*\\b(mark|set|make|switch|turn)\\s+(my\\s+)?store\\s+(as\\s+)?(closed|close|paused|offline).*")
                || q.matches(".*\\bclose\\s+(my\\s+)?store\\b.*")) {
            return new ParsedAction(ActionType.SET_STORE_OPEN, "My store", null, null, false, null, null);
        }
        if (q.matches(".*\\b(mark|set|make|switch|turn)\\s+(my\\s+)?store\\s+(as\\s+)?(open|online|active).*")
                || q.matches(".*\\b(re)?open\\s+(my\\s+)?store\\b.*")) {
            return new ParsedAction(ActionType.SET_STORE_OPEN, "My store", null, null, true, null, null);
        }

        // 2. Cancel order
        Matcher cancelM = Pattern.compile("\\bcancel\\s+(?:my\\s+)?order\\s*#?(\\d+)\\b", Pattern.CASE_INSENSITIVE).matcher(text);
        if (cancelM.find()) {
            return new ParsedAction(ActionType.CANCEL_ORDER, null, Integer.parseInt(cancelM.group(1)), null, null, null, null);
        }
        if (q.matches(".*\\bcancel\\s+(my\\s+)?order\\b.*")) {
            return new ParsedAction(ActionType.CANCEL_ORDER, null, null, null, null, null,
                    "Please specify the order number, e.g. \"Cancel order #1\".");
        }

        // 3. Confirm / Accept / Pack order
        Matcher acceptM = Pattern.compile("\\b(accept|confirm)\\s+order\\s*#?(\\d+)\\b", Pattern.CASE_INSENSITIVE).matcher(text);
        if (acceptM.find()) {
            return new ParsedAction(ActionType.UPDATE_ORDER_STATUS, null, Integer.parseInt(acceptM.group(2)), null, null, "CONFIRMED", null);
        }
        Matcher packM = Pattern.compile("\\b(?:mark|set|update)\\s+order\\s*#?(\\d+)\\s+(?:as\\s+|to\\s+)?packed\\b", Pattern.CASE_INSENSITIVE).matcher(text);
        if (packM.find()) {
            return new ParsedAction(ActionType.UPDATE_ORDER_STATUS, null, Integer.parseInt(packM.group(1)), null, null, "PACKED", null);
        }

        // 4. Update stock: "change stock of Strawberry to 50" / "set Onion stock to 100"
        Matcher s1 = Pattern.compile("(?:update|change|set)\\s+(?:the\\s+)?stock\\s+(?:of|for)\\s+([a-zA-Z0-9\\s&().-]+?)\\s+(?:to|=)\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(text);
        if (s1.find()) {
            return new ParsedAction(ActionType.UPDATE_STOCK, cleanName(s1.group(1)), null, new BigDecimal(s1.group(2)), null, null, null);
        }
        Matcher s2 = Pattern.compile("(?:update|change|set)\\s+([a-zA-Z0-9\\s&().-]+?)\\s+stock\\s+(?:to|=)\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(text);
        if (s2.find()) {
            return new ParsedAction(ActionType.UPDATE_STOCK, cleanName(s2.group(1)), null, new BigDecimal(s2.group(2)), null, null, null);
        }

        // 5. Update price: "update price of Shimla Apple to 160"
        Matcher p1 = Pattern.compile("(?:update|change|set)\\s+(?:the\\s+)?price\\s+(?:of|for)\\s+([a-zA-Z0-9\\s&().-]+?)\\s+(?:to|=)\\s*₹?\\s*(\\d+(?:\\.\\d{1,2})?)", Pattern.CASE_INSENSITIVE).matcher(text);
        if (p1.find()) {
            return new ParsedAction(ActionType.UPDATE_PRICE, cleanName(p1.group(1)), null, new BigDecimal(p1.group(2)), null, null, null);
        }
        Matcher p2 = Pattern.compile("(?:update|change|set)\\s+([a-zA-Z0-9\\s&().-]+?)\\s+price\\s+(?:to|=)\\s*₹?\\s*(\\d+(?:\\.\\d{1,2})?)", Pattern.CASE_INSENSITIVE).matcher(text);
        if (p2.find()) {
            return new ParsedAction(ActionType.UPDATE_PRICE, cleanName(p2.group(1)), null, new BigDecimal(p2.group(2)), null, null, null);
        }

        // 6. Create category: "create category Organic Honey" / "add a new category named Bakery"
        Matcher catM = Pattern.compile("(?:create|add)\\s+(?:a\\s+)?(?:new\\s+)?(?:product\\s+)?category\\s+(?:named|called\\s+)?['\"]?([a-zA-Z0-9\\s&,-]{2,60})['\"]?$", Pattern.CASE_INSENSITIVE).matcher(text);
        if (catM.find()) {
            String name = cleanName(catM.group(1)).replaceFirst("(?i)^named\\s+", "").replaceFirst("(?i)^called\\s+", "");
            return new ParsedAction(ActionType.CREATE_CATEGORY, name, null, null, null, null, null);
        }

        // 7. Approve store: "approve store #2" / "approve store 2"
        Matcher appM = Pattern.compile("\\bapprove\\s+store\\s*#?(\\d+)(?:\\s+(?:with\\s+)?commission\\s+(\\d+(?:\\.\\d{1,2})?)%?)?", Pattern.CASE_INSENSITIVE).matcher(text);
        if (appM.find()) {
            BigDecimal comm = appM.group(2) != null ? new BigDecimal(appM.group(2)) : BigDecimal.TEN;
            return new ParsedAction(ActionType.APPROVE_STORE, null, Integer.parseInt(appM.group(1)), comm, null, null, null);
        }

        // 8. Suspend store: "suspend store #2 because repeated cancellations"
        Matcher susM = Pattern.compile("\\bsuspend\\s+store\\s*#?(\\d+)(?:\\s+(?:because|reason|for|:)\\s*(.+))?$", Pattern.CASE_INSENSITIVE).matcher(text);
        if (susM.find()) {
            String reason = susM.group(2) != null && !susM.group(2).isBlank() ? susM.group(2).trim() : null;
            return new ParsedAction(ActionType.SUSPEND_STORE, null, Integer.parseInt(susM.group(1)), null, null, reason,
                    reason == null ? "Please include a reason so the store owner knows why, e.g. \"Suspend store #2 because compliance review\"." : null);
        }

        // 9. Update store commission: "change commission of store #1 to 12%"
        Matcher comM = Pattern.compile("(?:update|change|set)\\s+(?:the\\s+)?commission\\s+(?:of|for)\\s+store\\s*#?(\\d+)\\s+(?:to|=)\\s*(\\d+(?:\\.\\d{1,2})?)%?", Pattern.CASE_INSENSITIVE).matcher(text);
        if (comM.find()) {
            return new ParsedAction(ActionType.UPDATE_STORE_COMMISSION, null, Integer.parseInt(comM.group(1)), new BigDecimal(comM.group(2)), null, null, null);
        }

        return null;
    }

    private static String cleanName(String s) {
        return s.trim().replaceAll("['\"]", "").replaceAll("\\s+", " ");
    }

    private ActionParser() {
    }
}
