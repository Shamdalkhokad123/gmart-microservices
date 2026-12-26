package com.gmart.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Entity
@Table(name = "order_details")
public class OrderDetail {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer orderId;

    private Integer cartItemId;

    /** Amount the customer pays (item total + fees - discount), in rupees. */
    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal totalAmount;

    // --- Bill breakdown ---
    @Column(precision = 10, scale = 2) private BigDecimal itemTotal;
    @Column(precision = 10, scale = 2) private BigDecimal mrpTotal;
    @Column(precision = 10, scale = 2) private BigDecimal deliveryFee;
    @Column(precision = 10, scale = 2) private BigDecimal handlingFee;
    @Column(precision = 10, scale = 2) private BigDecimal discount;
    private String couponCode;

    /** Refunded for single items after delivery (a cancelled order is refunded in full instead). */
    @Column(precision = 10, scale = 2) private BigDecimal refundedAmount;
    /** Part of it taken back from the store's Razorpay transfer. */
    @Column(precision = 10, scale = 2) private BigDecimal refundReversedAmount;

    public BigDecimal getRefundedAmount() { return refundedAmount; }
    public void setRefundedAmount(BigDecimal refundedAmount) { this.refundedAmount = refundedAmount; }
    public BigDecimal getRefundReversedAmount() { return refundReversedAmount; }
    public void setRefundReversedAmount(BigDecimal refundReversedAmount) { this.refundReversedAmount = refundReversedAmount; }

    private String username;

    // --- Map and live tracking ---
    private Double storeLat;
    private Double storeLng;
    private Double deliveryLat;
    private Double deliveryLng;
    /** Rider account assigned when the order is sent out (null if staff typed a name). */
    private String riderUsername;
    /** Rider's last reported position; only accepted and shown while out for delivery. */
    private Double riderLat;
    private Double riderLng;
    @Temporal(TemporalType.TIMESTAMP)
    private Date riderLocationAt;

    public Double getStoreLat() { return storeLat; }
    public void setStoreLat(Double storeLat) { this.storeLat = storeLat; }
    public Double getStoreLng() { return storeLng; }
    public void setStoreLng(Double storeLng) { this.storeLng = storeLng; }
    public Double getDeliveryLat() { return deliveryLat; }
    public void setDeliveryLat(Double deliveryLat) { this.deliveryLat = deliveryLat; }
    public Double getDeliveryLng() { return deliveryLng; }
    public void setDeliveryLng(Double deliveryLng) { this.deliveryLng = deliveryLng; }
    public Double getRiderLat() { return riderLat; }
    public void setRiderLat(Double riderLat) { this.riderLat = riderLat; }
    public Double getRiderLng() { return riderLng; }
    public void setRiderLng(Double riderLng) { this.riderLng = riderLng; }
    public String getRiderUsername() { return riderUsername; }
    public void setRiderUsername(String riderUsername) { this.riderUsername = riderUsername; }
    public Date getRiderLocationAt() { return riderLocationAt; }
    public void setRiderLocationAt(Date riderLocationAt) { this.riderLocationAt = riderLocationAt; }

    // --- Store (marketplace) ---
    @Column(name = "store_id")
    private Integer storeId;
    @Column(length = 120)
    private String storeName;
    /** Platform commission (percent of item sales) agreed when the order was placed. */
    @Column(precision = 5, scale = 2)
    private BigDecimal commissionPercent;

    public Integer getStoreId() { return storeId; }
    public void setStoreId(Integer storeId) { this.storeId = storeId; }
    public String getStoreName() { return storeName; }
    public void setStoreName(String storeName) { this.storeName = storeName; }
    public BigDecimal getCommissionPercent() { return commissionPercent; }
    public void setCommissionPercent(BigDecimal commissionPercent) { this.commissionPercent = commissionPercent; }

    @Temporal(TemporalType.TIMESTAMP)
    private Date orderDate;

    @Column(length = 1000)
    private String shippingAddr;

    private String trans; // payment mode: "razorpay", "cod" (older orders: "upi", "cc")

