package com.jpsums.zenix

import android.Manifest
import android.accounts.Account
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.AtomicFile
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal const val GMAIL_READ_ONLY = "https://www.googleapis.com/auth/gmail.readonly"
internal val GMAIL_ID = Regex("[a-zA-Z0-9_-]{1,128}")

internal data class GmailReplyWatch(
    val id: String,
    val account: String,
    val thread: String,
    val baseline: Set<String>,
    val until: Long,
    val phase: String,
    val checked: Long = 0L,
    val deadlineFollowup: Boolean = false,
    val draftTo: String = "",
    val draftSubject: String = "",
    val latestFailure: Long = 0L
) {
    fun json() = JSONObject().put("id", id).put("account", account).put("thread", thread)
        .put("baseline", JSONArray(baseline.toList())).put("until", until)
        .put("phase", phase).put("checked", checked)
        .put("deadlineFollowup", deadlineFollowup).put("draftTo", draftTo)
        .put("draftSubject", draftSubject).put("latestFailure", latestFailure)
}

internal object ReplyWatchStore {
    private const val JOB_ID = 29891
    private const val ALERT_ID = 29892
    private const val CHANNEL = "zenix_gmail_watch"
    private const val INTERVAL = 15 * 60 * 1000L
    private fun file(c: Context) = AtomicFile(File(c.noBackupFilesDir, "gmail-reply-watch-v1.json"))
    private fun scheduler(c: Context) = c.getSystemService(JobScheduler::class.java)
    private fun notifications(c: Context) = c.getSystemService(NotificationManager::class.java)

    @Synchronized fun read(c: Context): GmailReplyWatch? = try {
        val j = JSONObject(file(c).readFully().toString(Charsets.UTF_8))
        val a = j.getJSONArray("baseline")
        require(a.length() <= 500)
        val ids = (0 until a.length()).map { a.getString(it) }.toSet()
        val w = GmailReplyWatch(j.getString("id"), j.getString("account"), j.getString("thread"),
            ids, j.getLong("until"), j.getString("phase"), j.optLong("checked"),
            j.optBoolean("deadlineFollowup"), j.optString("draftTo").take(254), j.optString("draftSubject").take(240),
            j.optLong("latestFailure"))
        require(w.phase in setOf("active","paused","expired","found","no_reply","check_failed") &&
            (w.phase !in setOf("active","paused") || (GMAIL_ID.matches(w.thread) && w.baseline.isNotEmpty())))
        w
    } catch (_: Exception) { null }

    private fun save(c: Context, w: GmailReplyWatch): Boolean {
        val f = file(c)
        return try {
            val out = f.startWrite()
            try {
                out.write(w.json().toString().toByteArray(Charsets.UTF_8))
                f.finishWrite(out)
                true
            } catch (_: Exception) {
                f.failWrite(out)
                false
            }
        } catch (_: Exception) { false }
    }

