package com.gmart.service;

import com.gmart.client.StoreClient;
import com.gmart.client.StoreClient.StoreInfo;
import com.gmart.client.UserClient;
import com.gmart.client.UserClient.UserInfo;
import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderStatus;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Live rider tracking: who may assign, report and see locations, and when. */
class TrackingServiceTest {

    private final OrderDetailRepository orders = mock(OrderDetailRepository.class);
    private final CartItemRepository items = mock(CartItemRepository.class);
    private final UserClient users = mock(UserClient.class);
    private final StoreClient stores = mock(StoreClient.class);
    private OrderStatusService statusService;
    private TrackingService tracking;
    private OrderDetail order;

    private static final CurrentUser CUSTOMER = new CurrentUser("asha", Roles.CUSTOMER, null);
    private static final CurrentUser STAFF = new CurrentUser("staff1", Roles.STAFF, 1);
    private static final CurrentUser RIDER = new CurrentUser("ravi", Roles.RIDER, 1);
    private static final CurrentUser OTHER_RIDER = new CurrentUser("mohan", Roles.RIDER, 1);

    @BeforeEach
    void setUp() {
        statusService = new OrderStatusService(orders, items, mock(ApplicationEventPublisher.class), 20);
        statusService.setUserClient(users);
        tracking = new TrackingService(orders, items, statusService, 18);
        tracking.setClients(users, stores);
        when(stores.get(1)).thenReturn(new StoreInfo(1, "GMart", "APPROVED", true, true, null, null, null, null, null, "owner1", null, null, false, null));
        when(orders.save(any())).thenAnswer(inv -> inv.getArgument(0));
        order = new OrderDetail();
        order.setOrderId(5);
        order.setUsername("asha");
        order.setStoreId(1);
        order.setStatus(OrderStatus.PACKED);
        order.setPaymentStatus("PAID");
        order.setStoreLat(12.9719);
        order.setStoreLng(77.6412);
        order.setDeliveryLat(12.9784);
        order.setDeliveryLng(77.6408);
        when(orders.findById(5)).thenReturn(Optional.of(order));
        when(items.findByOrderId(5)).thenReturn(List.of());
    }

    private void sendOut() {
        when(users.get("ravi")).thenReturn(new UserInfo("ravi", "Ravi Kumar", "9845000004", Roles.RIDER, 1));
        statusService.advance(STAFF, 5, OrderStatus.OUT_FOR_DELIVERY, null, null, "ravi");
    }

    @Test
    void assigningARiderTakesTheirDetailsAndStartsAtTheStore() {
        sendOut();
        assertThat(order.getRiderUsername()).isEqualTo("ravi");
        assertThat(order.getDeliveryPartnerName()).isEqualTo("Ravi Kumar");
        assertThat(order.getDeliveryPartnerPhone()).isEqualTo("9845000004");
        assertThat(order.getRiderLat()).isEqualTo(12.9719);
    }

