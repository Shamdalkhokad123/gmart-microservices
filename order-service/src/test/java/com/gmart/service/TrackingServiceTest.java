package com.gmart.service;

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
import static org.mockito.Mockito.*;

/** Live rider tracking: who may assign, report and see locations, and when. */
class TrackingServiceTest {

    private final OrderDetailRepository orders = mock(OrderDetailRepository.class);
    private final CartItemRepository items = mock(CartItemRepository.class);
    private final UserClient users = mock(UserClient.class);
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
        tracking.riderDelivered(RIDER, 5);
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
}
