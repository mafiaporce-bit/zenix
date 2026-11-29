# Shift-day briefing (Android)

Type **Show my shift-day briefing** in ZENIX Chat. The secure native panel shows
your current shift if you're on duty, the next shift from the saved rota
(including one-off leave, cancellations, swaps and extra duties), potential
calendar conflicts, and today's pending ZENIX reminders/alarms. It reports
missing subscriptions/permissions or no saved rota rather than inventing data.
It does not use an AI model or the network, store the briefing, write a
calendar event, or schedule a briefing.

Calendar conflicts are overlaps with busy/tentative, visible calendar events
on the current Android profile using the phone's timezone. Declined, cancelled
or free events are ignored. Calendar queries are capped at seven days per
shift. Calendar read permission is requested by its own button if unavailable.
Look-ahead for rota is 60 days. Reminders shown are pending ZENIX reminders
for the local date, including those overdue earlier today. This is not a list
of scheduled recurring routines or reminders from other apps.

On the signed APK: save a fictional rota with a one-off cancellation; create an
overlapping busy event and an all-day free event; set a test ZENIX reminder.
Confirm correct next shift, no conflict on the free event, the right reminder,
and clear missing-permission/calendar/rota states. Verify relaunch after
changing the rota. Host tests do not verify the Android provider or UI.
