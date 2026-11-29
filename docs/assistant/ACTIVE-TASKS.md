# Active tasks dashboard (Android)

Open Chat → **Active tasks** or type **Show my active tasks** while ZENIX is
in the foreground and the phone is unlocked. This native screen displays the
Gmail reply watch, ZENIX-scheduled reminders/alarms, routines, and internet
checks. Refresh to pull status from their native stores. It lists observable
states, deadlines/next times and the last successful check where available,
but does not claim that an alarm was shown after its due time. External Clock
alarms are not managed here. To resume a paused Gmail watch, reconnect to
the same account in the existing Gmail panel.

You can cancel one item at a time from this screen after reviewing the item
in an Android confirmation dialog. It stops future checks and alerts; a
routine or reminder already dispatched may have started. No writes to Google
services occur in this screen. The Android recent-apps thumbnail and screenshots
are blocked; task titles are not forwarded into Chat or to an AI model.

Signed-device acceptance (use test accounts): create two reminders, two test
routines and two internet checks; create a Gmail watch. Open the dashboard,
confirm that times and states are accurate, cancel just one of each kind, then
return to Chat, reopen the app, and check that the cancelled items stay gone
while the others remain. Cancel the watched thread before an inbound reply and
verify it does not notify. Test notifications disabled, a paused Gmail watch,
and a device locked before opening the page. Local source/JavaScript tests do
not exercise Android services or signing.
