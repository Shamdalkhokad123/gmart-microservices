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

/** Emails customers about their orders, in the language of their profile, unless they switched "Email order updates" off there. */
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
                || FAKE_ADDRESS.matcher(user.getEmail().trim()).matches()) {
            return false;
        }
        UserProfile profile = profiles.findByCustId(user.getCustId()).orElse(null);
        if (profile != null && !profile.isEmailNotifications()) {
            return false;
        }
        String lang = Phrases.code(profile == null ? null : profile.getPreferredLanguage());
        Text t = text(lang, o);
        String link = mailer.link("/orders/" + o.orderId());
        Map<String, String> v = new HashMap<>();
        v.put("order", Phrases.fill(lang, "Order #{n}", o.orderId()));
        v.put("storeName", store(lang, o));
        v.put("headline", t.headline());
        v.put("message", t.message());
        v.put("button", t.button());
        v.put("link", link);
        v.put("noteHtml", t.note() == null ? "" : noteHtml(t.note()));
        v.put("itemsHtml", itemsHtml(lang, o));
        v.put("billHtml", billHtml(lang, o));
        v.put("addressLabel", Phrases.fill(lang, "Delivery address"));
        v.put("address", o.address() == null ? "" : o.address());
        mailer.sendAfterCommit(new Mailer.Mail(lang, "Order email (" + o.event() + " #" + o.orderId() + ")", user.getUsername(),
                user.getEmail().trim(), t.subject(), t.message(), "order.html", v, plainText(lang, o, t, link)));
        return true;
    }

    private Text text(String lang, OrderEmail o) {
        Integer id = o.orderId();
        String store = store(lang, o);
        String total = amount(o.total());
        String by = o.expectedAt() == null ? ""
                : " " + Phrases.fill(lang, "Expected by {a}.", time.format(Instant.ofEpochMilli(o.expectedAt())));
        String code = o.deliveryCode() == null || o.deliveryCode().isBlank() ? null : Phrases.fill(lang,
                "Your delivery code is {n}. Share it with your delivery partner only when you have your order.", o.deliveryCode());
        String cash = o.cashOnDelivery() ? Phrases.fill(lang, "Please keep ₹{n} ready to pay on delivery.", total) : null;
        return switch (o.event()) {
            case PLACED -> new Text(Phrases.fill(lang, "We've got your order #{n}", id), Phrases.fill(lang, "Thanks for your order!"),
                    Phrases.fill(lang, "We've sent it to {a}.", store) + (o.deliverySlot() == null ? by
                            : " " + Phrases.fill(lang, "Delivery: {a}.", Phrases.translate(lang, o.deliverySlot()))),
                    Phrases.fill(lang, "Track your order"), cash);
            case OUT_FOR_DELIVERY -> new Text(Phrases.fill(lang, "Your order #{n} is on the way", id),
                    Phrases.fill(lang, "Your order is on the way"),
                    Phrases.fill(lang, "{a} is bringing your order.", o.riderName() == null || o.riderName().isBlank()
                            ? Phrases.fill(lang, "Your delivery partner") : o.riderName()) + by,
                    Phrases.fill(lang, "Track live"), code == null ? cash : cash == null ? code : code + " " + cash);
            case DELIVERED -> new Text(Phrases.fill(lang, "Your order #{n} was delivered", id), Phrases.fill(lang, "Delivered. Enjoy!"),
                    Phrases.fill(lang, "Your order from {a} has been delivered. How did we do?", store), Phrases.fill(lang, "Rate your order"),
                    Phrases.fill(lang, "Something missing or damaged? Open your order and tell us, and the store will look into it."));
            case CANCELLED -> new Text(Phrases.fill(lang, "Your order #{n} was cancelled", id), Phrases.fill(lang, "Your order was cancelled"),
                    o.cancelledByStore() ? Phrases.fill(lang, "We're sorry, {a} had to cancel your order.", store)
                            : Phrases.fill(lang, "Your order was cancelled as you asked."), Phrases.fill(lang, "View order"),
                    o.refunded() ? Phrases.fill(lang, "₹{n} is being refunded to your original payment method. "
                            + "Banks usually take 5 to 7 working days to show it.", total)
                            : Phrases.fill(lang, "You don't have to pay anything for this order."));
            case CHANGED -> new Text(Phrases.fill(lang, "A change to your order #{n}", id), Phrases.fill(lang, "Your order has changed"),
                    Phrases.translate(lang, o.change()), Phrases.fill(lang, "View order"),
                    Phrases.fill(lang, "Not happy with this? You can cancel the order for free until it is sent out."));
            // Here items and total are the refunded ones only
            case REFUNDED -> new Text(Phrases.fill(lang, "₹{n} refunded for your order #{m}", total, id), Phrases.fill(lang, "You got a refund"),
                    Phrases.fill(lang, "{a} refunded ₹{n} for the items below.", store, total), Phrases.fill(lang, "View order"),
                    Phrases.fill(lang, o.cashOnDelivery()
                            ? "You paid in cash, so the store pays you back directly. Haven't received it? Please contact the store."
                            : "The money goes back to your original payment method. Banks usually take 5 to 7 working days to show it."));
        };
    }

    private static String store(String lang, OrderEmail o) {
        return o.storeName() == null || o.storeName().isBlank() ? Phrases.fill(lang, "the store") : o.storeName();
    }

    private static String noteHtml(String note) {
        return """
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="margin-top:18px;"><tr>
                            <td bgcolor="#e8f7ef" style="background-color:#e8f7ef;border-radius:12px;padding:14px 18px;font-size:14px;line-height:1.55;color:#065f46;">"""
                + Mailer.escape(note) + "</td>\n          </tr></table>\n";
    }

    private static String itemsHtml(String lang, OrderEmail o) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items(o)) {
            sb.append("<tr><td style=\"padding:10px 12px 10px 0;border-bottom:1px solid #e6eaee;\"><strong style=\"color:#0f172a;\">")
                    .append(Mailer.escape(String.valueOf(i.name())))
                    .append("</strong><br><span style=\"font-size:13px;color:#64748b;\">").append(Mailer.escape(detail(lang, i)))
                    .append("</span></td><td align=\"right\" valign=\"top\" style=\"padding:10px 0;border-bottom:1px solid #e6eaee;white-space:nowrap;\">")
                    .append(rupees(lineTotal(i))).append("</td></tr>\n");
        }
        return sb.toString();
    }

    private static String billHtml(String lang, OrderEmail o) {
        StringBuilder sb = new StringBuilder();
        String style = "padding:10px 0 0;";
        for (Map.Entry<String, String> row : bill(lang, o)) {
            sb.append("<tr><td style=\"").append(style).append("\">").append(Mailer.escape(row.getKey()))
                    .append("</td><td align=\"right\" style=\"").append(style).append("white-space:nowrap;\">")
                    .append(row.getValue()).append("</td></tr>\n");
            style = "padding:4px 0 0;";
        }
        String total = "padding:12px 0 0;font-size:17px;font-weight:700;color:#0f172a;";
        return sb.append("<tr><td style=\"").append(total).append("\">").append(totalLabel(lang, o))
                .append("</td><td align=\"right\" style=\"").append(total).append("white-space:nowrap;\">")
                .append(rupees(o.total())).append("</td></tr>\n").toString();
    }

    private static List<Map.Entry<String, String>> bill(String lang, OrderEmail o) {
        List<Map.Entry<String, String>> rows = new java.util.ArrayList<>();
        rows.add(Map.entry(Phrases.fill(lang, "Items"), rupees(o.itemTotal())));
        if (o.discount() != null && o.discount().signum() > 0) {
            rows.add(Map.entry(Phrases.fill(lang, "Discount") + (o.couponCode() == null ? "" : " (" + o.couponCode() + ")"), "-" + rupees(o.discount())));
        }
        if (o.event() == Event.REFUNDED) return rows;
        rows.add(Map.entry(Phrases.fill(lang, "Delivery"), o.deliveryFee() == null || o.deliveryFee().signum() == 0 ? Phrases.fill(lang, "Free") : rupees(o.deliveryFee())));
        if (o.handlingFee() != null && o.handlingFee().signum() > 0) {
            rows.add(Map.entry(Phrases.fill(lang, "Handling"), rupees(o.handlingFee())));
        }
        return rows;
    }

    private static String totalLabel(String lang, OrderEmail o) {
        return Phrases.fill(lang, o.event() == Event.CANCELLED ? "Order total"
                : o.event() == Event.REFUNDED ? "Refunded"
                : !o.cashOnDelivery() ? "Paid online"
                : o.event() == Event.DELIVERED ? "Paid in cash" : "To pay in cash");
    }

    private static String plainText(String lang, OrderEmail o, Text t, String link) {
        StringBuilder sb = new StringBuilder(t.headline()).append("\n\n").append(t.message()).append('\n');
        if (t.note() != null) sb.append(t.note()).append('\n');
        sb.append('\n').append(t.button()).append(": ").append(link).append("\n\n").append(Phrases.fill(lang, "Order #{n}", o.orderId())).append('\n');
        for (Item i : items(o)) {
            sb.append("- ").append(i.name()).append(", ").append(detail(lang, i)).append(": ").append(rupees(lineTotal(i))).append('\n');
        }
        bill(lang, o).forEach(r -> sb.append(r.getKey()).append(": ").append(r.getValue()).append('\n'));
        sb.append(totalLabel(lang, o)).append(": ").append(rupees(o.total())).append('\n');
        if (o.address() != null) sb.append('\n').append(Phrases.fill(lang, "Delivery address")).append(": ").append(o.address()).append('\n');
        return sb.append("\nGMart\n").toString();
    }

    private static List<Item> items(OrderEmail o) {
        return o.items() == null ? List.of() : o.items();
    }

    private static String detail(String lang, Item i) {
        String quantity = Phrases.fill(lang, "Qty {n}", i.quantity() == null ? 1 : i.quantity());
        return i.unit() == null || i.unit().isBlank() ? quantity : i.unit() + ", " + quantity.toLowerCase(Locale.ROOT);
    }

    private static BigDecimal lineTotal(Item i) {
        return i.price() == null ? BigDecimal.ZERO : i.price().multiply(BigDecimal.valueOf(i.quantity() == null ? 1 : i.quantity()));
    }

    /** \u20B9149 or \u20B9149.50 */
    private static String rupees(BigDecimal amount) {
        return "\u20B9" + amount(amount);
    }

    private static String amount(BigDecimal amount) {
        BigDecimal a = amount == null ? BigDecimal.ZERO : amount;
        return (a.stripTrailingZeros().scale() <= 0 ? a.setScale(0) : a.setScale(2, java.math.RoundingMode.HALF_UP)).toPlainString();
    }
}
