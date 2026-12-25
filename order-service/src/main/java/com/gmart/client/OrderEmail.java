package com.gmart.client;

import com.gmart.entity.OrderDetail;

import java.math.BigDecimal;
import java.util.List;

/** What user-service needs to email a customer about an order. */
public record OrderEmail(Event event, String username, Integer orderId, String storeName, List<Item> items,
                         BigDecimal itemTotal, BigDecimal discount, String couponCode, BigDecimal deliveryFee,
                         BigDecimal handlingFee, BigDecimal total, boolean cashOnDelivery, boolean refunded,
                         boolean cancelledByStore, String address, String riderName, Long expectedAt) {

    public enum Event { PLACED, OUT_FOR_DELIVERY, DELIVERED, CANCELLED }

    public record Item(String name, String unit, Integer quantity, BigDecimal price) {
    }

    /** The order must have its items loaded. */
    public static OrderEmail of(Event event, OrderDetail o, boolean cancelledByStore) {
        return new OrderEmail(event, o.getUsername(), o.getOrderId(), o.getStoreName(),
                o.getItems().stream().map(i -> new Item(i.getProductName(), i.getUnit(), i.getQuantity(), i.getPrice())).toList(),
                o.getItemTotal(), o.getDiscount(), o.getCouponCode(), o.getDeliveryFee(), o.getHandlingFee(), o.getTotalAmount(),
                "cod".equalsIgnoreCase(o.getTrans()), "REFUNDED".equals(o.getPaymentStatus()), cancelledByStore,
                o.getShippingAddr(), o.getDeliveryPartnerName(),
                o.getEstimatedDeliveryAt() == null ? null : o.getEstimatedDeliveryAt().getTime());
    }
}
