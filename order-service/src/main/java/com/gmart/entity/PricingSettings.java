package com.gmart.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.Date;

@Entity
@Table(name = "pricing_settings")
public class PricingSettings {

    @Id
    private Integer id = 1;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal freeDeliveryThreshold = new BigDecimal("199.00");

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal deliveryFee = new BigDecimal("30.00");

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal handlingFee = new BigDecimal("5.00");

    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date updatedAt = new Date();

    @Column(length = 120)
    private String updatedBy;

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public BigDecimal getFreeDeliveryThreshold() { return freeDeliveryThreshold; }
    public void setFreeDeliveryThreshold(BigDecimal freeDeliveryThreshold) { this.freeDeliveryThreshold = freeDeliveryThreshold; }
    public BigDecimal getDeliveryFee() { return deliveryFee; }
    public void setDeliveryFee(BigDecimal deliveryFee) { this.deliveryFee = deliveryFee; }
    public BigDecimal getHandlingFee() { return handlingFee; }
    public void setHandlingFee(BigDecimal handlingFee) { this.handlingFee = handlingFee; }
    public Date getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Date updatedAt) { this.updatedAt = updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
}
