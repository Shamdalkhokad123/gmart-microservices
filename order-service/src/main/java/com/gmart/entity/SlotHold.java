package com.gmart.entity;

import jakarta.persistence.*;

import java.util.Date;

/** A place in a delivery slot, kept for a while for a customer who is paying online. */
@Entity
@Table(name = "slot_holds")
public class SlotHold {

    @Id
    private String username;
    @Column(nullable = false)
    private Integer storeId;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date slotStart;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date expiresAt;

    protected SlotHold() {
    }

    public SlotHold(String username, Integer storeId, Date slotStart, Date expiresAt) {
        this.username = username;
        this.storeId = storeId;
        this.slotStart = slotStart;
        this.expiresAt = expiresAt;
    }

    public String getUsername() { return username; }
    public Integer getStoreId() { return storeId; }
    public Date getSlotStart() { return slotStart; }
    public Date getExpiresAt() { return expiresAt; }
}
