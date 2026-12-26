package com.gmart.service;

import com.gmart.entity.User;
import com.gmart.entity.UserProfile;
import com.gmart.repository.UserProfileRepository;
import com.gmart.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Emails customers about their orders, unless they switched "Email order updates" off in their profile. */
@Service
public class OrderMailer {

    public enum Event { PLACED, OUT_FOR_DELIVERY, DELIVERED, CANCELLED, REFUNDED, CHANGED }

    public record Item(String name, String unit, Integer quantity, BigDecimal price) {
    }

    /**
     * Sent by order-service. {@code expectedAt} is in epoch milliseconds; {@code deliverySlot} and {@code change}
     * (what the store changed while packing) are ready to show.
     */
    public record OrderEmail(Event event, String username, Integer orderId, String storeName, List<Item> items,
                             BigDecimal itemTotal, BigDecimal discount, String couponCode, BigDecimal deliveryFee,
                             BigDecimal handlingFee, BigDecimal total, boolean cashOnDelivery, boolean refunded,
                             boolean cancelledByStore, String address, String riderName, Long expectedAt,
                             String deliveryCode, String deliverySlot, String change) {
    }

    private record Text(String subject, String headline, String message, String button, String note) {
    }

    /** Reserved for tests and demos (RFC 2606 and .local): mail to them always bounces. */
    private static final Pattern FAKE_ADDRESS =
            Pattern.compile(".*[@.](local|example|test|invalid|localhost|example\\.(com|org|net))$", Pattern.CASE_INSENSITIVE);

    private final Mailer mailer;
    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final DateTimeFormatter time;

    public OrderMailer(Mailer mailer, UserRepository users, UserProfileRepository profiles,
                       @Value("${gmart.time-zone:Asia/Kolkata}") String timeZone) {
        this.mailer = mailer;
        this.users = users;
        this.profiles = profiles;
        this.time = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(ZoneId.of(timeZone));
    }

