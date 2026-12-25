package com.gmart.service;

import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderStatus;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * What a store earned in a period, and who owes whom.
 * <p>
 * Per order: item sales after the coupon ("items net"); the platform's commission is a
 * percentage of that; the store's share is the rest. Delivery and handling fees belong to
 * the platform, which also funds coupons.
 * <ul>
 *   <li>Paid online: Razorpay Route already transferred the store's share.</li>
 *   <li>Cash on delivery: the store collected the whole bill, so it owes the platform
 *       the commission plus the fees.</li>
 * </ul>
 * Items refunded after delivery count as not sold: the platform gives up its commission on them, and
 * the store gives back its share (online: taken back from the transfer; cash: paid by the store).
 * Counted once the money is in: online orders that are paid, cash orders once delivered.
 */
@Service
public class EarningsService {

    public record Line(Integer orderId, Date orderDate, String payment, BigDecimal itemsNet, BigDecimal commission,
                       BigDecimal storeShare, BigDecimal platformFees, BigDecimal transferredOnline, BigDecimal owedToPlatform,
                       BigDecimal refunded) {
    }

    public record Report(Integer storeId, LocalDate from, LocalDate to, int orders, BigDecimal itemsNet, BigDecimal commission,
                         BigDecimal storeShare, BigDecimal transferredOnline, BigDecimal cashCollected,
                         BigDecimal owedToPlatform, BigDecimal refunded, List<Line> lines) {
    }

    private final OrderDetailRepository orders;

    public EarningsService(OrderDetailRepository orders) {
        this.orders = orders;
    }

    public Report report(CurrentUser me, Integer storeId, LocalDate from, LocalDate to) {
        Integer store = me.isSuperAdmin() ? storeId : me.requireStore();
        if (store == null) {
            throw new BusinessException("Choose a store");
        }
        me.requireOwner(store);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) {
            throw new BusinessException("'From' must be before 'to'");
        }
        ZoneId zone = ZoneId.systemDefault();
        Date fromDate = Date.from(start.atStartOfDay(zone).toInstant());
        Date toDate = Date.from(end.plusDays(1).atStartOfDay(zone).toInstant());

        BigDecimal itemsNet = BigDecimal.ZERO, commission = BigDecimal.ZERO, share = BigDecimal.ZERO,
                transferred = BigDecimal.ZERO, cash = BigDecimal.ZERO, owed = BigDecimal.ZERO, refunded = BigDecimal.ZERO;
        List<Line> lines = new ArrayList<>();
        for (OrderDetail o : orders.findByStoreIdOrderByOrderDateDesc(store)) {
            if (o.getOrderDate() == null || o.getOrderDate().before(fromDate) || !o.getOrderDate().before(toDate)) continue;
            if (o.getStatus() == OrderStatus.CANCELLED || !"PAID".equals(o.getPaymentStatus())) continue;
            boolean online = "razorpay".equals(o.getTrans());
            if (!online && o.getStatus() != OrderStatus.DELIVERED) continue;

            BigDecimal lineRefunded = nz(o.getRefundedAmount());
            BigDecimal net = itemsNet(o).subtract(lineRefunded);
            BigDecimal storeShare = storeShare(net, o.getCommissionPercent());
            BigDecimal comm = net.subtract(storeShare);
            BigDecimal fees = nz(o.getDeliveryFee()).add(nz(o.getHandlingFee()));
            BigDecimal lineTransferred = online
                    ? storeShare(itemsNet(o), o.getCommissionPercent()).subtract(nz(o.getRefundReversedAmount())) : BigDecimal.ZERO;
            BigDecimal lineOwed = online ? BigDecimal.ZERO : comm.add(fees);

            itemsNet = itemsNet.add(net);
            commission = commission.add(comm);
            share = share.add(storeShare);
            transferred = transferred.add(lineTransferred);
            if (!online) cash = cash.add(nz(o.getTotalAmount()).subtract(lineRefunded));
            owed = owed.add(lineOwed);
            refunded = refunded.add(lineRefunded);
            lines.add(new Line(o.getOrderId(), o.getOrderDate(), online ? "online" : "cash", net, comm, storeShare, fees, lineTransferred, lineOwed, lineRefunded));
        }
        return new Report(store, start, end, lines.size(), itemsNet, commission, share, transferred, cash, owed, refunded, lines);
    }

    /** What the customer paid for the items: item total less the coupon, before any refund. */
    static BigDecimal itemsNet(OrderDetail o) {
        return nz(o.getItemTotal()).subtract(nz(o.getDiscount())).max(BigDecimal.ZERO);
    }

    /** The rest is the platform's commission, rounded up to the paisa like in payment-service. */
    static BigDecimal storeShare(BigDecimal itemsNet, BigDecimal commissionPercent) {
        return itemsNet.subtract(itemsNet.multiply(nz(commissionPercent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.UP));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
