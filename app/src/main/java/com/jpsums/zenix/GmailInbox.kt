package com.jpsums.zenix

import android.accounts.Account
import android.app.Activity
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

/**
 * Morning screen: HOW MANY unread inbox emails arrived in the last 24 hours. Only the number leaves this file:
 * no sender, subject or text, so no mail ever reaches the page or the AI. Read-only, Gmail's own host, no redirects.
 * Never shows a Google screen: if Google needs him, the answer is "connect".
 */
internal object GmailInbox {
    fun unread(a: Activity, done: (Int, String) -> Unit) = thread(name = "zenix-gmail-count") {
        val acct = GmailConnectFlag.account(a)
        if (!GmailConnectFlag.get(a) || acct.isBlank()) { done(-1, "connect"); return@thread }
        try {
            val req = AuthorizationRequest.builder().setAccount(Account(acct, "com.google"))
                .setRequestedScopes(listOf(Scope(GMAIL_READ_ONLY))).setOptOutIncludingGrantedScopes(true).build()
            val r = Tasks.await(Identity.getAuthorizationClient(a).authorize(req), 12, TimeUnit.SECONDS)
            val token = r.accessToken
            if (r.hasResolution() || token.isNullOrBlank()) { done(-1, "connect"); return@thread }
            val q = URLEncoder.encode("in:inbox is:unread newer_than:1d", "UTF-8")
            val con = URL("https://gmail.googleapis.com/gmail/v1/users/me/messages?maxResults=100&q=$q").openConnection() as HttpsURLConnection
            con.instanceFollowRedirects = false
            con.connectTimeout = 8000; con.readTimeout = 8000
            con.setRequestProperty("Authorization", "Bearer $token")
            val code = con.responseCode
            if (code == 401 || code == 403) { done(-1, "connect"); return@thread }
            if (code != 200) { done(-1, "error"); return@thread }
            val body = con.inputStream.bufferedReader().use { it.readText() }
            done(JSONObject(body).optJSONArray("messages")?.length() ?: 0, "")
        } catch (_: Exception) { done(-1, "offline") }
    }
}
