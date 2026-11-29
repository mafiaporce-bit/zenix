package com.jpsums.zenix;

/** Decide only from a completed exact-thread read; a failed or pre-deadline read proves nothing. */
final class GmailFollowupOutcome {
    static final long FINAL_CHECK_GRACE_MS = 24L * 60 * 60 * 1000;

    private GmailFollowupOutcome() {}

    static String decide(String result, long checkedFrom, long deadline, boolean deadlineFollowup) {
        if ("found".equals(result)) return "found";
        if ("checked".equals(result)) {
            return deadlineFollowup && checkedFrom >= deadline ? "no_reply" : "waiting";
        }
        if ("pause".equals(result)) return "paused";
        return "check_failed";
    }

    static boolean eligibilityEnded(long now, long deadline, boolean deadlineFollowup) {
        return now >= deadline && (!deadlineFollowup || now - deadline >= FINAL_CHECK_GRACE_MS);
    }
}