    fun notificationsReady(c: Context): Boolean {
        val nm = notifications(c)
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Gmail reply watches", NotificationManager.IMPORTANCE_DEFAULT))
        return nm.areNotificationsEnabled() &&
            nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun schedule(c: Context): Boolean = try {
        scheduler(c).schedule(JobInfo.Builder(JOB_ID, ComponentName(c, GmailReplyJob::class.java))
            .setPeriodic(INTERVAL).setPersisted(true).build()) == JobScheduler.RESULT_SUCCESS
    } catch (_: Exception) { false }

    @Synchronized fun arm(c: Context, account: String, target: String, baseline: Set<String>, until: Long,
        deadlineFollowup: Boolean = false, draftTo: String = "", draftSubject: String = ""): Boolean {
        val remaining = until - System.currentTimeMillis()
        if (read(c)?.phase in setOf("active","paused") || !GMAIL_ID.matches(target) ||
            baseline.isEmpty() || baseline.size > 500 || remaining !in 1L..GmailWatchDeadline.MAX_WINDOW_MS || !notificationsReady(c)) return false
        val w = GmailReplyWatch(UUID.randomUUID().toString(), account, target, baseline,
            until, "active", deadlineFollowup = deadlineFollowup,
            draftTo = if (deadlineFollowup) draftTo.take(254) else "",
            draftSubject = if (deadlineFollowup) draftSubject.take(240) else "")
        if (!save(c, w)) return false
        if (schedule(c)) {
            notifications(c).cancel(ALERT_ID)
            return true
        }
        file(c).delete()
        return false
    }

    @Synchronized fun cancel(c: Context) {
        file(c).delete()
        scheduler(c).cancel(JOB_ID)
        notifications(c).cancel(ALERT_ID)
    }

    @Synchronized fun cancelMatching(c: Context, id: String): Boolean {
        val w = read(c) ?: return false
        if (w.id != id || w.phase !in setOf("active", "paused")) return false
        cancel(c)
        return read(c) == null
    }

    @Synchronized fun cancelFor(c: Context, email: String) {
        if (read(c)?.account.equals(email, ignoreCase = true)) cancel(c)
    }

    @Synchronized fun resume(c: Context, email: String): Boolean {
        val w = read(c) ?: return false
        if (w.phase != "paused" || !w.account.equals(email, ignoreCase = true) ||
            GmailFollowupOutcome.eligibilityEnded(System.currentTimeMillis(), w.until, w.deadlineFollowup) ||
            !notificationsReady(c)) return false
        val updated = w.copy(id = UUID.randomUUID().toString(), phase = "active")
        if (!save(c, updated)) return false
        if (schedule(c)) return true
        save(c, w)
        return false
    }

    @Synchronized fun current(c: Context): GmailReplyWatch? {
        val w = read(c) ?: return null
        when {
            w.phase in setOf("active","paused") &&
                    GmailFollowupOutcome.eligibilityEnded(System.currentTimeMillis(), w.until, w.deadlineFollowup) -> {
                val expired = w.copy(account = "", thread = "", baseline = emptySet(),
                    phase = if (w.deadlineFollowup) "check_failed" else "expired", draftTo = "", draftSubject = "")
                if (save(c, expired)) {
                    scheduler(c).cancel(JOB_ID)
                    return expired
                }
            }
            w.phase == "active" && scheduler(c).getPendingJob(JOB_ID) == null -> {
                val paused = w.copy(phase = "paused")
                if (save(c, paused)) return paused
            }
        }
        return w
    }

    @Synchronized fun applyResult(c: Context, id: String, outcome: String, checkedFrom: Long) {
        val w = read(c) ?: return
        if (w.id != id || w.phase != "active") return  // cancelled or replaced while this check ran
        val now = System.currentTimeMillis()
        if (GmailFollowupOutcome.eligibilityEnded(now, w.until, w.deadlineFollowup)) { current(c); return }
        when (val phase = GmailFollowupOutcome.decide(outcome, checkedFrom, w.until, w.deadlineFollowup)) {
            "waiting" -> save(c, w.copy(checked = now, latestFailure = 0L))
            "check_failed" -> save(c, w.copy(latestFailure = now))
            "paused" -> if (save(c, w.copy(phase = "paused", latestFailure = now))) scheduler(c).cancel(JOB_ID)
            "found", "no_reply" -> {
                // Commit before alerting so duplicate jobs can't post again.
                val finished = w.copy(account = "", thread = "", baseline = emptySet(), phase = phase,
                    checked = now, latestFailure = 0L,
                    draftTo = if (phase == "no_reply") w.draftTo else "",
                    draftSubject = if (phase == "no_reply") w.draftSubject else "")
                if (!save(c, finished)) return
                if (notificationsReady(c)) {
                    val open = PendingIntent.getActivity(c, ALERT_ID,
                        Intent(c, GmailActivity::class.java).putExtra(GmailActivity.EXTRA_MODE, "tasks"),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    val alert = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notify)
                        .setContentTitle("ZENIX Gmail watch")
                        .setContentText(if (phase == "no_reply") "No new inbox reply was found at the deadline check."
                            else "A new incoming message appeared in your watched conversation.")
                        .setVisibility(Notification.VISIBILITY_SECRET)
                        .setOnlyAlertOnce(true).setAutoCancel(true).setContentIntent(open).build()
                    try { notifications(c).notify(ALERT_ID, alert) } catch (_: SecurityException) { }
                }
                scheduler(c).cancel(JOB_ID)
            }
        }
    }

}

internal object GmailWatchApi {
    fun client() = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(8, TimeUnit.SECONDS).build()
    private fun url() = HttpUrl.Builder().scheme("https").host("gmail.googleapis.com")
        .addPathSegments("gmail/v1/users/me")
    class HttpFailure(val status: Int): IOException()

