package com.gmart.service;

import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Role-aware GMart application guide grounded in the actual Angular routes,
 * Store Console, Rider Portal, Admin Portal, and backend rules.
 * Never claims unbuilt features are live.
 */
@Component
public class GuideKnowledgeBase {

    public record GuideEntry(String id, List<String> roles, List<String> keywords, String title, String content) {
    }

    private static final List<GuideEntry> ENTRIES = List.of(
            new GuideEntry("customer-order",
                    List.of(Roles.CUSTOMER, Roles.STORE_OWNER, Roles.STAFF, Roles.RIDER, Roles.SUPER_ADMIN),
                    List.of("order", "buy", "grocer", "checkout", "place order", "shop", "cart"),
                    "How to order groceries on GMart",
                    """
                            1. Open **Stores** (`/stores`) and pick an approved, open store (each cart holds items from **one store**).
                            2. Browse products or filter by category/search, then click **Add** to put items in your cart.
                            3. Open the cart drawer (or `/cart`) to adjust quantities and apply an available **coupon**.
                            4. Click **Checkout** (`/checkout`), select or add a saved delivery address (you can pin it on the map).
                            5. Choose a **delivery time**: as soon as possible, or a 2-hour slot today or tomorrow within the store's opening hours. If the store is closed for the night you can still order for a slot after it opens.
                            6. Choose **Pay online (Razorpay)** (shown when the store has payouts enabled, or in dev mode) or **Cash on Delivery (COD)**.
                            7. Track live status and rider location on **My Orders** (`/orders`)."""),

            new GuideEntry("customer-address",
                    List.of(Roles.CUSTOMER, Roles.SUPER_ADMIN),
                    List.of("address", "pin", "map", "location", "delivery address", "saved address"),
                    "How to manage delivery addresses",
                    """
                            1. Click the address bar in the top navigation bar (or during **Checkout** at `/checkout`).
                            2. Add a new address with receiver name, phone, flat/street line, city, and 6-digit pincode.
                            3. Optionally drag/drop the **map pin** so riders receive exact coordinates (`latitude` / `longitude`).
                            4. Mark one address as **Default** for faster checkout."""),

            new GuideEntry("customer-cancel-refund",
                    List.of(Roles.CUSTOMER, Roles.STORE_OWNER, Roles.SUPER_ADMIN),
                    List.of("cancel", "refund", "return", "money back", "order cancellation"),
                    "Cancellations & refunds",
                    """
                            - **When you can cancel:** Anytime while an order is **PLACED**, **CONFIRMED**, or **PACKED** — before it becomes **OUT_FOR_DELIVERY**.
                            - **How:** Open **My Orders** (`/orders`), select the order, and click **Cancel order**.
                            - **Online payments:** Cancelling automatically initiates a full refund via Razorpay back to the original payment method (usually 5–7 working days in bank accounts; UPI is often faster).
                            - **COD orders:** Simply cancelled with no charge.
                            - **Perishables:** Read full rules at `/refund-policy`."""),

            new GuideEntry("customer-track",
                    List.of(Roles.CUSTOMER, Roles.SUPER_ADMIN),
                    List.of("track", "where is my order", "live tracking", "rider location", "status"),
                    "Live order tracking",
                    """
                            1. Open **My Orders** (`/orders`) and click your active order.
                            2. The order page displays status progress: `PLACED` → `CONFIRMED` → `PACKED` → `OUT_FOR_DELIVERY` → `DELIVERED`.
                            3. Once a rider is assigned and out for delivery, you'll see the delivery partner's name, phone, and live map pin (updated as the rider reports GPS location).
                            4. The page also shows your 4-digit **delivery code**. Tell it to the rider only when you have your order; they need it to complete the delivery."""),

            new GuideEntry("sell-on-gmart",
                    List.of(Roles.CUSTOMER, Roles.STORE_OWNER, Roles.SUPER_ADMIN),
                    List.of("sell", "open store", "register store", "become seller", "business", "apply"),
                    "How to open a store (Sell on GMart)",
                    """
                            1. Sign in as a customer and open **Sell on GMart** (`/business`).
                            2. Fill in store name, legal name, phone, address, city, pincode, optional GSTIN/FSSAI, and map pin.
                            3. Submit your application. Status starts as **PENDING**.
                            4. A Super Admin reviews it under **Admin → Stores** (`/admin/stores`). Once approved, sign out and back in to access **My Store** (`/store`)."""),

            new GuideEntry("store-products",
                    List.of(Roles.STORE_OWNER, Roles.STAFF, Roles.SUPER_ADMIN),
                    List.of("product", "add product", "bulk upload", "csv", "price", "stock", "inventory", "update stock", "out of stock"),
                    "How to add products & update stock",
                    """
                            1. Open **My Store → Products** (`/store/products`).
                            2. To **add a product:** fill in name, category, selling price, MRP, pack unit, stock quantity, description, and image URL, then save. To add many at once, click **Bulk upload**, download the template, fill it in and upload it as a CSV file. Mistakes are listed row by row, and nothing is added until every row is correct.
                            3. To **update price or stock:** find the product in the list, edit its price/stock inline or in the edit form, and save.
                            4. Stock is automatically reserved when an order is placed and released if the order is cancelled."""),

            new GuideEntry("store-orders",
                    List.of(Roles.STORE_OWNER, Roles.STAFF, Roles.SUPER_ADMIN),
                    List.of("accept order", "confirm", "pack", "dispatch", "send out", "order status", "fulfil", "fulfill"),
                    "How to process store orders",
                    """
                            1. Open **My Store → Orders** (`/store/orders`).
                            2. Click **Confirm** on each newly `PLACED` order.
                            3. When packed and ready, click **Mark packed**.
                            4. Click **Send out**, select a registered rider (for live GPS tracking) or enter a delivery partner's name and phone.
                            5. Riders with an account complete the delivery themselves with the customer's 4-digit code. Otherwise click **Delivered** once handed over (for COD orders, this records cash collected). You can leave the code empty if the customer can't give it; the order is then marked "Without code"."""),

            new GuideEntry("store-staff",
                    List.of(Roles.STORE_OWNER, Roles.SUPER_ADMIN),
                    List.of("staff", "team", "employee", "rider", "add rider", "add staff"),
                    "How to manage store team & riders",
                    """
                            1. Open **My Store → Team** (`/store/staff`) *(owner only)*.
                            2. Add **Staff** members (can manage products, stock, and orders) or **Riders** (can view assigned deliveries and share live GPS location).
                            3. Remove access when someone leaves your team."""),

            new GuideEntry("store-earnings",
                    List.of(Roles.STORE_OWNER, Roles.SUPER_ADMIN),
                    List.of("earning", "commission", "payout", "settlement", "route", "razorpay", "open", "close", "settings"),
                    "Store earnings, commissions & open/closed settings",
                    """
                            - **Earnings (`/store/earnings`, owner only):** View period item sales, coupon discounts, platform commission, fees, online Razorpay Route transfers, and COD settlements.
                            - **Razorpay Route payouts:** Online orders transfer your store's share (item sales after coupon, minus commission) automatically once your `acc_...` linked account is configured by the Super Admin. Until then, your store accepts COD only (in production).
                            - **Open/Closed (`/store/settings`, owner only):** Toggle your store open or temporarily closed (no orders at all), set daily hours (outside them customers can still order for a later delivery slot), and update contact details or your store map pin."""),

            new GuideEntry("rider-deliveries",
                    List.of(Roles.RIDER, Roles.STORE_OWNER, Roles.SUPER_ADMIN),
                    List.of("rider", "deliver", "assigned", "gps", "location", "navigation", "failed delivery"),
                    "Rider portal & live GPS tracking",
                    """
                            1. Open **My deliveries** (`/rider`). You only see orders assigned to your rider account.
                            2. While an order is `OUT_FOR_DELIVERY`, keep the page open to send GPS location updates (sent to `/api/orders/{id}/rider-location` so the customer map stays live).
                            3. Tap **Delivered** when you hand the order over and enter the customer's 4-digit delivery code. After 5 wrong codes only the store can mark the order delivered.
                            - *Note:* Dedicated **failed-delivery reporting** and **rider online/offline availability toggles** are not yet implemented in GMart — if a delivery fails today, contact your store owner/staff so they can handle the order."""),

            new GuideEntry("admin-stores",
                    List.of(Roles.SUPER_ADMIN),
                    List.of("approve", "reject", "suspend", "commission", "route", "admin store", "linked account"),
                    "Super Admin: approving, suspending & configuring stores",
                    """
                            1. Open **Admin → Stores** (`/admin/stores`).
                            2. Review `PENDING` applications — **Approve** (set commission % and optional Razorpay Route `acc_...` linked account ID) or **Reject** with a review note shown to the applicant.
                            3. **Suspend** an active store to hide it and stop new orders; **Reactivate** when resolved.
                            4. Update commission % or Route account ID under store **Terms**."""),

            new GuideEntry("admin-payments",
                    List.of(Roles.SUPER_ADMIN),
                    List.of("payment", "refund", "reconcil", "failed payment", "admin payment", "refund pending"),
                    "Super Admin: payments & pending refunds",
                    """
                            1. Open **Admin → Payments** (`/admin/payments`).
                            2. Monitor `PAID`, `CREATED`, `EXPIRED`, `REFUNDED`, and especially `REFUND_PENDING` transactions.
                            3. `REFUND_PENDING` means a customer is owed money that Razorpay refused or could not process yet — investigate in the Razorpay Dashboard and check `gmart_payments_refund_pending` metrics."""),

            new GuideEntry("admin-categories-staff",
                    List.of(Roles.SUPER_ADMIN),
                    List.of("category", "categories", "super admin", "admin staff", "account delete"),
                    "Super Admin: categories & admin accounts",
                    """
                            - **Categories:** Open **Admin → Categories** (`/admin/categories`) to create, update, or delete catalog categories.
                            - **Super Admins:** Open **Admin → Super admins** (`/admin/staff`) to manage platform administrator accounts.
                            - *Note:* Self-service **account deletion** is not yet implemented in the app; handle deletion requests manually per `/privacy`.""")
    );

