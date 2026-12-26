package com.gmart.service;

import com.gmart.web.BusinessException;
import com.gmart.client.CatalogClient;
import com.gmart.client.CatalogClient.ProductInfo;
import com.gmart.client.CatalogClient.StockLine;
import com.gmart.client.OrderEmail;
import com.gmart.client.PaymentClient;
import com.gmart.dto.BillDetails;
import com.gmart.dto.CheckoutRequest;
import com.gmart.dto.PageResponse;
import com.gmart.entity.CartItem;
import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderStatus;
import com.gmart.messaging.OrderEvents;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderDetailRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Orders. Stock lives in catalog-service, so checkout is: reserve stock there,
 * then save the order here; if saving fails the stock is released again.
 */
@Service
public class OrderService {


    /** A verified, captured Razorpay payment that an order is being created for. */
    public record OnlinePayment(String razorpayOrderId, String razorpayPaymentId, long amountPaise) {
    }

    private final OrderDetailRepository orderDetailRepository;
    private final CartItemRepository cartItemRepository;
    private final PricingService pricingService;
    private final ApplicationEventPublisher eventPublisher;
    private final CatalogClient catalog;
    private final PaymentClient payments;
    private com.gmart.client.UserClient userClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setUserClient(com.gmart.client.UserClient userClient) {
        this.userClient = userClient;
    }
    private SlotCapacityService slotCapacity;

    @org.springframework.beans.factory.annotation.Autowired
    void setSlotCapacity(SlotCapacityService slotCapacity) {
        this.slotCapacity = slotCapacity;
    }

    private RefundService refunds;
    private com.gmart.repository.ItemChangeRepository itemChanges;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setItemChanges(RefundService refunds, com.gmart.repository.ItemChangeRepository itemChanges) {
        this.refunds = refunds;
        this.itemChanges = itemChanges;
    }
    private final TransactionTemplate tx;
    private final int promisedMinutes;
    private final StockReleaseService stockReleases;
    private final io.micrometer.core.instrument.MeterRegistry meters;
    private final com.gmart.client.StoreClient storeClient;

