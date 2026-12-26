package com.gmart.entity;

import jakarta.persistence.*;

/** Locked while a store's delivery places are given out, so two customers can't both get the last one. */
@Entity
@Table(name = "slot_locks")
public class SlotLock {

    @Id
    private Integer storeId;

    protected SlotLock() {
    }

    public SlotLock(Integer storeId) {
        this.storeId = storeId;
    }

    public Integer getStoreId() { return storeId; }
}
