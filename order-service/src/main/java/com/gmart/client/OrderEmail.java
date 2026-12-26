package com.gmart.client;

import com.gmart.entity.OrderDetail;

import java.math.BigDecimal;
import java.util.List;

/** What user-service needs to email a customer about an order. */
public record OrderEmail(Event event, String username, Integer orderId, String storeName, List<Item> items,
                         BigDecimal itemTotal, BigDecimal discount, String couponCode, BigDecimal deliveryFee,
                         BigDecimal handlingFee, BigDecimal total, boolean cashOnDelivery, boolean refunded,
                         boolean cancelledByStore, String address, String riderName, Long expectedAt,
                         String deliveryCode, String deliverySlot, String change) {

    public enum Event { PLACED, OUT_FOR_DELIVERY, DELIVERED, CANCELLED, REFUNDED, CHANGED }

    public record Item(String name, String unit, Integer quantity, BigDecimal price) {
    }

    /** Some items were refunded: lists only those, with the coupon's share as the discount. */
    public static OrderEmail refund(OrderDetail o, com.gmart.entity.OrderRefund r) {
        BigDecimal gross = r.getItems().stream().map(i -> i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OrderEmail(Event.REFUNDED, o.getUsername(), o.getOrderId(), o.getStoreName(),
                r.getItems().stream().map(i -> new Item(i.getProductName(), i.getUnit(), i.getQuantity(), i.getPrice())).toList(),
                gross, gross.subtract(r.getAmount()), o.getCouponCode(), null, null, r.getAmount(),
                r.getMethod() == com.gmart.entity.OrderRefund.Method.CASH, true, false, o.getShippingAddr(), null, null, null, null, null);
    }

    /** The order must have its items loaded. */
    public static OrderEmail of(Event event, OrderDetail o, boolean cancelledByStore) {
        return of(event, o, cancelledByStore, null);
    }

    /** The store changed the items while packing: shows the new bill. {@code change} says what happened. */
    public static OrderEmail changed(OrderDetail o, String change) {
        return of(Event.CHANGED, o, false, change);
    }

    private static OrderEmail of(Event event, OrderDetail o, boolean cancelledByStore, String change) {
        return new OrderEmail(event, o.getUsername(), o.getOrderId(), o.getStoreName(),
                o.getItems().stream().map(i -> new Item(i.getProductName(), i.getUnit(), i.getQuantity(), i.getPrice())).toList(),
                o.getItemTotal(), o.getDiscount(), o.getCouponCode(), o.getDeliveryFee(), o.getHandlingFee(), o.getTotalAmount(),
                "cod".equalsIgnoreCase(o.getTrans()), "REFUNDED".equals(o.getPaymentStatus()), cancelledByStore,
                o.getShippingAddr(), o.getDeliveryPartnerName(),
                o.getEstimatedDeliveryAt() == null ? null : o.getEstimatedDeliveryAt().getTime(),
                event == Event.OUT_FOR_DELIVERY ? o.getDeliveryCode() : null,
                com.gmart.service.DeliverySlots.label(o.getDeliverySlotStart(), o.getDeliverySlotEnd()), change);
    }
}
