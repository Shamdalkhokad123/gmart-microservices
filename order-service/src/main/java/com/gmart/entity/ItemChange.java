package com.gmart.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.Date;

/** An item the store took off an order, or replaced, while packing it. */
@Entity
@Table(name = "order_item_changes")
public class ItemChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @JsonIgnore
    @Column(nullable = false)
    private Integer orderId;
    /** Chosen by the browser, so sending the same form twice changes the order once. */
    @JsonIgnore
    @Column(nullable = false, unique = true, length = 64)
    private String requestId;
    private Integer productId;
    private String productName;
    private String unit;
    @Column(nullable = false)
    private int quantity;
    /** The replacement; null when the item was only taken off. */
    private String newProductName;
    private String newUnit;
    private Integer newQuantity;
    /** How much less the customer pays. */
    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal amount;
    /** Refund of {@link #amount}, if the order was paid online. */
    @JsonIgnore
    private Long refundId;
    @JsonIgnore
    @Column(nullable = false, length = 120)
    private String changedBy;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date createdAt = new Date();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Integer getOrderId() { return orderId; }
    public void setOrderId(Integer orderId) { this.orderId = orderId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public Integer getProductId() { return productId; }
    public void setProductId(Integer productId) { this.productId = productId; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public String getNewProductName() { return newProductName; }
    public void setNewProductName(String newProductName) { this.newProductName = newProductName; }
    public String getNewUnit() { return newUnit; }
    public void setNewUnit(String newUnit) { this.newUnit = newUnit; }
    public Integer getNewQuantity() { return newQuantity; }
    public void setNewQuantity(Integer newQuantity) { this.newQuantity = newQuantity; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public Long getRefundId() { return refundId; }
    public void setRefundId(Long refundId) { this.refundId = refundId; }
    public String getChangedBy() { return changedBy; }
    public void setChangedBy(String changedBy) { this.changedBy = changedBy; }
    public Date getCreatedAt() { return createdAt; }
    public void setCreatedAt(Date createdAt) { this.createdAt = createdAt; }
}
