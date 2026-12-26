package com.gmart.service;

import com.gmart.client.StoreClient.StoreInfo;
import com.gmart.entity.SlotHold;
import com.gmart.entity.SlotLock;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.repository.SlotHoldRepository;
import com.gmart.repository.SlotLockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SlotCapacityServiceTest {

    private static final Instant START = Instant.parse("2026-12-28T04:30:00Z");
    private static final DeliverySlots.Slot SLOT = new DeliverySlots.Slot(START, START.plus(DeliverySlots.LENGTH));
    private static final DeliverySlots.Slot NEXT = new DeliverySlots.Slot(SLOT.end(), SLOT.end().plus(DeliverySlots.LENGTH));

    private final OrderDetailRepository orders = mock(OrderDetailRepository.class);
    private final SlotHoldRepository holds = mock(SlotHoldRepository.class);
    private final SlotLockRepository locks = mock(SlotLockRepository.class);
    private final SlotCapacityService service = new SlotCapacityService(orders, holds, locks, mock(PlatformTransactionManager.class));
    private final List<SlotHold> held = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(locks.existsById(1)).thenReturn(true);
        when(locks.lock(1)).thenReturn(Optional.of(new SlotLock(1)));
        when(holds.findByStoreIdAndExpiresAtAfter(eq(1), any())).thenReturn(held);
        when(holds.save(any())).thenAnswer(i -> {
            held.add(i.getArgument(0));
            return i.getArgument(0);
        });
    }

    private static StoreInfo store(Integer limit) {
        return new StoreInfo(1, "GMart", "APPROVED", true, true, null, null, null, null, null, null, null, null, false, limit);
    }

    private void ordered(long n) {
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[]{Date.from(START), n});
        when(orders.countPerSlot(eq(1), any())).thenReturn(rows);
    }

    @Test
    void marksOnlyTheFullSlot() {
        ordered(2);
        assertThat(service.offers(store(2), List.of(SLOT, NEXT), "asha")).extracting(DeliverySlots.Offer::full).containsExactly(true, false);
        assertThat(service.offers(store(3), List.of(SLOT, NEXT), "asha")).extracting(DeliverySlots.Offer::full).containsExactly(false, false);
    }

    @Test
    void refusesWhenFull() {
        ordered(2);
        assertThatThrownBy(() -> service.take(store(2), SLOT, "asha", false)).hasMessage("That delivery time is full. Please choose another one.");
        assertThatThrownBy(() -> service.hold(store(2), SLOT, "asha")).hasMessageContaining("is full");
        assertThatCode(() -> service.take(store(2), NEXT, "asha", false)).doesNotThrowAnyException();
    }

    @Test
    void someonePayingOnlineKeepsTheLastPlace() {
        ordered(1);
        service.hold(store(2), SLOT, "asha");
        assertThat(held.get(0).getExpiresAt().toInstant()).isAfter(Instant.now().plus(Duration.ofMinutes(14)));
        assertThatThrownBy(() -> service.take(store(2), SLOT, "ravi", false)).hasMessageContaining("is full");
        assertThat(service.offers(store(2), List.of(SLOT), "ravi").get(0).full()).isTrue();
        // but not against themselves: they can try again or switch to cash
        assertThat(service.offers(store(2), List.of(SLOT), "asha").get(0).full()).isFalse();
        assertThatCode(() -> service.hold(store(2), SLOT, "asha")).doesNotThrowAnyException();
        assertThatCode(() -> service.take(store(2), SLOT, "asha", false)).doesNotThrowAnyException();
    }

    @Test
    void aPaidOrderIsAlwaysAcceptedAndEndsTheHold() {
        ordered(5);
        SlotHold hold = new SlotHold("asha", 1, Date.from(START), new Date());
        when(holds.findById("asha")).thenReturn(Optional.of(hold));
        service.take(store(2), SLOT, "asha", true);
        verify(holds).delete(hold);
    }

    @Test
    void nothingIsCheckedWithoutALimitOrWithoutASlot() {
        service.prepare(store(null));
        service.hold(store(null), SLOT, "asha");
        service.take(store(null), SLOT, "asha", false);
        service.hold(store(1), null, "asha");
        service.take(store(1), null, "asha", false);
        assertThat(service.offers(store(null), List.of(SLOT), "asha").get(0).full()).isFalse();
        verifyNoInteractions(orders, holds, locks);
    }
}
