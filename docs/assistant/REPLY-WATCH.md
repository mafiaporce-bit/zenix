# ZENIX v2.98 — watch one Gmail conversation

This cumulative patch builds on Claude's source export at 936aa0f. Apply to
a private test branch of the matching repo. Keep the original signing file and
do not publish the existing repo's `latest` APK until it works on a device.
See GMAIL-SETUP.md to enable Gmail, add a Google test user and register the
signing certificate. The orb, voice code and original build workflow are unchanged.

## Use it

1. In Android ZENIX Chat, tap **Search Gmail · read only**. Connect your Google
   account and search for a sent email or other message in the conversation.
2. Tap **Watch this conversation** next to the matching result. Check the
   subject and account, then tap **Start watch**. The app snapshots the messages
   currently in that exact Gmail thread before scheduling the watch.
3. ZENIX checks that thread on the phone while the app is closed. Android
   schedules the work roughly every 15 minutes or later, not at a guaranteed
   time. The watch ends after the first new inbox message or after seven days.
4. Open the same Gmail panel to see the watch's status and last successful
   check, cancel the watch, or reconnect and resume it if paused. Disconnecting
   the same Google account cancels the pending watch.

Only one conversation can be watched at a time. This watches
new *inbox messages* in the selected thread, not new threads or replies Gmail
immediately labels as spam, archives, or files outside the inbox. Messages sent
by you, drafts and messages already present at setup don't trigger it. The
notification contains no subject, sender, or message text. Notification
permission and the Gmail reply watches channel must be enabled. The app uses
Google's existing read-only authorization and never opens a consent screen
from the background. If silent authorization fails and needs your attention,
the watch pauses. No AI provider receives the watch, and it can't send,
modify, or delete mail. The phone must be online when Android runs the check;
force-stopping the app and battery restrictions can prevent or delay checks.

The app stores only its own local watch state (account, thread and already-seen
message IDs, deadline and result). It does not persist Google tokens or email
contents and does not back up the watch file. On detection it records completion
before posting a generic notification to prevent duplicate alerts after restart.
If Android kills the app between those steps, the finished state can still be
seen in the Gmail panel even if a notification wasn't posted.

## On-device acceptance check

Use a test Gmail account and a second account. Send a message, confirm there is
no alert for existing mail, arm a watch, close ZENIX normally, send a reply
from the second account, and confirm one alert. Check that a subsequent reply
does not alert again. Repeat with cancel before reply, notifications disabled,
consent revoked, temporary offline, and a reboot. Confirm only the selected
account/thread is checked. For a development device, a developer can use
`adb shell cmd jobscheduler run -f com.jpsums.zenix 29891`
to trigger an armed job for testing; also test natural scheduling.

The source-level Chat tests and 11 executable Java reply-filter cases pass.
No signed Android build, real Google consent or device scheduling was verified
in this workspace. The v2.98 text export does not include the private signing
binary. Don't create a new key to update the existing installed APK.

References: [Gmail threads.get](https://developers.google.com/workspace/gmail/api/reference/rest/v1/users.threads/get),
[Google Android authorization](https://developer.android.com/identity/authorization),
[Android periodic scheduling](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work).