    private fun get(client: OkHttpClient, token: String, url: HttpUrl): JSONObject {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpFailure(response.code)
            val src = response.body?.source() ?: throw IOException()
            if (src.request(262_145)) throw IOException()
            return JSONObject(src.readUtf8())
        }
    }

    fun account(client: OkHttpClient, token: String): String = get(client, token,
        url().addPathSegment("profile").addQueryParameter("fields", "emailAddress").build()).getString("emailAddress")

    data class ThreadMessage(val id: String, val labels: List<String>)
    fun thread(client: OkHttpClient, token: String, id: String): List<ThreadMessage> {
        require(GMAIL_ID.matches(id))
        val response = get(client, token, url().addPathSegments("threads").addPathSegment(id)
            .addQueryParameter("format", "metadata").addQueryParameter("fields", "id,messages(id,labelIds)").build())
        require(response.getString("id") == id)
        val a = response.getJSONArray("messages")
        require(a.length() in 1..500)
        return (0 until a.length()).map {
            val m = a.getJSONObject(it)
            val messageId = m.getString("id")
            require(GMAIL_ID.matches(messageId))
            val labels = m.optJSONArray("labelIds") ?: JSONArray()
            ThreadMessage(messageId, (0 until labels.length()).map { n -> labels.getString(n) })
        }
    }
}

class GmailReplyJob : JobService() {
    private val client = GmailWatchApi.client()
    private var running: JobParameters? = null
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val w = ReplyWatchStore.read(this) ?: return false
        if (w.phase != "active") return false
        if (GmailFollowupOutcome.eligibilityEnded(System.currentTimeMillis(), w.until, w.deadlineFollowup)) {
            ReplyWatchStore.current(this)
            return false
        }
        running = params
        worker = thread(name = "zenix-gmail-watch") {
            // Starting before the deadline and finishing late is not a final check.
            val checkedFrom = System.currentTimeMillis()
            val outcome = try { check(w) }
            catch (_: InterruptedException) { null }
            catch (_: java.util.concurrent.TimeoutException) { "failed" }
            catch (e: java.util.concurrent.ExecutionException) {
                val code = (e.cause as? com.google.android.gms.common.api.ApiException)?.statusCode
                if (code in setOf(4,10,17)) "pause" else "failed"
            }
            catch (e: GmailWatchApi.HttpFailure) { if (e.status in setOf(401,403,404)) "pause" else "failed" }
            catch (_: Exception) { "failed" }
            android.os.Handler(mainLooper).post {
                if (running !== params) return@post
                running = null
                worker = null
                jobFinished(params, false)
                if (outcome != null) ReplyWatchStore.applyResult(this, w.id, outcome, checkedFrom)
            }
        }
        return true
    }

    private fun check(w: GmailReplyWatch): String {
        val auth = Identity.getAuthorizationClient(this)
        val request = AuthorizationRequest.builder().setAccount(Account(w.account, "com.google"))
            .setRequestedScopes(listOf(Scope(GMAIL_READ_ONLY))).setOptOutIncludingGrantedScopes(true).build()
        val result = Tasks.await(auth.authorize(request), 12, TimeUnit.SECONDS)
        // Never launch a consent screen from the job.
        if (result.hasResolution() || result.grantedScopes.orEmpty().toSet() != setOf(GMAIL_READ_ONLY)) return "pause"
        val token = result.accessToken?.takeIf { it.isNotBlank() } ?: return "pause"
        try {
            if (!GmailWatchApi.account(client, token).equals(w.account, ignoreCase = true)) return "pause"
            val messages = GmailWatchApi.thread(client, token, w.thread)
            val found = messages.any { GmailWatchRules.isNewIncoming(it.id, it.labels, w.baseline) }
            return if (found) "found" else "checked"
        } catch (e: GmailWatchApi.HttpFailure) {
            if (e.status == 401) {
                auth.clearToken(ClearTokenRequest.Builder().setToken(token).build())
            }
            throw e
        }
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running = null
        worker?.interrupt()
        worker = null
        client.dispatcher.cancelAll()
        return false  // retain ordinary periodic cadence, not an immediate retry
    }

    override fun onDestroy() {
        running = null
        worker?.interrupt()
        client.dispatcher.cancelAll()
        super.onDestroy()
    }
}
