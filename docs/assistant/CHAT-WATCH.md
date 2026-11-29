# ZENIX v2.98 — Gmail watch from Chat

Apply this cumulative changed-files ZIP to a **private test branch** of the
same ZENIX v2.98 repo (base 936aa0f). It replaces the earlier ZENIX update ZIPs.
Do not publish a release until Android testing passes. Keep your original
keystore and follow GMAIL-SETUP.md for the existing Google OAuth setup.

## Try this on the signed Android build

1. In Chat, type **Watch for a reply from the school until Friday**.
2. Connect Gmail if asked. ZENIX searches for “school” by keyword. If you use a
   specific email address instead, the search looks for mail to or from it.
   The keyword or address isn't sent to an AI model or saved in Chat.
3. Pick the matching result with **Watch this conversation**. Confirm the
   account, subject and deadline, then tap **Start watch**. Nothing is
   scheduled merely by typing the request or opening the search.
4. Use the **Active tasks** shortcut in Chat (or type **Show my active tasks**)
   to see the Gmail watch state and deadline, refresh, cancel or resume a
   paused watch. One watch at a time. This shortcut is for Gmail watches only,
   not a new dashboard for every existing ZENIX routine.

Accepted deadlines: today, tomorrow, a weekday, an ISO date (YYYY-MM-DD),
or “for 1 day” through “for 7 days.” Weekdays mean the nearest occurrence
including today; named dates last through the end of that date in the phone's
timezone. If you omit a deadline, the confirmation displays the seven-day
default. Unknown, past and over-limit deadlines don't start a job.

The watcher still looks for a new inbox message in the selected thread and
stops after one match. Android can delay polling; see REPLY-WATCH.md.
Nothing sends, modifies or deletes mail. The orb and voice are unchanged.

## Verification

29 JavaScript tests passed (including the actual typed Chat entry with stubbed
Android calls); 13 Java deadline cases and 11 Java reply-filter cases passed.
JavaScript syntax and Android manifest checks also passed. A full Android
compile, real Gmail sign-in and closed-app notification have not been tested
here; the text export lacks the existing signing key. Before publishing,
test both cancel-before-reply and exactly-one-alert behavior on your signed
APK using a test account.
