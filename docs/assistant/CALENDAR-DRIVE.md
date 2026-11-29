# Calendar and Drive previews

## Calendar

In Android Chat, try **What's on my calendar tomorrow?** or **When am I free today?**
The private read-only screen uses visible calendars synced to the current Android
profile. If asked, grant calendar read permission in Android. No Google OAuth
setup is needed for calendars already synced on the phone. Nothing from this
screen is written, backed up or forwarded to any model.

The agenda includes visible, non-cancelled/non-declined recurring instances.
Openings are 30+ minutes between 08:00 and 20:00 in the phone's timezone
(after now for today), based on busy/tentative events only. This is not a
team availability check or a guarantee that unsynced schedules are free.
Test on the signed APK with a synced calendar, a recurring event, a busy
all-day event, overlapping events and calendar access denied.

## Drive

Try **Search Drive: <filename prefix>**. Tap **Connect Google Drive** and finish
Google's account/consent screen. Search a filename prefix; choose a matching
result to open it in Drive. The app requests Drive metadata read-only and
fetches a maximum of 20 file IDs/titles on demand. It does not read file contents,
create, move, share or delete files. Folder/Drive selection, shared-drive-wide
search and background search are not included. App-stored tokens and metadata
are not persisted. Use **Disconnect Drive access** in the connected screen to
request permission revocation; use Google Account controls if that fails.

Activate the [Drive API](https://developers.google.com/workspace/drive/api/guides/enable-sdk)
in ZENIX's Google Cloud project, add the metadata read-only scope to the OAuth
configuration and use your authorized test Google account. Reuse the same
Android OAuth client/signing certificate configuration described in GMAIL-SETUP.md.
Google may require [OAuth verification](https://developers.google.com/workspace/drive/api/guides/api-specific-auth)
before wider distribution.

## Checks

The local Java logic and JavaScript Chat routes are tested. Native Android
Calendar access, real Google OAuth and Drive lookup still require signed-APK
testing on a phone. No production Google account was accessed.
