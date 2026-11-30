package com.jpsums.zenix

import android.accounts.Account
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Native Gmail search and explicit opt-in reply watches. Mail data never crosses the WebView bridge. */
class GmailActivity : Activity() {
    companion object {
        const val EXTRA_QUERY = "gmail_query"
        const val EXTRA_MODE = "gmail_mode"
        const val EXTRA_DEADLINE = "gmail_deadline"
        const val EXTRA_ANSWER = "gmail_local_answer"
        private const val CONSENT = 93
    }

    private val scopes = listOf(Scope(GMAIL_READ_ONLY))
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(7, TimeUnit.SECONDS).build()
    private val worker = Executors.newSingleThreadExecutor()
    private val auth by lazy { Identity.getAuthorizationClient(this) }
    private lateinit var status: TextView
    private lateinit var results: TextView
    private lateinit var query: EditText
    private lateinit var connect: Button
    private lateinit var search: Button
    private lateinit var disconnect: Button
    private lateinit var watchStatus: TextView
    private lateinit var cancelWatch: Button
    private lateinit var prepareFollowup: Button
    private lateinit var resumeWatch: Button
    private lateinit var matches: LinearLayout
    private var accessToken: String? = null
    private var accountEmail: String? = null
    private var generation = 0
    private var awaitingConsent = false
    // "stay connected": only a yes/no flag is kept (no token, no email). Google keeps the actual permission.
    private fun remembered() = GmailConnectFlag.get(this)
    private fun remember(on: Boolean, email: String = "") = GmailConnectFlag.set(this, on, email)
    @Volatile private var started = false
    private var busy = false
    private var tasksOnly = false
    private var watchRequest = false
    private var answerRequest = false
    private var requestedDeadline = 0L
    private var searchWhenConnected = false
    private var detailsDialog: android.app.AlertDialog? = null

    private fun formatDeadline(end: Long): String =
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            .format(java.util.Date(end - 1L)) + " (" + java.time.ZoneId.systemDefault().id + ")"