    public List<GuideEntry> findRelevant(CurrentUser user, String query, String routeContext) {
        String q = (query == null ? "" : query.toLowerCase(Locale.ROOT));
        String route = (routeContext == null ? "" : routeContext.toLowerCase(Locale.ROOT));

        List<Scored> scored = new ArrayList<>();
        for (GuideEntry entry : ENTRIES) {
            if (!allowedFor(entry, user)) continue;
            int score = 0;
            for (String kw : entry.keywords()) {
                if (q.contains(kw)) score += 3;
            }
            if (route.startsWith("/store") && entry.id().startsWith("store-")) score += 2;
            if (route.startsWith("/admin") && entry.id().startsWith("admin-")) score += 2;
            if (route.startsWith("/rider") && entry.id().startsWith("rider-")) score += 3;
            if ((route.startsWith("/orders") || route.startsWith("/cart") || route.startsWith("/checkout"))
                    && entry.id().startsWith("customer-")) score += 1;
            if (score > 0) scored.add(new Scored(entry, score));
        }
        scored.sort((a, b) -> Integer.compare(b.score, a.score));
        return scored.stream().limit(3).map(s -> s.entry).toList();
    }

    public List<String> suggestionsFor(CurrentUser user, String routeContext) {
        String route = routeContext == null ? "" : routeContext.toLowerCase(Locale.ROOT);
        if (user.isSuperAdmin()) {
            if (route.contains("/stores")) {
                return List.of("Which stores generate the highest revenue?", "Show pending store applications", "How do I suspend a store?");
            }
            if (route.contains("/payments")) {
                return List.of("Show payment & refund summary", "Are there any pending refunds?", "Compare this month's sales vs last month");
            }
            return List.of(
                    "Give me an overall business summary",
                    "Forecast next 7 days revenue",
                    "Detect anomalies and risks",
                    "Top 5 selling products this month",
                    "Show sales and order chart"
            );
        }
        if (user.isOwner()) {
            if (route.contains("/products")) {
                return List.of("Which products are low on stock?", "Top selling products in my store", "How do I update product stock?");
            }
            return List.of(
                    "Show my store performance this month",
                    "Forecast next 7 days revenue",
                    "Detect anomalies and risks",
                    "Which products are low or out of stock?",
                    "Show my top selling products"
            );
        }
        if (user.isStaff()) {
            return List.of(
                    "Show my store order status summary",
                    "Which products are low or out of stock?",
                    "How do I pack and dispatch an order?",
                    "How do I update product stock?"
            );
        }
        if (user.isRider()) {
            return List.of(
                    "Show my delivery performance",
                    "How many deliveries are pending?",
                    "How does live GPS tracking work?",
                    "What should I do if a delivery fails?"
            );
        }
        // Customer
        return List.of(
                "Show my order summary",
                "How can I order groceries?",
                "How do I track my current order?",
                "How do cancellations and refunds work?"
        );
    }

    public String describePhase1ActionLimit(CurrentUser user, String query) {
        return """
                **Note (Phase 1 — Read-Only Analyst & Guide):** I cannot execute write/modifying actions directly yet (that is planned for Phase 2 with explicit confirmation dialogs and audit logging).
                
                Here are the exact steps to complete it right now in GMart:
                """;
    }

    private static boolean allowedFor(GuideEntry entry, CurrentUser user) {
        return entry.roles().contains(user.role()) || user.isSuperAdmin();
    }

    private record Scored(GuideEntry entry, int score) {
    }
}
