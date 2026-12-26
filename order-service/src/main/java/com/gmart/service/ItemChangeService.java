package com.gmart.service;

import com.gmart.client.CatalogClient;
import com.gmart.client.CatalogClient.ProductInfo;
import com.gmart.client.CatalogClient.StockLine;
import com.gmart.client.OrderEmail;
import com.gmart.client.UserClient;
import com.gmart.entity.CartItem;
import com.gmart.entity.ItemChange;
import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderRefund;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.ItemChangeRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Date;
import java.util.List;

/**
 * While packing, the store finds that an item isn't there: it takes it off the order or sends something else.
 * <p>
 * The order's lines and bill are changed in place, so everything that reads them (cash to collect, earnings,
 * later refunds, the invoice) is right without knowing about the change. The customer never pays more than before:
 * a dearer replacement is charged at the old item's price, and the fees stay as they were. If the order was paid
 * online, the difference is refunded through {@link RefundService}, which keeps trying until it succeeds.
 */
@Service
public class ItemChangeService {

    private static final Logger log = LoggerFactory.getLogger(ItemChangeService.class);
    private static final int MAX_QUANTITY = 100;
    /** Razorpay can't take or refund less than this. */
    private static final BigDecimal MIN_ONLINE = BigDecimal.ONE;

    /**
     * {@code quantity} of this line isn't available. With {@code newProductId}, {@code newQuantity} of that product
     * is sent instead. {@code soldOut}: also show the missing product as out of stock in the shop.
     */
    public record ChangeRequest(String requestId, Integer cartItemId, Integer quantity, Integer newProductId,
                                Integer newQuantity, Boolean soldOut) {
    }

    /** {@code saved}: how much less the customer pays. {@code newPrice}: what they pay per unit of the replacement. */
    public record Preview(BigDecimal saved, BigDecimal newTotal, BigDecimal newPrice, boolean online) {
    }

    /** {@code soldOutFailed}: the order was changed, but the product still shows as in stock in the shop. */
    public record Result(OrderDetail order, BigDecimal saved, boolean refundPending, boolean soldOutFailed) {
    }

    private record Bill(BigDecimal itemTotal, BigDecimal itemsNet, BigDecimal saved, BigDecimal total, BigDecimal newPrice) {
    }

    private record Saved(Long changeId, Long refundId, boolean repeated) {
    }

    private final OrderDetailRepository orders;
    private final CartItemRepository cartItems;
    private final ItemChangeRepository changes;
    private final RefundService refunds;
    private final CatalogClient catalog;
    private final StockReleaseService stockReleases;
    private final TransactionTemplate tx;
    private UserClient users;

