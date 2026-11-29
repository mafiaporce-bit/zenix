# Gmail deadline follow-up (Android)
In **Watch this Gmail conversation?**, optionally select **Also notify me if
the final check finds no reply** and review the selected subject, Gmail
account, follow-up recipient, and deadline before starting. The existing watch
still alerts if it sees a new inbox reply first. With the additional option
selected, reaching the deadline alone does not trigger a no-reply alert.
A check has to start at or after the deadline, successfully read the same
Gmail thread, and find no new inbox reply. If a late reply is already visible
when it checks, it reports that reply instead of suggesting another email.

Android may delay the final check. Temporary failures can retry on Android’s
normal cadence for up to 24 hours after the deadline. If Gmail asks for
permission again or the scheduled job is unavailable, Active tasks shows
a paused state; reconnect the original account and resume within that
window. After the grace window the state is **final check could not be
completed**, not “no reply.” Pending, most recent failed check and
verified result are distinct. Notifications must be allowed to alert.

After a verified no-reply result, tap **Prepare a follow-up draft** in
Active tasks or the Gmail watch screen. ZENIX offers an editable follow-up
with the selected subject and an unambiguous recipient when available.
Review the recipient, subject, and body in the existing approval editor.
ZENIX does not send email or create a Gmail server draft; the approval
editor only hands off to the device’s mail composer, where you decide what
to do. The watched inbox filter does not include archived, spam, or
separate-thread messages. Do not take a no-reply alert as proof that nobody
responded across all of those places.

When enabled, ZENIX keeps the optional subject and recipient in the same
private, excluded-from-backup watch file; they are cleared on cancellation,
a reply found, a final check failure, replacement, or clearing the
no-reply result. Mail contents and Google access/refresh tokens are not stored
there. Notifications do not contain the mailbox, recipient, or subject.

On-device acceptance with test accounts: run a short deadline watch, verify
that an early check and deadline do not trigger by themselves, and verify the
successful post-deadline read triggers exactly one alert only for a thread with
no new inbox reply. Repeat with forced offline/auth failure, a new inbox
reply, cancellation while a poll is running, and notification access
disabled. Verify the draft stays local until a user-confirmed composer handoff
and that nothing is sent automatically. Local tests do not exercise Google
authorization, Android job delivery, or actual device notification timing.
