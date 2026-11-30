package com.jpsums.zenix

import android.app.Activity
import android.app.Application
import android.os.Bundle
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Remembers which Zenix screens opened and closed (names and times only), so a "black screen" can be traced:
 * Live status shows the last few. Kept in memory only.
 */
object ScreenLog {
    private val rows = ArrayDeque<String>()
    @Volatile private var installed = false
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized fun add(what: String) {
        rows.addLast(fmt.format(Date()) + " " + what)
        while (rows.size > 30) rows.removeFirst()
    }
    @Synchronized fun json(): String = JSONArray(rows.toList()).toString()

    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private fun n(a: Activity) = a.javaClass.simpleName.removeSuffix("Activity").ifEmpty { "Main" }
            override fun onActivityCreated(a: Activity, b: Bundle?) { add("opened " + n(a)) }
            override fun onActivityResumed(a: Activity) { add("showing " + n(a)) }
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) { add("closed " + n(a) + if (a.isFinishing) "" else " (by Android)") }
        })
    }
}
