package com.jpsums.zenix

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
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
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Explicit, foreground Drive metadata search. No downloads or file mutations. */
class DriveLookupActivity : Activity() {
    companion object {
        const val EXTRA_QUERY = "drive_query"
        private const val CONSENT = 94
        private const val METADATA = "https://www.googleapis.com/auth/drive.metadata.readonly"
    }
    private val scopes = listOf(Scope(METADATA))
    private val auth by lazy { Identity.getAuthorizationClient(this) }
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(8, TimeUnit.SECONDS).build()
    private val worker = Executors.newSingleThreadExecutor()
    private var pendingWork: Future<*>? = null
    private var generation = 0
    private var awaitingConsent = false
    private var started = false
    private var token: String? = null
    private var email: String? = null
    private var busy = false
    private lateinit var query: EditText
    private lateinit var rows: LinearLayout
    private lateinit var status: TextView
    private lateinit var connect: Button
    private lateinit var search: Button
    private lateinit var disconnect: Button

    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun usable() = started && !isFinishing && !isDestroyed && unlocked()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!unlocked()) { finish(); return }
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
        label("Google Drive · filenames only", 24f)
        label("Search by the start of a filename. Nothing is downloaded, stored, changed, or sent to your AI provider.", 15f)
        status = label("Connect Google Drive to start.", 16f)
        connect = button("Connect Google Drive") { authorize() }
        query = EditText(this).apply {
            setSingleLine(true)
            isSaveEnabled = false
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            filters = arrayOf(InputFilter.LengthFilter(120))
            hint = "Start of the filename"
            setText(intent.getStringExtra(EXTRA_QUERY).orEmpty().take(120))
            root.addView(this)
        }
        search = button("Search filenames") { lookup() }
        disconnect = button("Disconnect Drive access") { disconnect() }
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; root.addView(this) }
        button("Back to ZENIX") { finish() }
        update()
        setContentView(ScrollView(this).apply { addView(root) })
    }
    override fun onStart() { super.onStart(); started=true; if (!unlocked()) finish() }
    override fun onStop() {
        started=false
        if (!awaitingConsent && ::status.isInitialized) {
            generation++
            pendingWork?.cancel(true)
            client.dispatcher.cancelAll()
            token=null
            email=null
            query.setText("")
            rows.removeAllViews()
            show("Drive session cleared.")
        }
        super.onStop()
    }
    override fun onDestroy() {
        generation++
        client.dispatcher.cancelAll()
        worker.shutdownNow()
        token=null
        super.onDestroy()
    }
    private fun update() {
        connect.isEnabled = !busy && token==null
        search.isEnabled = !busy && token!=null
        disconnect.isEnabled = !busy && token!=null && email!=null
    }
    private fun show(s: String, working: Boolean = false) { status.text=s; busy=working; update() }
    private fun authorize() {
        if (!usable() || busy) return
        val attempt=++generation
        show("Connecting to Google…",true)
        val req=AuthorizationRequest.builder().setRequestedScopes(scopes).setOptOutIncludingGrantedScopes(true).build()
        auth.authorize(req).addOnSuccessListener { response ->
            if (!usable() || attempt!=generation) return@addOnSuccessListener
            if (!response.hasResolution()) accept(response)
            else {
                val sender=response.pendingIntent?.intentSender
                if (sender==null) { show("Google did not provide a consent screen."); return@addOnSuccessListener }
                try {
                    awaitingConsent=true
                    startIntentSenderForResult(sender,CONSENT,null,0,0,0)
                } catch (_: Exception) { awaitingConsent=false; show("Could not open Google permission.") }
            }
        }.addOnFailureListener { if (usable() && attempt==generation) show("Google authorization failed. Check the app’s OAuth setup.") }
    }
    @Deprecated("Use Android Activity Result APIs for new shells")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode!=CONSENT || !awaitingConsent) return
        val attempt=generation
        awaitingConsent=false
        window.decorView.post {
            if (attempt!=generation || !usable()) return@post
            if (resultCode!=RESULT_OK || data==null) show("Google authorization cancelled.")
            else try { accept(auth.getAuthorizationResultFromIntent(data)) }
            catch (_: Exception) { show("Google authorization failed.") }
        }
    }

    private fun accept(res: AuthorizationResult) {
        val access=res.accessToken.orEmpty()
        if (access.isBlank() || res.grantedScopes.orEmpty().toSet()!=setOf(METADATA)) {
            show("Google did not return the requested read-only metadata permission.")
            return
        }
        runRequest(access, "Checking connected account…", {
            val u=endpoint("about").addQueryParameter("fields","user(emailAddress)").build()
            get(access,u).optJSONObject("user")?.optString("emailAddress").orEmpty()
        }) { account ->
            if (!account.contains('@') || account.length>254) { show("Could not identify the Drive account."); return@runRequest }
            token=access
            email=account
            show("Connected read only: $account")
        }
    }

    private fun lookup() {
        if (!usable() || busy) return
        val access=token ?: return
        val q=try { DriveMetadataRules.filenameQuery(query.text.toString()) }
            catch (_: IllegalArgumentException) { show("Enter a filename prefix of 1–120 characters."); return }
        rows.removeAllViews()
        runRequest(access, "Searching Drive…", {
            val link=endpoint("files").addQueryParameter("q",q)
                .addQueryParameter("pageSize","20")
                .addQueryParameter("fields","nextPageToken,files(id,name)")
                .addQueryParameter("orderBy","name_natural").build()
            get(access,link)
        }) { data ->
            val arr=data.optJSONArray("files")
            if (arr==null || arr.length()==0) { show("No files found with that filename prefix."); return@runRequest }
            for (i in 0 until minOf(arr.length(),20)) {
                val f=arr.optJSONObject(i) ?: continue
                val name=f.optString("name").replace(Regex("[\\p{Cc}\\p{Cf}]")," ").take(160)
                val id=f.optString("id")
                if (!DriveMetadataRules.isSafeFileId(id)) continue
                rows.addView(Button(this).apply {
                    text=name.ifBlank { "(Unnamed file)" }
                    setOnClickListener {
                        if (usable()) try {
                            val uri=Uri.Builder().scheme("https").authority("drive.google.com").appendPath("open")
                                .appendQueryParameter("id",id).build()
                            startActivity(Intent(Intent.ACTION_VIEW,uri))
                        } catch (_: Exception) { show("No app could open this Drive link.") }
                    }
                })
            }
            val extra=if (data.optString("nextPageToken").isNotBlank()) " Refine the prefix to narrow results." else ""
            show("Found ${rows.childCount} matching entries.$extra")
        }
    }

    private fun disconnect() {
        if (!usable() || busy) return
        val who=email ?: return
        val attempt=++generation
        token=null
        email=null
        rows.removeAllViews()
        show("Disconnecting Drive…",true)
        val req=RevokeAccessRequest.builder().setAccount(android.accounts.Account(who,"com.google"))
            .setScopes(scopes).build()
        auth.revokeAccess(req).addOnSuccessListener {
            if (usable() && attempt==generation) show("Drive access disconnected.")
        }.addOnFailureListener {
            if (usable() && attempt==generation) show("Local session cleared. Remove ZENIX in your Google Account to revoke access.")
        }
    }

    private fun endpoint(name: String)=HttpUrl.Builder().scheme("https").host("www.googleapis.com")
        .addPathSegments("drive/v3").addPathSegment(name)
    private class HttpError(val code: Int): IOException()
    private fun get(access: String, url: HttpUrl): JSONObject {
        if (Thread.currentThread().isInterrupted) throw IOException()
        val req=Request.Builder().url(url).header("Authorization","Bearer $access").get().build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw HttpError(res.code)
            val src=res.body?.source() ?: throw IOException()
            if (src.request(131_073)) throw IOException()
            return JSONObject(src.readUtf8())
        }
    }
    private fun <T> runRequest(access: String, description: String, work: ()->T, done: (T)->Unit) {
        val attempt=++generation
        show(description,true)
        pendingWork=worker.submit {
            try {
                val got=work()
                runOnUiThread { if (usable() && attempt==generation) done(got) }
            } catch (failure: Exception) {
                runOnUiThread {
                    if (!usable() || attempt!=generation) return@runOnUiThread
                    when ((failure as? HttpError)?.code) {
                        401 -> {
                            token=null; email=null; rows.removeAllViews()
                            auth.clearToken(ClearTokenRequest.Builder().setToken(access).build())
                            show("Drive access expired. Try connecting again.")
                        }
                        403 -> show("Google refused the request. Check Drive API or account administration settings.")
                        else -> show("Couldn't reach Drive. Try again.")
                    }
                }
            }
        }
    }
}