    @Test
    void onlyThisStoresRidersCanBeAssigned() {
        when(users.get("other")).thenReturn(new UserInfo("other", "X", "1", Roles.RIDER, 2));
        assertThatThrownBy(() -> statusService.advance(STAFF, 5, OrderStatus.OUT_FOR_DELIVERY, null, null, "other"))
                .hasMessage("That person isn't a rider of this store");
        when(users.get("staffer")).thenReturn(new UserInfo("staffer", "Y", "1", Roles.STAFF, 1));
        assertThatThrownBy(() -> statusService.advance(STAFF, 5, OrderStatus.OUT_FOR_DELIVERY, null, null, "staffer"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void assignedRiderReportsLocationAndCustomerSeesItWithEta() {
        sendOut();
        tracking.reportLocation(RIDER, 5, 12.9750, 77.6410);
        TrackingService.Tracking t = tracking.tracking(CUSTOMER, 5);
        assertThat(t.riderLat()).isEqualTo(12.9750);
        assertThat(t.riderName()).isEqualTo("Ravi Kumar");
        assertThat(t.remainingKm()).isBetween(0.3, 0.5);   // ~0.38 km left
        assertThat(t.etaMinutes()).isEqualTo(2);           // at 18 km/h
    }

    @Test
    void riderHistoryCountsTodaysCashAndIsOnlyForRiders() {
        OrderDetail cash = new OrderDetail();
        cash.setTrans("cod");
        cash.setTotalAmount(new java.math.BigDecimal("134.00"));
        OrderDetail online = new OrderDetail();
        online.setTrans("razorpay");
        online.setTotalAmount(new java.math.BigDecimal("80.00"));
        when(orders.riderHistory(org.mockito.ArgumentMatchers.eq("ravi"), any())).thenReturn(
                new org.springframework.data.domain.PageImpl<>(List.of(cash), org.springframework.data.domain.PageRequest.of(0, 1), 7));
        when(orders.riderDeliveredSince(org.mockito.ArgumentMatchers.eq("ravi"), any())).thenReturn(List.of(cash, online));
        TrackingService.RiderHistory h = tracking.riderHistory(RIDER, 0, 1);
        assertThat(h.deliveredToday()).isEqualTo(2);
        assertThat(h.cashToday()).isEqualByComparingTo("134");
        assertThat(h.page().getTotalElements()).isEqualTo(7);
        assertThatThrownBy(() -> tracking.riderHistory(CUSTOMER, 0, 10)).hasMessage("This is only for riders");
    }

    @Test
    void otherRidersAndOtherCustomersAreRefused() {
        sendOut();
        assertThatThrownBy(() -> tracking.reportLocation(OTHER_RIDER, 5, 12.97, 77.64))
                .hasMessage("This delivery isn't assigned to you");
        assertThatThrownBy(() -> tracking.tracking(new CurrentUser("ravi2", Roles.CUSTOMER, null), 5))
                .hasMessage("Order not found");
    }

    @Test
    void locationOnlyDuringDeliveryAndHiddenAfterwards() {
        assertThatThrownBy(() -> tracking.reportLocation(RIDER, 5, 12.97, 77.64)).isInstanceOf(BusinessException.class);
        sendOut();
        tracking.reportLocation(RIDER, 5, 12.9750, 77.6410);
        tracking.riderDelivered(RIDER, 5, order.getDeliveryCode());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        TrackingService.Tracking after = tracking.tracking(CUSTOMER, 5);
        assertThat(after.riderLat()).isNull();
        assertThat(order.getRiderLat()).isNull();
        assertThatThrownBy(() -> tracking.reportLocation(RIDER, 5, 12.97, 77.64)).hasMessage("This delivery isn't in progress");
    }

    @Test
    void impossibleCoordinatesAreRejected() {
        sendOut();
        assertThatThrownBy(() -> tracking.reportLocation(RIDER, 5, 123.0, 77.64)).hasMessage("That map location isn't valid");
    }

    // ---- failed deliveries ----

    private void fail() {
        sendOut();
        tracking.reportFailedDelivery(RIDER, 5, "Customer unreachable");
    }

    @Test
    void failedDeliveryTellsCustomerAndStoreOwnerOnce() {
        fail();
        tracking.reportFailedDelivery(RIDER, 5, "Wrong address"); // correcting the reason doesn't notify again
        assertThat(order.getDeliveryFailedReason()).isEqualTo("Wrong address");
        verify(users, times(1)).notify(eq("asha"), any(), contains("couldn't deliver"), any(), eq("/orders/5"));
        verify(users, times(1)).notify(eq("owner1"), any(), contains("Delivery failed"), any(), eq("/store/orders"));
    }

    @Test
    void failedDeliveryIsRecordedEvenIfTheStoreServiceIsDown() {
        when(stores.get(1)).thenThrow(new BusinessException("Store service unavailable", 503));
        fail();
        assertThat(order.getDeliveryFailedAt()).isNotNull();
    }

    @Test
    void storeCannotMarkAFailedDeliveryDelivered() {
        order.setPaymentStatus("PENDING");
        fail();
        assertThatThrownBy(() -> statusService.advance(STAFF, 5, OrderStatus.DELIVERED, null, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Send it out again or cancel it");
        assertThat(order.getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void riderCanStillHandItOverIfTheCustomerTurnsUp() {
        fail();
        tracking.riderDelivered(RIDER, 5, order.getDeliveryCode());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getDeliveryFailedAt()).isNull();
    }

    @Test
    void sendingOutAgainWithAnotherRiderClearsTheFailure() {
        fail();
        when(users.get("mohan")).thenReturn(new UserInfo("mohan", "Mohan", "9845000005", Roles.RIDER, 1));
        statusService.advance(STAFF, 5, OrderStatus.OUT_FOR_DELIVERY, null, null, "mohan");
        assertThat(order.getDeliveryFailedAt()).isNull();
        assertThat(order.getDeliveryFailedReason()).isNull();
        assertThat(order.getRiderUsername()).isEqualTo("mohan");
        assertThat(order.getDeliveryPartnerName()).isEqualTo("Mohan");
        assertThatThrownBy(() -> tracking.riderDelivered(RIDER, 5, order.getDeliveryCode())).hasMessage("This delivery isn't assigned to you");
    }

    @Test
    void sendingOutAgainWithSomeoneWithoutAnAccountRemovesThePreviousRider() {
        fail();
        assertThatThrownBy(() -> statusService.advance(STAFF, 5, OrderStatus.OUT_FOR_DELIVERY, " ", null, null))
                .hasMessage("Delivery partner name and phone are required");
        assertThat(order.getRiderUsername()).isEqualTo("ravi");
        statusService.advance(STAFF, 5, OrderStatus.OUT_FOR_DELIVERY, "Courier", "9000000000", null);
        assertThat(order.getRiderUsername()).isNull();
        assertThat(order.getDeliveryPartnerName()).isEqualTo("Courier");
    }

    @Test
    void doubleClickOnSendOutKeepsTheRider() {
        sendOut();
        when(users.get("mohan")).thenReturn(new UserInfo("mohan", "Mohan", "9845000005", Roles.RIDER, 1));
        statusService.advance(STAFF, 5, OrderStatus.OUT_FOR_DELIVERY, null, null, "mohan");
        assertThat(order.getRiderUsername()).isEqualTo("ravi");
        assertThat(order.getDeliveryPartnerName()).isEqualTo("Ravi Kumar");
    }

    @Test
    void customerIsEmailedWhenSentOutAndDelivered() {
        order.setTrans("cod");
        sendOut();
        tracking.riderDelivered(RIDER, 5, order.getDeliveryCode());
        org.mockito.ArgumentCaptor<com.gmart.client.OrderEmail> mail = org.mockito.ArgumentCaptor.forClass(com.gmart.client.OrderEmail.class);
        verify(users, times(2)).email(mail.capture());
        assertThat(mail.getAllValues()).extracting(e -> e.event().name()).containsExactly("OUT_FOR_DELIVERY", "DELIVERED");
        assertThat(mail.getAllValues().get(0).riderName()).isEqualTo("Ravi Kumar");
    }

    // ---- delivery code ----

    private String wrongCode() {
        return "1234".equals(order.getDeliveryCode()) ? "4321" : "1234";
    }

    @Test
    void onlyTheCustomerSeesTheCodeAndOnlyDuringDelivery() throws Exception {
        assertThat(tracking.tracking(CUSTOMER, 5).deliveryCode()).isNull();
        sendOut();
        String code = order.getDeliveryCode();
        assertThat(code).matches("[0-9]{4}");
        assertThat(tracking.tracking(CUSTOMER, 5).deliveryCode()).isEqualTo(code);
        assertThat(tracking.tracking(RIDER, 5).deliveryCode()).isNull();
        assertThat(tracking.tracking(STAFF, 5).deliveryCode()).isNull();
        // The order itself is sent to stores and riders
        var json = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(order);
        assertThat(json.has("deliveryCode")).isFalse();
        assertThat(json.has("deliveryCodeAttempts")).isFalse();
        assertThat(json.get("deliveryCodeRequired").asBoolean()).isTrue();
        verify(users, never()).notify(eq("ravi"), any(), any(), contains(code), any());
        verify(users).notify(eq("asha"), any(), any(), contains(code), any());
        tracking.riderDelivered(RIDER, 5, code);
        assertThat(order.getDeliveredWithCode()).isTrue();
        assertThat(tracking.tracking(CUSTOMER, 5).deliveryCode()).isNull();
    }

    @Test
    void riderNeedsTheRightCode() {
        order.setPaymentStatus("PENDING");
        sendOut();
        for (String missing : new String[]{null, "", "12", "abcd"}) {
            assertThatThrownBy(() -> tracking.riderDelivered(RIDER, 5, missing)).hasMessage("Enter the customer's 4-digit delivery code");
        }
        assertThat(order.getDeliveryCodeAttempts()).isZero();
        assertThatThrownBy(() -> tracking.riderDelivered(RIDER, 5, wrongCode())).hasMessage("That code isn't right. 4 tries left.");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.OUT_FOR_DELIVERY);
        assertThat(order.getPaymentStatus()).isEqualTo("PENDING");
        tracking.riderDelivered(RIDER, 5, " " + order.getDeliveryCode() + " ");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        tracking.riderDelivered(RIDER, 5, null); // double tap
    }

    @Test
    void afterFiveWrongCodesOnlyTheStoreCanFinishTheDelivery() {
        sendOut();
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> tracking.riderDelivered(RIDER, 5, wrongCode())).isInstanceOf(WrongDeliveryCodeException.class);
        }
        assertThatThrownBy(() -> tracking.riderDelivered(RIDER, 5, order.getDeliveryCode())).hasMessageContaining("Ask the store");
        statusService.advance(STAFF, 5, OrderStatus.DELIVERED, null, null);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getDeliveredWithCode()).isFalse();
    }

    @Test
    void storeCanGiveTheCodeButNotAWrongOne() {
        sendOut();
        assertThatThrownBy(() -> statusService.advance(STAFF, 5, OrderStatus.DELIVERED, null, null, null, wrongCode()))
                .hasMessageContaining("isn't right");
        statusService.advance(STAFF, 5, OrderStatus.DELIVERED, null, null, null, order.getDeliveryCode());
        assertThat(order.getDeliveredWithCode()).isTrue();
    }

    @Test
    void sendingOutAgainAllowsNewTries() {
        sendOut();
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> tracking.riderDelivered(RIDER, 5, wrongCode())).isInstanceOf(BusinessException.class);
        }
        tracking.reportFailedDelivery(RIDER, 5, "Customer unreachable");
        sendOut();
        tracking.riderDelivered(RIDER, 5, order.getDeliveryCode());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
    }

    @Test
    void ordersSentOutBeforeCodesExistedNeedNone() {
        sendOut();
        order.setDeliveryCode(null);
        tracking.riderDelivered(RIDER, 5, null);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getDeliveredWithCode()).isNull();
    }
}
