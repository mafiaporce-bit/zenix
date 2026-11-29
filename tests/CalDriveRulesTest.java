package com.jpsums.zenix;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

public class CalDriveRulesTest {
    static void eq(Object a, Object b) {
        if(!a.equals(b)) throw new AssertionError(a+" != "+b);
    }
    public static void main(String[] args) {
        eq(CalendarAgendaRules.asLocalAllDay(Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(),ZoneId.of("Asia/Dubai")),
            Instant.parse("2026-11-30T20:00:00Z").toEpochMilli());
        eq(CalendarAgendaRules.asLocalAllDay(Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(),ZoneId.of("America/New_York")),
            Instant.parse("2026-12-01T05:00:00Z").toEpochMilli());
        var gaps = CalendarAgendaRules.free(0,100,List.of(new long[]{-5,5},new long[]{10,25},new long[]{20,40},new long[]{70,100}),10);
        eq(gaps.size(),1); eq(gaps.get(0)[0],40L); eq(gaps.get(0)[1],70L);
        eq(CalendarAgendaRules.free(45,40,List.of(),10).size(),0);
        eq(DriveMetadataRules.filenameQuery("A's\\B"),"trashed = false and name contains 'A\\'s\\\\B'");
        eq(DriveMetadataRules.isSafeFileId("a_b-19"),true);
        eq(DriveMetadataRules.isSafeFileId("https://evil.test"),false);
        try { DriveMetadataRules.filenameQuery("foo\nbar"); throw new AssertionError("control accepted"); }
        catch(IllegalArgumentException expected) {}
        System.out.println("10 Calendar/Drive logic cases passed.");
    }
}
