package com.gmart.entity;

import jakarta.persistence.*;
import java.util.Date;

@Entity
@Table(name = "order_ratings")
public class OrderRating {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Integer orderId;

    @Column(nullable = false, length = 120)
    private String username;

    private Integer storeId;

    @Column(length = 120)
    private String storeName;

    @Column(length = 120)
    private String riderUsername;

    @Column(nullable = false)
    private Integer storeRating;

    private Integer deliveryRating;

    @Column(length = 1000)
    private String comment;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date createdAt = new Date();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Integer getOrderId() { return orderId; }
    public void setOrderId(Integer orderId) { this.orderId = orderId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public Integer getStoreId() { return storeId; }
    public void setStoreId(Integer storeId) { this.storeId = storeId; }
    public String getStoreName() { return storeName; }
    public void setStoreName(String storeName) { this.storeName = storeName; }
    public String getRiderUsername() { return riderUsername; }
    public void setRiderUsername(String riderUsername) { this.riderUsername = riderUsername; }
    public Integer getStoreRating() { return storeRating; }
    public void setStoreRating(Integer storeRating) { this.storeRating = storeRating; }
    public Integer getDeliveryRating() { return deliveryRating; }
    public void setDeliveryRating(Integer deliveryRating) { this.deliveryRating = deliveryRating; }
    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }
    public Date getCreatedAt() { return createdAt; }
    public void setCreatedAt(Date createdAt) { this.createdAt = createdAt; }
}