    // --- Payment ---
    @Column(length = 20)
    private String paymentStatus; // "PAID", "PENDING" (cash on delivery), "REFUNDED"
    @Column(length = 64)
    private String razorpayOrderId;
    @Column(length = 64)
    private String razorpayPaymentId;
    @Column(length = 64)
    private String razorpayRefundId;

    @Column(length = 2000)
    private String itemsSummary;

    // --- Live tracking ---
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private OrderStatus status;

    @Temporal(TemporalType.TIMESTAMP) private Date estimatedDeliveryAt;
    @Temporal(TemporalType.TIMESTAMP) private Date confirmedAt;
    @Temporal(TemporalType.TIMESTAMP) private Date packedAt;
    @Temporal(TemporalType.TIMESTAMP) private Date outForDeliveryAt;
    @Temporal(TemporalType.TIMESTAMP) private Date deliveredAt;
    @Temporal(TemporalType.TIMESTAMP) private Date cancelledAt;

    /** 2-hour slot the customer chose; null = as soon as possible. */
    @Temporal(TemporalType.TIMESTAMP) private Date deliverySlotStart;
    @Temporal(TemporalType.TIMESTAMP) private Date deliverySlotEnd;

    public Date getDeliverySlotStart() { return deliverySlotStart; }
    public void setDeliverySlotStart(Date deliverySlotStart) { this.deliverySlotStart = deliverySlotStart; }
    public Date getDeliverySlotEnd() { return deliverySlotEnd; }
    public void setDeliverySlotEnd(Date deliverySlotEnd) { this.deliverySlotEnd = deliverySlotEnd; }

    /** Last time the store took off or replaced an item while packing (null: never). */
    @Temporal(TemporalType.TIMESTAMP) private Date itemsChangedAt;

    public Date getItemsChangedAt() { return itemsChangedAt; }
    public void setItemsChangedAt(Date itemsChangedAt) { this.itemsChangedAt = itemsChangedAt; }

    private String deliveryPartnerName;
    private String deliveryPartnerPhone;

