package com.gmart.service;

import com.gmart.client.OrderEmail;
import com.gmart.client.PaymentClient;
import com.gmart.client.PaymentClient.PartRefund;
import com.gmart.client.UserClient;
import com.gmart.entity.*;
import com.gmart.repository.*;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.service.RefundService.Line;
import com.gmart.service.RefundService.RefundRequest;
import com.gmart.service.RefundService.RefundView;
import com.gmart.web.BusinessException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RefundServiceTest {

    private static final CurrentUser OWNER = new CurrentUser("owner", Roles.STORE_OWNER, 1);
    private static final CurrentUser ASHA = new CurrentUser("asha", Roles.CUSTOMER, null);

    private final OrderDetailRepository orders = mock(OrderDetailRepository.class);
    private final CartItemRepository cartItems = mock(CartItemRepository.class);
    private final OrderRefundRepository refunds = mock(OrderRefundRepository.class);
    private final OrderComplaintRepository complaints = mock(OrderComplaintRepository.class);
    private final PaymentClient payments = mock(PaymentClient.class);
    private final UserClient users = mock(UserClient.class);
    private final List<OrderRefund> saved = new ArrayList<>();
    private final OrderDetail order = new OrderDetail();
    private RefundService service;

    @BeforeEach
    void setUp() {
        order.setOrderId(7);
        order.setUsername("asha");
        order.setStoreId(1);
        order.setStatus(OrderStatus.DELIVERED);
        order.setPaymentStatus("PAID");
        order.setTrans("razorpay");
        order.setRazorpayPaymentId("pay_1");
        order.setCommissionPercent(BigDecimal.TEN);
        // 3 x 33.33 + 1 x 100.01 = 200.00, coupon 50, fees 25
        order.setItemTotal(new BigDecimal("200.00"));
        order.setDiscount(new BigDecimal("50.00"));
        order.setTotalAmount(new BigDecimal("175.00"));
        when(orders.findById(7)).thenReturn(Optional.of(order));
        when(cartItems.findByOrderId(7)).thenReturn(List.of(line(1, "Milk", 3, "33.33"), line(2, "Rice", 1, "100.01")));
        when(refunds.save(any())).thenAnswer(inv -> {
            OrderRefund r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId((long) saved.size() + 1);
                saved.add(r);
            }
            return r;
        });
        when(refunds.findById(any())).thenAnswer(inv -> saved.stream().filter(r -> r.getId().equals(inv.getArgument(0))).findFirst());
        when(refunds.findOrderId(any())).thenReturn(7);
        when(refunds.findByOrderIdOrderByIdAsc(7)).thenAnswer(inv -> List.copyOf(saved));
        when(refunds.findByRequestId(any())).thenAnswer(inv -> saved.stream().filter(r -> r.getRequestId().equals(inv.getArgument(0))).findFirst());
        when(payments.refundPart(any(), anyLong(), anyLong(), any())).thenReturn(new PartRefund("rfnd_1", false));
        service = new RefundService(orders, cartItems, refunds, complaints, payments, mock(PlatformTransactionManager.class),
                new SimpleMeterRegistry());
        service.setUserClient(users);
    }

    private static CartItem line(int id, String name, int quantity, String price) {
        CartItem i = new CartItem();
        i.setCartItemId(id);
        i.setProductName(name);
        i.setQuantity(quantity);
        i.setPrice(new BigDecimal(price));
        return i;
    }

    private static RefundRequest request(String id, int item, int quantity) {
        return new RefundRequest(id, List.of(new Line(item, quantity)), " Broken ", null);
    }

    private void cash() {
        order.setTrans("cod");
        order.setRazorpayPaymentId(null);
    }

    @Test
    void refundsTheItemLessItsCouponShareAndTakesBackTheStoresPart() {
        // 33.33 x 150/200 = 25.00 ; store had 135 of 150, keeps 112.50 of 125
        RefundView r = service.refund(OWNER, 7, request("request-0001", 1, 1));
        assertThat(r.status()).isEqualTo(OrderRefund.Status.DONE);
        assertThat(r.amount()).isEqualByComparingTo("25.00");
        assertThat(r.reason()).isEqualTo("Broken");
        verify(payments).refundPart(eq("pay_1"), eq(2500L), eq(2250L), eq(saved.get(0).getRefundKey()));
        assertThat(order.getRefundedAmount()).isEqualByComparingTo("25.00");
        assertThat(order.getRefundReversedAmount()).isEqualByComparingTo("22.50");
        assertThat(order.getPaymentStatus()).isEqualTo("PAID");

        ArgumentCaptor<OrderEmail> mail = ArgumentCaptor.forClass(OrderEmail.class);
        verify(users).email(mail.capture());
        assertThat(mail.getValue().event()).isEqualTo(OrderEmail.Event.REFUNDED);
        assertThat(mail.getValue().total()).isEqualByComparingTo("25.00");
        assertThat(mail.getValue().discount()).isEqualByComparingTo("8.33");
    }

    @Test
    void refundingEverythingBitByBitGivesExactlyWhatWasPaidForItems() {
        for (int i = 0; i < 3; i++) service.refund(OWNER, 7, request("request-000" + i, 1, 1));
        service.refund(OWNER, 7, request("request-0009", 2, 1));
        assertThat(order.getRefundedAmount()).isEqualByComparingTo("150.00");
        assertThat(order.getRefundReversedAmount()).isEqualByComparingTo("135.00");
        assertThatThrownBy(() -> service.refund(OWNER, 7, request("request-0010", 1, 1))).hasMessage("Milk was already refunded");
    }

    @Test
    void cannotRefundMoreThanWasOrderedEvenInTwoRows() {
        assertThatThrownBy(() -> service.refund(OWNER, 7, new RefundRequest("request-0001",
                List.of(new Line(1, 2), new Line(1, 2)), null, null))).hasMessage("Only 3 of Milk can still be refunded");
        assertThatThrownBy(() -> service.refund(OWNER, 7, request("request-0001", 1, -1))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.refund(OWNER, 7, request("request-0001", 99, 1))).hasMessage("That item is not part of this order");
        assertThatThrownBy(() -> service.refund(OWNER, 7, request("request-0001", 1, 0))).hasMessage("Choose at least one item to refund");
        verifyNoInteractions(payments);
    }

    @Test
    void sameRequestTwiceRefundsOnce() {
        service.refund(OWNER, 7, request("request-0001", 1, 1));
        service.refund(OWNER, 7, request("request-0001", 1, 1));
        verify(payments, times(1)).refundPart(any(), anyLong(), anyLong(), any());
        verify(users, times(1)).email(any());
        assertThat(saved).hasSize(1);
    }

    @Test
    void failedRefundWaitsBlocksTheItemsAndIsRetriedWithTheSameKey() {
        when(payments.refundPart(any(), anyLong(), anyLong(), any()))
                .thenThrow(new RuntimeException("Payment service is unavailable")).thenReturn(new PartRefund("rfnd_1", false));
        RefundView r = service.refund(OWNER, 7, request("request-0001", 2, 1));
        assertThat(r.status()).isEqualTo(OrderRefund.Status.PENDING);
        assertThat(r.lastError()).contains("unavailable");
        assertThat(order.getRefundedAmount()).isNull();
        verifyNoInteractions(users);
        assertThatThrownBy(() -> service.refund(OWNER, 7, request("request-0002", 2, 1))).hasMessage("Rice was already refunded");

        when(refunds.findTop50ByNextAttemptAtBeforeOrderByIdAsc(any())).thenReturn(List.copyOf(saved));
        service.retryDue();
        assertThat(saved.get(0).getStatus()).isEqualTo(OrderRefund.Status.DONE);
        assertThat(saved.get(0).getNextAttemptAt()).isNull();
        verify(payments, times(2)).refundPart("pay_1", 7501, 6751, saved.get(0).getRefundKey());
        verify(users, times(1)).email(any());
    }

    @Test
    void customerIsToldOnceEvenIfTheStoresPartComesLater() {
        when(payments.refundPart(any(), anyLong(), anyLong(), any()))
                .thenReturn(new PartRefund("rfnd_1", true)).thenReturn(new PartRefund("rfnd_1", false));
        RefundView r = service.refund(OWNER, 7, request("request-0001", 1, 1));
        assertThat(r.status()).isEqualTo(OrderRefund.Status.DONE);
        assertThat(r.reversalPending()).isTrue();
        assertThat(order.getRefundReversedAmount()).isNull();
        service.retry(OWNER, 7, 1L);
        assertThat(order.getRefundedAmount()).isEqualByComparingTo("25.00");
        assertThat(order.getRefundReversedAmount()).isEqualByComparingTo("22.50");
        verify(users, times(1)).email(any());
    }

    @Test
    void cashRefundIsOnlyRecorded() {
        cash();
        RefundView r = service.refund(OWNER, 7, request("request-0001", 1, 2));
        assertThat(r.method()).isEqualTo(OrderRefund.Method.CASH);
        assertThat(r.status()).isEqualTo(OrderRefund.Status.DONE);
        assertThat(order.getRefundedAmount()).isEqualByComparingTo("50.00"); // 66.66 x 0.75 = 49.995
        verifyNoInteractions(payments);
    }

    @Test
    void onlyTheOwnerOfADeliveredPaidOrder() {
        RefundRequest r = request("request-0001", 1, 1);
        for (CurrentUser u : List.of(new CurrentUser("s", Roles.STAFF, 1), new CurrentUser("o", Roles.STORE_OWNER, 2), ASHA)) {
            assertThatThrownBy(() -> service.refund(u, 7, r)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.preview(u, 7, r)).isInstanceOf(BusinessException.class);
        }
        order.setStatus(OrderStatus.OUT_FOR_DELIVERY);
        assertThatThrownBy(() -> service.refund(OWNER, 7, r)).hasMessageContaining("once the order is delivered");
        assertThat(saved).isEmpty();
    }

    @Test
    void complaintMustBelongToTheOrder() {
        OrderComplaint c = new OrderComplaint();
        c.setOrderId(8);
        when(complaints.findById(5L)).thenReturn(Optional.of(c));
        assertThatThrownBy(() -> service.refund(OWNER, 7, new RefundRequest("request-0001", List.of(new Line(1, 1)), null, 5L)))
                .hasMessage("This complaint is for another order");
    }

    @Test
    void customerSeesTheirRefundWithoutStoreDetails() {
        service.refund(OWNER, 7, request("request-0001", 1, 1));
        RefundService.Summary s = service.summary(ASHA, 7);
        assertThat(s.canRefund()).isFalse();
        assertThat(s.refunds().get(0).refundedBy()).isNull();
        assertThat(s.refunds().get(0).amount()).isEqualByComparingTo("25.00");
        assertThat(s.lines().get(0).refundedQuantity()).isEqualTo(1);
        assertThat(service.summary(OWNER, 7).canRefund()).isTrue();
        assertThatThrownBy(() -> service.summary(new CurrentUser("bob", Roles.CUSTOMER, null), 7)).hasMessage("Order not found");
    }
}
