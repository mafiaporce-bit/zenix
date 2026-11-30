package com.jpsums.zenix

import android.content.Context

/** "Stay connected to Gmail": one yes/no flag. No token, no email address, no mail is ever kept here;
 *  Google itself keeps the permission. Cleared by Disconnect. */
internal object GmailConnectFlag {
    private fun p(c: Context) = c.getSharedPreferences("zenix_gmail_ui", Context.MODE_PRIVATE)
    fun get(c: Context) = p(c).getBoolean("connected", false)
    fun set(c: Context, on: Boolean) { p(c).edit().putBoolean("connected", on).apply() }
}