    @Column(name = "delivery_failed_reason", length = 200)
    private String deliveryFailedReason;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "delivery_failed_at")
    private Date deliveryFailedAt;

    /**
     * Code the customer gives the rider at the door; new each time the order is sent out. Never part of
     * the order's JSON, which stores and riders can read: only the customer gets it, from the tracking data.
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(length = 4)
    private String deliveryCode;
    /** Wrong codes entered by the rider since the order was sent out. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(nullable = false)
    private int deliveryCodeAttempts;
    /** Whether the customer's code was given on delivery (null: not delivered, or delivered without needing one). */
    private Boolean deliveredWithCode;

    public String getDeliveryCode() { return deliveryCode; }
    public void setDeliveryCode(String deliveryCode) { this.deliveryCode = deliveryCode; }
    public int getDeliveryCodeAttempts() { return deliveryCodeAttempts; }
    public void setDeliveryCodeAttempts(int deliveryCodeAttempts) { this.deliveryCodeAttempts = deliveryCodeAttempts; }
    public Boolean getDeliveredWithCode() { return deliveredWithCode; }
    public void setDeliveredWithCode(Boolean deliveredWithCode) { this.deliveredWithCode = deliveredWithCode; }
    /** Tells the rider's page to ask for the code (orders sent out before codes existed have none). */
    public boolean isDeliveryCodeRequired() { return deliveryCode != null && status == OrderStatus.OUT_FOR_DELIVERY; }

    /** Line items, filled in when a single order is fetched. */
    @Transient
    private List<CartItem> items = new ArrayList<>();
    /** What the store changed while packing, filled in when a single order is fetched. */
    @Transient
    private List<ItemChange> changes = new ArrayList<>();

    public OrderDetail() {
    }

    public Integer getOrderId() { return orderId; }
    public void setOrderId(Integer orderId) { this.orderId = orderId; }
    public Integer getCartItemId() { return cartItemId; }
    public void setCartItemId(Integer cartItemId) { this.cartItemId = cartItemId; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public BigDecimal getItemTotal() { return itemTotal; }
    public void setItemTotal(BigDecimal itemTotal) { this.itemTotal = itemTotal; }
    public BigDecimal getMrpTotal() { return mrpTotal; }
    public void setMrpTotal(BigDecimal mrpTotal) { this.mrpTotal = mrpTotal; }
    public BigDecimal getDeliveryFee() { return deliveryFee; }
    public void setDeliveryFee(BigDecimal deliveryFee) { this.deliveryFee = deliveryFee; }
    public BigDecimal getHandlingFee() { return handlingFee; }
    public void setHandlingFee(BigDecimal handlingFee) { this.handlingFee = handlingFee; }
    public BigDecimal getDiscount() { return discount; }
    public void setDiscount(BigDecimal discount) { this.discount = discount; }
    public String getCouponCode() { return couponCode; }
    public void setCouponCode(String couponCode) { this.couponCode = couponCode; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public Date getOrderDate() { return orderDate; }
    public void setOrderDate(Date orderDate) { this.orderDate = orderDate; }
    public String getShippingAddr() { return shippingAddr; }
    public void setShippingAddr(String shippingAddr) { this.shippingAddr = shippingAddr; }
    public String getTrans() { return trans; }
    public void setTrans(String trans) { this.trans = trans; }
    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }
    public String getRazorpayOrderId() { return razorpayOrderId; }
    public void setRazorpayOrderId(String razorpayOrderId) { this.razorpayOrderId = razorpayOrderId; }
    public String getRazorpayPaymentId() { return razorpayPaymentId; }
    public void setRazorpayPaymentId(String razorpayPaymentId) { this.razorpayPaymentId = razorpayPaymentId; }
    public String getRazorpayRefundId() { return razorpayRefundId; }
    public void setRazorpayRefundId(String razorpayRefundId) { this.razorpayRefundId = razorpayRefundId; }
    public String getItemsSummary() { return itemsSummary; }
    public void setItemsSummary(String itemsSummary) { this.itemsSummary = itemsSummary; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public Date getEstimatedDeliveryAt() { return estimatedDeliveryAt; }
    public void setEstimatedDeliveryAt(Date estimatedDeliveryAt) { this.estimatedDeliveryAt = estimatedDeliveryAt; }
    public Date getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(Date confirmedAt) { this.confirmedAt = confirmedAt; }
    public Date getPackedAt() { return packedAt; }
    public void setPackedAt(Date packedAt) { this.packedAt = packedAt; }
    public Date getOutForDeliveryAt() { return outForDeliveryAt; }
    public void setOutForDeliveryAt(Date outForDeliveryAt) { this.outForDeliveryAt = outForDeliveryAt; }
    public Date getDeliveredAt() { return deliveredAt; }
    public void setDeliveredAt(Date deliveredAt) { this.deliveredAt = deliveredAt; }
    public Date getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(Date cancelledAt) { this.cancelledAt = cancelledAt; }
    public String getDeliveryPartnerName() { return deliveryPartnerName; }
    public void setDeliveryPartnerName(String deliveryPartnerName) { this.deliveryPartnerName = deliveryPartnerName; }
    public String getDeliveryPartnerPhone() { return deliveryPartnerPhone; }
    public void setDeliveryPartnerPhone(String deliveryPartnerPhone) { this.deliveryPartnerPhone = deliveryPartnerPhone; }
    public String getDeliveryFailedReason() { return deliveryFailedReason; }
    public void setDeliveryFailedReason(String deliveryFailedReason) { this.deliveryFailedReason = deliveryFailedReason; }
    public Date getDeliveryFailedAt() { return deliveryFailedAt; }
    public void setDeliveryFailedAt(Date deliveryFailedAt) { this.deliveryFailedAt = deliveryFailedAt; }
    public List<ItemChange> getChanges() { return changes; }
    public void setChanges(List<ItemChange> changes) { this.changes = changes; }
    public List<CartItem> getItems() { return items; }
    public void setItems(List<CartItem> items) { this.items = items; }
}