    public ItemChangeService(OrderDetailRepository orders, CartItemRepository cartItems, ItemChangeRepository changes,
                             RefundService refunds, CatalogClient catalog, StockReleaseService stockReleases,
                             PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.cartItems = cartItems;
        this.changes = changes;
        this.refunds = refunds;
        this.catalog = catalog;
        this.stockReleases = stockReleases;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Autowired(required = false)
    void setUserClient(UserClient users) {
        this.users = users;
    }

    /** What the change would do to the bill, without making it. */
    public Preview preview(CurrentUser me, Integer orderId, ChangeRequest request) {
        OrderDetail order = changeable(me, orders.findById(orderId).orElse(null));
        List<CartItem> lines = cartItems.findByOrderId(orderId);
        Bill bill = bill(order, lines, line(lines, request), request, replacement(order, lines, request));
        return new Preview(bill.saved(), bill.total(), bill.newPrice(), online(order));
    }

    /** The store's owner or staff, or the super admin. Sending the same requestId again changes nothing more. */
    public Result change(CurrentUser me, Integer orderId, ChangeRequest request) {
        if (request == null || request.requestId() == null || !request.requestId().matches("[A-Za-z0-9_-]{10,64}")) {
            throw new BusinessException("Please reload the page and try again");
        }
        ItemChange earlier = changes.findByRequestId(request.requestId()).orElse(null);
        List<StockLine> reserved = List.of();
        ProductInfo product = null;
        if (earlier == null) {
            preview(me, orderId, request); // refuse a bad request before touching the stock
            if (request.newProductId() != null) {
                reserved = List.of(new StockLine(request.newProductId(), null, request.newQuantity()));
                product = catalog.reserve(reserved).get(0);
            }
        }
        Saved saved;
        try {
            ProductInfo replacement = product;
            saved = tx.execute(status -> save(me, orderId, request, replacement));
        } catch (RuntimeException e) {
            stockReleases.sendNow(stockReleases.enqueue(null, reserved));
            throw e;
        }
        if (saved.repeated()) {
            stockReleases.sendNow(stockReleases.enqueue(null, reserved)); // the first request already took the stock
        }
        ItemChange change = changes.findById(saved.changeId()).orElseThrow();
        boolean pending = saved.refundId() != null && refunds.finish(saved.refundId()).getStatus() == OrderRefund.Status.PENDING;
        boolean soldOutFailed = false;
        if (Boolean.TRUE.equals(request.soldOut()) && !saved.repeated()) {
            soldOutFailed = !markSoldOut(orderId, change);
        }
        OrderDetail order = load(orderId);
        if (!saved.repeated()) {
            tellCustomer(order, change);
        }
        return new Result(order, change.getAmount(), pending, soldOutFailed);
    }

    private Saved save(CurrentUser me, Integer orderId, ChangeRequest request, ProductInfo product) {
        OrderDetail order = orders.lockForUpdate(orderId).orElse(null);
        ItemChange same = changes.findByRequestId(request.requestId()).orElse(null);
        if (same != null) {
            if (order == null || !orderId.equals(same.getOrderId()) || !me.canManage(order.getStoreId())) {
                throw new BusinessException("Please reload the page and try again");
            }
            return new Saved(same.getId(), same.getRefundId(), true);
        }
        changeable(me, order);
        List<CartItem> lines = new java.util.ArrayList<>(cartItems.findByOrderId(orderId));
        CartItem line = line(lines, request);
        Bill bill = bill(order, lines, line, request, product);

        ItemChange change = new ItemChange();
        change.setOrderId(orderId);
        change.setRequestId(request.requestId());
        change.setProductId(line.getProductId());
        change.setProductName(line.getProductName());
        change.setUnit(line.getUnit());
        change.setQuantity(request.quantity());
        change.setAmount(bill.saved());
        change.setChangedBy(me.username());
        if (online(order) && bill.saved().signum() > 0) {
            // Uses the order as it was, so before the bill is changed
            change.setRefundId(refunds.savePackingRefund(order, line, request.quantity(), bill.saved(), bill.itemsNet(), me.username()));
        }

        if (product != null) {
            CartItem added = new CartItem();
            added.setProductId(product.productId());
            added.setProductName(product.productName());
            added.setQuantity(request.newQuantity());
            added.setPrice(bill.newPrice());
            // The usual price, crossed out when the customer pays less for it
            BigDecimal usual = nz(product.price()).max(nz(product.mrp()));
            added.setMrp(usual.compareTo(bill.newPrice()) > 0 ? usual : null);
            added.setUnit(product.unit());
            added.setImageUrl(product.imageUrl());
            added.setStoreId(order.getStoreId());
            added.setUserName(line.getUserName());
            added.setPaymentStatus(line.getPaymentStatus());
            added.setOrderId(orderId);
            lines.add(cartItems.save(added));
            change.setNewProductName(product.productName());
            change.setNewUnit(product.unit());
            change.setNewQuantity(request.newQuantity());
        }
        int left = line.getQuantity() - request.quantity();
        if (left > 0) {
            line.setQuantity(left);
            cartItems.save(line);
        } else {
            lines.remove(line);
            cartItems.delete(line);
        }

        order.setItemTotal(bill.itemTotal());
        order.setDiscount(bill.itemTotal().subtract(bill.itemsNet()));
        order.setTotalAmount(bill.total());
        order.setMrpTotal(lines.stream().map(i -> times(nz(i.getMrp()).max(nz(i.getPrice())), i.getQuantity()))
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        order.setItemsSummary(OrderService.summary(lines));
        order.setCartItemId(lines.get(0).getCartItemId());
        order.setItemsChangedAt(new Date());
        orders.save(order);
        Long id = changes.save(change).getId();
        log.info("Order {}: {} changed line {} ({} less to pay)", orderId, me.username(), request.cartItemId(), bill.saved());
        return new Saved(id, change.getRefundId(), false);
    }

    /**
     * The new bill. The coupon keeps covering the same share of the items, as for refunds after delivery, and the
     * fees stay the same even if the order drops below the free-delivery amount.
     */
    private static Bill bill(OrderDetail order, List<CartItem> lines, CartItem line, ChangeRequest request, ProductInfo product) {
        BigDecimal before = lines.stream().map(i -> times(i.getPrice(), i.getQuantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal missing = times(line.getPrice(), request.quantity());
        BigDecimal newPrice = null;
        BigDecimal added = BigDecimal.ZERO;
        if (product != null) {
            newPrice = nz(product.price()).min(missing.divide(BigDecimal.valueOf(request.newQuantity()), 2, RoundingMode.DOWN));
            added = times(newPrice, request.newQuantity());
        } else if (lines.size() == 1 && request.quantity().equals(line.getQuantity())) {
            throw new BusinessException("Nothing would be left in this order. Cancel the order instead.");
        }
        BigDecimal itemTotal = before.subtract(missing).add(added);
        BigDecimal paid = EarningsService.itemsNet(order);
        BigDecimal net = before.signum() == 0 ? BigDecimal.ZERO
                : paid.multiply(itemTotal).divide(before, 2, RoundingMode.HALF_UP);
        BigDecimal saved = paid.subtract(net);
        if (online(order) && saved.signum() > 0) {
            saved = saved.max(MIN_ONLINE); // a few paise can't be refunded, so round up for the customer
            net = paid.subtract(saved);
            if (net.signum() < 0 || order.getTotalAmount().subtract(saved).compareTo(MIN_ONLINE) < 0) {
                throw new BusinessException("Almost nothing would be left to pay. Cancel the order instead.");
            }
        }
        return new Bill(itemTotal, net, saved, order.getTotalAmount().subtract(saved), newPrice);
    }

    private static OrderDetail changeable(CurrentUser me, OrderDetail order) {
        if (order == null || !me.canManage(order.getStoreId())) {
            throw new BusinessException("Order not found", 404);
        }
        if (order.getStatus() == null || !order.getStatus().isCancellable()) {
            throw new BusinessException("Items can only be changed before the order is sent out", 409);
        }
        if (order.getItemTotal() == null || order.getTotalAmount() == null
                || ("PAID".equals(order.getPaymentStatus()) && !online(order))) {
            throw new BusinessException("The items of this order can't be changed");
        }
        return order;
    }

    private static CartItem line(List<CartItem> lines, ChangeRequest request) {
        CartItem line = lines.stream().filter(i -> request != null && i.getCartItemId().equals(request.cartItemId())).findFirst()
                .orElseThrow(() -> new BusinessException("That item is no longer part of this order", 409));
        if (request.quantity() == null || request.quantity() < 1 || request.quantity() > line.getQuantity()) {
            throw new BusinessException("Choose how many of " + line.getProductName() + " are missing");
        }
        if (request.newProductId() != null
                && (request.newQuantity() == null || request.newQuantity() < 1 || request.newQuantity() > MAX_QUANTITY)) {
            throw new BusinessException("Choose how many to send instead");
        }
        return line;
    }

    private ProductInfo replacement(OrderDetail order, List<CartItem> lines, ChangeRequest request) {
        CartItem line = line(lines, request);
        if (request.newProductId() == null) return null;
        if (request.newProductId().equals(line.getProductId())) {
            throw new BusinessException("Choose a different product");
        }
        ProductInfo product = catalog.product(request.newProductId());
        if (product.storeId() == null || !product.storeId().equals(order.getStoreId())) {
            throw new BusinessException("Choose a product of this store");
        }
        return product;
    }

    private boolean markSoldOut(Integer orderId, ItemChange change) {
        try {
            catalog.soldOut(change.getProductId());
            return true;
        } catch (RuntimeException e) {
            log.warn("Order {}: could not mark product {} as out of stock: {}", orderId, change.getProductId(), e.getMessage());
            return false;
        }
    }

    private void tellCustomer(OrderDetail order, ItemChange change) {
        if (users == null) return;
        String what = describe(change);
        String money = change.getAmount().signum() == 0 ? " The price stays the same."
                : online(order) ? " ₹" + change.getAmount().toPlainString() + " is going back to your original payment method."
                : " You now pay ₹" + order.getTotalAmount().toPlainString() + " on delivery.";
        users.notify(order.getUsername(), "ORDER", "Order #" + order.getOrderId() + " changed", what + money, "/orders/" + order.getOrderId());
        users.email(OrderEmail.changed(order, what + money));
    }

    private static String describe(ItemChange c) {
        String missing = name(c.getProductName()) + " × " + c.getQuantity() + (c.getQuantity() == 1 ? " isn't" : " aren't") + " available. ";
        return c.getNewProductName() == null ? missing + "The store took it off your order."
                : missing + "The store is sending " + name(c.getNewProductName()) + " × " + c.getNewQuantity() + " instead.";
    }

    /** Alerts are cut off at 255 characters; the names shouldn't push the money out. */
    private static String name(String s) {
        return s == null ? "An item" : s.length() > 50 ? s.substring(0, 50).trim() + "…" : s;
    }

    private OrderDetail load(Integer orderId) {
        OrderDetail order = orders.findById(orderId).orElseThrow();
        order.setItems(cartItems.findByOrderId(orderId));
        order.setChanges(changes.findByOrderIdOrderByIdAsc(orderId));
        return order;
    }

    private static boolean online(OrderDetail order) {
        return order.getRazorpayPaymentId() != null;
    }

    private static BigDecimal times(BigDecimal price, int quantity) {
        return nz(price).multiply(BigDecimal.valueOf(quantity));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
