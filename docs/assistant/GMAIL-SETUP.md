# ZENIX v2.98 — Gmail connection preview

This changed-files update is cumulative. It includes local project follow-ups,
Android Gmail search and the native reply watcher in REPLY-WATCH.md. See CHAT-WATCH.md for the new chat flow. Base: Claude's ZENIX v2.98, commit
936aa0f. Apply the app/ and tests/ files to a branch of the matching repository.
If Claude is on a newer commit, merge the changes instead of overwriting files.
Do not merge to main or use the existing publish workflow until the test build
passes: the existing workflow can update the public-facing latest release.

## What is built
- In Android Chat, tap **Search Gmail · read only**, or type
  `Search Gmail: from:sender@example.com newer_than:7d`.
- Tap **Connect Gmail** and follow Google's account and authorization flow.
  Check the email address displayed in the native Gmail panel, then tap Search.
- Results show up to five matching messages' subjects, senders and dates.
  This panel cannot send, modify, delete or download messages/attachments.
  Mail data is not stored in Chat or sent to an AI model. Background checks only
  run for a conversation you explicitly choose to watch. No app-stored refresh
  tokens, backend, or new Android runtime permissions.
- The interactive search session clears when the panel is backgrounded; an
  explicitly armed reply watch is separate. To remove the Google grant,
  tap **Disconnect Google access** while connected, or remove ZENIX from your
  Google Account's third-party connections. A local session reset alone does
  not revoke the Google grant.
- The orb, native voice fingerprint and signing configuration are unchanged.
  Browser/Netlify builds do not have this Android connector.

Gmail search needs Google's restricted `gmail.readonly` scope. Gmail does not
allow search queries with the narrower `gmail.metadata` scope. This implementation
uses the read-only grant but requests header fields only for the matched messages.
See [Gmail list](https://developers.google.com/workspace/gmail/api/reference/rest/v1/users.messages/list)
and [Gmail scopes](https://developers.google.com/workspace/gmail/api/auth/scopes).

## Configure Google and test without changing your installed app

1. In a Google Cloud project you own, enable **Gmail API**. Configure the OAuth
   app for testing and add the Google account you will test with. Workspace
   accounts may require admin approval.
2. Register Android package `com.jpsums.zenix` with the **SHA-1 certificate
   fingerprint of the signing key used for the test APK**. Keep the original
   app/zenix-debug.keystore in your private repo. The text export intentionally
   doesn't contain the binary, and the ZIP does not supply or replace it. Don't
   share your signing key, Google password, or client secret. Refer to
   [Android authorization setup](https://developer.android.com/identity/authorization).
3. Use a local Android Studio build, or private CI that does not publish to
   `latest`, using the repo's existing supported Gradle setup. Prefer a separate
   test device/profile and a test Gmail account with dummy messages. Back up
   installed app data before testing an in-place signed upgrade.
4. Verify: cancel Google consent (no search); grant access (correct account
   appears); search a known sender (header rows match); search an unlikely
   term (no results); test airplane mode and expired consent; background or lock
   the phone (no results surfaced); disconnect then reconnect (consent
   required again). Verify existing typed follow-ups and the orb still work.
5. For distribution outside test users, review Google's OAuth verification
   requirements for restricted scopes before shipping.

## Verification in this handoff

`node --test tests/*.test.mjs` exercises real Chat entry routing with stubbed
native calls, privacy gates and static Gmail request constraints. The Android
manifest and JS syntax were checked. The export's original signing-file test
cannot pass without its private binary. No Android SDK build, real sign-in,
or on-device Gmail search was performed here. Do not treat this as a tested APK.
