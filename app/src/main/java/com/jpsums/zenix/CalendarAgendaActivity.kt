package com.jpsums.zenix

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.CalendarContract
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.Executors

/** Read-only agenda for visible calendars synced to this Android profile. */
class CalendarAgendaActivity : Activity() {
    companion object {
        const val EXTRA_MODE = "agenda_mode"
        const val EXTRA_DAY = "agenda_day"
        const val EXTRA_RESULT = "agenda_local_answer"
        private const val READ_REQUEST = 86
    }
    private lateinit var result: TextView
    private lateinit var permission: Button
    private lateinit var showInChat: Button
    private val worker = Executors.newSingleThreadExecutor()
    private var cancellation: CancellationSignal? = null
    private var generation = 0
    private var dayOffset = 1
    private var freeMode = false

    private fun allowed() = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!unlocked()) { finish(); return }
        dayOffset = intent.getIntExtra(EXTRA_DAY, 1).coerceIn(0, 1)
        freeMode = intent.getStringExtra(EXTRA_MODE) == "free"
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad,pad,pad,pad)
        }
        fun label(s: String, size: Float): TextView = TextView(this).apply {
            text = s; textSize = size; root.addView(this)
        }
        fun button(s: String, click: () -> Unit): Button = Button(this).apply {
            text = s; setOnClickListener { click() }; root.addView(this)
        }
        label("Calendar · read only", 24f)
        label("Only calendars visible and synced on this phone. Nothing is saved or sent to your AI provider.", 15f)
        val days = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; root.addView(this) }
        listOf("Today" to 0, "Tomorrow" to 1).forEach { (label, offset) ->
            days.addView(Button(this).apply { text = label; setOnClickListener { dayOffset=offset; refresh() } },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        button("Show agenda") { freeMode=false; refresh() }
        button("Show 30-minute openings") { freeMode=true; refresh() }
        permission = button("Allow calendar reading") {
            if (unlocked() && !allowed()) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), READ_REQUEST)
        }
        result = label("", 16f)
        showInChat = button("Show in ZENIX Chat") {
            val summary = result.text.toString()
            if (!unlocked() || !showInChat.isEnabled || summary.isBlank()) return@button
            setResult(RESULT_OK, android.content.Intent().putExtra(EXTRA_RESULT, summary.take(12000)))
            finish()
        }
        showInChat.isEnabled = false
        button("Back to ZENIX") { finish() }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() { super.onResume(); if (::result.isInitialized) refresh() }
    override fun onPause() {
        generation++
        cancellation?.cancel()
        if (::result.isInitialized) result.text = ""
        if (::showInChat.isInitialized) showInChat.isEnabled = false
        super.onPause()
    }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == READ_REQUEST && ::result.isInitialized) refresh()
    }

    private fun refresh() {
        if (!unlocked()) { finish(); return }
        generation++
        cancellation?.cancel()
        showInChat.isEnabled = false
        permission.visibility = if (allowed()) android.view.View.GONE else android.view.View.VISIBLE
        if (!allowed()) {
            result.text = "Calendar access is off. Allow read access above or enable Calendar in Android Settings."
            return
        }
        val attempt = generation
        val cancel = CancellationSignal().also { cancellation = it }
        val zone = ZoneId.systemDefault()
        val now = Instant.now().toEpochMilli()
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(dayOffset.toLong())
        val free = freeMode
        result.text = "Checking visible calendars…"
        worker.execute {
            val summary = try { readCalendar(date, zone, now, free, cancel) }
                catch (_: SecurityException) { "Calendar permission is not available." }
                catch (_: Exception) { "Could not read the phone calendar. Try again." }
            runOnUiThread {
                if (!isFinishing && !isDestroyed && attempt == generation && unlocked()) {
                    result.text = summary
                    showInChat.isEnabled = true
                }
            }
        }
    }

    private data class Occurrence(val start: Long, val end: Long, val title: String, val allDay: Boolean, val free: Boolean)
    private fun readCalendar(date: LocalDate, zone: ZoneId, now: Long, freeMode: Boolean, cancel: CancellationSignal): String {
        val visibleCalendar = contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
            arrayOf(android.provider.BaseColumns._ID), "${CalendarContract.Calendars.VISIBLE} = 1", null, null, cancel)
            ?.use { it.moveToFirst() }
        if (visibleCalendar != true) return "No visible calendars are available. Check calendar sync and visibility on this phone."
        val start = CalendarAgendaRules.dayStart(date, zone)
        val end = CalendarAgendaRules.dayStart(date.plusDays(1), zone)
        val utcStart = CalendarAgendaRules.dayStart(date, ZoneOffset.UTC)
        val utcEnd = CalendarAgendaRules.dayStart(date.plusDays(1), ZoneOffset.UTC)
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath(minOf(start,utcStart).toString())
            .appendPath(maxOf(end,utcEnd).toString()).build()
        val columns = arrayOf(CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Events.TITLE, CalendarContract.Events.ALL_DAY, CalendarContract.Events.AVAILABILITY, CalendarContract.Events.STATUS, CalendarContract.Events.SELF_ATTENDEE_STATUS)
        val rows = mutableListOf<Occurrence>()
        val cursor = contentResolver.query(uri, columns, "${CalendarContract.Calendars.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC", cancel)
            ?: return "The phone did not return calendar data."
        cursor.use {
            while (it.moveToNext()) {
                if (it.getInt(5)==CalendarContract.Events.STATUS_CANCELED || it.getInt(6)==CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                val all = it.getInt(3)==1
                val s = if (all) CalendarAgendaRules.asLocalAllDay(it.getLong(0), zone) else it.getLong(0)
                val e = if (all) CalendarAgendaRules.asLocalAllDay(it.getLong(1), zone) else it.getLong(1)
                if (e<=start || s>=end || e<=s) continue
                val title = it.getString(2).orEmpty().replace(Regex("[\\p{Cc}\\p{Cf}]"), " ").trim().take(140)
                rows += Occurrence(s,e,title.ifBlank { "(Untitled event)" },all,it.getInt(4)==CalendarContract.Events.AVAILABILITY_FREE)
                if (rows.size>250) return "More than 250 events in this day. Availability cannot be determined safely."
            }
        }
        val df = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
        val tf = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(tf)
        val header = "${date.format(df)} (${zone.id})"
        if (freeMode) {
            val first = maxOf(now, date.atTime(LocalTime.of(8,0)).atZone(zone).toInstant().toEpochMilli())
            val last = date.atTime(LocalTime.of(20,0)).atZone(zone).toInstant().toEpochMilli()
            val slots = CalendarAgendaRules.free(first,last,rows.filterNot { it.free }.map { longArrayOf(it.start,it.end) },30*60_000L)
            val note = "Openings of 30+ minutes, 08:00–20:00, based only on this phone’s visible calendars."
            val lines = if (slots.isEmpty()) "No openings in this window." else slots.joinToString("\n") { "${time(it[0])} – ${time(it[1])}" }
            return "$header\n\n$note\n\n$lines"
        }
        val lines = rows.sortedBy { it.start }.take(75).joinToString("\n") {
            val whenText = if (it.allDay) "All day" else "${time(maxOf(it.start,start))} – ${if (it.end>=end) "midnight" else time(it.end)}"
            "$whenText  ·  ${it.title}" + if (it.free) " (marked free)" else ""
        }
        return "$header\n\n" + if (lines.isBlank()) "No events on this phone’s visible calendars."
            else lines + if(rows.size>75) "\n\nShowing the first 75 events." else ""
    }
}
