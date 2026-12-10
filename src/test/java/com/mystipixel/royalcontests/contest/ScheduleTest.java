package com.mystipixel.royalcontests.contest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScheduleTest {

    private static final long HOUR = 3_600_000L;
    private static final long QUARTER = 900_000L;

    @Test
    void nextSlotIsTheFirstStartAtOrAfterNow() {
        assertEquals(10, Schedule.nextSlot(10 * HOUR, HOUR, 0));
        assertEquals(11, Schedule.nextSlot(10 * HOUR + 1, HOUR, 0));
        assertEquals(10 * HOUR + QUARTER, Schedule.startOf(Schedule.nextSlot(10 * HOUR, HOUR, QUARTER), HOUR, QUARTER));
    }

    @Test
    void startsLandOnTheOffset() {
        long start = Schedule.startOf(Schedule.nextSlot(123_456_789L, HOUR, QUARTER), HOUR, QUARTER);
        assertEquals(QUARTER, start % HOUR);
    }

    @Test
    void utcZoneMatchesThePlainSchedule() {
        long now = 123_456_789_000L;
        long slot = Schedule.nextSlot(now, HOUR, QUARTER);
        assertEquals(slot, Schedule.nextSlot(now, HOUR, QUARTER, java.time.ZoneOffset.UTC));
        assertEquals(Schedule.startOf(slot, HOUR, QUARTER), Schedule.startOf(slot, HOUR, QUARTER, java.time.ZoneOffset.UTC));
    }

    @Test
    void dailySlotsKeepTheirLocalTimeAcrossDaylightSaving() {
        java.time.ZoneId zone = java.time.ZoneId.of("America/Chicago");
        long day = 24 * HOUR;
        long offset = 18 * HOUR;
        // the week US clocks go back: 2026-11-01
        long now = java.time.ZonedDateTime.of(2026, 10, 29, 12, 0, 0, 0, zone).toInstant().toEpochMilli();
        long slot = Schedule.nextSlot(now, day, offset, zone);
        for (int i = 0; i < 6; i++) {
            long start = Schedule.startOf(slot + i, day, offset, zone);
            java.time.ZonedDateTime local = java.time.Instant.ofEpochMilli(start).atZone(zone);
            assertEquals(18, local.getHour());
            assertEquals(0, local.getMinute());
            assertEquals(29 + i, local.getDayOfMonth() + (local.getMonthValue() == 11 ? 31 : 0));
        }
    }

    @Test
    void nextSlotIsNeverInThePast() {
        java.time.ZoneId zone = java.time.ZoneId.of("Asia/Kolkata");
        for (long now = 0; now < 3 * 24 * HOUR; now += 7 * 60_000L) {
            long slot = Schedule.nextSlot(now, HOUR, 0, zone);
            long start = Schedule.startOf(slot, HOUR, 0, zone);
            assertEquals(true, start >= now);
            assertEquals(true, Schedule.startOf(slot - 1, HOUR, 0, zone) < now);
        }
    }
}