    /** Returns whether an email was queued. */
    public boolean send(OrderEmail o) {
        if (!mailer.isConfigured() || o == null || o.event() == null || o.orderId() == null || o.username() == null) {
            return false;
        }
        User user = users.findByUsername(o.username()).orElse(null);
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()
                || FAKE_ADDRESS.matcher(user.getEmail().trim()).matches()
                || !profiles.findByCustId(user.getCustId()).map(UserProfile::isEmailNotifications).orElse(true)) {
            return false;
        }
        Text t = text(o);
        String link = mailer.link("/orders/" + o.orderId());
        Map<String, String> v = new HashMap<>();
        v.put("orderId", String.valueOf(o.orderId()));
        v.put("storeName", store(o));
        v.put("headline", t.headline());
        v.put("message", t.message());
        v.put("button", t.button());
        v.put("link", link);
        v.put("noteHtml", t.note() == null ? "" : noteHtml(t.note()));
        v.put("itemsHtml", itemsHtml(o));
        v.put("billHtml", billHtml(o));
        v.put("address", o.address() == null ? "" : o.address());
        mailer.sendAfterCommit(new Mailer.Mail("Order email (" + o.event() + " #" + o.orderId() + ")", user.getUsername(),
                user.getEmail().trim(), t.subject(), t.message(), "order.html", v, plainText(o, t, link)));
        return true;
    }

    private Text text(OrderEmail o) {
        String id = "#" + o.orderId();
        String by = o.expectedAt() == null ? "" : " Expected by " + time.format(Instant.ofEpochMilli(o.expectedAt())) + ".";
        String code = o.deliveryCode() == null || o.deliveryCode().isBlank() ? null : "Your delivery code is " + o.deliveryCode()
                + ". Share it with your delivery partner only when you have your order.";
        String cash = o.cashOnDelivery() ? "Please keep " + rupees(o.total()) + " ready to pay on delivery." : null;
        return switch (o.event()) {
            case PLACED -> new Text("We've got your order " + id, "Thanks for your order!",
                    "We've sent it to " + store(o) + "." + (o.deliverySlot() == null ? by : " Delivery: " + o.deliverySlot() + "."),
                    "Track your order", cash);
            case OUT_FOR_DELIVERY -> new Text("Your order " + id + " is on the way", "Your order is on the way",
                    (o.riderName() == null || o.riderName().isBlank() ? "Your delivery partner" : o.riderName())
                            + " is bringing your order." + by, "Track live",
                    code == null ? cash : cash == null ? code : code + " " + cash);
            case DELIVERED -> new Text("Your order " + id + " was delivered", "Delivered. Enjoy!",
                    "Your order from " + store(o) + " has been delivered. How did we do?", "Rate your order",
                    "Something missing or damaged? Open your order and tell us, and the store will look into it.");
            case CANCELLED -> new Text("Your order " + id + " was cancelled", "Your order was cancelled",
                    o.cancelledByStore() ? "We're sorry, " + store(o) + " had to cancel your order."
                            : "Your order was cancelled as you asked.", "View order",
                    o.refunded() ? rupees(o.total()) + " is being refunded to your original payment method. "
                            + "Banks usually take 5 to 7 working days to show it."
                            : "You don't have to pay anything for this order.");
            case CHANGED -> new Text("A change to your order " + id, "Your order has changed", o.change(), "View order",
                    "Not happy with this? You can cancel the order for free until it is sent out.");
            // Here items and total are the refunded ones only
            case REFUNDED -> new Text(rupees(o.total()) + " refunded for your order " + id, "You got a refund",
                    store(o) + " refunded " + rupees(o.total()) + " for the items below.", "View order",
                    o.cashOnDelivery() ? "You paid in cash, so the store pays you back directly. Haven't received it? Please contact the store."
                            : "The money goes back to your original payment method. Banks usually take 5 to 7 working days to show it.");
        };
    }

    private static String store(OrderEmail o) {
        return o.storeName() == null || o.storeName().isBlank() ? "the store" : o.storeName();
    }

    private static String noteHtml(String note) {
        return """
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="margin-top:18px;"><tr>
                            <td bgcolor="#e8f7ef" style="background-color:#e8f7ef;border-radius:12px;padding:14px 18px;font-size:14px;line-height:1.55;color:#065f46;">"""
                + Mailer.escape(note) + "</td>\n          </tr></table>\n";
    }

    private static String itemsHtml(OrderEmail o) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items(o)) {
            sb.append("<tr><td style=\"padding:10px 12px 10px 0;border-bottom:1px solid #e6eaee;\"><strong style=\"color:#0f172a;\">")
                    .append(Mailer.escape(String.valueOf(i.name())))
                    .append("</strong><br><span style=\"font-size:13px;color:#64748b;\">").append(Mailer.escape(detail(i)))
                    .append("</span></td><td align=\"right\" valign=\"top\" style=\"padding:10px 0;border-bottom:1px solid #e6eaee;white-space:nowrap;\">")
                    .append(rupees(lineTotal(i))).append("</td></tr>\n");
        }
        return sb.toString();
    }

    private static String billHtml(OrderEmail o) {
        StringBuilder sb = new StringBuilder();
        String style = "padding:10px 0 0;";
        for (Map.Entry<String, String> row : bill(o)) {
            sb.append("<tr><td style=\"").append(style).append("\">").append(Mailer.escape(row.getKey()))
                    .append("</td><td align=\"right\" style=\"").append(style).append("white-space:nowrap;\">")
                    .append(row.getValue()).append("</td></tr>\n");
            style = "padding:4px 0 0;";
        }
        String total = "padding:12px 0 0;font-size:17px;font-weight:700;color:#0f172a;";
        return sb.append("<tr><td style=\"").append(total).append("\">").append(totalLabel(o))
                .append("</td><td align=\"right\" style=\"").append(total).append("white-space:nowrap;\">")
                .append(rupees(o.total())).append("</td></tr>\n").toString();
    }

    private static List<Map.Entry<String, String>> bill(OrderEmail o) {
        List<Map.Entry<String, String>> rows = new java.util.ArrayList<>();
        rows.add(Map.entry("Items", rupees(o.itemTotal())));
        if (o.discount() != null && o.discount().signum() > 0) {
            rows.add(Map.entry("Discount" + (o.couponCode() == null ? "" : " (" + o.couponCode() + ")"), "-" + rupees(o.discount())));
        }
        if (o.event() == Event.REFUNDED) return rows;
        rows.add(Map.entry("Delivery", o.deliveryFee() == null || o.deliveryFee().signum() == 0 ? "Free" : rupees(o.deliveryFee())));
        if (o.handlingFee() != null && o.handlingFee().signum() > 0) {
            rows.add(Map.entry("Handling", rupees(o.handlingFee())));
        }
        return rows;
    }

    private static String totalLabel(OrderEmail o) {
        if (o.event() == Event.CANCELLED) return "Order total";
        if (o.event() == Event.REFUNDED) return "Refunded";
        if (!o.cashOnDelivery()) return "Paid online";
        return o.event() == Event.DELIVERED ? "Paid in cash" : "To pay in cash";
    }

    private static String plainText(OrderEmail o, Text t, String link) {
        StringBuilder sb = new StringBuilder(t.headline()).append("\n\n").append(t.message()).append('\n');
        if (t.note() != null) sb.append(t.note()).append('\n');
        sb.append('\n').append(t.button()).append(": ").append(link).append("\n\nOrder #").append(o.orderId()).append('\n');
        for (Item i : items(o)) {
            sb.append("- ").append(i.name()).append(", ").append(detail(i)).append(": ").append(rupees(lineTotal(i))).append('\n');
        }
        bill(o).forEach(r -> sb.append(r.getKey()).append(": ").append(r.getValue()).append('\n'));
        sb.append(totalLabel(o)).append(": ").append(rupees(o.total())).append('\n');
        if (o.address() != null) sb.append("\nDelivery address: ").append(o.address()).append('\n');
        return sb.append("\nGMart\n").toString();
    }

    private static List<Item> items(OrderEmail o) {
        return o.items() == null ? List.of() : o.items();
    }

    private static String detail(Item i) {
        String quantity = "Qty " + (i.quantity() == null ? 1 : i.quantity());
        return i.unit() == null || i.unit().isBlank() ? quantity : i.unit() + ", " + quantity.toLowerCase(Locale.ROOT);
    }

    private static BigDecimal lineTotal(Item i) {
        return i.price() == null ? BigDecimal.ZERO : i.price().multiply(BigDecimal.valueOf(i.quantity() == null ? 1 : i.quantity()));
    }

    /** \u20B9149 or \u20B9149.50 */
    private static String rupees(BigDecimal amount) {
        BigDecimal a = amount == null ? BigDecimal.ZERO : amount;
        return "\u20B9" + (a.stripTrailingZeros().scale() <= 0 ? a.setScale(0) : a.setScale(2, java.math.RoundingMode.HALF_UP)).toPlainString();
    }
}
