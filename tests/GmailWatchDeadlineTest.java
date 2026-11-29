package com.jpsums.zenix;

import java.time.Instant;
import java.time.ZoneId;

public final class GmailWatchDeadlineTest {
    private static final ZoneId UAE = ZoneId.of("Asia/Dubai");
    private static long epoch(String time) { return Instant.parse(time).toEpochMilli(); }
    private static void check(String input, String want) {
        long now = epoch("2026-11-29T20:30:00Z"); // Monday 00:30 in Abu Dhabi
        long actual = GmailWatchDeadline.resolve(input, now, UAE);
        long expected = want == null ? 0L : epoch(want);
        if (actual != expected) throw new AssertionError(input + ": " + actual + " != " + expected);
    }
    public static void main(String[] args) {
        check("friday","2026-12-04T20:00:00Z");
        check("today","2026-11-30T20:00:00Z");
        check("monday","2026-11-30T20:00:00Z");
        check("tomorrow","2026-12-01T20:00:00Z");
        check("2026-12-02","2026-12-02T20:00:00Z");
        check("days:3","2026-12-02T20:30:00Z");
        check("","2026-12-06T20:30:00Z");
        check("days:8", null);
        check("2026-11-29", null);
        check("2026-12-07", null);
        check("2026-02-30", null);
        check("next week", null);
        // Inclusive local date stays correct across a daylight-saving transition.
        long spring = epoch("2027-03-14T05:30:00Z"); // 00:30 New York on DST change day
        if (GmailWatchDeadline.resolve("today", spring, ZoneId.of("America/New_York")) != epoch("2027-03-15T04:00:00Z"))
            throw new AssertionError("DST local midnight");
        System.out.println("Gmail watch deadline cases: 13 passed.");
    }
}
