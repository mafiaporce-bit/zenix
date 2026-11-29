package com.jpsums.zenix

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Local draft editor. No authorization, calendar writes, or mail sends. */
class DraftApprovalActivity : Activity() {
    companion object {
        const val EXTRA_KIND = "zenix_draft_kind"
        const val EXTRA_TO = "zenix_draft_to"
        const val EXTRA_SUBJECT = "zenix_draft_subject"
        const val EXTRA_BODY = "zenix_draft_body"
        const val EXTRA_START = "zenix_draft_start"
        const val EXTRA_END = "zenix_draft_end"
        const val EXTRA_LOCATION = "zenix_draft_location"
        const val MAIL = "mail"
        const val INVITE = "invite"
    }

    private var started = false
    private var handingOff = false
    private var review: AlertDialog? = null
    private val zone = ZoneId.systemDefault()
    private lateinit var form: LinearLayout
    private lateinit var status: TextView

    private fun unlocked(): Boolean =
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false
    private fun ready(): Boolean = started && unlocked() && !handingOff && !isFinishing && !isDestroyed

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!unlocked()) { finish(); return }
        val kind = intent.getStringExtra(EXTRA_KIND)
        if (kind != MAIL && kind != INVITE) { finish(); return }
        val invite = kind == INVITE
        val padding = (20 * resources.displayMetrics.density + 0.5f).toInt()
        form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        label(if (invite) "Prepare a calendar event or invite" else "Prepare an email draft", 23f)
        label("Nothing is sent or saved by ZENIX. After review, choose an app, then make the final decision there.", 15f)
        val recipients = field(if (invite) "Invitees (optional, comma-separated)" else "To (comma-separated)", 2048,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            initialRecipients(intent.getStringExtra(EXTRA_TO).orEmpty()))
        val prefill = intent.getStringExtra(EXTRA_SUBJECT).orEmpty()
        val title = field(if (invite) "Event title" else "Subject", 240, InputType.TYPE_CLASS_TEXT,
            if (DraftApprovalRules.safeText(prefill, 240, false)) prefill else "")
        val begin = if (invite) field("Start: YYYY-MM-DD HH:mm (${zone.id})", 16, InputType.TYPE_CLASS_TEXT, initialTime(EXTRA_START)) else null
        val end = if (invite) field("End: YYYY-MM-DD HH:mm (${zone.id})", 16, InputType.TYPE_CLASS_TEXT, initialTime(EXTRA_END)) else null
        val location = if (invite) field("Location (optional)", 240, InputType.TYPE_CLASS_TEXT,
            stablePrefill(EXTRA_LOCATION, 240, false)) else null
        val body = field(if (invite) "Description (optional)" else "Message", 4000,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, stablePrefill(EXTRA_BODY, 4000, true))
        status = label("", 15f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        form.addView(Button(this).apply {
            text = if (invite) "Review invite" else "Review email"
            filterTouchesWhenObscured = true
            setOnClickListener {
                if (!ready()) return@setOnClickListener
                val entered = recipients.text.toString()
                val addresses = (if (invite && entered.isBlank()) emptyArray<String>() else DraftApprovalRules.recipients(entered))
                    ?: return@setOnClickListener error("Enter one or more valid email addresses, separated by commas.")
                val head = title.text.toString()
                val content = body.text.toString()
                val place = location?.text?.toString().orEmpty()
                if (head.isBlank() || !DraftApprovalRules.safeText(head, 240, false) ||
                    !DraftApprovalRules.safeText(place, 240, false) || (!invite && content.isBlank()) || !DraftApprovalRules.safeText(content, 4000, true)) {
                    error("Check the title or subject and message. Use plain text; do not include invisible control characters.")
                    return@setOnClickListener
                }
                if (invite) {
                    val start = DraftApprovalRules.exactLocalTime(begin?.text.toString(), zone)
                    val finish = DraftApprovalRules.exactLocalTime(end?.text.toString(), zone)
                    if (start == null || finish == null || finish <= start) {
                        error("Enter unambiguous local dates and times as YYYY-MM-DD HH:mm. The end must be after the start.")
                        return@setOnClickListener
                    }
                    val formatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm z").withZone(zone)
                    val visible = "Invitees: ${addresses.joinToString(", ").ifBlank { "None" }}\nTitle: $head\n" +
                        "Start: ${formatter.format(Instant.ofEpochMilli(start))}\nEnd: ${formatter.format(Instant.ofEpochMilli(finish))}\nLocation: ${place.ifBlank { "None" }}\n\n$content"
                    approve("Review calendar invite", visible, "Open calendar editor") {
                        Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                            .putExtra(CalendarContract.Events.TITLE, head)
                            .putExtra(CalendarContract.Events.DESCRIPTION, content)
                            .putExtra(CalendarContract.Events.EVENT_LOCATION, place)
                            .putExtra(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, finish)
                            .apply { if (addresses.isNotEmpty()) putExtra(Intent.EXTRA_EMAIL, addresses.joinToString(",")) }
                    }
                } else {
                    approve("Review email draft", "To: ${addresses.joinToString(", ")}\nSubject: $head\n\n$content", "Open email composer") {
                        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                            .putExtra(Intent.EXTRA_EMAIL, addresses)
                            .putExtra(Intent.EXTRA_SUBJECT, head)
                            .putExtra(Intent.EXTRA_TEXT, content)
                    }
                }
            }
        })
        setContentView(ScrollView(this).apply { addView(form) })
    }

    private fun stablePrefill(key: String, limit: Int, multiline: Boolean): String =
        intent.getStringExtra(key).orEmpty().takeIf { DraftApprovalRules.safeText(it, limit, multiline) }.orEmpty()

    private fun initialTime(key: String): String = try {
        val timestamp = intent.getLongExtra(key, -1L)
        if (timestamp < 0L) "" else DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withZone(zone)
            .format(Instant.ofEpochMilli(timestamp))
    } catch (_: RuntimeException) { "" }

    private fun initialRecipients(value: String): String =
        DraftApprovalRules.recipients(value)?.joinToString(", ") ?: DraftApprovalRules.simpleMailbox(value)

    private fun label(value: String, size: Float): TextView = TextView(this).apply {
        text = value
        textSize = size
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        form.addView(this)
    }

    private fun field(name: String, limit: Int, type: Int, initial: String = ""): EditText {
        return EditText(this).apply {
            hint = name
            contentDescription = name
            inputType = type
            filters = arrayOf(InputFilter.LengthFilter(limit))
            setText(initial)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            form.addView(this)
        }
    }

    private fun error(message: String) { status.text = message }

    private fun approve(title: String, snapshot: String, confirm: String, handoff: () -> Intent) {
        status.text = ""
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(snapshot)
            .setNegativeButton("Keep editing", null)
            .setPositiveButton(confirm) { _, _ ->
                if (ready()) {
                    handingOff = true
                    try {
                        startActivity(Intent.createChooser(handoff(), confirm))
                        finish()
                    } catch (_: ActivityNotFoundException) {
                        handingOff = false
                        error("No compatible app could open this draft. Nothing was sent or saved.")
                    } catch (_: SecurityException) {
                        handingOff = false
                        error("Android blocked opening the draft. Nothing was sent or saved.")
                    }
                }
            }.create()
        review = dialog
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener { if (review === dialog) review = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.filterTouchesWhenObscured = true
    }

    override fun onStart() {
        super.onStart()
        started = true
        if (!unlocked()) finish()
    }

    override fun onStop() {
        started = false
        review?.dismiss()
        super.onStop()
    }
}
