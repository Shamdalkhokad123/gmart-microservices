package com.gmart.service;

import com.gmart.client.OrderEmail;
import com.gmart.client.PaymentClient;
import com.gmart.client.UserClient;
import com.gmart.entity.CartItem;
import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderRefund;
import com.gmart.entity.OrderRefund.Kind;
import com.gmart.entity.OrderRefund.Method;
import com.gmart.entity.OrderRefund.Status;
import com.gmart.entity.OrderRefundItem;
import com.gmart.entity.OrderStatus;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderComplaintRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.repository.OrderRefundRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Refunds single items of a delivered order, and the difference when the store changes an order while packing.
 * For delivered orders: The customer gets back what those items cost after
 * their share of the coupon; delivery and handling fees are kept.
 * <p>
 * A refund is saved as PENDING first, then sent to Razorpay, then marked DONE. If anything fails in
 * between, a scheduled job tries again with the same key, so the customer is paid exactly once.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    /** Razorpay's smallest refund and transfer reversal. */
    private static final BigDecimal MIN_ONLINE = BigDecimal.ONE;
    private static final int ALERT_AFTER_ATTEMPTS = 5;

    public record Line(Integer cartItemId, Integer quantity) {
    }

    public record RefundRequest(String requestId, List<Line> items, String reason, Long complaintId) {
    }

    public record RefundItemView(String productName, String unit, int quantity, BigDecimal amount) {
    }

    /** The last three fields are for the store only (null for customers). */
    public record RefundView(Long id, OrderRefund.Kind kind, BigDecimal amount, Method method, Status status, String reason, Date createdAt,
                             Date completedAt, List<RefundItemView> items, String refundedBy, Boolean reversalPending,
                             String lastError) {
    }

    public record RefundableLine(Integer cartItemId, String productName, String unit, BigDecimal price, int quantity,
                                 int refundedQuantity) {
    }

    /** {@code canRefund}: this user may refund this order now. */
    public record Summary(Integer orderId, Method method, boolean canRefund, BigDecimal refunded,
                          List<RefundableLine> lines, List<RefundView> refunds) {
    }

    private record Calculation(BigDecimal amount, BigDecimal storeReversal, List<OrderRefundItem> items) {
    }

    private final OrderDetailRepository orders;
    private final CartItemRepository cartItems;
    private final OrderRefundRepository refunds;
    private final OrderComplaintRepository complaints;
    private final PaymentClient payments;
    private final TransactionTemplate tx;
    private UserClient userClient;

    public RefundService(OrderDetailRepository orders, CartItemRepository cartItems, OrderRefundRepository refunds,
                         OrderComplaintRepository complaints, PaymentClient payments,
                         PlatformTransactionManager transactionManager, MeterRegistry meters) {
        this.orders = orders;
        this.cartItems = cartItems;
        this.refunds = refunds;
        this.complaints = complaints;
        this.payments = payments;
        this.tx = new TransactionTemplate(transactionManager);
        Gauge.builder("gmart.item_refunds.open", refunds, r -> r.countByNextAttemptAtNotNull())
                .description("Item refunds not yet confirmed by Razorpay")
                .register(meters);
    }

    @Autowired(required = false)
    void setUserClient(UserClient userClient) {
        this.userClient = userClient;
    }

    /** What was refunded and what still can be. For the customer and the store's team. */
    public Summary summary(CurrentUser me, Integer orderId) {
        OrderDetail order = orders.findById(orderId).orElseThrow(() -> new BusinessException("Order not found", 404));
        boolean team = me.canManage(order.getStoreId());
        if (!team && !me.username().equals(order.getUsername())) {
            throw new BusinessException("Order not found", 404);
        }
        List<OrderRefund> done = refunds.findByOrderIdOrderByIdAsc(orderId).stream().filter(r -> r.getKind() != Kind.CANCELLED).toList();
        Map<Integer, Integer> refunded = refundedQuantities(ofKind(done, Kind.DELIVERED));
        List<RefundableLine> lines = cartItems.findByOrderId(orderId).stream()
                .map(i -> new RefundableLine(i.getCartItemId(), i.getProductName(), i.getUnit(), i.getPrice(), i.getQuantity(),
                        refunded.getOrDefault(i.getCartItemId(), 0))).toList();
        return new Summary(orderId, method(order), me.canOwn(order.getStoreId()) && notRefundable(order) == null,
                nz(order.getRefundedAmount()), lines, done.stream().map(r -> view(r, team)).toList());
    }

    /** The amount a refund would come to, without making it. */
    public BigDecimal preview(CurrentUser me, Integer orderId, RefundRequest request) {
        OrderDetail order = refundableOrder(me, orderId);
        return calculate(order, request).amount();
    }

    /** Only the store's owner or the super admin. Sending the same requestId again returns the first refund. */
    public RefundView refund(CurrentUser me, Integer orderId, RefundRequest request) {
        if (request == null || request.requestId() == null || !request.requestId().matches("[A-Za-z0-9_-]{10,64}")) {
            throw new BusinessException("Please reload the page and try again");
        }
        Long id = tx.execute(status -> {
            // Two refunds of the same order wait for each other, so items can't be refunded twice
            orders.lockForUpdate(orderId);
            OrderDetail order = refundableOrder(me, orderId);
            OrderRefund same = refunds.findByRequestId(request.requestId()).orElse(null);
            if (same != null) {
                if (!orderId.equals(same.getOrderId())) throw new BusinessException("Please reload the page and try again");
                return same.getId();
            }
            if (request.complaintId() != null && complaints.findById(request.complaintId())
                    .filter(c -> orderId.equals(c.getOrderId())).isEmpty()) {
                throw new BusinessException("This complaint is for another order");
            }
            Calculation c = calculate(order, request);
            OrderRefund r = new OrderRefund();
            r.setOrderId(orderId);
            r.setStoreId(order.getStoreId());
            r.setComplaintId(request.complaintId());
            r.setRequestId(request.requestId());
            r.setRefundKey(UUID.randomUUID().toString());
            r.setMethod(method(order));
            r.setStatus(Status.PENDING);
            r.setAmount(c.amount());
            r.setStoreReversal(c.storeReversal());
            r.setReversalPending(c.storeReversal().signum() > 0);
            r.setReason(clean(request.reason()));
            r.setRefundedBy(me.username());
            // If this instance dies before it finishes, the scheduled job takes over after this time
            r.setNextAttemptAt(new Date(System.currentTimeMillis() + 120_000));
            r.setItems(new ArrayList<>(c.items()));
            return refunds.save(r).getId();
        });
        return view(process(id), true);
    }

    /**
     * Records the refund for an item changed while packing. Call it under the order lock, before the bill is
     * changed; then call {@link #finish} after the commit. {@code newNet}: what the customer pays for the items now.
     */
    Long savePackingRefund(OrderDetail order, CartItem line, int quantity, BigDecimal amount, BigDecimal newNet, String by) {
        OrderRefund r = partOf(order, Kind.PACKING, amount, unsoldShare(order, newNet), by);
        r.setReason("Not available");
        r.setItems(new ArrayList<>(List.of(new OrderRefundItem(line, quantity, amount))));
        return refunds.save(r).getId();
    }

    OrderRefund finish(Long id) {
        return process(id);
    }

    /**
     * Refunds what is left of an online order that was changed while packing and is now cancelled, and returns the
     * Razorpay refund id. Call it under the order lock. Throws if the customer can't be refunded.
     */
    String refundRest(OrderDetail order, String by) {
        BigDecimal amount = order.getTotalAmount();
        OrderRefund r = partOf(order, Kind.CANCELLED, amount, unsoldShare(order, BigDecimal.ZERO), by);
        r.setRefundKey("cancel-" + order.getRazorpayPaymentId()); // the same if the cancellation has to be repeated
        PaymentClient.PartRefund result = payments.refundPart(order.getRazorpayPaymentId(), OrderService.toPaise(amount),
                OrderService.toPaise(r.getStoreReversal()), r.getRefundKey());
        if (result.reversalPending()) {
            // The customer is paid; the scheduled job goes on trying to take back the store's share
            r.setStatus(Status.DONE);
            r.setCompletedAt(new Date());
            r.setRazorpayRefundId(result.refundId());
            refunds.save(r);
        }
        return result.refundId();
    }

    private OrderRefund partOf(OrderDetail order, Kind kind, BigDecimal amount, BigDecimal storeReversal, String by) {
        OrderRefund r = new OrderRefund();
        r.setKind(kind);
        r.setOrderId(order.getOrderId());
        r.setStoreId(order.getStoreId());
        r.setRequestId(UUID.randomUUID().toString());
        r.setRefundKey(UUID.randomUUID().toString());
        r.setMethod(Method.ONLINE);
        r.setStatus(Status.PENDING);
        r.setAmount(amount);
        r.setStoreReversal(storeReversal);
        r.setReversalPending(storeReversal.signum() > 0);
        r.setRefundedBy(by);
        r.setNextAttemptAt(new Date(System.currentTimeMillis() + 120_000));
        return r;
    }

    /** How much of the store's transfer to take back when the items come to {@code newNet} instead of the current amount. */
    private BigDecimal unsoldShare(OrderDetail order, BigDecimal newNet) {
        List<OrderRefund> previous = ofKind(refunds.findByOrderIdOrderByIdAsc(order.getOrderId()), Kind.PACKING);
        BigDecimal paidAtFirst = EarningsService.itemsNet(order).add(sum(previous, OrderRefund::getAmount));
        BigDecimal share = EarningsService.storeShare(paidAtFirst, order.getCommissionPercent())
                .subtract(EarningsService.storeShare(newNet, order.getCommissionPercent()))
                .subtract(sum(previous, OrderRefund::getStoreReversal));
        return share.compareTo(MIN_ONLINE) < 0 ? BigDecimal.ZERO : share;
    }

    private static List<OrderRefund> ofKind(List<OrderRefund> refunds, Kind kind) {
        return refunds.stream().filter(r -> r.getKind() == kind).toList();
    }

    /** Store owner: try a waiting refund again now. */
    public RefundView retry(CurrentUser me, Integer orderId, Long refundId) {
        OrderRefund r = refunds.findById(refundId).filter(x -> orderId.equals(x.getOrderId()))
                .orElseThrow(() -> new BusinessException("Refund not found", 404));
        me.requireOwner(r.getStoreId());
        return view(process(refundId), true);
    }

    /** Finishes refunds that are waiting (every minute, on one instance at a time). */
    @Scheduled(fixedDelayString = "${gmart.refund.retry-ms:60000}", initialDelay = 20000)
    @SchedulerLock(name = "item-refund-retry", lockAtMostFor = "PT10M")
    public void retryDue() {
        for (OrderRefund r : refunds.findTop50ByNextAttemptAtBeforeOrderByIdAsc(new Date())) {
            try {
                process(r.getId());
            } catch (RuntimeException e) {
                log.error("Could not process refund {}", r.getId(), e);
            }
        }
    }

    /** Safe to repeat: payment-service recognises the refund key, and the result is recorded under the order lock. */
    private OrderRefund process(Long id) {
        OrderRefund r = refunds.findById(id).orElseThrow(() -> new BusinessException("Refund not found", 404));
        if (!r.isOpen()) {
            return r;
        }
        PaymentClient.PartRefund result = null;
        String error = null;
        if (r.getMethod() == Method.ONLINE) {
            try {
                String paymentId = orders.findById(r.getOrderId()).orElseThrow().getRazorpayPaymentId();
                result = payments.refundPart(paymentId, OrderService.toPaise(r.getAmount()),
                        OrderService.toPaise(r.getStoreReversal()), r.getRefundKey());
                if (result.reversalPending()) error = "The store's share has not been taken back yet";
            } catch (RuntimeException e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }
        return record(id, result, error);
    }

    private OrderRefund record(Long id, PaymentClient.PartRefund result, String error) {
        boolean[] justPaid = new boolean[1];
        OrderDetail[] paidOrder = new OrderDetail[1];
        OrderRefund saved = tx.execute(status -> {
            Integer orderId = refunds.findOrderId(id);
            orders.lockForUpdate(orderId);
            OrderDetail order = orders.findById(orderId).orElseThrow();
            OrderRefund r = refunds.findById(id).orElseThrow();
            boolean paid = r.getMethod() == Method.CASH || result != null;
            if (paid && r.getStatus() == Status.PENDING) {
                r.setStatus(Status.DONE);
                r.setCompletedAt(new Date());
                r.setRazorpayRefundId(result == null ? null : result.refundId());
                if (r.getKind() == Kind.DELIVERED) {
                    order.setRefundedAmount(nz(order.getRefundedAmount()).add(r.getAmount()));
                    justPaid[0] = true; // for a change while packing, the customer is told about the change itself
                }
            }
            if (result != null && !result.reversalPending() && r.isReversalPending()) {
                r.setReversalPending(false);
                if (r.getKind() == Kind.DELIVERED) {
                    order.setRefundReversedAmount(nz(order.getRefundReversedAmount()).add(r.getStoreReversal()));
                }
            }
            if (r.isOpen()) {
                r.setAttempts(r.getAttempts() + 1);
                r.setLastError(error == null || error.length() <= 500 ? error : error.substring(0, 500));
                // 2, 4, 8 ... minutes, capped at one hour
                r.setNextAttemptAt(new Date(System.currentTimeMillis() + Math.min(60, 1L << Math.min(r.getAttempts(), 6)) * 60_000L));
                if (r.getAttempts() >= ALERT_AFTER_ATTEMPTS) {
                    log.error("Refund {} of order {} has failed {} times and needs attention: {}", id, orderId, r.getAttempts(), error);
                } else {
                    log.warn("Refund {} of order {} is not finished (attempt {}): {}", id, orderId, r.getAttempts(), error);
                }
            } else {
                r.setNextAttemptAt(null);
                r.setLastError(null);
            }
            orders.save(order);
            paidOrder[0] = order;
            return refunds.save(r);
        });
        if (justPaid[0]) {
            notifyCustomer(paidOrder[0], saved);
        }
        return saved;
    }

    private void notifyCustomer(OrderDetail order, OrderRefund r) {
        if (userClient == null) return;
        userClient.email(OrderEmail.refund(order, r));
        String amount = "₹" + r.getAmount().toPlainString();
        userClient.notify(order.getUsername(), "ORDER", amount + " refunded for order #" + order.getOrderId(),
                r.getMethod() == Method.ONLINE
                        ? "It goes back to your original payment method, usually in 5 to 7 working days."
                        : "The store has recorded that it paid you back. Contact the store if you haven't received it.",
                "/orders/" + order.getOrderId());
    }

    private OrderDetail refundableOrder(CurrentUser me, Integer orderId) {
        OrderDetail order = orders.findById(orderId).orElseThrow(() -> new BusinessException("Order not found", 404));
        me.requireOwner(order.getStoreId());
        String problem = notRefundable(order);
        if (problem != null) {
            throw new BusinessException(problem);
        }
        return order;
    }

    private static String notRefundable(OrderDetail order) {
        if (order.getStatus() != OrderStatus.DELIVERED) return "Items can be refunded once the order is delivered";
        if (!"PAID".equals(order.getPaymentStatus())) return "This order has not been paid";
        return null;
    }

    private Calculation calculate(OrderDetail order, RefundRequest request) {
        Map<Integer, Integer> wanted = new LinkedHashMap<>();
        for (Line l : request == null || request.items() == null ? List.<Line>of() : request.items()) {
            if (l == null || l.cartItemId() == null || l.quantity() == null || l.quantity() < 0 || l.quantity() > 100_000) {
                throw new BusinessException("Choose how many of each item to refund");
            }
            if (l.quantity() > 0) wanted.merge(l.cartItemId(), l.quantity(), Integer::sum);
        }
        if (wanted.isEmpty()) {
            throw new BusinessException("Choose at least one item to refund");
        }
        List<OrderRefund> previous = ofKind(refunds.findByOrderIdOrderByIdAsc(order.getOrderId()), Kind.DELIVERED);
        Map<Integer, Integer> refunded = refundedQuantities(previous);
        BigDecimal allItems = BigDecimal.ZERO, grossSoFar = BigDecimal.ZERO;
        Map<Integer, CartItem> lines = new HashMap<>();
        for (CartItem i : cartItems.findByOrderId(order.getOrderId())) {
            lines.put(i.getCartItemId(), i);
            allItems = allItems.add(times(i.getPrice(), i.getQuantity()));
            grossSoFar = grossSoFar.add(times(i.getPrice(), refunded.getOrDefault(i.getCartItemId(), 0)));
        }
        BigDecimal paidForItems = EarningsService.itemsNet(order);
        BigDecimal before = sum(previous, OrderRefund::getAmount);

        // Work with running totals, so that refunding everything bit by bit gives exactly what was paid
        BigDecimal running = before;
        List<OrderRefundItem> items = new ArrayList<>();
        for (Map.Entry<Integer, Integer> w : wanted.entrySet()) {
            CartItem line = lines.get(w.getKey());
            if (line == null) {
                throw new BusinessException("That item is not part of this order");
            }
            int left = line.getQuantity() - refunded.getOrDefault(w.getKey(), 0);
            if (w.getValue() > left) {
                throw new BusinessException(left <= 0 ? line.getProductName() + " was already refunded"
                        : "Only " + left + " of " + line.getProductName() + " can still be refunded");
            }
            grossSoFar = grossSoFar.add(times(line.getPrice(), w.getValue()));
            BigDecimal upTo = allItems.signum() == 0 ? BigDecimal.ZERO
                    : paidForItems.multiply(grossSoFar).divide(allItems, 2, RoundingMode.HALF_UP);
            items.add(new OrderRefundItem(line, w.getValue(), upTo.subtract(running)));
            running = upTo;
        }
        BigDecimal amount = running.subtract(before);
        if (amount.signum() <= 0) {
            throw new BusinessException("The customer paid nothing for these items");
        }
        if (method(order) == Method.CASH) {
            return new Calculation(amount, BigDecimal.ZERO, items);
        }
        if (amount.compareTo(MIN_ONLINE) < 0) {
            throw new BusinessException("Online refunds must be at least ₹1");
        }
        // The store keeps its share of what's left; the platform gives up its commission on refunded items
        BigDecimal reversal = EarningsService.storeShare(paidForItems, order.getCommissionPercent())
                .subtract(EarningsService.storeShare(paidForItems.subtract(running), order.getCommissionPercent()))
                .subtract(sum(previous, OrderRefund::getStoreReversal));
        return new Calculation(amount, reversal.compareTo(MIN_ONLINE) < 0 ? BigDecimal.ZERO : reversal, items);
    }

    private static Map<Integer, Integer> refundedQuantities(List<OrderRefund> refunds) {
        Map<Integer, Integer> quantities = new HashMap<>();
        refunds.forEach(r -> r.getItems().forEach(i -> quantities.merge(i.getCartItemId(), i.getQuantity(), Integer::sum)));
        return quantities;
    }

    private static Method method(OrderDetail order) {
        return order.getRazorpayPaymentId() != null ? Method.ONLINE : Method.CASH;
    }

    private static RefundView view(OrderRefund r, boolean team) {
        return new RefundView(r.getId(), r.getKind(), r.getAmount(), r.getMethod(), r.getStatus(), r.getReason(), r.getCreatedAt(), r.getCompletedAt(),
                r.getItems().stream().map(i -> new RefundItemView(i.getProductName(), i.getUnit(), i.getQuantity(), i.getAmount())).toList(),
                team ? r.getRefundedBy() : null, team ? r.isReversalPending() : null, team ? r.getLastError() : null);
    }

    private static String clean(String reason) {
        String text = reason == null ? "" : reason.trim();
        return text.isEmpty() ? null : text.length() > 300 ? text.substring(0, 300) : text;
    }

    private static BigDecimal sum(List<OrderRefund> list, java.util.function.Function<OrderRefund, BigDecimal> value) {
        return list.stream().map(value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal times(BigDecimal price, int quantity) {
        return nz(price).multiply(BigDecimal.valueOf(quantity));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
