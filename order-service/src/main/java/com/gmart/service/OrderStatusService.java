package com.gmart.service;

import com.gmart.client.OrderEmail;
import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderStatus;
import com.gmart.messaging.OrderEvents;
import com.gmart.web.BusinessException;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderDetailRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.Map;

/**
 * Moves an order through fulfilment: PLACED -> CONFIRMED -> PACKED -> OUT_FOR_DELIVERY -> DELIVERED.
 * Driven by store staff from the admin Orders page (and, in development only, by DeliverySimulator).
 * Every change is published to Kafka (topic gmart.order-status).
 */
@Service
public class OrderStatusService {

    private static final Logger log = LoggerFactory.getLogger(OrderStatusService.class);

    /** The only allowed next step from each state. Cancelling has its own flow (with refund). */
    private static final Map<OrderStatus, OrderStatus> NEXT = Map.of(
            OrderStatus.PLACED, OrderStatus.CONFIRMED,
            OrderStatus.CONFIRMED, OrderStatus.PACKED,
            OrderStatus.PACKED, OrderStatus.OUT_FOR_DELIVERY,
            OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED);

    private final OrderDetailRepository orderRepository;
    private final CartItemRepository cartItemRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final int rideMinutes;
    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private com.gmart.client.UserClient users;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setUserClient(com.gmart.client.UserClient users) {
        this.users = users;
    }

    public OrderStatusService(OrderDetailRepository orderRepository, CartItemRepository cartItemRepository,
                              ApplicationEventPublisher eventPublisher,
                              @Value("${gmart.delivery.ride-minutes:20}") int rideMinutes) {
        this.orderRepository = orderRepository;
        this.cartItemRepository = cartItemRepository;
        this.eventPublisher = eventPublisher;
        this.rideMinutes = rideMinutes;
    }

    /**
     * Advance an order one step. {@code riderName}/{@code riderPhone} are required when
     * sending it out for delivery.
     */
    /** Staff/owner of the order's store, or the super admin. */
    @Transactional
    public OrderDetail advance(com.gmart.security.CurrentUser me, Integer orderId, OrderStatus next, String riderName, String riderPhone) {
        return advance(me, orderId, next, riderName, riderPhone, null);
    }

    /**
     * As above; when sending out, {@code riderUsername} assigns one of the store's rider accounts
     * (name and phone come from their account, and they can share live location).
     */
    @Transactional
    public OrderDetail advance(com.gmart.security.CurrentUser me, Integer orderId, OrderStatus next, String riderName,
                               String riderPhone, String riderUsername) {
        return advance(me, orderId, next, riderName, riderPhone, riderUsername, null);
    }

