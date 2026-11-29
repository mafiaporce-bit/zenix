package com.jpsums.zenix;
import java.util.List;
import java.util.Set;

public class GmailWatchRulesTest {
    private static void check(boolean want, String id, List<String> labels) {
        boolean actual = GmailWatchRules.isNewIncoming(id, labels, Set.of("prior","prior2"));
        if (want != actual) throw new AssertionError(id + " " + labels);
    }
    public static void main(String[] args) {
        check(false, "prior", List.of("INBOX", "UNREAD"));
        check(true, "new", List.of("INBOX", "UNREAD"));
        check(true, "new", List.of("INBOX"));
        check(false, "new", List.of("SENT"));
        check(false, "new", List.of("INBOX", "SENT"));
        check(false, "new", List.of("INBOX", "DRAFT"));
        check(false, "new", List.of("INBOX", "TRASH"));
        check(false, "new", List.of("INBOX", "SPAM"));
        check(false, "new", List.of("CATEGORY_UPDATES"));
        check(false, "new", List.of());
        check(false, "", List.of("INBOX"));
        System.out.println("Gmail label and baseline checks: 11 passed.");
    }
}
