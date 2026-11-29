package com.jpsums.zenix

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.CalendarContract
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.Executors

/** One-time, local briefing. Nothing created, scheduled, uploaded, or saved here. */
class ShiftBriefingActivity : Activity() {
    companion object { const val EXTRA = "local_shift_brief_input" }
    private data class Shift(val start: Long, val end: Long, val label: String, val current: Boolean)
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var result: TextView
    private lateinit var permission: Button
    private var cancellation: CancellationSignal? = null
    private var generation = 0
    private var rota = "missing"
    private var shifts = listOf<Shift>()
    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun canRead() = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun clean(s: String, cap: Int) = s.replace(Regex("[\\p{Cc}\\p{Cf}]")," ").trim().take(cap)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!unlocked()) { finish(); return }
        val raw = intent.getStringExtra(EXTRA).orEmpty()
        try {
            val input = org.json.JSONObject(raw)
            rota = input.optString("rota").takeIf { it in setOf("missing","incomplete","saved") } ?: "incomplete"
            val a = input.optJSONArray("shifts") ?: JSONArray()
            val now = System.currentTimeMillis()
            shifts = (0 until minOf(a.length(),2)).mapNotNull { i ->
                val row = a.optJSONObject(i) ?: return@mapNotNull null
                val s = row.optLong("start"); val e = row.optLong("end")
                if (e<=now || s>now+61*86_400_000L || s<now-61*86_400_000L || e<=s || e-s>61*86_400_000L)
                    null else Shift(s,e,clean(row.optString("label"),80).ifBlank { "Duty" },s<=now)
            }.sortedBy { it.start }
        } catch (_: Exception) { rota = "incomplete" }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad,pad,pad,pad) }
        fun label(s: String, size: Float): TextView = TextView(this).apply {
            text = s; textSize = size; root.addView(this)
        }
        fun button(s: String, click: () -> Unit): Button = Button(this).apply {
            text = s; setOnClickListener { click() }; root.addView(this)
        }
        label("Shift-day briefing",24f)
        label("Your saved ZENIX rota, overlapping events in visible calendars, and today’s pending ZENIX reminders. This is an on-demand check.",15f)
        permission = button("Allow read-only calendar access") {
            if (unlocked() && !canRead()) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 87)
        }
        result = label("",16f)
        button("Back to ZENIX") { finish() }
        setContentView(ScrollView(this).apply { addView(root) })
    }
    override fun onResume() { super.onResume(); if (::result.isInitialized) refresh() }
    override fun onPause() {
        generation++
        cancellation?.cancel()
        if (::result.isInitialized) result.text = ""
        super.onPause()
    }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if (requestCode==87 && ::result.isInitialized) refresh()
    }
    private fun refresh() {
        if (!unlocked()) { finish(); return }
        val attempt = ++generation
        cancellation?.cancel()
        val cancel = CancellationSignal().also { cancellation = it }
        val calendarAllowed = canRead()
        permission.visibility = if (calendarAllowed) View.GONE else View.VISIBLE
        val zone = ZoneId.systemDefault()
        val today = Instant.now().atZone(zone).toLocalDate()
        val fmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT)
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        fun instant(at: Long) = Instant.ofEpochMilli(at).atZone(zone)
        result.text = "Preparing your briefing…"
        worker.execute {
            val duty = when {
                rota == "missing" -> "No rota saved yet. Set up your work rota in ZENIX first."
                rota == "incomplete" -> "The saved rota could not be read. Review it in ZENIX."
                shifts.isEmpty() -> "No duty found in the next 60 days of your saved rota."
                else -> shifts.joinToString("\n\n") { s ->
                    val dates = "${if (s.current) "On duty now" else "Next duty"}: ${s.label}\n${instant(s.start).format(fmt)} → ${instant(s.end).format(fmt)}"
                    val conflicts = if (!calendarAllowed) "Calendar not checked: read access is off." else try {
                        overlaps(s,zone,cancel).let { rows ->
                            when {
                                rows == null -> "Calendar not checked: no visible calendar data or shift exceeds the seven-day check limit."
                                rows.isEmpty() -> "No listed conflicts in visible calendars."
                                else -> "Potential calendar conflicts:\n" + rows.joinToString("\n")
                            }
                        }
                    } catch (_: Exception) { "Could not check the phone calendar." }
                    "$dates\n$conflicts"
                }
            }
            val reminders = ReminderStore.pendingTasks(this).filter { instant(it.at).toLocalDate()==today }
            val reminderText = if (reminders.isEmpty()) "No pending ZENIX reminders listed for today." else
                reminders.take(35).joinToString("\n") { "${instant(it.at).format(time)} · ${clean(it.text,180)}" } +
                    if (reminders.size>35) "\nShowing the first 35 pending items." else ""
            runOnUiThread {
                if (!isFinishing && !isDestroyed && attempt==generation && unlocked())
                    result.text = "${zone.id}\n\n$duty\n\nToday’s pending ZENIX reminders and alarms\n$reminderText"
            }
        }
    }

    private fun overlaps(s: Shift, zone: ZoneId, cancel: CancellationSignal): List<String>? {
        if (s.end-s.start>7*86_400_000L) return null
        val visible = contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
            arrayOf(android.provider.BaseColumns._ID), "${CalendarContract.Calendars.VISIBLE} = 1",null,null,cancel)
            ?.use { it.moveToFirst() }
        if (visible!=true) return null
        val firstDate = Instant.ofEpochMilli(s.start).atZone(zone).toLocalDate()
        val lastDate = Instant.ofEpochMilli(s.end-1).atZone(zone).toLocalDate().plusDays(1)
        val from = minOf(s.start, CalendarAgendaRules.dayStart(firstDate,ZoneOffset.UTC))
        val to = maxOf(s.end, CalendarAgendaRules.dayStart(lastDate,ZoneOffset.UTC))
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath(from.toString()).appendPath(to.toString()).build()
        val columns = arrayOf(CalendarContract.Instances.BEGIN,CalendarContract.Instances.END,CalendarContract.Events.TITLE,
            CalendarContract.Events.ALL_DAY,CalendarContract.Events.STATUS,CalendarContract.Events.SELF_ATTENDEE_STATUS,
            CalendarContract.Events.AVAILABILITY)
        val cursor = contentResolver.query(uri,columns,"${CalendarContract.Calendars.VISIBLE} = 1",null,"${CalendarContract.Instances.BEGIN} ASC",cancel)
            ?: return null
        val fmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT)
        val out = mutableListOf<String>()
        cursor.use {
            while (it.moveToNext()) {
                if (it.getInt(4)==CalendarContract.Events.STATUS_CANCELED ||
                    it.getInt(5)==CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED ||
                    it.getInt(6)==CalendarContract.Events.AVAILABILITY_FREE) continue
                val allDay = it.getInt(3)==1
                val a = if (allDay) CalendarAgendaRules.asLocalAllDay(it.getLong(0),zone) else it.getLong(0)
                val b = if (allDay) CalendarAgendaRules.asLocalAllDay(it.getLong(1),zone) else it.getLong(1)
                if (!ShiftBriefingRules.overlaps(s.start,s.end,a,b)) continue
                if (out.size>=25) { out.add("More overlapping events exist."); break }
                val date = Instant.ofEpochMilli(a).atZone(zone)
                val title = clean(it.getString(2).orEmpty(),140).ifBlank { "(Untitled event)" }
                out.add("${if (allDay) "All day · ${date.toLocalDate()}" else date.format(fmt)} · $title")
            }
        }
        return out
    }
}
