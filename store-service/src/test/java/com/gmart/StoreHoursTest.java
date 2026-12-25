package com.gmart;

import com.gmart.entity.Store;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class StoreHoursTest {

    private static boolean later(boolean open, String from, String to, String now) {
        Store s = new Store();
        s.setOpen(open);
        s.setOpeningTime(from);
        s.setClosingTime(to);
        return s.isOrdersForLaterAt(LocalTime.parse(now));
    }

    @Test
    void ordersForLaterOnlyWhenClosedByTheClock() {
        assertThat(later(true, "09:00", "21:00", "22:00")).isTrue();
        assertThat(later(true, "09:00", "21:00", "03:00")).isTrue();
        assertThat(later(true, "20:00", "02:00", "12:00")).isTrue();
        assertThat(later(true, "09:00", "21:00", "12:00")).isFalse(); // open
        assertThat(later(false, "09:00", "21:00", "22:00")).isFalse(); // closed by the owner
        assertThat(later(true, null, null, "22:00")).isFalse();
        assertThat(later(true, "09:00", "10:30", "22:00")).isFalse(); // no 2-hour slot fits
        assertThat(later(true, "bad", "21:00", "22:00")).isFalse();
    }
}