    /**
     * As above; when marking delivered, {@code deliveryCode} is the customer's code. The store may leave it
     * out (the customer's phone is off, or the rider has no account), which is recorded on the order.
     */
    @Transactional
    public OrderDetail advance(com.gmart.security.CurrentUser me, Integer orderId, OrderStatus next, String riderName,
                               String riderPhone, String riderUsername, String deliveryCode) {
        orderRepository.lockForUpdate(orderId);
        OrderDetail order = orderRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException("Order not found", 404));
        if (me != null && !me.canManage(order.getStoreId())) {
            throw new BusinessException("You can only manage your own store's orders", 403);
        }
        boolean retry = isDeliveryFailed(order) && next == OrderStatus.OUT_FOR_DELIVERY;
        if (next == OrderStatus.OUT_FOR_DELIVERY && order.getStatus() == next && !retry) {
            return withItems(order); // already sent out (double click): keep the rider it has
        }
        if (retry && (riderUsername == null || riderUsername.isBlank())) {
            if (isBlank(riderName) || isBlank(riderPhone)) {
                throw new BusinessException("Delivery partner name and phone are required");
            }
            order.setRiderUsername(null); // someone without an account takes over from the previous rider
        }
        if (next == OrderStatus.OUT_FOR_DELIVERY && riderUsername != null && !riderUsername.isBlank()) {
            com.gmart.client.UserClient.UserInfo rider = users.get(riderUsername.trim());
            if (!com.gmart.security.Roles.RIDER.equals(rider.role()) || order.getStoreId() == null
                    || !order.getStoreId().equals(rider.storeId())) {
                throw new BusinessException("That person isn't a rider of this store");
            }
            order.setRiderUsername(rider.username());
            riderName = rider.fullName();
            riderPhone = rider.mobileNo();
        }
        if (me != null && next == OrderStatus.DELIVERED && order.isDeliveryCodeRequired() && !isDeliveryFailed(order)) {
            boolean given = !isBlank(deliveryCode);
            if (given && !deliveryCode.trim().equals(order.getDeliveryCode())) {
                throw new BusinessException("That delivery code isn't right. Check it with the customer.");
            }
            order.setDeliveredWithCode(given);
            if (!given) {
                log.info("Order {} marked delivered without the customer's code by {}", orderId, me.username());
            }
        }
        return doAdvance(order, next, riderName, riderPhone);
    }

    /** Development simulator: no user. */
    @Transactional
    public OrderDetail advance(Integer orderId, OrderStatus next, String riderName, String riderPhone) {
        return advance(null, orderId, next, riderName, riderPhone);
    }

    private OrderDetail doAdvance(OrderDetail order, OrderStatus next, String riderName, String riderPhone) {
        Integer orderId = order.getOrderId();
        OrderStatus current = order.getStatus() == null ? OrderStatus.PLACED : order.getStatus();
        boolean retry = isDeliveryFailed(order) && next == OrderStatus.OUT_FOR_DELIVERY;
        if (current == next && !retry) {
            return withItems(order); // already there (double click, retry)
        }
        if (isDeliveryFailed(order) && next == OrderStatus.DELIVERED) {
            // Would also record cash that was never collected
            throw new BusinessException("The delivery of order #" + orderId + " failed. Send it out again or cancel it.", 409);
        }
        if (!retry && NEXT.get(current) != next) {
            throw new BusinessException("Order #" + orderId + " is " + current + " and cannot move to " + next);
        }
        // Validate everything before changing the order
        if (next == OrderStatus.OUT_FOR_DELIVERY && (isBlank(riderName) || isBlank(riderPhone))) {
            throw new BusinessException("Delivery partner name and phone are required");
        }

        Date now = new Date();
        order.setStatus(next);
        switch (next) {
            case CONFIRMED -> order.setConfirmedAt(now);
            case PACKED -> order.setPackedAt(now);
            case OUT_FOR_DELIVERY -> {
                order.setDeliveryPartnerName(riderName.trim());
                order.setDeliveryPartnerPhone(riderPhone.trim());
                order.setOutForDeliveryAt(now);
                order.setDeliveryFailedReason(null);
                order.setDeliveryFailedAt(null);
                order.setDeliveryCode(String.format("%04d", random.nextInt(10_000)));
                order.setDeliveryCodeAttempts(0);
                // The rider starts at the store until their phone reports a position
                if (order.getStoreLat() != null) {
                    order.setRiderLat(order.getStoreLat());
                    order.setRiderLng(order.getStoreLng());
                    order.setRiderLocationAt(now);
                }
                order.setEstimatedDeliveryAt(new Date(now.getTime() + rideMinutes * 60_000L));
            }
            case DELIVERED -> {
                order.setDeliveredAt(now);
                order.setDeliveryCode(null);
                // Location sharing ends with the delivery
                order.setRiderLat(null);
                order.setRiderLng(null);
                if ("PENDING".equals(order.getPaymentStatus())) {
                    order.setPaymentStatus("PAID"); // cash collected on delivery
                }
            }
            default -> { }
        }
        orderRepository.save(order);
        log.info("Order {} is now {}", orderId, next);
        eventPublisher.publishEvent(OrderEvents.status(order));
        sendStatusNotification(order, next);
        withItems(order);
        if (users != null && order.getUsername() != null) {
            if (next == OrderStatus.OUT_FOR_DELIVERY) users.email(OrderEmail.of(OrderEmail.Event.OUT_FOR_DELIVERY, order, false));
            if (next == OrderStatus.DELIVERED) users.email(OrderEmail.of(OrderEmail.Event.DELIVERED, order, false));
        }
        return order;
    }

    /** Out for delivery, but the last attempt failed: waiting for the store to send it out again or cancel. */
    static boolean isDeliveryFailed(OrderDetail order) {
        return order.getStatus() == OrderStatus.OUT_FOR_DELIVERY && order.getDeliveryFailedAt() != null;
    }

    private void sendStatusNotification(OrderDetail order, OrderStatus next) {
        if (users == null || order.getUsername() == null) return;
        String id = "#" + order.getOrderId();
        String link = "/orders/" + order.getOrderId();
        switch (next) {
            case CONFIRMED -> users.notify(order.getUsername(), "ORDER", "Order " + id + " confirmed",
                    "The store accepted your order and is getting it ready.", link);
            case PACKED -> users.notifyQuietly(order.getUsername(), "ORDER", "Order " + id + " packed",
                    "Your items are packed and waiting for the delivery partner.", link);
            case OUT_FOR_DELIVERY -> {
                users.notify(order.getUsername(), "ORDER", "Order " + id + " out for delivery",
                        (order.getDeliveryPartnerName() != null ? order.getDeliveryPartnerName() : "A rider")
                                + " is on the way with your order. Your delivery code is " + order.getDeliveryCode()
                                + ". Share it only when you have your order.", link);
                if (order.getRiderUsername() != null && !order.getRiderUsername().isBlank()) {
                    String when = DeliverySlots.label(order.getDeliverySlotStart(), order.getDeliverySlotEnd());
                    users.notify(order.getRiderUsername(), "ORDER", "New delivery assigned: " + id,
                            "Deliver to: " + (order.getShippingAddr() != null ? order.getShippingAddr() : "Customer address")
                                    + (when == null ? "" : ". Delivery time: " + when), "/rider");
                }
            }
            case DELIVERED -> users.notify(order.getUsername(), "ORDER", "Order " + id + " delivered",
                    "Enjoy your order! You can rate your experience anytime.", link);
            default -> { }
        }
    }

    private OrderDetail withItems(OrderDetail order) {
        order.setItems(cartItemRepository.findByOrderId(order.getOrderId()));
        return order;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
