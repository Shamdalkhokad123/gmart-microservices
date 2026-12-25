package com.gmart.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** One order line (or part of it) in a refund. */
@Entity
@Table(name = "order_refund_items")
public class OrderRefundItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Integer cartItemId;
    private String productName;
    private String unit;
    @Column(nullable = false)
    private int quantity;
    /** Price per unit the customer was charged, before the coupon. */
    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal price;
    /** Money given back for this line, after its share of the coupon. */
    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal amount;

    public OrderRefundItem() {
    }

    public OrderRefundItem(CartItem line, int quantity, BigDecimal amount) {
        this.cartItemId = line.getCartItemId();
        this.productName = line.getProductName();
        this.unit = line.getUnit();
        this.quantity = quantity;
        this.price = line.getPrice();
        this.amount = amount;
    }

    public Integer getCartItemId() { return cartItemId; }
    public String getProductName() { return productName; }
    public String getUnit() { return unit; }
    public int getQuantity() { return quantity; }
    public BigDecimal getPrice() { return price; }
    public BigDecimal getAmount() { return amount; }
}
