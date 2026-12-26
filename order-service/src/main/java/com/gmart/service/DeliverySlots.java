package com.gmart.service;

import com.gmart.web.BusinessException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The 2-hour delivery slots a customer can choose: today and tomorrow, within the store's opening hours. */
public final class DeliverySlots {

    public record Slot(Instant start, Instant end) {
    }

    /** A slot as shown to a customer; {@code full}: the store has as many orders for it as it can deliver. */
    public record Offer(Instant start, Instant end, boolean full) {
    }

    static final Duration LENGTH = Duration.ofHours(2);
    /** All stores are in India (same rule as store-service). */
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    /** Slots offered by stores that are open round the clock or set no hours. */
    private static final LocalTime DAY_START = LocalTime.of(8, 0);
    private static final LocalTime DAY_END = LocalTime.of(22, 0);

    private DeliverySlots() {
    }

    /** Slots starting at least {@code leadMinutes} from now, soonest first. {@code opening}/{@code closing} are "HH:mm" or null. */
    public static List<Slot> available(String opening, String closing, Instant now, int leadMinutes) {
        LocalTime from = DAY_START;
        LocalTime to = DAY_END;
        LocalTime open = parse(opening);
        LocalTime close = parse(closing);
        if (open != null && close != null && !open.equals(close)) {
            from = open;
            to = close;
        }
        LocalDate today = now.atZone(ZONE).toLocalDate();
        Instant earliest = now.plus(Duration.ofMinutes(leadMinutes));
        List<Slot> slots = new ArrayList<>();
        // Yesterday too: a store open 20:00-02:00 still has slots after midnight
        for (LocalDate day = today.minusDays(1); !day.isAfter(today.plusDays(1)); day = day.plusDays(1)) {
            ZonedDateTime end = (to.isAfter(from) ? day : day.plusDays(1)).atTime(to).atZone(ZONE);
            for (ZonedDateTime s = day.atTime(from).atZone(ZONE); !s.plus(LENGTH).isAfter(end); s = s.plus(LENGTH)) {
                if (!s.toInstant().isBefore(earliest) && !s.toLocalDate().isAfter(today.plusDays(1))) {
                    slots.add(new Slot(s.toInstant(), s.plus(LENGTH).toInstant()));
                }
            }
        }
        return slots;
    }

    /** The slot starting at {@code start}, if the customer can still choose it. */
    static Slot choose(String opening, String closing, Instant start, Instant now, int leadMinutes) {
        return available(opening, closing, now, leadMinutes).stream().filter(s -> s.start().equals(start)).findFirst()
                .orElseThrow(() -> new BusinessException("That delivery time is no longer available. Please choose another one.", 409));
    }

    /**
     * The slot of an order that is already paid for. It was checked before the customer paid, so taking a
     * while to pay is fine as long as the order can still arrive before the slot ends.
     */
    static Slot paid(Instant start, Instant now, int leadMinutes) {
        Slot slot = new Slot(start, start.plus(LENGTH));
        if (slot.end().isBefore(now.plus(Duration.ofMinutes(leadMinutes)))) {
            throw new BusinessException("The delivery time you chose has passed", 409);
        }
        return slot;
    }

    /** "Sat 26 Dec, 5 PM to 7 PM" for emails and notifications; null when the order has no slot. */
    public static String label(Date start, Date end) {
        if (start == null || end == null) return null;
        ZonedDateTime s = start.toInstant().atZone(ZONE);
        return s.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)) + ", " + time(s) + " to " + time(end.toInstant().atZone(ZONE));
    }

    private static String time(ZonedDateTime t) {
        return t.format(DateTimeFormatter.ofPattern(t.getMinute() == 0 ? "h a" : "h:mm a", Locale.ENGLISH));
    }

    private static LocalTime parse(String hhmm) {
        try {
            return hhmm == null || hhmm.isBlank() ? null : LocalTime.parse(hhmm.trim());
        } catch (java.time.format.DateTimeParseException e) {
            return null; // store-service treats unreadable hours as always open too
        }
    }
}
