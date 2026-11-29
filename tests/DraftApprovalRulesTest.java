package com.jpsums.zenix;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;

public final class DraftApprovalRulesTest {
    private static void check(boolean pass) {
        if (!pass) throw new AssertionError("draft review validation");
    }
    public static void main(String[] args) {
        check(Arrays.equals(DraftApprovalRules.recipients("a@example.com, b@example.com"),new String[]{"a@example.com","b@example.com"}));
        check(DraftApprovalRules.recipients("a@example.com\nBcc:evil@example.com") == null);
        check(DraftApprovalRules.recipients("a@example.com?cc=evil@example.com") == null);
        check(DraftApprovalRules.recipients("a@example.com,") == null);
        check(DraftApprovalRules.recipients("a..b@example.com") == null);
        check(DraftApprovalRules.recipients("a@.example.com") == null);
        check(DraftApprovalRules.simpleMailbox("Accounts <team@example.com>").equals("team@example.com"));
        check(DraftApprovalRules.simpleMailbox("a@example.com, b@example.com").isEmpty());
        check(DraftApprovalRules.simpleMailbox("Accounts <team@example.com>\r").isEmpty());
        check(DraftApprovalRules.simpleMailbox("a@example.com or <b@example.com>").isEmpty());
        check(DraftApprovalRules.safeText("Hi\nTest",100,true));
        check(!DraftApprovalRules.safeText("Hi\nTest",100,false));
        check(!DraftApprovalRules.safeText("Hi\u202eTest",100,true));
        check(DraftApprovalRules.exactLocalTime("2026-12-02 14:31", ZoneId.of("Asia/Dubai")).equals(Instant.parse("2026-12-02T10:31:00Z").toEpochMilli()));
        check(DraftApprovalRules.exactLocalTime("2026-02-30 14:31", ZoneId.of("Asia/Dubai")) == null);
        check(DraftApprovalRules.exactLocalTime("2026-11-01 01:30", ZoneId.of("America/New_York")) == null);
        check(DraftApprovalRules.exactLocalTime("2026-03-08 02:30", ZoneId.of("America/New_York")) == null);
        System.out.println("17 draft validation checks passed");
    }
}
