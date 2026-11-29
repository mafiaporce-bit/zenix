package com.jpsums.zenix

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent

internal object GmailFollowupDraft {
    fun open(activity: Activity, id: String) {
        if (activity.isFinishing || activity.isDestroyed ||
            activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val w = ReplyWatchStore.current(activity) ?: return
        if (w.phase != "no_reply" || w.id != id) return
        val subject = w.draftSubject.takeIf { it.isNotBlank() && it != "(No subject)" }.orEmpty()
        val replySubject = if (subject.isBlank() || subject.startsWith("Re:", ignoreCase = true)) subject else "Re: $subject"
        activity.startActivity(Intent(activity, DraftApprovalActivity::class.java)
            .putExtra(DraftApprovalActivity.EXTRA_KIND, DraftApprovalActivity.MAIL)
            .putExtra(DraftApprovalActivity.EXTRA_TO, DraftApprovalRules.simpleMailbox(w.draftTo))
            .putExtra(DraftApprovalActivity.EXTRA_SUBJECT, replySubject.take(240))
            .putExtra(DraftApprovalActivity.EXTRA_BODY,
                "Hi,\n\nI wanted to follow up on my previous email. Could you let me know when you have an update?\n\nThank you."))
    }
}