    private var pendingWork: java.util.concurrent.Future<*>? = null

    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun usable() = started && !isFinishing && !isDestroyed && unlocked()
    private fun dp(size: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, size.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!unlocked()) { finish(); return }
        val mode = intent.getStringExtra(EXTRA_MODE)
        tasksOnly = mode == "tasks"
        watchRequest = mode == "watch"
        answerRequest = mode == "answer"
        requestedDeadline = if (watchRequest) GmailWatchDeadline.resolve(
            intent.getStringExtra(EXTRA_DEADLINE).orEmpty(), System.currentTimeMillis(), java.time.ZoneId.systemDefault()
        ) else 0L
        searchWhenConnected = (answerRequest || watchRequest && requestedDeadline > 0L) &&
            !intent.getStringExtra(EXTRA_QUERY).isNullOrBlank()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(22))
        }
        fun label(textValue: String, size: Float) = TextView(this).apply {
            text = textValue
            textSize = size
            setPadding(0, dp(5), 0, dp(5))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            root.addView(this)
        }
        fun button(caption: String, action: () -> Unit): Button = Button(this).apply {
            text = caption
            setOnClickListener { action() }
            root.addView(this)
        }
        label(if (tasksOnly) "Active tasks" else if (watchRequest) "Set up a Gmail reply watch" else if (answerRequest) "Find a Gmail reply" else "Gmail · read only", 24f)
        label(if (tasksOnly) "See, resume or cancel your Gmail reply watch."
            else "Search by sender, subject or keyword. Results stay on this screen and are not sent to your AI provider.", 15f)
        if (watchRequest) label(
            if (requestedDeadline > 0L) "Requested deadline: ${formatDeadline(requestedDeadline)}"
            else "That deadline is invalid or more than seven days away. Go back and enter a different deadline.", 15f
        )
        watchStatus = label("", 15f)
        cancelWatch = button("Cancel or clear watch") {
            if (!usable()) return@button
            ReplyWatchStore.cancel(this)
            renderWatch()
        }
        prepareFollowup = button("Prepare a follow-up draft") {
            ReplyWatchStore.current(this)?.let { GmailFollowupDraft.open(this, it.id) }
        }
        resumeWatch = button("Resume watch with this account") {
            val email = accountEmail ?: return@button
            if (!usable()) return@button
            val resumed = ReplyWatchStore.resume(this, email)
            showState(if (resumed) "Reply watch resumed." else "Could not resume. Check Gmail access and notifications.")
        }
        status = label("Not connected. Tap Connect Gmail first.", 15f)
        connect = button("Connect Gmail") { requestAccess(quiet = false) }
        query = EditText(this).apply {
            hint = "Example: from:school@example.com newer_than:7d"
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            filters = arrayOf(android.text.InputFilter.LengthFilter(300))
            setText(intent.getStringExtra(EXTRA_QUERY).orEmpty().take(300))
            root.addView(this)
        }
        search = button("Search Gmail", ::searchInbox)
        disconnect = button("Disconnect Google access", ::disconnectAccount)
        results = label("", 16f)
        matches = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            root.addView(this)
        }
        results.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (tasksOnly) {
            query.visibility = View.GONE
            search.visibility = View.GONE
            results.visibility = View.GONE
            matches.visibility = View.GONE
            button("Refresh task status") { if (usable()) renderWatch() }
        }
        button("Back to ZENIX") { finish() }
        setContentView(ScrollView(this).apply { addView(root) })
        updateButtons()
    }

    override fun onStart() {
        super.onStart()
        started = true
        if (!unlocked()) finish() else if (::watchStatus.isInitialized) renderWatch()
        // he connected before: sign back in quietly (no screen unless Google really needs him)
        if (unlocked() && remembered() && accessToken == null && !busy && !awaitingConsent &&
            (!tasksOnly || ReplyWatchStore.current(this)?.phase == "paused")) window.decorView.post { if (started && accessToken == null && !busy) requestAccess(quiet = true) }
    }

    override fun onStop() {
        started = false
        detailsDialog?.dismiss()
        detailsDialog = null
        if (!awaitingConsent) {
            generation++
            pendingWork?.cancel(true)
            client.dispatcher.cancelAll()
            accessToken = null
            accountEmail = null
            if (::status.isInitialized) {
                results.text = ""
                matches.removeAllViews()
                query.setText("")
                status.text = if (remembered()) "Reconnecting when you come back…" else "Session cleared. Connect Gmail again to search."
                busy = false
                updateButtons()
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        client.dispatcher.cancelAll()
        accessToken = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun updateButtons() {
        val connected = accessToken != null && accountEmail != null
        connect.isEnabled = !busy && !connected
        search.isEnabled = !busy && connected
        disconnect.isEnabled = !busy && connected
        renderWatch()
    }

    private fun renderWatch() {
        val w = ReplyWatchStore.current(this)
        val checked = w?.checked?.takeIf { it > 0L }?.let {
            " Last checked " + android.text.format.DateFormat.getDateFormat(this).format(java.util.Date(it)) +
                " " + android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(it)) + "."
        }.orEmpty()
        val failed = if ((w?.latestFailure ?: 0L) > 0L) " The last check failed; reply status was not verified." else ""
        watchStatus.text = when (w?.phase) {
            "active" -> if (w.deadlineFollowup && System.currentTimeMillis() >= w.until)
                "Deadline reached. Waiting for a successful final Gmail check." + checked + failed
                else if (ReplyWatchStore.notificationsReady(this))
                    "Watching one Gmail conversation until ${formatDeadline(w.until)} or the next inbox reply." + checked + failed
                else "Watch armed, but notifications are off. Enable Gmail reply watch notifications." + checked + failed
            "paused" -> "Watch paused. Connect the same Gmail account and tap Resume, or cancel this watch." + checked
            "found" -> "A new inbox message was found. The watch ended."
            "expired" -> "The reply watch expired."
            "no_reply" -> "The final check found no new inbox reply." + checked
            "check_failed" -> "A final Gmail check could not be completed. Reply status is unknown." + checked
            else -> "No Gmail reply watch."
        }
        if (tasksOnly) {
            val canReconnect = w?.phase == "paused"
            status.visibility = if (canReconnect) View.VISIBLE else View.GONE
            connect.visibility = if (canReconnect) View.VISIBLE else View.GONE
            disconnect.visibility = View.GONE
        }
        cancelWatch.visibility = if (w == null) View.GONE else View.VISIBLE
        prepareFollowup.visibility = if (w?.phase == "no_reply") View.VISIBLE else View.GONE
        resumeWatch.visibility = if (w?.phase == "paused") View.VISIBLE else View.GONE
        resumeWatch.isEnabled = !busy && accessToken != null && accountEmail != null &&
            w?.account.equals(accountEmail, ignoreCase = true)
    }

    private fun showState(message: String, working: Boolean = false) {
        status.text = message
        busy = working
        updateButtons()
    }

    private fun requestAccess(quiet: Boolean) {
        if (!usable() || busy) return
        val attempt = ++generation
        showState(if (quiet) "Reconnecting to Gmail…" else "Opening Google authorization…", true)
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(scopes)
            .setOptOutIncludingGrantedScopes(true)
            .build()
        auth.authorize(request)
            .addOnSuccessListener { result ->
                if (attempt != generation || !usable()) return@addOnSuccessListener
                val resolution = result.pendingIntent
                if (resolution == null) acceptGrant(result)
                else if (quiet) showState("Tap Connect Gmail to continue.")   // never pop Google's screen by itself
                else try {
                    awaitingConsent = true
                    startIntentSenderForResult(resolution.intentSender, CONSENT, null, 0, 0, 0)
                } catch (_: Exception) {
                    awaitingConsent = false
                    showState("Could not open Google authorization.")
                }
            }
            .addOnFailureListener {
                if (attempt == generation && usable()) showState(
                    "Could not authorize Gmail. Check Google Play services, your test account and the OAuth setup for this build."
                )
            }
    }

    @Deprecated("Activity provides this callback for the Google consent PendingIntent")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != CONSENT || !awaitingConsent) return
        awaitingConsent = false
        val attempt = generation
        // Android can deliver the activity result just before onStart. Run after window resume.
        window.decorView.post {
            if (attempt != generation || !usable()) return@post
            if (resultCode != RESULT_OK || data == null) {
                showState("Gmail was not connected.")
                return@post
            }
            try { acceptGrant(auth.getAuthorizationResultFromIntent(data)) }
            catch (_: Exception) { showState("Google authorization did not complete.") }
        }
    }

    private fun acceptGrant(result: AuthorizationResult) {
        val token = result.accessToken
        if (token.isNullOrBlank() || result.grantedScopes.orEmpty().toSet() != setOf(GMAIL_READ_ONLY)) {
            showState("Google did not return the expected read-only grant. Nothing was queried.")
            return
        }
        showState("Checking which Gmail account is connected…", true)
        fetch(token, {
            val email = get(token, url("profile").addQueryParameter("fields", "emailAddress").build())
                .optString("emailAddress").trim()
            if (email.isBlank() || email.length > 320 || '@' !in email) throw IOException()
            email
        }, { email ->
            accessToken = token
            accountEmail = email
            remember(true, email)
            showState("Read only: ${email}")
            if (searchWhenConnected && !tasksOnly) {
                searchWhenConnected = false
                searchInbox()
            }
        })
    }

    private fun searchInbox() {
        val token = accessToken ?: return
        val email = accountEmail ?: return
        if (!usable() || busy) return
        val term = query.text.toString().trim()
        if (term.isBlank()) {
            showState("Enter a sender, subject or keyword first.")
            return
        }
        results.text = ""
        matches.removeAllViews()
        showState("Searching ${email}…", true)
        val scoped = if (answerRequest) "in:inbox " + term else term
        fetch(token, {
            val list = get(token, url("messages").addQueryParameter("q", scoped)
                .addQueryParameter("maxResults", "5")
                .addQueryParameter("fields", "messages(id,threadId),nextPageToken").build())
            val messages = list.optJSONArray("messages")
            val rows = mutableListOf<Match>()
            for (i in 0 until minOf(messages?.length() ?: 0, 5)) {
                if (Thread.currentThread().isInterrupted) throw IOException()
                val entry = messages?.optJSONObject(i) ?: continue
                val id = entry.optString("id")
                val thread = entry.optString("threadId")
                if (!GMAIL_ID.matches(id) || !GMAIL_ID.matches(thread)) continue
                val details = url("messages").addPathSegment(id)
                    .addQueryParameter("format", "metadata")
                    .addQueryParameter("fields", "payload(headers(name,value))")
                listOf("Subject", "From", "Reply-To", "To", "Date").forEach { details.addQueryParameter("metadataHeaders", it) }
                val headers = get(token, details.build()).optJSONObject("payload")?.optJSONArray("headers")
                val values = mutableMapOf<String, String>()
                for (j in 0 until minOf(headers?.length() ?: 0, 16)) {
                    val header = headers?.optJSONObject(j) ?: continue
                    values[header.optString("name").lowercase()] = header.optString("value")
                        .replace(Regex("[\\p{Cc}\\p{Cf}]"), " ").take(240)
                }
                val rawReply = values["reply-to"] ?: values["from"]
                val recipient = DraftApprovalRules.simpleMailbox(rawReply).takeUnless { it.equals(email, ignoreCase = true) }.orEmpty()
                val sender = DraftApprovalRules.simpleMailbox(values["from"])
                val followupRecipient = if (sender.equals(email, ignoreCase = true))
                    DraftApprovalRules.simpleMailbox(values["to"]).takeUnless { it.equals(email, ignoreCase = true) }.orEmpty()
                    else recipient
                rows += Match(thread, values["subject"] ?: "(No subject)", values["from"] ?: "Unknown sender",
                    values["date"].orEmpty(), recipient, followupRecipient, id)
            }
            SearchRows(rows, list.has("nextPageToken"))
        }, { found ->
            results.text = if (found.rows.isEmpty()) "No matching messages."
                else if (found.more) "Showing up to five matches. Narrow your search for more." else ""
            val shown = mutableSetOf<String>()
            for (row in found.rows) {
                matches.addView(TextView(this).apply {
                    text = listOf(row.subject, row.from, row.date).filter { it.isNotBlank() }.joinToString("\n")
                    setPadding(0, dp(10), 0, dp(6))
                })
                if (answerRequest) {
                    matches.addView(Button(this).apply {
                        text = "Show this match in Chat"
                        setOnClickListener { returnAnswer(row, email) }
                    })
                }
                matches.addView(Button(this).apply {
                    text = "Prepare email response"
                    setOnClickListener { openResponseDraft(row) }
                })
                matches.addView(Button(this).apply {
                    text = "Check payment or refund details"
                    setOnClickListener { confirmDetails(row, email) }
                })
                if (shown.add(row.thread)) {
                    matches.addView(Button(this).apply {
                        text = "Watch this conversation"
                        setOnClickListener { confirmWatch(row) }
                    })
                }
            }
            if (answerRequest && found.rows.isEmpty()) {
                matches.addView(Button(this).apply {
                    text = "Return no-match result to Chat"
                    setOnClickListener { returnAnswer(null, email) }
                })
            }
            showState("${found.rows.size} match(es) shown · ${email}")
        })
    }

    private fun returnAnswer(row: Match?, email: String) {
        if (!usable() || busy || accountEmail != email) return
        val payload = JSONObject()
        if (row == null) payload.put("empty", true)
        else payload.put("thread", row.thread).put("subject", row.subject).put("from", row.from)
            .put("date", row.date).put("account", email)
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ANSWER, payload.toString()))
        finish()
    }

    private data class Match(val thread: String, val subject: String, val from: String, val date: String, val replyTo: String, val followupTo: String, val messageId: String)

    /** Explicitly approved, snippet-only fetch for the chosen matched message ID. */
    private fun confirmDetails(row: Match, email: String) {
        val token = accessToken ?: return
        if (!usable() || busy || accountEmail != email || !GMAIL_ID.matches(row.messageId)) return
        detailsDialog = android.app.AlertDialog.Builder(this)
            .setTitle("Check this email preview?")
            .setMessage(row.subject + "\n" + row.from +
                "\n\nRead only the short Gmail preview for this message. No attachments, no AI upload, no actions.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Check preview") { _, _ ->
                if (!usable() || busy || accessToken != token || accountEmail != email) return@setPositiveButton
                showState("Checking the selected Gmail preview…", true)
                fetch(token, {
                    // FULL enables the snippet; the exact field mask excludes every body/attachment field.
                    val details = url("messages").addPathSegment(row.messageId)
                        .addQueryParameter("format", "full").addQueryParameter("fields", "id,snippet").build()
                    val response = get(token, details)
                    if (response.optString("id") != row.messageId) throw IOException()
                    GmailDetailRules.clean(response.optString("snippet"))
                }, { snippet ->
                    showState("Checked the selected Gmail preview.")
                    showDetails(row, snippet)
                })
            }.show()
    }

    private fun showDetails(row: Match, snippet: String) {
        if (!usable()) return
        val candidates = GmailDetailRules.candidates(snippet)
        val summary = if (candidates.isEmpty()) {
            "No clear date or amount candidate appeared in this preview. The full email or attachment may contain more."
        } else candidates.joinToString("\n\n") { item ->
            item.kind + "\n" +
                (if (item.dates.isEmpty()) "" else "Possible date(s): " + item.dates.joinToString(", ") + "\n") +
                (if (item.amounts.isEmpty()) "" else "Possible amount(s): " + item.amounts.joinToString(", ") + "\n") +
                "Quoted preview: “" + item.quote + "”"
        }
        val dates = candidates.flatMap { it.dates }.distinct().filter { !it.isBefore(java.time.LocalDate.now()) }
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle("Possible payment or refund details")
            .setMessage("Gmail message: " + row.subject + "\nFrom: " + row.from + "\n" + row.date + "\n\n" +
                summary + "\n\nCheck the original email. These are text candidates, not proof a payment is due or a refund arrived.")
            .setNegativeButton("Close", null)
        if (dates.isNotEmpty()) builder.setPositiveButton("Choose reminder time") { _, _ ->
            if (usable()) chooseDetailReminder(dates)
        }
        detailsDialog = builder.show()
    }

    private fun chooseDetailReminder(dates: List<java.time.LocalDate>) {
        if (!usable()) return
        detailsDialog = android.app.AlertDialog.Builder(this)
            .setTitle("Which source date should I remind you about?")
            .setNegativeButton("Cancel", null)
            .setItems(dates.map { it.toString() }.toTypedArray()) { _, selected ->
                if (usable()) approveDetailReminder(dates[selected])
            }.show()
    }

    private fun approveDetailReminder(date: java.time.LocalDate) {
        if (!usable()) return
        val zone = java.time.ZoneId.systemDefault()
        val input = EditText(this).apply {
            setSingleLine(true)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            filters = arrayOf(android.text.InputFilter.LengthFilter(16))
            hint = "YYYY-MM-DD HH:mm"
            setText(date.toString() + " 09:00")
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Approve a private reminder")
            .setMessage("Choose the exact time in " + zone.id +
                ". The alert just says “Review your Gmail details.” No money or message details are saved.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Schedule reminder", null)
            .create()
        detailsDialog = dialog
        dialog.show()
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnClickListener {
                if (!usable()) return@setOnClickListener
                val at = DraftApprovalRules.exactLocalTime(input.text.toString(), zone)
                if (at == null || at <= System.currentTimeMillis()) {
                    input.error = "Enter a valid future local date and time."
                    return@setOnClickListener
                }
                val outcome = GmailDetailReminder.schedule(this@GmailActivity, at)
                dialog.dismiss()
                showState(outcome)
            }
        }
    }

    private fun openResponseDraft(row: Match) {
        if (!usable() || busy) return
        val subject = if (row.subject.startsWith("Re:", true)) row.subject else "Re: " + row.subject
        startActivity(Intent(this, DraftApprovalActivity::class.java)
            .putExtra(DraftApprovalActivity.EXTRA_KIND, DraftApprovalActivity.MAIL)
            .putExtra(DraftApprovalActivity.EXTRA_TO, row.replyTo)
            .putExtra(DraftApprovalActivity.EXTRA_SUBJECT, subject.take(240)))
    }
    private data class SearchRows(val rows: List<Match>, val more: Boolean)

    private fun confirmWatch(row: Match) {
        val token = accessToken ?: return
        val email = accountEmail ?: return
        if (!usable() || busy) return
        val now = System.currentTimeMillis()
        val deadline = if (watchRequest) requestedDeadline
            else GmailWatchDeadline.resolve("", now, java.time.ZoneId.systemDefault())
        if (deadline <= now || deadline - now > GmailWatchDeadline.MAX_WINDOW_MS) {
            showState("Choose a future deadline within seven days before starting a watch.")
            return
        }
        if (ReplyWatchStore.current(this)?.phase in setOf("active","paused")) {
            showState("Cancel the existing watch before starting another.")
            return
        }
        if (!ReplyWatchStore.notificationsReady(this)) {
            showState("Enable ZENIX notifications in Android Settings first.")
            return
        }
        val deadlineOption = android.widget.CheckBox(this).apply {
            text = "Also notify me if the final check finds no reply"
            isChecked = false
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Watch this Gmail conversation?")
            .setView(deadlineOption)
            .setMessage(row.subject + "\n" + email +
                "\nUntil: " + formatDeadline(deadline) +
                "\n\nAndroid may delay background checks. The watch stops at the first new inbox message." +
                "\nIf you opt in to the no-reply reminder, the draft suggestion will use " +
                (row.followupTo.ifBlank { "a recipient you enter" }) + ". Nothing will be sent.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Start watch") { _, _ ->
                if (!usable() || busy || accessToken != token || accountEmail != email) return@setPositiveButton
                val deadlineFollowup = deadlineOption.isChecked
                showState("Recording what is already in the conversation…", true)
                fetch(token, { GmailWatchApi.thread(client, token, row.thread).map { it.id }.toSet() }, { baseline ->
                    val armed = ReplyWatchStore.arm(this, email, row.thread, baseline, deadline,
                        deadlineFollowup, row.followupTo, row.subject)
                    showState(if (armed) "Reply watch scheduled."
                        else "Could not schedule the reply watch. Check notifications and existing watches.")
                })
            }.show()
    }
    private class GmailError(val http: Int) : IOException()

    // Only GETs to fixed Gmail API URLs; approved preview fetch masks out bodies and attachments.
    private fun url(resource: String) = HttpUrl.Builder().scheme("https").host("gmail.googleapis.com")
        .addPathSegments("gmail/v1/users/me").addPathSegment(resource)

    private fun get(token: String, url: HttpUrl): JSONObject {
        if (!started || Thread.currentThread().isInterrupted) throw IOException()
        val request = Request.Builder().url(url).header("Authorization", "Bearer ${token}").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw GmailError(response.code)
            val body = response.body ?: throw IOException()
            val source = body.source()
            if (source.request(65_537)) throw IOException()
            return JSONObject(source.readUtf8())
        }
    }

    private fun <T> fetch(token: String, work: () -> T, display: (T) -> Unit) {
        val attempt = ++generation
        pendingWork = worker.submit {
            try {
                val answer = work()
                runOnUiThread { if (attempt == generation && usable()) display(answer) }
            } catch (error: Exception) {
                runOnUiThread {
                    if (attempt != generation || !usable()) return@runOnUiThread
                    when ((error as? GmailError)?.http ?: (error as? GmailWatchApi.HttpFailure)?.status) {
                        401 -> {
                            accessToken = null
                            accountEmail = null
                            results.text = ""
                            auth.clearToken(ClearTokenRequest.builder().setToken(token).build())
                                .addOnCompleteListener {
                                    if (attempt == generation && usable()) showState("Gmail access expired. Tap Connect Gmail to try again.")
                                }
                        }
                        403 -> showState("Google denied Gmail access. Check that Gmail API is enabled and this account is allowed to test the app.")
                        429 -> showState("Gmail asked ZENIX to slow down. Please try again later.")
                        else -> showState("Gmail did not finish the request. Check your connection and try again.")
                    }
                }
            }
        }
    }

    private fun disconnectAccount() {
        val email = accountEmail ?: return
        if (!usable() || busy) return
        val attempt = ++generation
        accessToken = null
        accountEmail = null
        remember(false)
        ReplyWatchStore.cancelFor(this, email)
        results.text = ""
        matches.removeAllViews()
        query.setText("")
        showState("Removing Gmail permission…", true)
        val request = RevokeAccessRequest.builder().setAccount(Account(email, "com.google"))
            .setScopes(scopes).build()
        auth.revokeAccess(request)
            .addOnSuccessListener {
                if (attempt == generation && usable()) showState("Gmail access disconnected.")
            }
            .addOnFailureListener {
                if (attempt == generation && usable()) showState(
                    "Session cleared, but Google did not confirm removal. Remove ZENIX under your Google Account's third-party connections."
                )
            }
    }
}
