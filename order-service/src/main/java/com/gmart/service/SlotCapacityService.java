package com.gmart.service;

import com.gmart.client.StoreClient.StoreInfo;
import com.gmart.entity.SlotHold;
import com.gmart.entity.SlotLock;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.repository.SlotHoldRepository;
import com.gmart.repository.SlotLockRepository;
import com.gmart.web.BusinessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Limits how many orders a store takes per delivery slot, if the store set a limit.
 * <p>
 * A customer who starts paying online keeps a place for {@link #HOLD}. If they pay later than that and the slot
 * has filled up meanwhile, their order is still accepted: refusing it would mean refunding someone who has paid.
 * Cancelled orders give their place back. Orders for "as soon as possible" have no slot and aren't counted.
 */
@Service
public class SlotCapacityService {

    static final Duration HOLD = Duration.ofMinutes(15);

    private final OrderDetailRepository orders;
    private final SlotHoldRepository holds;
    private final SlotLockRepository locks;
    private final TransactionTemplate tx;

    public SlotCapacityService(OrderDetailRepository orders, SlotHoldRepository holds, SlotLockRepository locks,
                               PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.holds = holds;
        this.locks = locks;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** The slots with the full ones marked. A place kept for {@code username} (may be null) doesn't count against them. */
    public List<DeliverySlots.Offer> offers(StoreInfo store, List<DeliverySlots.Slot> slots, String username) {
        Map<Instant, Long> taken = store.slotOrderLimit() == null || slots.isEmpty() ? Map.of()
                : taken(store.id(), slots.get(0).start(), username);
        return slots.stream().map(s -> new DeliverySlots.Offer(s.start(), s.end(),
                store.slotOrderLimit() != null && taken.getOrDefault(s.start(), 0L) >= store.slotOrderLimit())).toList();
    }

    /** Keeps a place while the customer pays online. Throws if the slot is full. */
    public void hold(StoreInfo store, DeliverySlots.Slot slot, String username) {
        if (store.slotOrderLimit() == null || slot == null) return;
        prepare(store);
        tx.executeWithoutResult(status -> {
            requirePlace(store, slot, username);
            holds.save(new SlotHold(username, store.id(), Date.from(slot.start()), Date.from(Instant.now().plus(HOLD))));
        });
    }

    /** Call before the transaction that uses {@link #take}: makes sure there is a row to lock. */
    public void prepare(StoreInfo store) {
        if (store.slotOrderLimit() == null || locks.existsById(store.id())) return;
        try {
            locks.saveAndFlush(new SlotLock(store.id()));
        } catch (DataIntegrityViolationException e) {
            // another request was faster
        }
    }

    /**
     * Takes a place for an order that is being saved. Must be the first thing in the transaction: a query before
     * the lock would fix what MySQL shows, and orders placed while waiting for the lock would be missed.
     */
    public void take(StoreInfo store, DeliverySlots.Slot slot, String username, boolean paid) {
        if (store.slotOrderLimit() == null || slot == null) return;
        if (!paid) requirePlace(store, slot, username);
        holds.findById(username).ifPresent(holds::delete); // the order counts from now on
    }

    private void requirePlace(StoreInfo store, DeliverySlots.Slot slot, String username) {
        locks.lock(store.id()).orElseThrow(() -> new IllegalStateException("No slot lock for store " + store.id()));
        if (taken(store.id(), slot.start(), username).getOrDefault(slot.start(), 0L) >= store.slotOrderLimit()) {
            throw new BusinessException("That delivery time is full. Please choose another one.", 409);
        }
    }

    private Map<Instant, Long> taken(Integer storeId, Instant from, String username) {
        Map<Instant, Long> taken = new HashMap<>();
        for (Object[] row : orders.countPerSlot(storeId, Date.from(from))) {
            taken.merge(((Date) row[0]).toInstant(), ((Number) row[1]).longValue(), Long::sum);
        }
        for (SlotHold h : holds.findByStoreIdAndExpiresAtAfter(storeId, new Date())) {
            if (!h.getUsername().equals(username)) taken.merge(h.getSlotStart().toInstant(), 1L, Long::sum);
        }
        return taken;
    }
}
