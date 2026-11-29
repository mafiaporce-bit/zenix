package com.jpsums.zenix;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

final class CalendarAgendaRules {
    private CalendarAgendaRules() {}
    static long dayStart(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toInstant().toEpochMilli();
    }
    static long asLocalAllDay(long utcMillis, ZoneId device) {
        return dayStart(Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate(), device);
    }
    static List<long[]> free(long start, long end, List<long[]> busy, long minMillis) {
        List<long[]> ranges = new ArrayList<>();
        for (long[] b : busy) {
            long s=Math.max(b[0],start), e=Math.min(b[1],end);
            if(s<e) ranges.add(new long[]{s,e});
        }
        ranges.sort((a,b)->Long.compare(a[0],b[0]));
        List<long[]> out = new ArrayList<>();
        long cursor=start;
        for(long[] range:ranges) {
            if(range[0]-cursor>=minMillis) out.add(new long[]{cursor,range[0]});
            cursor=Math.max(cursor,range[1]);
        }
        if(end-cursor>=minMillis) out.add(new long[]{cursor,end});
        return out;
    }
}
