package com.jpsums.zenix;
public final class GmailFollowupOutcomeTest {
    private static final long DEADLINE = 2000L;
    private static void expect(String expected, String result, long checkedFrom, boolean optedIn) {
        String actual = GmailFollowupOutcome.decide(result, checkedFrom, DEADLINE, optedIn);
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }
    public static void main(String[] unused) {
        expect("waiting", "checked", DEADLINE-1, true);
        expect("no_reply", "checked", DEADLINE, true);
        expect("no_reply", "checked", DEADLINE+1, true);
        expect("waiting", "checked", DEADLINE+1, false);
        expect("found", "found", DEADLINE-1, true);
        expect("found", "found", DEADLINE+1, true);
        expect("paused", "pause", DEADLINE+1, true);
        expect("check_failed", "failed", DEADLINE+1, true);
        expect("check_failed", null, DEADLINE+1, true);
        if (GmailFollowupOutcome.eligibilityEnded(DEADLINE, DEADLINE, true)) throw new AssertionError("deadline is not grace end");
        if (!GmailFollowupOutcome.eligibilityEnded(DEADLINE, DEADLINE, false)) throw new AssertionError("plain watch expires");
        if (!GmailFollowupOutcome.eligibilityEnded(DEADLINE + GmailFollowupOutcome.FINAL_CHECK_GRACE_MS,
                DEADLINE, true)) throw new AssertionError("grace end");
        System.out.println("12 Gmail follow-up outcome cases passed.");
    }
}
