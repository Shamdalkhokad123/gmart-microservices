package com.gmart.service;

import com.gmart.entity.User;
import com.gmart.entity.UserProfile;
import com.gmart.repository.UserProfileRepository;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import com.gmart.service.OrderMailer.Event;
import com.gmart.service.OrderMailer.Item;
import com.gmart.service.OrderMailer.OrderEmail;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static com.gmart.service.PasswordResetMailerTest.part;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OrderMailerTest {

    private final JavaMailSender sender = mock(JavaMailSender.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UserProfileRepository profiles = mock(UserProfileRepository.class);
    private final OrderMailer mailer = new OrderMailer(
            new Mailer(sender, Runnable::run, "smtp", "shop@gmart.in", "https://gmart.in"), users, profiles, "Asia/Kolkata");

    @BeforeEach
    void setUp() {
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        account("asha@shop.in");
    }

    private void account(String email) {
        when(users.findByUsername("asha")).thenReturn(Optional.of(
                new User(1L, "asha", "Asha", 9876543210L, email, "x", "BLR", Roles.CUSTOMER)));
    }

    private static OrderEmail order(Event event, boolean cod, boolean refunded, boolean byStore, String item) {
        return order(event, cod, refunded, byStore, item, null);
    }

    private static OrderEmail order(Event event, boolean cod, boolean refunded, boolean byStore, String item, String slot) {
        return new OrderEmail(event, "asha", 7, "Fresh & Co", List.of(new Item(item, "1 kg", 2, new BigDecimal("74.50"))),
                new BigDecimal("149.00"), new BigDecimal("20.00"), "SAVE20", BigDecimal.ZERO, new BigDecimal("5.00"),
                new BigDecimal("134.00"), cod, refunded, byStore, "12 MG Road", "Ravi",
                Instant.parse("2026-12-25T15:00:00Z").toEpochMilli(),
                event == Event.OUT_FOR_DELIVERY ? "0427" : null, slot,
                event == Event.CHANGED ? "Milk × 1 isn't available. The store took it off your order." : null);
    }

    private MimeMessage sent(OrderEmail o) throws Exception {
        assertThat(mailer.send(o)).isTrue();
        ArgumentCaptor<MimeMessage> mail = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(mail.capture());
        mail.getValue().saveChanges();
        return mail.getValue();
    }

    @Test
    void orderReceivedShowsTheChosenSlotInsteadOfATime() throws Exception {
        MimeMessage m = sent(order(Event.PLACED, true, false, false, "Rice", "Sat 26 Dec, 5 PM to 7 PM"));
        assertThat(part(m, "text/html")).contains("Delivery: Sat 26 Dec, 5 PM to 7 PM.").doesNotContain("Expected by");
        assertThat(part(m, "text/plain")).contains("Delivery: Sat 26 Dec, 5 PM to 7 PM.");
    }

    @Test
    void orderReceivedShowsItemsBillCashAndLocalTime() throws Exception {
        MimeMessage m = sent(order(Event.PLACED, true, false, false, "Rice"));
        assertThat(m.getSubject()).isEqualTo("We've got your order #7");
        assertThat(m.getAllRecipients()[0].toString()).isEqualTo("asha@shop.in");
        assertThat(part(m, "text/html")).contains("https://gmart.in/orders/7", "Fresh &amp; Co", "Rice", "1 kg, qty 2",
                "\u20B9149<", "-\u20B920<", "SAVE20", "Free", "To pay in cash", "\u20B9134", "8:30 PM", "12 MG Road").doesNotContain("{{");
        assertThat(part(m, "text/plain")).contains("https://gmart.in/orders/7", "Rice", "\u20B9134", "Please keep \u20B9134 ready");
    }

    @Test
    void onTheWayNamesTheRider() throws Exception {
        MimeMessage m = sent(order(Event.OUT_FOR_DELIVERY, false, false, false, "Rice"));
        assertThat(part(m, "text/plain")).contains("Ravi is bringing your order", "Paid online", "Your delivery code is 0427")
                .doesNotContain("Please keep");
        assertThat(part(m, "text/html")).contains("Your delivery code is 0427");
    }

    @Test
    void cancelledAndRefunded() throws Exception {
        MimeMessage m = sent(order(Event.CANCELLED, false, true, true, "Rice"));
        assertThat(part(m, "text/plain")).contains("had to cancel", "\u20B9134 is being refunded");
    }

    @Test
    void cancelledCashOrderByTheCustomer() throws Exception {
        MimeMessage m = sent(order(Event.CANCELLED, true, false, false, "Rice"));
        assertThat(part(m, "text/plain")).contains("cancelled as you asked", "don't have to pay anything").doesNotContain("refunded");
    }

    @Test
    void itemRefundListsOnlyTheRefund() throws Exception {
        MimeMessage m = sent(order(Event.REFUNDED, false, true, false, "Rice"));
        assertThat(m.getSubject()).isEqualTo("\u20B9134 refunded for your order #7");
        assertThat(part(m, "text/plain")).contains("Fresh & Co refunded \u20B9134", "Rice", "original payment method", "Refunded: \u20B9134")
                .doesNotContain("Delivery:", "Handling:", "Paid online");
    }

    @Test
    void changedOrderSaysWhatHappenedAndShowsTheNewBill() throws Exception {
        MimeMessage m = sent(order(Event.CHANGED, true, false, false, "Rice"));
        assertThat(m.getSubject()).isEqualTo("A change to your order #7");
        assertThat(part(m, "text/plain")).contains("Milk × 1 isn't available", "Rice", "To pay in cash: \u20B9134", "cancel the order for free");
    }

    @Test
    void cashRefundSaysTheStorePaysBack() throws Exception {
        MimeMessage m = sent(order(Event.REFUNDED, true, true, false, "Rice"));
        assertThat(part(m, "text/plain")).contains("the store pays you back directly").doesNotContain("Banks");
    }

    @Test
    void productNamesCannotInjectHtml() throws Exception {
        MimeMessage m = sent(order(Event.DELIVERED, true, false, false, "<script>x</script>{{link}}"));
        assertThat(part(m, "text/html")).contains("&lt;script&gt;").doesNotContain("<script>");
    }

    @Test
    void respectsTheProfileSwitch() {
        UserProfile p = new UserProfile();
        p.setEmailNotifications(false);
        when(profiles.findByCustId(1L)).thenReturn(Optional.of(p));
        assertThat(mailer.send(order(Event.PLACED, true, false, false, "Rice"))).isFalse();
        verify(sender, never()).send(any(MimeMessage.class));
    }

    /** English words someone would see, apart from names ("Mart" is in the logo) and the given ones. */
    static List<String> english(String mail, String... fine) {
        String text = mail.replaceAll("(?s)<style>.*?</style>|<!--.*?-->|<[^>]*>|https?://\\S+|\\S+@\\S+|&\\w+;", " ");
        return Pattern.compile("[A-Za-z]{2,}").matcher(text).results().map(MatchResult::group)
                .filter(w -> !List.of("GMart", "Mart", "PM").contains(w) && !List.of(fine).contains(w)).distinct().toList();
    }

    @ParameterizedTest
    @CsvSource({"Hindi,hi", "Marathi,mr", "Kannada,kn"})
    void everyEmailIsInTheCustomersLanguage(String language, String lang) throws Exception {
        UserProfile p = new UserProfile();
        p.setPreferredLanguage(language);
        when(profiles.findByCustId(1L)).thenReturn(Optional.of(p));
        for (Event event : Event.values()) {
            for (boolean yes : new boolean[]{true, false}) {
                clearInvocations(sender);
                MimeMessage m = sent(order(event, yes, yes, yes, "Rice", yes ? "Sat 26 Dec, 5 PM to 7 PM" : null));
                String[] names = {"Fresh", "Co", "Rice", "kg", "SAVE", "MG", "Road", "Ravi", "Milk"};
                assertThat(english(m.getSubject(), names)).isEmpty();
                assertThat(english(part(m, "text/html"), names)).isEmpty();
                assertThat(english(part(m, "text/plain"), names)).isEmpty();
                assertThat(part(m, "text/html")).contains("lang=\"" + lang + "\"").doesNotContain("{n}", "{a}", "{m}", "{{");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"owner1@gmart.local", "a@shop.example", "john@example.com", "deleted-3-1@deleted.gmart.local"})
    void neverMailsMadeUpAddresses(String email) {
        account(email);
        assertThat(mailer.send(order(Event.PLACED, true, false, false, "Rice"))).isFalse();
    }
}
