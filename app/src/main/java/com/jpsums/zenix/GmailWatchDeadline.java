package com.jpsums.zenix;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

final class GmailWatchDeadline {
    static final long MAX_WINDOW_MS = 7L * 24 * 60 * 60 * 1000;

    private GmailWatchDeadline() {}

    /** End of date in the phone's zone, or an elapsed duration. Zero means reject. */
    static long resolve(String spec, long now, ZoneId zone) {
        try {
            spec = spec.trim().toLowerCase(Locale.ROOT);
            if (spec.isEmpty()) return now + MAX_WINDOW_MS;
            if (spec.matches("days:[1-7]")) return now + Integer.parseInt(spec.substring(5)) * (MAX_WINDOW_MS / 7);
            LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
            LocalDate day;
            if (spec.equals("today")) day = today;
            else if (spec.equals("tomorrow")) day = today.plusDays(1);
            else if (spec.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) day = LocalDate.parse(spec);
            else day = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.valueOf(spec.toUpperCase(Locale.ROOT))));
            long end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            return end > now && end - now <= MAX_WINDOW_MS ? end : 0;
        } catch (RuntimeException invalid) {
            return 0;
        }
    }
}
