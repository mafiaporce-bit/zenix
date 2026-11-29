package com.jpsums.zenix;

import java.util.Collection;
import java.util.Set;

/** Decide with Gmail IDs and system labels only. No model or text from mail. */
final class GmailWatchRules {
    private GmailWatchRules() {}

    static boolean isNewIncoming(String id, Collection<String> labels, Set<String> baseline) {
        if (id == null || id.isEmpty() || baseline.contains(id)) return false;
        // Fail closed when Gmail doesn't identify the message as received in the inbox.
        return labels.contains("INBOX") && !labels.contains("SENT") && !labels.contains("DRAFT")
                && !labels.contains("SPAM") && !labels.contains("TRASH");
    }
}
