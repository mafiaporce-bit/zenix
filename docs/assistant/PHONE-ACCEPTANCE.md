# ZENIX assistant upgrade: private acceptance checklist

Use a private v2.98 test branch. Do not publish a new latest release and do
not ask anyone to share a private signing key. Keep the original
`app/zenix-debug.keystore` where the base workflow expects it. Back up
installed-app data first, preferably test on a spare Android phone or profile,
and follow GMAIL-SETUP.md for the package/SHA-1 OAuth configuration.

## 1. Prove the one-alert behavior
- In a test inbox, send one message to a second account you control.
- In ZENIX Chat, type a watch request for that conversation, pick the correct
  thread, confirm your deadline, and close ZENIX normally.
- Reply from the second account. Expect one generic notification and a
  completed task. A second reply must not alert again. Android can delay polls.
- Repeat with Cancel before replying. Expect no alert.
- Repeat with old mail, a sent self-reply, a missed connection, Google consent
  revoked, Android do-not-disturb, notifications disabled and a reboot.
- Use the documented development job trigger only on this test phone; also
  verify a naturally scheduled run.

## 2. Verify before making it your everyday assistant
- Try a known Gmail match and a no-match query. Verify correct sender, subject,
  time and navigation. Never infer that no search result proves no reply.
- Check normal app launch, orb, typed chat and the existing voice path.
- Log the Android version, signing/build version, account type, exact step,
  expected and observed outcome for any failure. Do not include email or keys.

Run `bash scripts/verify-assistant.sh --build` with Android Studio/JDK/Gradle
available to execute checks and assemble a local signed debug APK. The script
does not install or upload an artifact. These are handoff instructions: live
OAuth, actual notifications and a signed APK have not been tested in this workspace.

## 3. The rest of the roadmap smoke test

- Calendar: test a timed event, all-day event, declined meeting and a real
  time gap, compare against the calendars currently visible on the phone.
- Tasks: cancel one of two sample reminders and confirm the other remains.
  Test cancel for a routine and an internet-condition check independently.
- Drafts: cancel in ZENIX then cancel in the native editor; neither should
  send or save. Verify recipients/attendees in the editor before acting.
- Memory: save, correct and forget a fictional project note; reload and
  distinguish it from a temporary note. Confirm the model feed has none of it.
- Private voice: install the local model and test start, cancellation,
  lock/background, normal Talk recovery and on-screen review. 
- Drive: enable Drive API and consent to filename lookup; search a known
  prefix and open the expected file. Denying consent should stay local.


## 4. New personal workflows and OpenAI

- Verify the briefing against a saved sample rota, a real overlap, and a
  local reminder. Deny Calendar permission and check that the app says why
  conflicts could not be checked.
- With a separate Gmail test thread, opt in to the deadline reminder.
  No new inbox reply + a successful final check should offer a draft.
  Revoked consent or lost connectivity must not claim there was no reply.
- Save a dummy project checkpoint and ask where you left off. Verify no
  context is inferred from old chats.
- Inspect a test email with an explicit date and currency amount. Review the
  quote, cancel one reminder, then confirm a generic reminder locally.
- Connect your own HTTPS relay following OPENAI-DIRECT.md. Cancel once at
  review to confirm zero API calls; then send a test prompt. Wrong token or
  service failures should not fall back to another provider.
