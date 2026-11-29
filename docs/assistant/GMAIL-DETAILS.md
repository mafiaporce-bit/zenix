# Check due-date or refund candidates from a selected Gmail match

In the Android Gmail panel, take any matching result and tap **Check payment or
refund details**, then **Check preview**. ZENIX requests only the short Gmail
snippet for that exact message ID; it never requests the body or attachments.
The phone looks for payment or refund keywords next to explicit dates (with
year) and currency-coded amounts. The screen quotes the wording and identifies
the subject/sender/date. Missing, ambiguous, or partial snippets can miss facts
or show multiple possible values. Confirm in original mail; results are not proof
of any obligation, payment, or settled refund.

For a recognized current/future date, optionally tap **Choose reminder time**,
pick the date and approve the exact local date/time. The user may adjust the
suggested morning time. The generic reminder is shown in **Active tasks** and
contains no email text, sender, subject, or financial details. Notification
and Android alarm delivery rules apply. The app does not pay, send, change a
subscription or transmit snippets to any AI model.

Tests: `node --test tests/gmail-details.test.mjs`; compile and run Java
`GmailDetailRulesTest.java` with `GmailDetailRules.java`.
Gmail get fields: https://developers.google.com/workspace/gmail/api/reference/rest/v1/users.messages/get
A signed test APK and authorized dummy Gmail account are still required to
verify the snippets and reminder end to end.
