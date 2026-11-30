package com.jpsums.zenix

import android.content.Context

/** "Stay connected to Gmail": a yes/no flag and which Google account it was (needed to sign back in quietly).
 *  No token and no mail is ever kept here; Google itself keeps the permission. Cleared by Disconnect. */
internal object GmailConnectFlag {
    private fun p(c: Context) = c.getSharedPreferences("zenix_gmail_ui", Context.MODE_PRIVATE)
    fun get(c: Context) = p(c).getBoolean("connected", false)
    fun account(c: Context) = p(c).getString("account", "") ?: ""
    fun set(c: Context, on: Boolean, account: String = "") {
        p(c).edit().putBoolean("connected", on).putString("account", if (on) account.trim().take(320) else "").apply()
    }
}
