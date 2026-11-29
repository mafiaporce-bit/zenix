package com.jpsums.zenix;
import java.time.LocalDate;

public class GmailDetailRulesTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        var bill=GmailDetailRules.candidates("Invoice AED 924.00 is due Dec 1, 2026.");
        check(bill.size()==1 && bill.get(0).dates.contains(LocalDate.of(2026,12,1)));
        check(bill.get(0).amounts.contains("AED 924.00") && bill.get(0).quote.endsWith("2026."));
        var refund=GmailDetailRules.candidates("Refund of 1,250.50 AED requested on 2026-11-28. This is not yet processed.");
        check(refund.size()==1 && refund.get(0).amounts.contains("1,250.50 AED") && refund.get(0).kind.equals("Refund wording"));
        check(refund.get(0).dates.contains(LocalDate.of(2026,11,28)));
        check(GmailDetailRules.candidates("AED 100 due by 1/12/26").get(0).dates.isEmpty());
        check(GmailDetailRules.candidates("Refund of 100 notified today").isEmpty());
        check(GmailDetailRules.candidates("Scheduled for 2026-10-02 with AED 95").isEmpty());
        check(GmailDetailRules.candidates("Due February 30, 2026").isEmpty());
        check(GmailDetailRules.candidates("Refund due 2 December 2026").size()==1);
        check(GmailDetailRules.candidates("Refund USD 30.1234").isEmpty());
        check(!GmailDetailRules.clean("A\u202eB").contains("\u202e"));
        check(GmailDetailRules.clean("x".repeat(2200)).length()==1200);
        System.out.println("12 Gmail detail-rule checks passed.");
    }
}