    public OrderService(OrderDetailRepository orderDetailRepository, CartItemRepository cartItemRepository,
                        PricingService pricingService, ApplicationEventPublisher eventPublisher,
                        CatalogClient catalog, PaymentClient payments, PlatformTransactionManager transactionManager,
                        StockReleaseService stockReleases, io.micrometer.core.instrument.MeterRegistry meters,
                        com.gmart.client.StoreClient storeClient,
                        @Value("${gmart.delivery.promised-minutes:30}") int promisedMinutes) {
        this.promisedMinutes = promisedMinutes;
        this.stockReleases = stockReleases;
        this.meters = meters;
        this.storeClient = storeClient;
        this.orderDetailRepository = orderDetailRepository;
        this.cartItemRepository = cartItemRepository;
        this.pricingService = pricingService;
        this.eventPublisher = eventPublisher;
        this.catalog = catalog;
        this.payments = payments;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Delivery time promised to customers (gmart.delivery.promised-minutes). */
    public int getPromisedMinutes() {
        return promisedMinutes;
    }

    /** Rupees to paise, exactly (Razorpay works in paise). */
    public static long toPaise(java.math.BigDecimal rupees) {
        return rupees.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    /**
     * Price the cart exactly as checkout would, without reserving stock. Used to decide how much to charge online,
     * so it also keeps a place in the delivery slot while the customer pays.
     */
    public BillDetails quote(String username, String couponCode, Instant slotStart) {
        List<CartItem> cart = loadCart(username);
        com.gmart.client.StoreClient.StoreInfo store = storeClient.requireAcceptingOrders(cartStore(cart), slotStart != null);
        DeliverySlots.Slot slot = chooseSlot(store, slotStart, false);
        Map<Integer, ProductInfo> products = byId(catalog.products(cart.stream().map(CartItem::getProductId).toList()));
        for (CartItem item : cart) {
            ProductInfo p = products.get(item.getProductId());
            if (p == null) {
                throw new BusinessException(item.getProductName() + " is no longer available");
            }
            int stock = p.stock() == null ? Integer.MAX_VALUE : p.stock();
            if (stock < item.getQuantity()) {
                throw new BusinessException(stock <= 0
                        ? p.productName() + " just went out of stock"
                        : "Only " + stock + " of " + p.productName() + " left");
            }
            applyCurrentPrice(item, p);
        }
        BillDetails bill = priceCart(cart, couponCode, username);
        bill.setStoreId(cartStore(cart));
        slotCapacity.hold(store, slot, username);
        return bill;
    }

    public List<DeliverySlots.Offer> deliverySlots(Integer storeId, String username) {
        com.gmart.client.StoreClient.StoreInfo store = storeClient.get(storeId);
        return slotCapacity.offers(store,
                DeliverySlots.available(store.openingTime(), store.closingTime(), Instant.now(), promisedMinutes), username);
    }

    /** Null when the customer wants the order as soon as possible. */
    private DeliverySlots.Slot chooseSlot(com.gmart.client.StoreClient.StoreInfo store, Instant start, boolean paid) {
        if (start == null) return null;
        return paid ? DeliverySlots.paid(start, Instant.now(), promisedMinutes)
                : DeliverySlots.choose(store.openingTime(), store.closingTime(), start, Instant.now(), promisedMinutes);
    }

    /** Cash on delivery checkout. */
    public OrderDetail checkout(String username, CheckoutRequest request) {
        return checkout(username, request, null);
    }

    /**
     * Creates the order. When {@code payment} is given, the server-side total must
     * match what was actually paid. Safe to repeat for the same payment.
     */
    public OrderDetail checkout(String username, CheckoutRequest request, OnlinePayment payment) {
        if (payment != null) {
            var existing = orderDetailRepository.findByRazorpayOrderId(payment.razorpayOrderId());
            if (existing.isPresent()) {
                return withItems(existing.get());
            }
        }
        List<CartItem> cart = loadCart(username);
        com.gmart.client.StoreClient.StoreInfo store = storeClient.requireAcceptingOrders(cartStore(cart), request.getDeliverySlotStart() != null);
        DeliverySlots.Slot slot = chooseSlot(store, request.getDeliverySlotStart(), payment != null);
        List<StockLine> lines = toLines(cart);
        slotCapacity.prepare(store);

        // 1. Reserve stock in catalog-service (fails the whole checkout if anything ran out)
        Map<Integer, ProductInfo> reserved = byId(catalog.reserve(lines));

        // 2. Save the order here; on any failure, give the stock back
        try {
            return tx.execute(status -> {
                slotCapacity.take(store, slot, username, payment != null);
                return placeOrder(username, request, payment, cart, reserved, store, slot);
            });
        } catch (RuntimeException e) {
            // Give the reserved stock back (saved first, so it is retried if catalog is down)
            stockReleases.sendNow(stockReleases.enqueue(null, lines));
            throw e;
        }
    }

    private OrderDetail placeOrder(String username, CheckoutRequest request, OnlinePayment payment,
                                   List<CartItem> cartItems, Map<Integer, ProductInfo> reserved,
                                   com.gmart.client.StoreClient.StoreInfo store, DeliverySlots.Slot slot) {
        for (CartItem item : cartItems) {
            applyCurrentPrice(item, reserved.get(item.getProductId())); // charge the current price
        }

        // Price it on the server (never trust client totals)
        BillDetails bill = priceCart(cartItems, request.getCouponCode(), username);
        if (payment != null && toPaise(bill.getToPay()) != payment.amountPaise()) {
            throw new BusinessException("Your cart changed after the payment was started");
        }

        Date now = new Date();
        OrderDetail order = new OrderDetail();
        order.setUsername(username);
        order.setStoreId(store.id());
        order.setStoreName(store.name());
        order.setCommissionPercent(store.commissionPercent());
        com.gmart.web.GeoPoint.validate(request.getDeliveryLat(), request.getDeliveryLng());
        checkDeliveryRadius(store, request.getDeliveryLat(), request.getDeliveryLng());
        order.setStoreLat(store.latitude());
        order.setStoreLng(store.longitude());
        order.setDeliveryLat(request.getDeliveryLat());
        order.setDeliveryLng(request.getDeliveryLng());
        order.setOrderDate(now);
        order.setShippingAddr(request.getShippingAddr());
        order.setTrans(request.getTrans());
        if (payment != null) {
            order.setPaymentStatus("PAID");
            order.setRazorpayOrderId(payment.razorpayOrderId());
            order.setRazorpayPaymentId(payment.razorpayPaymentId());
        } else {
            order.setPaymentStatus("PENDING");
        }
        order.setItemTotal(bill.getItemTotal());
        order.setMrpTotal(bill.getMrpTotal());
        order.setDeliveryFee(bill.getDeliveryFee());
        order.setHandlingFee(bill.getHandlingFee());
        order.setDiscount(bill.getCouponDiscount());
        order.setCouponCode(bill.getCouponCode());
        order.setTotalAmount(bill.getToPay());
        order.setCartItemId(cartItems.get(0).getCartItemId());
        order.setItemsSummary(summary(cartItems));
        order.setStatus(OrderStatus.PLACED);
        if (slot == null) {
            order.setEstimatedDeliveryAt(new Date(now.getTime() + promisedMinutes * 60_000L));
        } else {
            order.setDeliverySlotStart(Date.from(slot.start()));
            order.setDeliverySlotEnd(Date.from(slot.end()));
            order.setEstimatedDeliveryAt(Date.from(slot.end()));
        }
        OrderDetail saved = orderDetailRepository.save(order);
        if (bill.isCouponApplied() && bill.getCouponCode() != null) {
            pricingService.recordCouponUse(bill.getCouponCode());
        }

        // Move cart lines onto the order
        for (CartItem item : cartItems) {
            item.setPaymentStatus("P");
            item.setOrderId(saved.getOrderId());
        }
        saved.setItems(cartItemRepository.saveAll(cartItems));

        // Sent to Kafka after commit; the store confirms it from there
        eventPublisher.publishEvent(OrderEvents.placed(saved));
        meters.counter("gmart.orders.placed", "payment", String.valueOf(request.getTrans())).increment();
        if (userClient != null) {
            String when = DeliverySlots.label(saved.getDeliverySlotStart(), saved.getDeliverySlotEnd());
            userClient.notifyQuietly(saved.getUsername(), "ORDER",
                    "Order #" + saved.getOrderId() + " placed",
                    "We've sent your order to " + (saved.getStoreName() != null ? saved.getStoreName() : "the store") + "."
                            + (when == null ? "" : " Delivery: " + when + "."),
                    "/orders/" + saved.getOrderId());
            userClient.email(OrderEmail.of(OrderEmail.Event.PLACED, saved, false));
            userClient.notifyStore(saved.getStoreId(), "New order #" + saved.getOrderId() + ": ₹" + saved.getTotalAmount().stripTrailingZeros().toPlainString(),
                    (when == null ? "" : "For " + when + ". ") + saved.getItemsSummary());
        }
        return saved;
    }

    /** Enforces the store's optional delivery radius when both store and delivery coordinates exist. */
    static void checkDeliveryRadius(com.gmart.client.StoreClient.StoreInfo store, Double delLat, Double delLng) {
        if (store == null || store.deliveryRadiusKm() == null
                || store.latitude() == null || store.longitude() == null
                || delLat == null || delLng == null) {
            return;
        }
        double dist = haversineKm(store.latitude(), store.longitude(), delLat, delLng);
        if (dist > store.deliveryRadiusKm()) {
            throw new BusinessException(String.format(java.util.Locale.US,
                    "Sorry, %s delivers within %.1f km. Your address is %.1f km away.",
                    store.name(), store.deliveryRadiusKm(), dist), 400);
        }
    }

    static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** Any order (internal use, e.g. payment-service). */
    public OrderDetail getOrder(Integer orderId) {
        return withItems(orderDetailRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException("Order not found", 404)));
    }

    /** The customer who placed it, its store's owner/staff, or the super admin. Others get "not found". */
    public OrderDetail getOrderFor(com.gmart.security.CurrentUser me, Integer orderId) {
        OrderDetail order = getOrder(orderId);
        if (!order.getUsername().equals(me.username()) && !me.canManage(order.getStoreId())) {
            throw new BusinessException("Order not found", 404);
        }
        return order;
    }

    /** Store console: the store's orders (owner/staff: their store; super admin: any store). */
    public List<OrderDetail> getOrdersForStore(com.gmart.security.CurrentUser me, Integer storeId) {
        Integer store = me.isSuperAdmin() ? storeId : me.requireStore();
        if (store == null) {
            throw new BusinessException("Choose a store");
        }
        me.requireManage(store);
        return orderDetailRepository.findByStoreIdOrderByOrderDateDesc(store);
    }

    /**
     * Cancel (and refund if paid online): the customer who placed it, the store's owner, or the
     * super admin. Staff can't cancel or refund.
     */
    public OrderDetail cancelOrder(Integer orderId, com.gmart.security.CurrentUser me) {
        return cancelOrder(orderId, me, true);
    }

    /**
     * As above. After a failed delivery the store owner (or super admin) can cancel too; {@code restock} = false
     * then keeps damaged or spoiled items out of stock. It is ignored for orders that never left the store.
     */
    public OrderDetail cancelOrder(Integer orderId, com.gmart.security.CurrentUser me, boolean restock) {
        boolean[] byStore = new boolean[1];
        Long[] releaseId = new Long[1];
        OrderDetail cancelled = tx.execute(status -> {
            orderDetailRepository.lockForUpdate(orderId);
            OrderDetail order = getOrder(orderId);
            boolean customer = order.getUsername().equals(me.username());
            if (!customer && !me.canOwn(order.getStoreId())) {
                throw new BusinessException(me.isStaff() && me.worksFor(order.getStoreId())
                        ? "Only the store owner can cancel orders" : "Order not found", me.isStaff() ? 403 : 404);
            }
            boolean failedDelivery = OrderStatusService.isDeliveryFailed(order) && me.canOwn(order.getStoreId());
            if (order.getStatus() == null || !(order.getStatus().isCancellable() || failedDelivery)) {
                throw new BusinessException("This order can no longer be cancelled");
            }
            byStore[0] = !customer;
            order.setStatus(OrderStatus.CANCELLED);
            order.setCancelledAt(new Date());
            // If payment-service can't refund, the exception rolls the cancellation back
            if ("PAID".equals(order.getPaymentStatus()) && order.getRazorpayPaymentId() != null) {
                // If items were changed while packing, part of the payment has gone back already
                order.setRazorpayRefundId(order.getItemsChangedAt() != null ? refunds.refundRest(order, me.username())
                        : payments.refund(order.getRazorpayPaymentId(), toPaise(order.getTotalAmount())));
                order.setPaymentStatus("REFUNDED");
            }
            orderDetailRepository.save(order);
            // Stock to give back is recorded in the same transaction as the cancellation
            if (restock || !failedDelivery) {
                releaseId[0] = stockReleases.enqueue(order.getOrderId(), toLines(order.getItems()));
            }
            eventPublisher.publishEvent(OrderEvents.status(order));
            return order;
        });
        stockReleases.sendNow(releaseId[0]);
        meters.counter("gmart.orders.cancelled", "refunded", String.valueOf("REFUNDED".equals(cancelled.getPaymentStatus()))).increment();
        notifyCancelled(cancelled, byStore[0]);
        return cancelled;
    }

    private void notifyCancelled(OrderDetail order, boolean byStore) {
        if (userClient == null) return;
        userClient.email(OrderEmail.of(OrderEmail.Event.CANCELLED, order, byStore));
        String id = "#" + order.getOrderId();
        if (byStore) {
            userClient.notify(order.getUsername(), "ORDER", "Order " + id + " was cancelled by the store",
                    "REFUNDED".equals(order.getPaymentStatus())
                            ? "Your payment is being refunded to the original payment method."
                            : "You don't have to pay anything for this order.", "/orders/" + order.getOrderId());
        } else {
            userClient.notifyStore(order.getStoreId(), "Order " + id + " cancelled by the customer", "Please don't pack or send it.");
        }
        if (order.getRiderUsername() != null) {
            userClient.notify(order.getRiderUsername(), "ORDER", "Order " + id + " cancelled",
                    "Please bring the items back to the store.", "/rider");
        }
    }

    public List<OrderDetail> getOrdersForUser(String username) {
        return orderDetailRepository.findByUsernameOrderByOrderDateDesc(username);
    }

    public List<OrderDetail> getAllOrders() {
        return orderDetailRepository.findAllByOrderByOrderDateDesc();
    }

    public PageResponse<OrderDetail> getOrdersForUserPaged(String username, int page, int size) {
        Page<OrderDetail> p = orderDetailRepository.findByUsernameOrderByOrderDateDesc(
                username, PageRequest.of(PageResponse.clampPage(page), PageResponse.clampSize(size)));
        return PageResponse.of(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements());
    }

    public PageResponse<OrderDetail> searchOrdersPaged(Integer storeId, OrderStatus status, String payment,
                                                       String search, int page, int size) {
        String pay = (payment == null || payment.isBlank() || "all".equalsIgnoreCase(payment))
                ? null : payment.trim().toLowerCase();
        String q = (search == null || search.isBlank()) ? null : search.trim();
        Page<OrderDetail> p = orderDetailRepository.searchPaged(
                storeId, status, pay, q, PageRequest.of(PageResponse.clampPage(page), PageResponse.clampSize(size)));
        return PageResponse.of(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements());
    }

    public PageResponse<OrderDetail> getOrdersForStorePaged(com.gmart.security.CurrentUser me, Integer storeId,
                                                            OrderStatus status, String payment, String search,
                                                            int page, int size) {
        Integer store = me.isSuperAdmin() ? storeId : me.requireStore();
        if (store == null) {
            throw new BusinessException("Choose a store");
        }
        me.requireManage(store);
        return searchOrdersPaged(store, status, payment, search, page, size);
    }

    // --- helpers ---

    static String summary(List<CartItem> items) {
        String s = items.stream().map(i -> i.getProductName() + " x" + i.getQuantity()).collect(Collectors.joining(", "));
        return s.length() > 1990 ? s.substring(0, 1990) + "…" : s;
    }

    /** The cart's store (carts hold one store's products). */
    private static Integer cartStore(List<CartItem> cart) {
        return cart.isEmpty() ? null : cart.get(0).getStoreId();
    }

    private List<CartItem> loadCart(String username) {
        List<CartItem> cartItems = cartItemRepository.findByUserNameAndPaymentStatus(username, "NP");
        if (cartItems.isEmpty()) {
            throw new BusinessException("Your cart is empty");
        }
        return cartItems;
    }

    private BillDetails priceCart(List<CartItem> cartItems, String couponCode, String username) {
        BillDetails bill = pricingService.calculate(cartItems, couponCode, username);
        if (couponCode != null && !couponCode.isBlank() && !bill.isCouponApplied()) {
            throw new BusinessException(bill.getCouponMessage());
        }
        return bill;
    }

    private OrderDetail withItems(OrderDetail order) {
        order.setItems(cartItemRepository.findByOrderId(order.getOrderId()));
        if (order.getItemsChangedAt() != null) {
            order.setChanges(itemChanges.findByOrderIdOrderByIdAsc(order.getOrderId()));
        }
        return order;
    }

    private static void applyCurrentPrice(CartItem item, ProductInfo p) {
        if (p == null) return;
        item.setPrice(p.price());
        item.setMrp(p.mrp());
    }

    private static List<StockLine> toLines(List<CartItem> items) {
        return items.stream().map(i -> new StockLine(i.getProductId(), i.getProductName(), i.getQuantity())).toList();
    }

    private static Map<Integer, ProductInfo> byId(List<ProductInfo> products) {
        return products == null ? Map.of()
                : products.stream().collect(Collectors.toMap(ProductInfo::productId, Function.identity(), (a, b) -> a));
    }
}
