package com.jpsums.zenix

import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/** A foreground-only native view. Mail and task labels never cross the WebView bridge. */
class ActiveTasksActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var banner: TextView

    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun dp(px: Int) = (px * resources.displayMetrics.density + .5f).toInt()
    private fun time(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!unlocked()) { finish(); return }
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
        }
        scroll.addView(list)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        if (!unlocked()) { finish(); return }
        if (::list.isInitialized) draw()
    }

    override fun onPause() {
        if (::list.isInitialized) list.removeAllViews()
        super.onPause()
    }

    private fun label(content: String, size: Float = 15f): TextView = TextView(this).apply {
        text = content
        textSize = size
        setPadding(0, dp(5), 0, dp(5))
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        list.addView(this)
    }

    private fun button(content: String, action: () -> Unit) {
        list.addView(Button(this).apply {
            text = content
            setOnClickListener { if (unlocked() && !isFinishing) action() }
        })
    }

    private fun confirm(kind: String, name: String, operation: () -> Boolean) {
        AlertDialog.Builder(this).setTitle("Cancel this $kind?")
            .setMessage(name.take(300) + "\nThis will stop future checks or alerts for this item.")
            .setNegativeButton("Keep it", null)
            .setPositiveButton("Cancel task") { _, _ ->
                if (!unlocked() || isFinishing) return@setPositiveButton
                val cancelled = try { operation() } catch (_: Exception) { false }
                draw(if (cancelled) "Cancelled." else "Could not cancel. The task may have already changed.")
            }.show()
    }

    private fun draw(message: String = "") {
        list.removeAllViews()
        label("Active tasks", 25f)
        banner = label(message)
        banner.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        button("Refresh task status") { draw() }
        val now = System.currentTimeMillis()
        val notifications = getSystemService(NotificationManager::class.java)
        val exact = Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        val delivery = buildString {
            if (!exact) append(" Exact alarm access is off; Android may delay this.")
            if (!notifications.areNotificationsEnabled() ||
                notifications.getNotificationChannel(MainActivity.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE)
                append(" ZENIX reminder notifications are disabled.")
        }

        label("Gmail reply watch", 19f)
        val watch = ReplyWatchStore.current(this)
        if (watch == null) label("No watch set.") else {
            val state = when (watch.phase) {
                "active" -> if (watch.deadlineFollowup && now >= watch.until) "Waiting for a successful final Gmail check."
                    else if (ReplyWatchStore.notificationsReady(this)) "Waiting for a reply."
                    else "Notifications are off, so ZENIX cannot alert you."
                "paused" -> "Paused. Reconnect the same Gmail account and resume. Google access or Android scheduling may need attention."
                "found" -> "Ended: a new inbox message was found."
                "expired" -> "Ended: the deadline passed."
                "no_reply" -> "Ended: the final check found no new inbox reply."
                "check_failed" -> "Ended: the final check could not be completed. Reply status is unknown."
                else -> "Status unavailable."
            }
            label(state + (if (watch.phase == "active" || watch.phase == "paused") " Until ${time(watch.until - 1)}." else "") +
                (if (watch.checked > 0) " Last successful check: ${time(watch.checked)}." else "") +
                (if (watch.latestFailure > 0 && watch.phase in setOf("active","paused")) " The last check failed." else ""))
            if (watch.phase == "no_reply") {
                button("Prepare a follow-up draft") { GmailFollowupDraft.open(this, watch.id) }
                button("Clear result") {
                    if (ReplyWatchStore.current(this)?.id == watch.id) ReplyWatchStore.cancel(this)
                    draw()
                }
            }
            if (watch.phase == "active" || watch.phase == "paused") {
                button("Cancel Gmail watch") { confirm("Gmail watch", "The selected Gmail conversation") {
                    ReplyWatchStore.cancelMatching(this, watch.id)
                } }
            }
            if (watch.phase == "paused") button("Open Gmail to reconnect") {
                startActivity(Intent(this, GmailActivity::class.java).putExtra(GmailActivity.EXTRA_MODE, "tasks"))
            }
        }

        label("Scheduled reminders and alarms", 19f)
        val reminders = ReminderStore.pendingTasks(this)
        if (reminders.isEmpty()) label("No ZENIX reminders scheduled.")
        for (item in reminders) {
            label(item.text + "\n" + (if (item.at > now) "Due ${time(item.at)}." else "Due time passed; delivery not confirmed.") + delivery)
            button("Cancel reminder") { confirm("reminder", item.text) {
                ReminderStore.cancelMatching(this, item.id, item.serialized)
            } }
        }

        label("Scheduled routines", 19f)
        val routines = Routines.all(this)
        if (routines.length() == 0) label("No routines scheduled.")
        for (i in 0 until routines.length()) {
            val routine = routines.optJSONObject(i) ?: continue
            val next = Routines.nextTime(routine, now)
            val name = routine.optString("title", "ZENIX routine")
            val id = routine.optInt("id")
            val fingerprint = routine.toString()
            label(name + "\n" + (if (next > 0) "Next due ${time(next)}." else "No future run.") + delivery)
            button("Cancel routine") { confirm("routine", name) {
                val current = Routines.find(this, id)
                current?.toString() == fingerprint && Routines.delete(this, id)
            } }
        }

        label("Internet checks", 19f)
        val checks = AutopilotJob.pendingTasks(this)
        if (checks.isEmpty()) label("No pending internet checks.")
        for (item in checks) {
            val state = when {
                !item.notificationsReady -> "Cannot alert: notifications disabled."
                !item.scheduled -> "No Android background check scheduled."
                item.awaitingChange -> "Waiting to observe the opposite connection state first."
                else -> "Waiting for the selected connection state."
            }
            label(item.text + "\n" + (if (item.kind == "online") "When the internet is back. " else "When the internet is gone. ") +
                state + (if (item.checked > 0L) " Last checked: ${time(item.checked)}." else ""))
            button("Cancel internet check") { confirm("internet check", item.text) { AutopilotJob.cancelOne(this, item.id) } }
        }
        label("Alarms created directly in another clock app are managed there.")
        button("Back to ZENIX") { finish() }
    }
}
