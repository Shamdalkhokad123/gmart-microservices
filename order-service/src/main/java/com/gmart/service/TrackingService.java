package com.gmart.service;

import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderStatus;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import com.gmart.web.GeoPoint;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

/**
 * Map and live rider tracking. The rider's phone reports its position while an order is
 * out for delivery; the customer's order page polls {@link #tracking}. Positions are only
 * accepted and shown during the delivery, never before or after.
 */
@Service
public class TrackingService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(TrackingService.class);

    /** Wrong codes a rider may enter before only the store can mark the order delivered. */
    static final int MAX_CODE_ATTEMPTS = 5;

    /**
     * What the order page needs to draw the map. Rider fields are null unless out for delivery;
     * {@code deliveryCode} is only ever filled in for the customer who placed the order.
     */
    public record Tracking(Integer orderId, String status, Double storeLat, Double storeLng,
                           Double deliveryLat, Double deliveryLng, String riderName, String riderPhone,
                           Double riderLat, Double riderLng, Date riderLocationAt,
                           Double remainingKm, Integer etaMinutes, String deliveryCode) {
    }

    private final OrderDetailRepository orders;
    private final CartItemRepository items;
    private final OrderStatusService statusService;
    private final double riderSpeedKmh;
    private com.gmart.client.UserClient users;
    private com.gmart.client.StoreClient stores;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setClients(com.gmart.client.UserClient users, com.gmart.client.StoreClient stores) {
        this.users = users;
        this.stores = stores;
    }

    public TrackingService(OrderDetailRepository orders, CartItemRepository items, OrderStatusService statusService,
                           @Value("${gmart.delivery.rider-speed-kmh:18}") double riderSpeedKmh) {
        this.orders = orders;
        this.items = items;
        this.statusService = statusService;
        this.riderSpeedKmh = riderSpeedKmh;
    }

    /** The customer who placed it, the store's team, the super admin, or the assigned rider. */
    public Tracking tracking(CurrentUser me, Integer orderId) {
        OrderDetail o = load(orderId);
        boolean allowed = o.getUsername().equals(me.username()) || me.canManage(o.getStoreId()) || isAssignedRider(me, o);
        if (!allowed) {
            throw new BusinessException("Order not found", 404);
        }
        boolean live = o.getStatus() == OrderStatus.OUT_FOR_DELIVERY;
        Double km = null;
        Integer eta = null;
        if (live && o.getRiderLat() != null && o.getDeliveryLat() != null) {
            km = Math.round(GeoPoint.km(o.getRiderLat(), o.getRiderLng(), o.getDeliveryLat(), o.getDeliveryLng()) * 10) / 10.0;
            eta = (int) Math.max(1, Math.ceil(km / riderSpeedKmh * 60));
        }
        return new Tracking(o.getOrderId(), o.getStatus() == null ? null : o.getStatus().name(),
                o.getStoreLat(), o.getStoreLng(), o.getDeliveryLat(), o.getDeliveryLng(),
                live ? o.getDeliveryPartnerName() : null, live ? o.getDeliveryPartnerPhone() : null,
                live ? o.getRiderLat() : null, live ? o.getRiderLng() : null, live ? o.getRiderLocationAt() : null,
                km, eta, live && o.getUsername().equals(me.username()) ? o.getDeliveryCode() : null);
    }

    /** Rider's phone: current position, only for their own order while it's out for delivery. */
    @Transactional
    public Tracking reportLocation(CurrentUser me, Integer orderId, Double lat, Double lng) {
        OrderDetail o = lockAndLoad(orderId);
        requireAssignedRider(me, o);
        if (o.getStatus() != OrderStatus.OUT_FOR_DELIVERY) {
            throw new BusinessException("This delivery isn't in progress", 409);
        }
        if (lat == null || lng == null) {
            throw new BusinessException("Location is required");
        }
        GeoPoint.validate(lat, lng);
        o.setRiderLat(lat);
        o.setRiderLng(lng);
        o.setRiderLocationAt(new Date());
        orders.save(o);
        return tracking(me, orderId);
    }

    /** Rider's list: deliveries assigned to them, newest first (active ones first). */
    public List<OrderDetail> riderOrders(CurrentUser me) {
        if (!me.isRider()) {
            throw new BusinessException("This is only for riders", 403);
        }
        return orders.findByRiderUsernameOrderByOrderDateDesc(me.username()).stream()
                .sorted((a, b) -> Boolean.compare(b.getStatus() == OrderStatus.OUT_FOR_DELIVERY, a.getStatus() == OrderStatus.OUT_FOR_DELIVERY))
                .limit(30)
                .peek(o -> o.setItems(items.findByOrderId(o.getOrderId())))
                .toList();
    }

    /** One page of the rider's finished deliveries, with today's totals (India time). */
    public record RiderHistory(com.gmart.dto.PageResponse<OrderDetail> page, int deliveredToday, java.math.BigDecimal cashToday) {
    }

    public RiderHistory riderHistory(CurrentUser me, int page, int size) {
        if (!me.isRider()) {
            throw new BusinessException("This is only for riders", 403);
        }
        var p = orders.riderHistory(me.username(), org.springframework.data.domain.PageRequest.of(
                com.gmart.dto.PageResponse.clampPage(page), com.gmart.dto.PageResponse.clampSize(size)));
        java.time.ZoneId india = java.time.ZoneId.of("Asia/Kolkata");
        List<OrderDetail> today = orders.riderDeliveredSince(me.username(),
                Date.from(java.time.LocalDate.now(india).atStartOfDay(india).toInstant()));
        java.math.BigDecimal cash = today.stream().filter(o -> "cod".equalsIgnoreCase(o.getTrans()))
                .map(OrderDetail::getTotalAmount).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        return new RiderHistory(com.gmart.dto.PageResponse.of(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements()),
                today.size(), cash);
    }

    /** Rider hands the order over with the customer's code. Location sharing ends with it. */
    @Transactional(noRollbackFor = WrongDeliveryCodeException.class)
    public OrderDetail riderDelivered(CurrentUser me, Integer orderId, String code) {
        OrderDetail o = lockAndLoad(orderId);
        requireAssignedRider(me, o);
        if (o.isDeliveryCodeRequired()) {
            checkCode(o, code);
            o.setDeliveredWithCode(true);
        }
        o.setDeliveryFailedReason(null);
        o.setDeliveryFailedAt(null);
        orders.save(o);
        return statusService.advance(null, orderId, OrderStatus.DELIVERED, null, null);
    }

    /** Four digits are easy to guess, so only a few tries are allowed. */
    private void checkCode(OrderDetail o, String code) {
        String locked = "Too many wrong codes. Ask the store to mark order #" + o.getOrderId() + " delivered.";
        if (o.getDeliveryCodeAttempts() >= MAX_CODE_ATTEMPTS) {
            throw new BusinessException(locked, 409);
        }
        if (code == null || !code.trim().matches("[0-9]{4}")) {
            throw new BusinessException("Enter the customer's 4-digit delivery code");
        }
        if (!code.trim().equals(o.getDeliveryCode())) {
            o.setDeliveryCodeAttempts(o.getDeliveryCodeAttempts() + 1);
            orders.save(o);
            int left = MAX_CODE_ATTEMPTS - o.getDeliveryCodeAttempts();
            throw left == 0 ? new WrongDeliveryCodeException(locked, 409)
                    : new WrongDeliveryCodeException("That code isn't right. " + left + (left == 1 ? " try" : " tries") + " left.", 400);
        }
    }

    /** Rider reports a failed delivery attempt with a structured reason . The order stays out for
     *  delivery until the store sends it out again or cancels it; the store owner and the customer are told. */
    @Transactional
    public OrderDetail reportFailedDelivery(CurrentUser me, Integer orderId, String reason) {
        OrderDetail o = lockAndLoad(orderId);
        if (!isAssignedRider(me, o) && !me.canManage(o.getStoreId())) {
            throw new BusinessException("This delivery isn't assigned to you", 403);
        }
        if (o.getStatus() != OrderStatus.OUT_FOR_DELIVERY) {
            throw new BusinessException("Only orders out for delivery can be marked as delivery failed", 409);
        }
        String clean = reason == null ? "" : reason.trim();
        if (clean.isEmpty()) {
            throw new BusinessException("Please choose a reason for the failed delivery", 400);
        }
        boolean firstReport = o.getDeliveryFailedAt() == null;
        o.setDeliveryFailedReason(clean.length() > 200 ? clean.substring(0, 200) : clean);
        o.setDeliveryFailedAt(new Date());
        o.setRiderLat(null);
        o.setRiderLng(null);
        o.setRiderLocationAt(null);
        OrderDetail saved = orders.save(o);
        if (firstReport) {
            notifyFailedDelivery(saved);
        }
        return saved;
    }

    /** Best effort: a notification problem must not lose the rider's report. */
    private void notifyFailedDelivery(OrderDetail o) {
        if (users == null) return;
        String id = "#" + o.getOrderId();
        users.notify(o.getUsername(), "ORDER", "We couldn't deliver order " + id,
                "The store will send it out again or cancel it. If your phone number or address needs a correction, please contact the store.",
                "/orders/" + o.getOrderId());
        try {
            String owner = stores == null || o.getStoreId() == null ? null : stores.get(o.getStoreId()).ownerUsername();
            users.notify(owner, "ORDER", "Delivery failed: order " + id,
                    o.getDeliveryFailedReason() + ". Send it out again or cancel it.", "/store/orders");
        } catch (RuntimeException e) {
            log.warn("Could not notify the store about the failed delivery of order {}: {}", o.getOrderId(), e.getMessage());
        }
    }

    private OrderDetail lockAndLoad(Integer orderId) {
        orders.lockForUpdate(orderId);
        return load(orderId);
    }

    private OrderDetail load(Integer orderId) {
        return orders.findById(orderId).orElseThrow(() -> new BusinessException("Order not found", 404));
    }

    private static boolean isAssignedRider(CurrentUser me, OrderDetail o) {
        return me.isRider() && me.username().equals(o.getRiderUsername());
    }

    private static void requireAssignedRider(CurrentUser me, OrderDetail o) {
        if (!isAssignedRider(me, o)) {
            throw new BusinessException("This delivery isn't assigned to you", 403);
        }
    }
}
