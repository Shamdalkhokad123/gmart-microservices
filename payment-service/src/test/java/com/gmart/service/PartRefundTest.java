package com.gmart.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.client.ServiceClients;
import com.gmart.entity.PaymentTransaction;
import com.gmart.payment.RazorpayClient;
import com.gmart.repository.PaymentTransactionRepository;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.net.InetSocketAddress;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Runs against a small stand-in for Razorpay's HTTP API, with the response shapes from its documentation. */
class PartRefundTest {

    private static final String KEY = "3f0a5a0e-refund-key";

    private final ObjectMapper json = new ObjectMapper();
    private final PaymentTransactionRepository repo = mock(PaymentTransactionRepository.class);
    private final List<Map<String, Object>> refunds = new ArrayList<>();
    private final List<Map<String, Object>> reversals = new ArrayList<>();
    private final List<String> idempotencyKeys = new ArrayList<>();
    private boolean failReversals;
    private HttpServer razorpay;
    private PaymentService service;

    @BeforeEach
    void setUp() throws Exception {
        razorpay = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        razorpay.createContext("/", ex -> {
            String call = ex.getRequestMethod() + " " + ex.getRequestURI();
            byte[] body = ex.getRequestBody().readAllBytes();
            int status = 200;
            Object answer;
            switch (call) {
                case "GET /payments/pay_1/refunds?count=100" -> answer = Map.of("items", refunds);
                case "POST /payments/pay_1/refund" -> {
                    idempotencyKeys.add(ex.getRequestHeaders().getFirst("X-Refund-Idempotency"));
                    answer = add(refunds, "rfnd_", body);
                }
                case "GET /orders/order_1/?expand%5B%5D=transfers" -> answer = Map.of("id", "order_1", "transfers", Map.of("items",
                        List.of(Map.of("id", "trf_other", "recipient", "acc_OTHER"), Map.of("id", "trf_1", "recipient", "acc_STORE"))));
                case "GET /transfers/trf_1/reversals" -> answer = Map.of("items", reversals);
                case "POST /transfers/trf_1/reversals" -> {
                    if (failReversals) {
                        status = 400;
                        answer = Map.of("error", Map.of("description", "The linked account does not have sufficient balance"));
                    } else {
                        answer = add(reversals, "rvrsl_", body);
                    }
                }
                default -> {
                    status = 404;
                    answer = Map.of("unexpected", call);
                }
            }
            byte[] out = json.writeValueAsBytes(answer);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        razorpay.start();
        refunds.add(new HashMap<>(Map.of("id", "rfnd_old", "status", "processed", "notes", List.of()))); // empty notes are a list
        PaymentTransaction p = new PaymentTransaction();
        p.setRazorpayOrderId("order_1");
        p.setLinkedAccountId("acc_STORE");
        p.setTransferAmountPaise(13500L);
        when(repo.findFirstByRazorpayPaymentId("pay_1")).thenReturn(Optional.of(p));
        service = new PaymentService(new RazorpayClient("key", "secret", "", "http://127.0.0.1:" + razorpay.getAddress().getPort()),
                repo, mock(ServiceClients.class), json, mock(PlatformTransactionManager.class), "INR", "GMart", new SimpleMeterRegistry());
    }

    @AfterEach
    void stop() {
        razorpay.stop(0);
    }

    private Map<String, Object> add(List<Map<String, Object>> to, String prefix, byte[] body) throws java.io.IOException {
        JsonNode sent = json.readTree(body);
        Map<String, Object> e = new HashMap<>(Map.of("id", prefix + to.size(), "status", "processed", "amount", sent.get("amount").asLong(),
                "notes", json.convertValue(sent.get("notes"), Map.class)));
        to.add(e);
        return e;
    }

    @Test
    void refundsTheCustomerAndTakesBackOnlyTheStoresPart() {
        assertThat(service.refundPart("pay_1", 2500, 2250, KEY)).isEqualTo(new PaymentService.PartRefund("rfnd_1", false));
        assertThat(refunds.get(1)).containsEntry("amount", 2500L);
        assertThat(reversals).hasSize(1);
        assertThat(reversals.get(0)).containsEntry("amount", 2250L);
        verify(repo).lockByRazorpayOrderId("order_1");
    }

    @Test
    void repeatingItMovesNoMoreMoney() {
        service.refundPart("pay_1", 2500, 2250, KEY);
        assertThat(service.refundPart("pay_1", 2500, 2250, KEY).refundId()).isEqualTo("rfnd_1");
        assertThat(refunds).hasSize(2);
        assertThat(reversals).hasSize(1);
    }

    @Test
    void failedReversalIsReportedAndDoneOnTheNextTry() {
        failReversals = true;
        assertThat(service.refundPart("pay_1", 2500, 2250, KEY).reversalPending()).isTrue();
        failReversals = false;
        assertThat(service.refundPart("pay_1", 2500, 2250, KEY).reversalPending()).isFalse();
        assertThat(refunds).hasSize(2);
        assertThat(reversals).hasSize(1);
    }

    @Test
    void refundThatFailedAtTheBankIsSentAgainWithANewKey() {
        service.refundPart("pay_1", 2500, 0, KEY);
        refunds.get(1).put("status", "failed");
        assertThat(service.refundPart("pay_1", 2500, 0, KEY).refundId()).isEqualTo("rfnd_2");
        assertThat(idempotencyKeys).containsExactly(KEY, KEY + "-1");
        assertThat(reversals).isEmpty();
    }

    @Test
    void unknownPaymentsAndTinyAmountsAreRefused() {
        assertThatThrownBy(() -> service.refundPart("pay_x", 2500, 0, KEY)).hasMessage("Payment not found");
        assertThatThrownBy(() -> service.refundPart("pay_1", 99, 0, KEY)).hasMessage("Invalid refund");
        assertThat(refunds).hasSize(1);
    }
}
