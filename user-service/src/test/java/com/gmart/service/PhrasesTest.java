package com.gmart.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class PhrasesTest {

    @Test
    void everyTranslationHasTheSameMarks() {
        Pattern mark = Pattern.compile("\\{\\w+}");
        Phrases.rows().forEach((english, row) -> {
            for (String text : row) {
                assertThat(new TreeSet<>(mark.matcher(text).results().map(MatchResult::group).toList())).as(english)
                        .isEqualTo(new TreeSet<>(mark.matcher(english).results().map(MatchResult::group).toList()));
            }
        });
    }

    /** One of each alert order-service and this service send. */
    @ParameterizedTest
    @ValueSource(strings = {
            "Order #12 placed", "We've sent your order to Fresh Mart.", "We've sent your order to Fresh Mart. Delivery: Sat 26 Dec, 5 PM to 7 PM.",
            "New order #12: ₹340.5", "For Sat 26 Dec, 5:30 PM to 7:30 PM. Milk",
            "Order #12 was cancelled by the store", "Your payment is being refunded to the original payment method.",
            "You don't have to pay anything for this order.", "Order #12 cancelled by the customer", "Please don't pack or send it.",
            "Order #12 cancelled", "Please bring the items back to the store.", "Order #12 confirmed",
            "The store accepted your order and is getting it ready.", "Order #12 packed",
            "Your items are packed and waiting for the delivery partner.", "Order #12 out for delivery",
            "Ravi is on the way with your order. Your delivery code is 0427. Share it only when you have your order.",
            "A rider is on the way with your order. Your delivery code is 0427. Share it only when you have your order.",
            "New delivery assigned: #12", "Deliver to: Ravi. Delivery time: Sat 26 Dec, 5 PM to 7 PM", "Deliver to: Customer address",
            "Order #12 delivered", "Enjoy your order! You can rate your experience anytime.", "Order #12 changed",
            "Milk × 1 isn't available. The store took it off your order. The price stays the same.",
            "Milk × 2 aren't available. The store is sending Rice × 2 instead. ₹45.50 is going back to your original payment method.",
            "An item × 2 aren't available. The store took it off your order. You now pay ₹45 on delivery.",
            "₹45.50 refunded for order #12", "It goes back to your original payment method, usually in 5 to 7 working days.",
            "The store has recorded that it paid you back. Contact the store if you haven't received it.",
            "We couldn't deliver order #12",
            "The store will send it out again or cancel it. If your phone number or address needs a correction, please contact the store.",
            "Delivery failed: order #12", "Gate / building closed. Send it out again or cancel it.",
            "Complaint received for Order #12", "Milk — our team will review it shortly.", "Complaint updated for Order #12",
            "Status is now IN PROGRESS", "Status is now RESOLVED — Milk", "Password changed",
            "Your GMart password was reset successfully. If this wasn't you, contact support immediately.",
            "Alerts are on", "You'll hear from GMart here, even when the site is closed."})
    void alertsHaveNoEnglishLeft(String alert) {
        for (String lang : List.of("hi", "mr", "kn")) {
            assertThat(OrderMailerTest.english(Phrases.translate(lang, alert), "Fresh", "Mart", "Milk", "Rice", "Ravi")).as(lang + ": " + alert).isEmpty();
        }
        assertThat(Phrases.translate("en", alert)).isEqualTo(alert);
    }

    @Test
    void valuesStayWhereTheyBelong() {
        assertThat(Phrases.translate("hi", "For Sat 26 Dec, 5 PM to 7 PM. Milk x2, Rice x1")).isEqualTo("शनि, 26 दिसंबर, 5 PM – 7 PM के लिए। Milk x2, Rice x1");
        assertThat(Phrases.translate("mr", "₹45.50 refunded for order #12")).isEqualTo("ऑर्डर #12 चे ₹45.50 परत केले");
        assertThat(Phrases.translate("kn", "Deliver to: 12, MG Road. Near park, Pune")).isEqualTo("ಇಲ್ಲಿಗೆ ತಲುಪಿಸಿ: 12, MG Road. Near park, Pune");
        assertThat(Phrases.fill("hi", "{a} refunded ₹{n} for the items below.", "A {n} $1 \\ B", "5")).startsWith("A {n} $1 \\ B ने").contains("₹5");
    }

    @Test
    void unknownTextsStayInEnglish() {
        for (String text : new String[]{"Something new", "Order #12 packed. Something new.", "", null}) {
            assertThat(Phrases.translate("hi", text)).isEqualTo(text);
        }
        assertThat(Phrases.code("French")).isEqualTo("en");
        assertThat(Phrases.code(null)).isEqualTo("en");
        assertThat(Phrases.code("Kannada")).isEqualTo("kn");
    }
}
