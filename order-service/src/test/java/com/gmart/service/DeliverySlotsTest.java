package com.gmart.service;

import com.gmart.web.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliverySlotsTest {

    private static Instant india(String dateTime) {
        return LocalDateTime.parse(dateTime).atZone(ZoneId.of("Asia/Kolkata")).toInstant();
    }

    private static List<String> starts(String open, String close, String now) {
        return DeliverySlots.available(open, close, india(now), 30).stream()
                .map(s -> LocalDateTime.ofInstant(s.start(), ZoneId.of("Asia/Kolkata")).toString()).toList();
    }

    @Test
    void offersTheRestOfTodayAndAllOfTomorrowWithinOpeningHours() {
        // 21:00 to 22:00 is too short for a slot
        assertThat(starts("09:00", "22:00", "2026-12-26T15:10")).containsExactly(
                "2026-12-26T17:00", "2026-12-26T19:00",
                "2026-12-27T09:00", "2026-12-27T11:00", "2026-12-27T13:00", "2026-12-27T15:00", "2026-12-27T17:00", "2026-12-27T19:00");
    }

    @Test
    void aSlotStartingWithinTheLeadTimeIsNotOffered() {
        assertThat(starts("09:00", "19:00", "2026-12-26T16:30")).startsWith("2026-12-26T17:00");
        assertThat(starts("09:00", "19:00", "2026-12-26T16:31")).startsWith("2026-12-27T09:00");
    }

    @Test
    void storesWithoutHoursOrOpenAllDayDeliverInDaytimeSlots() {
        List<String> none = starts(null, null, "2026-12-26T01:00");
        assertThat(none).hasSize(14).startsWith("2026-12-26T08:00").endsWith("2026-12-27T20:00");
        assertThat(starts("06:00", "06:00", "2026-12-26T01:00")).isEqualTo(none);
        assertThat(starts("oops", "22:00", "2026-12-26T01:00")).isEqualTo(none);
    }

    @Test
    void storesOpenPastMidnightKeepTheirLateSlots() {
        assertThat(starts("20:00", "02:00", "2026-12-26T23:00")).containsExactly(
                "2026-12-27T00:00", "2026-12-27T20:00", "2026-12-27T22:00");
        assertThat(starts("20:00", "04:00", "2026-12-26T00:10")).containsExactly(
                "2026-12-26T02:00", "2026-12-26T20:00", "2026-12-26T22:00",
                "2026-12-27T00:00", "2026-12-27T02:00", "2026-12-27T20:00", "2026-12-27T22:00");
    }

    @Test
    void storesOpenLessThanTwoHoursHaveNoSlots() {
        assertThat(starts("09:00", "10:30", "2026-12-26T01:00")).isEmpty();
    }

    @Test
    void onlyOfferedSlotsCanBeChosen() {
        Instant now = india("2026-12-26T15:10");
        assertThat(DeliverySlots.choose("09:00", "22:00", india("2026-12-26T17:00"), now, 30).end()).isEqualTo(india("2026-12-26T19:00"));
        for (String bad : List.of("2026-12-26T15:00", "2026-12-26T17:30", "2026-12-26T23:00", "2026-12-28T09:00", "2025-12-26T17:00")) {
            assertThatThrownBy(() -> DeliverySlots.choose("09:00", "22:00", india(bad), now, 30)).as(bad)
                    .isInstanceOf(BusinessException.class).hasMessageContaining("no longer available");
        }
    }

    @Test
    void aPaidOrderKeepsItsSlotUntilItCannotArriveInTime() {
        Instant slot = india("2026-12-26T17:00");
        assertThat(DeliverySlots.paid(slot, india("2026-12-26T16:45"), 30).end()).isEqualTo(india("2026-12-26T19:00"));
        assertThat(DeliverySlots.paid(slot, india("2026-12-26T18:30"), 30).start()).isEqualTo(slot);
        assertThatThrownBy(() -> DeliverySlots.paid(slot, india("2026-12-26T18:31"), 30)).hasMessage("The delivery time you chose has passed");
    }

    @Test
    void labelsAreInIndiaTime() {
        assertThat(DeliverySlots.label(Date.from(india("2026-12-26T17:00")), Date.from(india("2026-12-26T19:00")))).isEqualTo("Sat 26 Dec, 5 PM to 7 PM");
        assertThat(DeliverySlots.label(Date.from(india("2026-12-26T09:30")), Date.from(india("2026-12-26T11:30")))).isEqualTo("Sat 26 Dec, 9:30 AM to 11:30 AM");
        assertThat(DeliverySlots.label(null, null)).isNull();
    }
}
