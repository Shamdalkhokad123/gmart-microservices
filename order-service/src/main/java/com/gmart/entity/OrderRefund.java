package com.gmart.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Money given back for part of an order. */
@Entity
@Table(name = "order_refunds")
public class OrderRefund {

    /** ONLINE goes back through Razorpay; CASH means the store paid the customer back itself. */
    public enum Method { ONLINE, CASH }

    /** PENDING: saved, but Razorpay hasn't confirmed it yet (retried automatically). */
    public enum Status { PENDING, DONE }

    /**
     * DELIVERED: items refunded after delivery; the bill stays and the order's refunded amount goes up.
     * PACKING: the difference after an item was taken off or replaced while packing; the bill is already lower.
     * CANCELLED: the rest of such an order when it is cancelled; only kept while the store's share is outstanding.
     */
    public enum Kind { DELIVERED, PACKING, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Integer orderId;
    private Integer storeId;
    private Long complaintId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, columnDefinition = "varchar(10)")
    private Kind kind = Kind.DELIVERED;
    /** Chosen by the browser, so sending the same form twice refunds once. */
    @Column(nullable = false, unique = true, length = 64)
    private String requestId;
    /** Identifies this refund at Razorpay, so a retry can't pay twice. */
    @Column(nullable = false, length = 64)
    private String refundKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, columnDefinition = "varchar(10)")
    private Method method;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, columnDefinition = "varchar(10)")
    private Status status;
    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal amount;
    /** Part of {@link #amount} taken back from the store's Razorpay transfer. */
    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal storeReversal = BigDecimal.ZERO;
    @Column(nullable = false)
    private boolean reversalPending;
    @Column(length = 300)
    private String reason;
    @Column(nullable = false, length = 120)
    private String refundedBy;
    @Column(length = 64)
    private String razorpayRefundId;
    @Column(nullable = false)
    private int attempts;
    /** Null when there is nothing left to do. */
    @Temporal(TemporalType.TIMESTAMP)
    private Date nextAttemptAt;
    @Column(length = 500)
    private String lastError;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date createdAt = new Date();
    @Temporal(TemporalType.TIMESTAMP)
    private Date completedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "refund_id", nullable = false)
    @OrderBy("id")
    private List<OrderRefundItem> items = new ArrayList<>();

    public boolean isOpen() {
        return status == Status.PENDING || reversalPending;
    }

    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { this.kind = kind; }
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Integer getOrderId() { return orderId; }
    public void setOrderId(Integer orderId) { this.orderId = orderId; }
    public Integer getStoreId() { return storeId; }
    public void setStoreId(Integer storeId) { this.storeId = storeId; }
    public Long getComplaintId() { return complaintId; }
    public void setComplaintId(Long complaintId) { this.complaintId = complaintId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getRefundKey() { return refundKey; }
    public void setRefundKey(String refundKey) { this.refundKey = refundKey; }
    public Method getMethod() { return method; }
    public void setMethod(Method method) { this.method = method; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public BigDecimal getStoreReversal() { return storeReversal; }
    public void setStoreReversal(BigDecimal storeReversal) { this.storeReversal = storeReversal; }
    public boolean isReversalPending() { return reversalPending; }
    public void setReversalPending(boolean reversalPending) { this.reversalPending = reversalPending; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getRefundedBy() { return refundedBy; }
    public void setRefundedBy(String refundedBy) { this.refundedBy = refundedBy; }
    public String getRazorpayRefundId() { return razorpayRefundId; }
    public void setRazorpayRefundId(String razorpayRefundId) { this.razorpayRefundId = razorpayRefundId; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public Date getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(Date nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public Date getCreatedAt() { return createdAt; }
    public void setCreatedAt(Date createdAt) { this.createdAt = createdAt; }
    public Date getCompletedAt() { return completedAt; }
    public void setCompletedAt(Date completedAt) { this.completedAt = completedAt; }
    public List<OrderRefundItem> getItems() { return items; }
    public void setItems(List<OrderRefundItem> items) { this.items = items; }
}
