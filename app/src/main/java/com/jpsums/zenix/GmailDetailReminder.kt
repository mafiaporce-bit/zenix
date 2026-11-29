package com.jpsums.zenix

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/** A date/time explicitly approved by the user; no mail content in state or lock-screen alert. */
internal object GmailDetailReminder {
    fun schedule(c: Context, at: Long): String {
        if (at <= System.currentTimeMillis()) return "Choose a future reminder time."
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return "Enable ZENIX notifications to set this reminder."
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(MainActivity.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE)
            return "Enable ZENIX reminder notifications in Android Settings."
        val id = ReminderStore.newId()
        val intent = Intent(c, ReminderReceiver::class.java).putExtra("id", id)
            .putExtra("title", "ZENIX reminder").putExtra("text", "Review your Gmail details.")
        val pi = PendingIntent.getBroadcast(c, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarms = c.getSystemService(AlarmManager::class.java)
        return try {
            ReminderStore.save(c, id, at, intent)
            val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            if (exact) "Reminder scheduled." else "Reminder scheduled. Android may deliver it late."
        } catch (_: Exception) {
            alarms.cancel(pi)
            pi.cancel()
            ReminderStore.remove(c, id)
            "The reminder could not be scheduled."
        }
    }
}
