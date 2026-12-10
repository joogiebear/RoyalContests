package com.mystipixel.royalcontests.contest;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Clock arithmetic for the interval schedule. Pure, so it can be tested without a server.
 *
 * <p>Contests start at {@code offset + k * interval} ms since the epoch, for whole k: a 1h interval with
 * a 15m offset is every hour at :15, the same across restarts. {@code k} is the slot, which picks the
 * event and its crops.
 */
public final class Schedule {

    private Schedule() {
    }

    /** The slot whose start is the first at or after {@code now}. */
    public static long nextSlot(long now, long interval, long offset) {
        return Math.floorDiv(now - offset + interval - 1, interval);
    }

    public static long startOf(long slot, long interval, long offset) {
        return slot * interval + offset;
    }

    /**
     * {@link #nextSlot(long, long, long)} on the wall clock of {@code zone}: with a 1d interval and an 18h
     * offset, contests start at 18:00 local time all year, across daylight saving changes.
     */
    public static long nextSlot(long now, long interval, long offset, ZoneId zone) {
        long local = now + zone.getRules().getOffset(Instant.ofEpochMilli(now)).getTotalSeconds() * 1000L;
        long slot = nextSlot(local, interval, offset);
        // the zone's offset at the slot's start can differ from now's around a daylight saving change
        while (startOf(slot, interval, offset, zone) < now) {
            slot++;
        }
        while (startOf(slot - 1, interval, offset, zone) >= now) {
            slot--;
        }
        return slot;
    }

    /**
     * When {@code slot} starts, with slots counted on the wall clock of {@code zone}. A start that falls in
     * a daylight saving gap moves forward by the gap; one in an overlap takes the earlier instant.
     */
    public static long startOf(long slot, long interval, long offset, ZoneId zone) {
        long local = startOf(slot, interval, offset);
        LocalDateTime wall = LocalDateTime.ofEpochSecond(Math.floorDiv(local, 1000L),
                (int) Math.floorMod(local, 1000L) * 1_000_000, ZoneOffset.UTC);
        return wall.atZone(zone).toInstant().toEpochMilli();
    }
}
