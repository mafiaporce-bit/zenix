package com.jpsums.zenix

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.telephony.SmsManager
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.OffsetDateTime
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Everything Zenix can do on the phone. Each method returns a JSON string {ok, message}. */
class ZenixBridge(private val activity: MainActivity) {
    companion object {
        @Volatile private var appCache: List<Pair<String, String>>? = null
        @Volatile private var appCacheAt = 0L
    }

    private fun ok(msg: String) = JSONObject().put("ok", true).put("message", msg).toString()
    private fun fail(msg: String) = JSONObject().put("ok", false).put("message", msg).toString()
    private fun has(p: String) = activity.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Opens another app's screen. Really reports false when nothing could open it (and never crashes Zenix). */
    private fun launch(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
            return try { activity.startActivity(intent); true } catch (e: Exception) { false }
        val done = java.util.concurrent.CountDownLatch(1)
        val failed = java.util.concurrent.atomic.AtomicBoolean(false)
        activity.runOnUiThread {
            try { activity.startActivity(intent) } catch (e: Exception) { failed.set(true) }
            done.countDown()
        }
        try { done.await(3, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Exception) { }
        return !failed.get()
    }

    // ---------- basics ----------
    @JavascriptInterface fun hasMicPermission(): String = has(Manifest.permission.RECORD_AUDIO).toString()
    @JavascriptInterface fun requestPermissions(): String { activity.runOnUiThread { activity.requestAllPermissions() }; return ok("Asking for permissions.") }
    // API keys: kept encrypted by the phone's own key store (never in plain storage, never in a backup of the page)
    @JavascriptInterface fun secretGet(name: String): String = if (name == OpenAiAskActivity.SECRET) "" else SecretStore.get(activity, name)
    @JavascriptInterface fun secretSet(name: String, value: String): String = if (name == OpenAiAskActivity.SECRET) "false" else SecretStore.put(activity, name, value).toString()
    // Autopilot: "when the internet is back / gone, remind me…" checked in the background
    @JavascriptInterface fun saveAutopilot290(raw: String): String = if (AutopilotJob.save(activity, raw)) "true" else "false"
    @JavascriptInterface fun firedAutopilot290(): String = AutopilotJob.fired(activity)
    @JavascriptInterface fun cancelledAutopilot290(): String =
        if (activity.isLocked()) "[]" else AutopilotJob.cancelledJson(activity)

    @JavascriptInterface fun keepAwake(on: String): String { activity.setKeepAwake(on == "true"); return ok("ok") }

    /** Saves the PIN-locked backup into Downloads/Zenix (survives clearing Zenix's data). */
    @JavascriptInterface fun saveBackup(name: String, text: String): String {
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val cv = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Zenix")
                }
                val uri = activity.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: return fail("Couldn't create the backup file.")
                activity.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                ok("saved")
            } else {
                shareText("Zenix backup", text)
            }
        } catch (e: Exception) { fail("Couldn't save the backup: ${e.message}") }
    }

    /** Opens the file picker so Jim can choose a backup; the text goes to window.zenixBackupPicked. */
    @JavascriptInterface fun pickBackup(): String {
        activity.runOnUiThread { activity.pickBackupFile() }
        return ok("picking")
    }

    @JavascriptInterface fun shareText(title: String, text: String): String {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text)
        return if (launch(Intent.createChooser(i, title))) ok("Choose where to save it.") else fail("Couldn't share.")
    }

    // ---------- app updates ----------
    @JavascriptInterface fun checkUpdate(): String { activity.updater.check(); return ok("checking") }
    @JavascriptInterface fun checkUpdateNow(): String { activity.updater.check(true); return ok("checking") }
    @JavascriptInterface fun startUpdate(): String = activity.updater.start()
    @JavascriptInterface fun appVersion(): String = activity.updater.currentName()
    @JavascriptInterface fun canInstall(): String = try {
        (Build.VERSION.SDK_INT < 26 || activity.packageManager.canRequestPackageInstalls()).toString()
    } catch (_: Exception) { "true" }
    @JavascriptInterface fun updateInBrowser(): String = if (activity.updater.openInBrowser()) ok("ok") else fail("Couldn't open the browser.")

    // ---------- routines (things Zenix does by herself at a set time) ----------
    @JavascriptInterface fun routineAdd(title: String, prompt: String, hour: String, minute: String, days: String, date: String): String {
        val h = hour.toIntOrNull(); val m = (minute.toIntOrNull() ?: 0).takeIf { it in 0..59 } ?: return fail("Invalid minute.")
        if (h == null || h !in 0..23 || m !in 0..59) return fail("I didn't get the time for that.")
        if (prompt.isBlank()) return fail("What should I do at that time?")
        if (date.isNotBlank() && !Regex("\\d{4}-\\d{2}-\\d{2}").matches(date.trim())) return fail("Give the date as 2026-11-20.")
        val r = Routines.add(activity, title.ifBlank { "Zenix routine" }.take(60), prompt.take(1200), h, m, days, date)
        if (Routines.nextTime(r) == 0L) { Routines.delete(activity, r.optInt("id")); return fail("That time has already passed.") }
        return ok("Saved (id ${r.optInt("id")}). It runs next on ${Routines.nextText(r)}.")
    }
    @JavascriptInterface fun routineList(): String {
        val arr = Routines.all(activity); val out = org.json.JSONArray()
        for (i in 0 until arr.length()) { val r = arr.optJSONObject(i) ?: continue; out.put(JSONObject(r.toString()).put("next", Routines.nextText(r))) }
        return out.toString()
    }
    @JavascriptInterface fun routineDelete(id: String): String =
        if (Routines.delete(activity, id.toIntOrNull() ?: -1)) ok("Routine removed.") else fail("I couldn't find that routine.")

    // ---------- message notifications ----------
    @JavascriptInterface fun notifOn(): String = NotifService.isOn(activity).toString()
    @JavascriptInterface fun openNotifAccess(): String =
        if (launch(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) ok("ok") else fail("Couldn't open the setting.")
    @JavascriptInterface fun readNotifications(app: String, who: String, minutes: String, onlyNew: String): String =
        NotifService.recent(activity, app.trim(), who.trim(), minutes.toIntOrNull() ?: 0, onlyNew != "false")
    @JavascriptInterface fun screenLog(): String = ScreenLog.json()
    /** Morning screen: only the NUMBER of new unread inbox emails comes back to the page. */
    @JavascriptInterface fun gmailUnread(): String {
        if (activity.isLocked()) return fail("locked")
        GmailInbox.unread(activity) { n, why -> activity.runJs("window.zenixInboxCount && window.zenixInboxCount($n, ${JSONObject.quote(why)})") }
        return ok("checking")
    }
    @JavascriptInterface fun notifSummary(): String = if (activity.isLocked()) "{}" else NotifService.summary(activity)
    /** Morning screen: only the watch's state and times (no account, thread, subject or mail). */
    @JavascriptInterface fun gmailWatchState(): String {
        if (activity.isLocked()) return "{}"
        val w = ReplyWatchStore.current(activity) ?: return "{\"phase\":\"none\"}"
        return JSONObject().put("phase", w.phase).put("checked", w.checked).put("until", w.until).toString()
    }
    @JavascriptInterface fun replyNotification(who: String, app: String, text: String): String = NotifService.reply(activity, who.trim(), app.trim(), text.trim())

    // ---------- driving mode ----------
    private fun hasBt() = Build.VERSION.SDK_INT < 31 || has(Manifest.permission.BLUETOOTH_CONNECT)
    @JavascriptInterface fun drivingStatus(): String = JSONObject().put("on", Driving.isOn(activity)).put("car", Driving.carName(activity))
        .put("hasCar", Driving.carAddress(activity).isNotEmpty()).put("perm", hasBt()).toString()
    @JavascriptInterface fun setDriving(on: String): String { Driving.set(activity, on == "true", true); return ok("ok") }
    /** Paired Bluetooth devices, so Jim can point at his car. Asks for the permission the first time. */
    @JavascriptInterface fun btDevices(): String {
        if (!hasBt()) { activity.runOnUiThread { try { activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 44) } catch (_: Exception) { } }; return "{\"need\":true}" }
        val out = org.json.JSONArray()
        try {
            val ad = activity.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
            ad?.bondedDevices?.forEach { d -> out.put(JSONObject().put("name", d.name ?: d.address).put("address", d.address)) }
        } catch (_: SecurityException) { return "{\"need\":true}" } catch (_: Exception) { }
        return JSONObject().put("list", out).toString()
    }
    @JavascriptInterface fun setCar(address: String, name: String): String { Driving.setCar(activity, address, name); return ok("ok") }

    // ---------- alarm sound for reminders and routines ----------
    @JavascriptInterface fun ringStatus(): String = JSONObject().put("on", AlarmRinger.isOn(activity)).put("sound", AlarmRinger.soundName(activity)).toString()
    @JavascriptInterface fun setRing(on: String): String { AlarmRinger.setOn(activity, on == "true"); return ok("ok") }
    @JavascriptInterface fun pickRingSound(): String { activity.runOnUiThread { activity.pickRingSound() }; return ok("ok") }
    @JavascriptInterface fun testRing(): String { AlarmRinger.start(activity, "Test reminder", "This is how Zenix's reminders will ring", null); return ok("Ringing now.") }

    /** A tiny vibration: "I'm listening" after Hey Zenix, now that she no longer says a greeting. */
    @JavascriptInterface fun buzz(ms: String): String {
        try {
            val v = activity.getSystemService(android.os.Vibrator::class.java)
            v?.vibrate(android.os.VibrationEffect.createOneShot((ms.toLongOrNull() ?: 45L).coerceIn(10L, 300L), android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) { }
        return ok("ok")
    }

    // ---------- control other apps (scroll, swipe, tap, search) ----------
    @JavascriptInterface fun ctlOn(): String = ControlService.isOn(activity).toString()
    @JavascriptInterface fun ctlFront(): String = ControlService.instance?.frontPackage() ?: ""
    @JavascriptInterface fun musicActive(): String = try { activity.getSystemService(android.media.AudioManager::class.java).isMusicActive.toString() } catch (_: Exception) { "false" }
    /** One screen command; the answer goes to window.zenixCtl(id, ok, message). */
    @JavascriptInterface fun ctl(id: String, action: String, arg: String): String {
        val back = { okk: Boolean, msg: String -> activity.runJs("window.zenixCtl && window.zenixCtl(${JSONObject.quote(id)}, $okk, ${JSONObject.quote(msg)})") }
        val svc = ControlService.instance
        val ui = android.os.Handler(android.os.Looper.getMainLooper())
        // YouTube's own search page for these words (works without the phone control switch)
        fun youtube(): Boolean =
            launch(Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", arg)) ||
                launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(arg))))
        // …and, with phone control on, start the first video
        fun playOnYoutube() {
            if (!youtube()) { back(false, "I couldn't open YouTube."); return }
            if (svc == null) back(true, "YouTube is showing $arg. Tap the one you want.")
            else ui.postDelayed({ svc.run("youtube_first", "", back) }, 2200)
        }
        when (action) {
            "search_youtube" -> if (youtube()) back(true, "Here's $arg on YouTube.") else back(false, "I couldn't open YouTube.")
            "play_youtube" -> playOnYoutube()
            "play_music", "play_ytmusic" -> {     // the music app plays it straight away
                val pm = activity.packageManager
                val order = if (action == "play_ytmusic") listOf("com.google.android.apps.youtube.music", "com.spotify.music") else listOf("com.spotify.music", "com.google.android.apps.youtube.music")
                val pkg = order.firstOrNull { try { pm.getPackageInfo(it, 0); true } catch (_: Exception) { false } }
                if (pkg == null) { playOnYoutube(); return ok("running") }   // no music app: use YouTube
                // asks the app to play, then checks it really plays (and taps a song if it only shows results)
                val tapper: (((Boolean) -> Unit) -> Unit)? = if (svc == null) null else { cb -> svc.run("music_first", "") { okk, _ -> cb(okk) } }
                MusicPlayer(activity, ::launch).play(pkg, arg, tapper, back)
            }
            else ->
                if (svc == null) back(false, if (ControlService.isOn(activity)) "Phone control is still starting. Try again in a moment." else "Zenix phone control is off. It can be turned on in Zenix's Settings under Control other apps.")
                else svc.run(action, arg, back)
        }
        return ok("running")
    }
    @JavascriptInterface fun openCtlSettings(): String =
        if (launch(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))) ok("ok") else fail("Couldn't open Accessibility settings.")

    // ---------- phone controls ----------
    @JavascriptInterface fun flashlight(on: String): String = try {
        val cm = activity.getSystemService(android.hardware.camera2.CameraManager::class.java)
        val CC = android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE
        val withFlash = cm.cameraIdList.filter { cm.getCameraCharacteristics(it).get(CC) == true }
        val id = withFlash.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK }
            ?: withFlash.firstOrNull()
        if (id == null) fail("This phone has no flashlight.")
        else { cm.setTorchMode(id, on == "true"); ok(if (on == "true") "Flashlight is on." else "Flashlight is off.") }
    } catch (e: Exception) { fail("The flashlight didn't respond (the camera may be in use).") }

    @JavascriptInterface fun volume(action: String, value: String): String = try {
        val am = activity.getSystemService(android.media.AudioManager::class.java)
        val st = android.media.AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(st); val cur = am.getStreamVolume(st); val step = maxOf(1, max / 6)
        val target = when (action) {
            "up" -> cur + step; "down" -> cur - step; "mute" -> 0
            else -> Math.round((value.toFloatOrNull() ?: 50f).coerceIn(0f, 100f) * max / 100f)
        }.coerceIn(0, max)
        am.setStreamVolume(st, target, android.media.AudioManager.FLAG_SHOW_UI)
        ok("Volume is now ${target * 100 / max} percent.")
    } catch (e: Exception) { fail("The volume didn't change.") }

    @JavascriptInterface fun dnd(on: String): String = try {
        val nm = activity.getSystemService(android.app.NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            launch(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            fail("Zenix needs Do Not Disturb access first. That setting is open now: allow Zenix there, then ask again.")
        } else {
            nm.setInterruptionFilter(if (on == "true") android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY else android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
            ok(if (on == "true") "Do Not Disturb is on." else "Do Not Disturb is off.")
        }
    } catch (e: Exception) { fail("Do Not Disturb didn't change.") }

    @JavascriptInterface fun setTimer(seconds: String, label: String): String {
        val s = seconds.toIntOrNull()?.coerceIn(1, 86400) ?: return fail("How long should the timer be?")
        val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, s)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Zenix timer" }).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val txt = if (s >= 3600) "${s / 3600} h ${s % 3600 / 60} min" else if (s >= 60) "${s / 60} min" + (if (s % 60 > 0) " ${s % 60} s" else "") else "$s seconds"
        return if (launch(i)) ok("Timer started: $txt.") else fail("The Clock app didn't accept the timer.")
    }

    @JavascriptInterface fun battery(): String = try {
        val bm = activity.getSystemService(android.os.BatteryManager::class.java)
        ok("Battery is at ${bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)} percent" + (if (bm.isCharging) ", charging." else ", not charging."))
    } catch (e: Exception) { fail("I couldn't read the battery.") }

    @JavascriptInterface fun media(action: String): String = try {
        val am = activity.getSystemService(android.media.AudioManager::class.java)
        val code = when (action) {
            "play" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY; "pause" -> android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> android.view.KeyEvent.KEYCODE_MEDIA_NEXT; "previous" -> android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        ok("Done: music $action.")
    } catch (e: Exception) { fail("The music player didn't respond.") }

    /** Starts Google Maps turn-by-turn navigation. */
    @JavascriptInterface fun navigate(dest: String): String {
        if (dest.isBlank()) return fail("Where to?")
        if (launch(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest) + "&mode=d")).setPackage("com.google.android.apps.maps")))
            return ok("Google Maps is starting navigation to $dest.")
        return if (launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest))))) ok("A maps app is open with $dest.") else fail("No maps app found.")
    }

    /** Are Jim's apps and sites up? Answers through window.zenixSites(id, json). */
    @JavascriptInterface fun httpCheck(id: String, urlsJson: String): String {
        kotlin.concurrent.thread {
            val out = org.json.JSONArray()
            try {
                val urls = org.json.JSONArray(urlsJson)
                val jobs = ArrayList<Thread>(); val res = arrayOfNulls<JSONObject>(urls.length())
                for (i in 0 until urls.length()) {
                    val u = urls.optString(i)
                    jobs.add(kotlin.concurrent.thread {
                        val o = JSONObject().put("url", u); val t0 = System.currentTimeMillis()
                        try {
                            val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection
                            c.connectTimeout = 8000; c.readTimeout = 8000; c.instanceFollowRedirects = true
                            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Zenix site check)")
                            o.put("code", c.responseCode); c.disconnect()
                        } catch (e: Exception) { o.put("code", 0).put("error", e.javaClass.simpleName) }
                        res[i] = o.put("ms", System.currentTimeMillis() - t0)
                    })
                }
                for (j in jobs) j.join(12000)
                for (r in res) if (r != null) out.put(r)
            } catch (_: Exception) { }
            activity.runJs("window.zenixSites && window.zenixSites(${JSONObject.quote(id)}, ${JSONObject.quote(out.toString())})")
        }
        return ok("checking")
    }

    // ---------- offline brain ----------
    @JavascriptInterface fun offlineStatus(): String = activity.brain.status()
    @JavascriptInterface fun offlineDownload(): String = activity.brain.download()
    @JavascriptInterface fun offlineDelete(): String = activity.brain.deleteModel()
    @JavascriptInterface fun offlineAsk(id: String, prompt: String): String { activity.brain.ask(id, prompt); return ok("thinking") }
    @JavascriptInterface fun startListening(lang: String): String { localEars.cancel(); activity.brain.startListening(lang); return ok("listening") }
    @JavascriptInterface fun startListeningOnline(lang: String): String { localEars.cancel(); activity.brain.startListening(lang, false); return ok("listening") }
    @JavascriptInterface fun stopListening(): String { activity.brain.stopListening(); localEars.cancel(); return ok("stopped") }
    // Zenix's own offline ears (the "Hey Zenix" listener, hearing whole sentences): for phones with no offline voice pack
    private val localEars by lazy { VoskEars(activity) }
    private var privateEars: VoskEars? = null
    @JavascriptInterface fun startPrivateVoice(): String {
        if (activity.isLocked() || !MainActivity.inForeground) return fail("Open ZENIX and unlock the phone first.")
        if (!has(Manifest.permission.RECORD_AUDIO)) return fail("Allow microphone access in Android Settings to use private voice.")
        if (!WakeWordService.modelReady(activity)) return fail("Download the on-device speech model from Hey ZENIX settings first.")
        activity.runOnUiThread {
            if (activity.isLocked() || !MainActivity.inForeground || !activity.hasWindowFocus()) return@runOnUiThread
            privateEars?.cancel()
            privateEars = VoskEars(activity, privateCommand = true).also { it.start() }
        }
        return ok("Opening on-device microphone")
    }
    @JavascriptInterface fun stopPrivateVoice(): String {
        activity.runOnUiThread { cancelPrivateVoice() }
        return ok("Closed on-device microphone")
    }
    internal fun cancelPrivateVoice() {
        privateEars?.cancel()
        privateEars = null
    }

    @JavascriptInterface fun localEarsReady(): String = localEars.ready().toString()
    @JavascriptInterface fun startListeningLocal(): String { activity.brain.stopListening(); localEars.start(); return ok("listening") }
    /** Same, but first hands over the last few seconds the online listener heard before its line died. */
    @JavascriptInterface fun startListeningLocalRecent(): String {
        val pre = try { activity.ears.recent() } catch (_: Throwable) { null }
        try { activity.ears.close() } catch (_: Throwable) { }   // the dead line lets go of the microphone first
        activity.brain.stopListening(); localEars.start(pre)
        return ok("listening")
    }
    /** Open the Deepgram line without taking the microphone (to prove it works before switching back to it). */
    @JavascriptInterface fun dgOpenIdle(key: String, lang: String, flux: String, wordsJson: String): String {
        val words = try { val a = org.json.JSONArray(wordsJson); (0 until a.length()).map { a.optString(it) } } catch (_: Exception) { emptyList() }
        activity.ears.open(key, lang, flux == "true", words, false)
        return ok("opening")
    }
    /** The proven line takes the microphone from the offline listener. */
    @JavascriptInterface fun dgTakeMic(): String { localEars.cancel(); activity.brain.stopListening(); micTurns.execute { try { Thread.sleep(120); activity.ears.takeMicBack() } catch (_: Throwable) { } }; return ok("ok") }
    @JavascriptInterface fun dgState(): String = JSONObject().put("open", activity.ears.isOpen()).put("mic", activity.ears.hasMic()).toString()
    // listening for "stop / pause / continue / end" while she is talking
    private val barge by lazy { BargeEars(activity) }
    @JavascriptInterface fun bargeReady(): String = barge.ready().toString()
    private val micTurns = java.util.concurrent.Executors.newSingleThreadExecutor()   // one microphone, one listener at a time, strictly in order
    @JavascriptInterface fun bargeStart(): String {
        micTurns.execute { try { activity.ears.lendMic(); barge.start() } catch (_: Throwable) { } }
        return ok("ok")
    }
    @JavascriptInterface fun bargeStop(): String {
        micTurns.execute { try { barge.stopAndWait() } catch (_: Throwable) { }; try { activity.ears.takeMicBack() } catch (_: Throwable) { } }
        return ok("ok")
    }
    @JavascriptInterface fun speak(text: String, lang: String): String { val id = activity.brain.speak(text, lang); return JSONObject().put("ok", true).put("message", "speaking").put("id", id).toString() }
    @JavascriptInterface fun ttsBusy(): String = activity.brain.isSpeaking().toString()
    @JavascriptInterface fun stopSpeaking(): String { activity.brain.stopSpeaking(); return ok("stopped") }
    // ---------- "Hey Zenix" wake word ----------
    @JavascriptInterface fun wakeStatus(): String = WakeWordService.status(activity)
    // ---------- Live mode (Gemini Live): the key is read from the phone's key store here, the page never passes it ----------
    @JavascriptInterface fun glStart(setupJson: String, halfDuplex: String): String {
        if (setupJson.length > 200_000) return fail("Setup too large.")
        val why = activity.live.start(SecretStore.get(activity, "gmkey"), setupJson, halfDuplex == "true")
        return if (why.isEmpty()) ok("connecting") else fail(why)
    }
    @JavascriptInterface fun glReconnect(setupJson: String): String {
        val why = activity.live.reconnect(SecretStore.get(activity, "gmkey"), setupJson)
        return if (why.isEmpty()) ok("connecting") else fail(why)
    }
    @JavascriptInterface fun glSend(json: String): String = if (json.length <= 400_000 && activity.live.sendJson(json)) ok("sent") else fail("not connected")
    @JavascriptInterface fun glStop(): String { activity.live.stop(); return ok("stopped") }
    @JavascriptInterface fun glHush(): String { activity.live.hush(); return ok("quiet") }
    @JavascriptInterface fun glMic(on: String): String { activity.live.setMic(on == "true"); return ok("ok") }
    @JavascriptInterface fun glStats(): String = activity.live.stats()

    // ---------- his voice fingerprint (stays on the phone) ----------
    @JavascriptInterface fun voiceStatus(): String = VoiceId.status(activity)
    @JavascriptInterface fun voiceDownload(): String { VoiceId.download(activity); return VoiceId.status(activity) }
    @JavascriptInterface fun voiceRecord(i: String, secs: String): String {
        VoiceId.recordSample(activity, i.toIntOrNull() ?: 0, (secs.toIntOrNull() ?: 5).coerceIn(2, 10)) { activity.runJs(it) }; return ok("recording")
    }
    @JavascriptInterface fun voiceFinish(): String = VoiceId.finish(activity)
    @JavascriptInterface fun voiceTest(secs: String): String { VoiceId.test(activity, (secs.toIntOrNull() ?: 4).coerceIn(2, 10)) { activity.runJs(it) }; return ok("recording") }
    @JavascriptInterface fun voiceSet(key: String, value: String): String { VoiceId.set(activity, key, value); return VoiceId.status(activity) }
    @JavascriptInterface fun voiceForget(): String { VoiceId.forget(activity); return VoiceId.status(activity) }
    @JavascriptInterface fun wakeSens(level: String): String { WakeWordService.setSens(activity, level); return ok(WakeWordService.sens(activity)) }
    // The bridge can only open the native screen. It never authorizes or reads Gmail.
    @JavascriptInterface fun openGmailSearch(query: String) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed || activity.isLocked() ||
                !MainActivity.inForeground || !activity.hasWindowFocus()) return@runOnUiThread
            activity.startActivity(android.content.Intent(activity, GmailActivity::class.java)
                .putExtra(GmailActivity.EXTRA_QUERY, query.trim().take(300)))
        }
    }

    @JavascriptInterface fun openGmailWatch(mode: String, query: String, deadline: String) {
        if (mode !in setOf("watch", "tasks", "answer") || query.length > 300 || deadline.length > 16) return
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed || activity.isLocked() ||
                !MainActivity.inForeground || !activity.hasWindowFocus()) return@runOnUiThread
            if (mode == "tasks") {
                activity.startActivity(android.content.Intent(activity, ActiveTasksActivity::class.java))
                return@runOnUiThread
            }
            val request = android.content.Intent(activity, GmailActivity::class.java)
                .putExtra(GmailActivity.EXTRA_MODE, mode)
                .putExtra(GmailActivity.EXTRA_QUERY, query.trim())
                .putExtra(GmailActivity.EXTRA_DEADLINE, deadline)
            if (mode == "answer") activity.startActivityForResult(request, MainActivity.PICK_GMAIL_ANSWER)
            else activity.startActivity(request)
        }
    }

    @JavascriptInterface fun openCalendarAgenda(mode: String, day: Int) {
        if (mode !in setOf("agenda", "free") || day !in 0..1) return
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed || activity.isLocked() ||
                !MainActivity.inForeground || !activity.hasWindowFocus()) return@runOnUiThread
            activity.startActivityForResult(android.content.Intent(activity, CalendarAgendaActivity::class.java)
                .putExtra(CalendarAgendaActivity.EXTRA_MODE, mode)
                .putExtra(CalendarAgendaActivity.EXTRA_DAY, day), MainActivity.PICK_CALENDAR_ANSWER)
        }
    }

    @JavascriptInterface fun openDriveLookup(query: String) {
        if (query.length > 120) return
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed || activity.isLocked() ||
                !MainActivity.inForeground || !activity.hasWindowFocus()) return@runOnUiThread
            activity.startActivity(android.content.Intent(activity, DriveLookupActivity::class.java)
                .putExtra(DriveLookupActivity.EXTRA_QUERY, query.trim()))
        }
    }

    @JavascriptInterface fun openOpenAiAsk(prompt: String) {
        if (prompt.length > 4000) return
        activity.runOnUiThread {
            if (activity.isLocked() || activity.isFinishing || activity.isDestroyed ||
                !MainActivity.inForeground || !activity.hasWindowFocus()) return@runOnUiThread
            activity.startActivityForResult(Intent(activity, OpenAiAskActivity::class.java)
                .putExtra(OpenAiAskActivity.EXTRA_PROMPT, prompt), MainActivity.PICK_OPENAI_ANSWER)
        }
    }

    @JavascriptInterface fun openShiftBriefing(payload: String) {
        if (payload.length > 2048) return
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed || activity.isLocked() ||
                !MainActivity.inForeground || !activity.hasWindowFocus()) return@runOnUiThread
            activity.startActivity(android.content.Intent(activity, ShiftBriefingActivity::class.java)
                .putExtra(ShiftBriefingActivity.EXTRA, payload))
        }
    }

    @JavascriptInterface fun isLocked(): String = if (activity.isLocked()) "true" else "false"
    /** Android 14+: is Zenix allowed to open herself over the lock screen ("full screen notifications")? */
    @JavascriptInterface fun canFullScreen(): String = try {
        if (Build.VERSION.SDK_INT >= 34) activity.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent().toString() else "true"
    } catch (_: Exception) { "true" }
    @JavascriptInterface fun openFullScreenSetting(): String {
        val pkg = Uri.parse("package:" + activity.packageName)
        if (Build.VERSION.SDK_INT >= 34 && launch(Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", pkg))) return ok("ok")
        return if (launch(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))) ok("ok") else fail("Couldn't open the setting.")
    }
    @JavascriptInterface fun hasLocation(): String = activity.hasLocation().toString()
    @JavascriptInterface fun askUnlock(): String { activity.askUnlock(); return ok("asking") }
    @JavascriptInterface fun wakeChatEnded(): String { activity.wakeChatEnded(); return ok("ok") }
    @JavascriptInterface fun wakeDownload(): String { WakeWordService.download(activity); return WakeWordService.status(activity) }
    @JavascriptInterface fun wakeEnable(on: String): String {
        if (on == "true") activity.wakeCommand(null) else activity.wakeCommand(WakeWordService.ACTION_OFF)
        return ok("ok")
    }
    // Talk to the running listener directly (works even while Zenix is behind another app or the lock screen)
    @JavascriptInterface fun wakePause(): String { WakeWordService.current?.let { s -> activity.runOnUiThread { s.pause() } }; return ok("ok") }
    @JavascriptInterface fun wakeResume(): String { WakeWordService.current?.let { s -> activity.runOnUiThread { s.resume() } }; return ok("ok") }
    /** Is Zenix free from Android's battery saving (so the listener isn't put to sleep)? */
    @JavascriptInterface fun batteryOk(): String = try {
        activity.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName).toString()
    } catch (_: Exception) { "true" }
    @JavascriptInterface fun askBattery(): String {
        val pkg = Uri.parse("package:" + activity.packageName)
        if (launch(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))) return ok("ok")
        if (launch(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return ok("ok")
        return if (launch(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))) ok("ok") else fail("Couldn't open battery settings.")
    }

    // ---------- Deepgram ears (native) ----------
    @JavascriptInterface fun dgOpen(key: String, lang: String): String { activity.ears.open(key, lang); return ok("opening") }
    @JavascriptInterface fun dgOpenFlux(key: String): String { activity.ears.open(key, "en", true); return ok("opening") }
    /** Same, plus the words she should know (a JSON list). */
    @JavascriptInterface fun dgOpenWords(key: String, lang: String, flux: String, wordsJson: String): String {
        val words = try { val a = org.json.JSONArray(wordsJson); (0 until a.length()).map { a.optString(it) } } catch (_: Exception) { emptyList() }
        activity.ears.open(key, lang, flux == "true", words)
        return ok("opening")
    }
    // ---------- "Check Zenix": facts for the self-check ----------
    @JavascriptInterface fun contactCount(): String = try {
        if (!has(Manifest.permission.READ_CONTACTS)) "-1"
        else activity.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { it.count.toString() } ?: "0"
    } catch (_: Exception) { "-1" }
    @JavascriptInterface fun canExactAlarms(): String = try {
        (Build.VERSION.SDK_INT < 31 || activity.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()).toString()
    } catch (_: Exception) { "true" }
    /** Who a spoken name would reach ("my wife" -> "My Lov WIFE"), without calling anyone. */
    @JavascriptInterface fun whoIs(name: String): String {
        val c = findContact(name) ?: return fail("nobody")
        return JSONObject().put("ok", true).put("message", c.name).put("sure", c.sure).toString()
    }
    @JavascriptInterface fun phoneInfo(): String = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"

    /** Names of his starred (favourite) contacts, so the listener spells them right. */
    @JavascriptInterface fun starredContacts(): String {
        val arr = org.json.JSONArray()
        if (!has(Manifest.permission.READ_CONTACTS)) return arr.toString()
        try {
            activity.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                "${ContactsContract.Contacts.STARRED} = 1", null, null)?.use { c ->
                while (c.moveToNext() && arr.length() < 25) c.getString(0)?.let { arr.put(it) }
            }
        } catch (_: Exception) { }
        return arr.toString()
    }
    @JavascriptInterface fun dgSending(on: String): String { activity.ears.setSending(on == "true"); return ok("ok") }
    @JavascriptInterface fun dgClose(): String { activity.ears.close(); return ok("closed") }
    @JavascriptInterface fun dgTest(key: String): String { activity.ears.test(key); return ok("testing") }

    /** Deepgram Aura voice: fetches MP3 in the background, returns it via window.zenixDG(id, base64, error). */
    @JavascriptInterface fun dgSpeak(id: String, text: String, model: String, key: String): String {
        kotlin.concurrent.thread {
            val q = { v: String -> JSONObject.quote(v) }
            try {
                val url = java.net.URL("https://api.deepgram.com/v1/speak?model=" + java.net.URLEncoder.encode(model, "UTF-8") + "&encoding=mp3")
                val c = url.openConnection() as java.net.HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true
                c.connectTimeout = 8000; c.readTimeout = 20000
                c.setRequestProperty("Authorization", "Token $key")
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("text", text).toString().toByteArray()) }
                val code = c.responseCode
                if (code !in 200..299) {
                    val err = try { c.errorStream?.bufferedReader()?.readText() ?: "" } catch (_: Exception) { "" }
                    activity.runJs("window.zenixDG && window.zenixDG(${q(id)}, '', ${q("$code $err".take(200))})")
                } else {
                    val bytes = c.inputStream.use { it.readBytes() }
                    val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                    activity.runJs("window.zenixDG && window.zenixDG(${q(id)}, '$b64', '')")
                }
            } catch (e: Exception) {
                activity.runJs("window.zenixDG && window.zenixDG(${q(id)}, '', ${q(e.message ?: "network error")})")
            }
        }
        return ok("fetching")
    }

    /** ElevenLabs text-to-speech for one sentence; MP3 goes back to the page as base64. */
    @JavascriptInterface fun elSpeak(id: String, text: String, voiceId: String, key: String, model: String): String {
        kotlin.concurrent.thread {
            val q = { v: String -> JSONObject.quote(v) }
            try {
                val url = java.net.URL("https://api.elevenlabs.io/v1/text-to-speech/" + java.net.URLEncoder.encode(voiceId, "UTF-8") + "?output_format=mp3_44100_64")
                val c = url.openConnection() as java.net.HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true
                c.connectTimeout = 8000; c.readTimeout = 25000
                c.setRequestProperty("xi-api-key", key)
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Accept", "audio/mpeg")
                val expressive = model.startsWith("eleven_v3") || model.startsWith("eleven_v4")
                val vs = if (expressive) JSONObject().put("stability", 0.5)
                         else JSONObject().put("stability", 0.45).put("similarity_boost", 0.75).put("speed", 1.05)
                val body = JSONObject().put("text", text).put("model_id", model).put("voice_settings", vs)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = c.responseCode
                if (code !in 200..299) {
                    val err = try { c.errorStream?.bufferedReader()?.readText() ?: "" } catch (_: Exception) { "" }
                    activity.runJs("window.zenixEL && window.zenixEL(${q(id)}, '', ${q("$code $err".take(300))})")
                } else {
                    val bytes = c.inputStream.use { it.readBytes() }
                    val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                    activity.runJs("window.zenixEL && window.zenixEL(${q(id)}, '$b64', '')")
                }
            } catch (e: Exception) {
                activity.runJs("window.zenixEL && window.zenixEL(${q(id)}, '', ${q(e.message ?: "network error")})")
            }
        }
        return ok("fetching")
    }

    /** Lists the voices in Jim's ElevenLabs account (also works as a key test) plus credits left. */
    @JavascriptInterface fun elVoices(key: String): String {
        kotlin.concurrent.thread {
            val q = { v: String -> JSONObject.quote(v) }
            fun get(path: String): Pair<Int, String> {
                val c = java.net.URL("https://api.elevenlabs.io$path").openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 15000
                c.setRequestProperty("xi-api-key", key)
                val code = c.responseCode
                val txt = try { (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "" } catch (_: Exception) { "" }
                return code to txt
            }
            try {
                val (code, txt) = get("/v1/voices")
                val list = org.json.JSONArray()
                var err = ""
                if (code in 200..299) {
                    val arr = JSONObject(txt).optJSONArray("voices") ?: org.json.JSONArray()
                    for (i in 0 until arr.length()) {
                        val v = arr.getJSONObject(i)
                        val labels = v.optJSONObject("labels")
                        list.put(JSONObject().put("id", v.optString("voice_id")).put("name", v.optString("name"))
                            .put("gender", labels?.optString("gender") ?: "").put("lang", labels?.optString("language") ?: "")
                            .put("cat", v.optString("category")))
                    }
                } else err = "$code ${txt.take(200)}"
                var left = -1L
                try {
                    val (sc, st) = get("/v1/user/subscription")
                    if (sc in 200..299) { val s = JSONObject(st); left = s.optLong("character_limit") - s.optLong("character_count") }
                } catch (_: Exception) { }
                activity.runJs("window.zenixELVoices && window.zenixELVoices(${q(list.toString())}, ${q(err)}, $left)")
            } catch (e: Exception) {
                activity.runJs("window.zenixELVoices && window.zenixELVoices('[]', ${q(e.message ?: "network error")}, -1)")
            }
        }
        return ok("checking")
    }

    @JavascriptInterface fun finishListening(): String { activity.brain.finishListening(); localEars.finish(); return ok("ok") }
    @JavascriptInterface fun listVoices(): String = activity.brain.listVoices()
    @JavascriptInterface fun setPhoneVoice(name: String, rate: String): String {
        activity.brain.voiceName = name; activity.brain.rate = rate.toFloatOrNull() ?: 1.05f; return ok("ok")
    }

    // ---------- floating orb ----------
    @JavascriptInterface fun hasOverlay(): String = android.provider.Settings.canDrawOverlays(activity).toString()
    @JavascriptInterface fun requestOverlay(): String {
        val i = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + activity.packageName))
        return if (launch(i)) ok("Opening the setting.") else fail("Couldn't open the setting.")
    }
    @JavascriptInterface fun setOrbMode(mode: String): String { VoiceService.current?.setSpeaking(mode == "speaking"); return ok("ok") }

    // ---------- contacts ----------
    /** sure = the name he said really matches; false = only one word of it matched (could be the wrong person). */
    private data class Contact(val name: String, val number: String, val sure: Boolean = true)
    private fun findContact(query: String): Contact? {
        // "my wife" -> "wife", so it finds a contact saved as "My Lov WIFE"
        val q = query.trim().replace(Regex("^(?:my|the|si|kay|ang)\\s+", RegexOption.IGNORE_CASE), "").trim()
        val digits = q.filter { it.isDigit() || it == '+' }
        if (digits.length >= 6 && digits.length >= q.replace(" ", "").length - 2) return Contact(q, digits)
        if (q.isEmpty() || !has(Manifest.permission.READ_CONTACTS)) return null
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val proj = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        var best: Contact? = null
        activity.contentResolver.query(uri, proj,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$q%"), null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val num = c.getString(1) ?: continue
                if (name.equals(q, ignoreCase = true)) return Contact(name, num)
                if (best == null) best = Contact(name, num)
            }
        }
        if (best != null) return best
        // only one word of it matches ("Jennylene Tabora" -> a "… Tabora"): maybe, but not sure
        for (word in q.split(" ").filter { it.length >= 3 }) {
            activity.contentResolver.query(uri, proj,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$word%"), null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0); val num = c.getString(1)
                    if (name != null && num != null && c.count == 1) return Contact(name, num, sure = q.split(" ").size == 1)
                }
            }
        }
        return null
    }
    /** Never call or message the wrong person: a half match is asked about first. */
    private fun unsure(c: Contact, said: String): String? =
        if (c.sure) null else fail("I'm not sure who \"$said\" is. The closest contact is ${c.name}. Ask Jim: \"Did you mean ${c.name}?\" Only if he says yes, try again with exactly \"${c.name}\".")

    /** Close-match contact names, so Zenix can ask "did you mean…". */
    private fun suggestContacts(query: String): List<String> {
        if (!has(Manifest.permission.READ_CONTACTS)) return emptyList()
        val out = LinkedHashSet<String>()
        val words = query.trim().split(" ").filter { it.length >= 2 }
        for (w in words) {
            val key = if (w.length > 3) w.substring(0, 3) else w
            activity.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} LIKE ? AND ${ContactsContract.Contacts.HAS_PHONE_NUMBER} = 1",
                arrayOf("%$key%"), null)?.use { c ->
                while (c.moveToNext() && out.size < 5) c.getString(0)?.let { out.add(it) }
            }
        }
        return out.toList()
    }

    private fun notFound(contact: String): String {
        if (!has(Manifest.permission.READ_CONTACTS)) return fail("Allow Contacts permission so I can find $contact.")
        val s = suggestContacts(contact)
        return if (s.isEmpty()) fail("I couldn't find $contact in your contacts.")
               else fail("I couldn't find exactly $contact. Close matches: ${s.joinToString(", ")}. Ask Jim which one.")
    }

    @JavascriptInterface
    fun openCallHistory(): String {
        val i = Intent(Intent.ACTION_VIEW).setType(android.provider.CallLog.Calls.CONTENT_TYPE)
        if (launch(i)) return ok("Your call history is open on the screen.")
        return if (launch(Intent(Intent.ACTION_DIAL))) ok("The Phone app is open. Tap Recents for your call history.")
               else fail("Couldn't open the Phone app.")
    }

    private fun nameForNumber(number: String): String {
        if (!has(Manifest.permission.READ_CONTACTS)) return number
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            activity.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else number
            } ?: number
        } catch (e: Exception) { number }
    }

    /** International digits for WhatsApp, assuming UAE numbers when local. */
    private fun intlDigits(number: String): String {
        var d = number.filter { it.isDigit() }
        if (d.startsWith("00")) d = d.substring(2)
        else if (d.startsWith("0") && d.length == 10) d = "971" + d.substring(1)
        return d
    }

    private fun lastDigits(n: String) = n.filter { it.isDigit() }.takeLast(9)

    // ---------- alarms & reminders ----------
    @JavascriptInterface
    fun setAlarm(hour: String, minute: String, label: String): String {
        val h = hour.toIntOrNull()?.takeIf { it in 0..23 } ?: return fail("I didn't get the hour.")
        val m = (minute.toIntOrNull() ?: 0).takeIf { it in 0..59 } ?: return fail("I didn't get the minute.")
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (launch(i)) ok("Alarm set for %02d:%02d.".format(h, m)) else fail("The Clock app didn't accept the alarm.")
    }

    /** An alarm on an exact day and time (the Clock app can't take a day, so Zenix rings it herself). */
    @JavascriptInterface
    fun setAlarmAt(label: String, atMs: String): String {
        val at = atMs.toLongOrNull() ?: return fail("I didn't get when.")
        if (at <= System.currentTimeMillis()) return fail("That time has already passed.")
        val id = ReminderStore.newId()
        val intent = Intent(activity, ReminderReceiver::class.java)
            .putExtra("text", label.ifBlank { "Alarm" }).putExtra("title", "⏰ Zenix alarm").putExtra("id", id).putExtra("alarm", true)
        val pi = PendingIntent.getBroadcast(activity, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = activity.getSystemService(AlarmManager::class.java)
        return try {
            // shown as a real alarm (clock icon in the status bar) and allowed to fire on time even in battery saving
            val show = PendingIntent.getActivity(activity, id, Intent(activity, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
            try { ReminderStore.save(activity, id, at, intent) } catch (_: Exception) { }   // so it is set again after a phone restart or an app update
            val day = SimpleDateFormat("EEEE d MMMM, h:mm a", Locale.ENGLISH).format(Date(at))
            ok("Alarm set for $day." + if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) " Exact alarm permission is off, so it may ring late." else "")
        } catch (e: Exception) { fail("Couldn't set the alarm: ${e.message}") }
    }

    /** A Clock app alarm that repeats on weekdays (days: 1=Sunday … 7=Saturday, comma separated). */
    @JavascriptInterface
    fun setAlarmRepeat(hour: String, minute: String, label: String, days: String): String {
        val h = hour.toIntOrNull()?.takeIf { it in 0..23 } ?: return fail("I didn't get the hour.")
        val m = (minute.toIntOrNull() ?: 0).takeIf { it in 0..59 } ?: return fail("I didn't get the minute.")
        val list = ArrayList(days.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 })
        if (list.isEmpty()) return fail("Which days?")
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_DAYS, list)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val names = list.map { arrayOf("", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")[it] }
        return if (launch(i)) ok("Alarm set for %02d:%02d every %s.".format(h, m, names.joinToString(", "))) else fail("The Clock app didn't accept the alarm.")
    }

    @JavascriptInterface
    fun setReminder(text: String, minutes: String): String {
        val mins = minutes.toLongOrNull()?.takeIf { it in 1..5256000 } ?: return fail("I didn't get when to remind you.")
        val at = System.currentTimeMillis() + mins * 60_000
        val id = ReminderStore.newId()
        val intent = Intent(activity, ReminderReceiver::class.java).putExtra("text", text).putExtra("id", id)
        val pi = PendingIntent.getBroadcast(activity, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = activity.getSystemService(AlarmManager::class.java)
        return try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
            try { ReminderStore.save(activity, id, at, intent) } catch (_: Exception) { }
            val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(at))
            ok("Reminder set for $time: $text" + if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) " Exact alarm permission is off, so it may come late." else "")
        } catch (e: Exception) { fail("Couldn't set the reminder: ${e.message}") }
    }

    // ---------- apps & web ----------
    /** The phone's app list (name -> package), kept for 10 minutes so "open X" is instant. */
    private fun appList(fresh: Boolean = false): List<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val c = appCache
        if (!fresh && c != null && now - appCacheAt < 600_000) return c
        val pm = activity.packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString().lowercase(Locale.ROOT).replace(" ", "") to it.activityInfo.packageName }
        appCache = list; appCacheAt = now
        return list
    }
    init { kotlin.concurrent.thread { try { appList() } catch (_: Exception) { } } }   // warm up in the background

    @JavascriptInterface
    fun openApp(name: String): String {
        val pm = activity.packageManager
        var apps = appList()
        // "the clock app" -> "clock" (but "WhatsApp" stays "whatsapp")
        val want = name.lowercase(Locale.ROOT).trim().removePrefix("the ").removePrefix("my ")
            .removeSuffix(" application").removeSuffix(" app").replace(" ", "")
        if (want.isEmpty()) return fail("Which app should I open?")
        fun find(l: List<Pair<String, String>>) = l.firstOrNull { it.first == want }
            ?: l.firstOrNull { it.first.startsWith(want) }
            ?: l.firstOrNull { it.first.contains(want) }
            ?: l.firstOrNull { it.first.length >= 4 && want.contains(it.first) }
        var match = find(apps)
        if (match == null) { apps = appList(true); match = find(apps) }   // maybe just installed
        if (match == null) return fail("I couldn't find an app called $name on this phone.")
        val launchIntent = pm.getLaunchIntentForPackage(match.second)
            ?: return fail("That app can't be opened directly.")
        val label = try { pm.getApplicationLabel(pm.getApplicationInfo(match.second, 0)).toString() } catch (_: Exception) { name }
        return if (launch(launchIntent)) ok("Opened $label.") else fail("Couldn't open $name.")
    }

    @JavascriptInterface
    fun openUrl(url: String): String =
        if (Uri.parse(url).scheme !in listOf("https", "http")) fail("I can only open web links.")
        else if (launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) ok("Opened it on your screen.") else fail("Couldn't open the browser.")

    // ---------- calls & messages ----------
    @JavascriptInterface
    fun makeCall(contact: String): String {
        val c = findContact(contact) ?: return notFound(contact)
        unsure(c, contact)?.let { return it }
        val uri = Uri.parse("tel:" + Uri.encode(c.number))
        val i = if (has(Manifest.permission.CALL_PHONE)) Intent(Intent.ACTION_CALL, uri) else Intent(Intent.ACTION_DIAL, uri)
        return if (launch(i)) ok("Calling ${c.name}.") else fail("Couldn't start the call.")
    }

    @JavascriptInterface
    fun sendMessage(contact: String, message: String, app: String): String {
        val group = app.lowercase(Locale.ROOT).endsWith("_group")
        val base = app.lowercase(Locale.ROOT).removeSuffix("_group")
        if (group && base == "whatsapp") {
            // groups have no phone number: use WhatsApp's "Send to" list and pick the group by name
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message).setPackage("com.whatsapp")
            val auto = SendHelperService.arm(activity, "whatsapp", contact, message, true)
            return if (launch(i)) ok(if (auto) "Sending it to the $contact group on WhatsApp now." else "WhatsApp is open with the message. Pick the $contact group and tap send.")
            else { SendHelperService.disarm(); fail("WhatsApp isn't installed.") }
        }
        if (group && base != "messenger") return fail("Group texts only work on WhatsApp or Messenger.")
        when (base) {
            "messenger" -> {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message).setPackage("com.facebook.orca")
                val auto = SendHelperService.arm(activity, "messenger", contact, message, group)
                return if (launch(i)) ok(if (auto) "Sending it to $contact on Messenger now." else "Messenger is open with the message ready. Pick $contact and tap send.")
                else { SendHelperService.disarm(); fail("Messenger isn't installed.") }
            }
            "whatsapp" -> {
                val c = findContact(contact) ?: return notFound(contact)
                unsure(c, contact)?.let { return it }
                val url = "https://api.whatsapp.com/send?phone=${intlDigits(c.number)}&text=${Uri.encode(message)}"
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp")
                val auto = SendHelperService.arm(activity, "whatsapp", c.name, message)
                return if (launch(i)) ok(if (auto) "Sending it to ${c.name} on WhatsApp now." else "WhatsApp chat with ${c.name} is open with the message. Tap send.")
                else if (launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp.w4b"))) ok(if (auto) "Sending it to ${c.name} on WhatsApp now." else "WhatsApp is open with the message. Tap send.")
                else { SendHelperService.disarm(); fail("WhatsApp isn't installed.") }
            }
            else -> {
                val c = findContact(contact) ?: return notFound(contact)
                unsure(c, contact)?.let { return it }
                if (has(Manifest.permission.SEND_SMS)) {
                    return try {
                        val sms: SmsManager = if (Build.VERSION.SDK_INT >= 31) activity.getSystemService(SmsManager::class.java)
                                              else @Suppress("DEPRECATION") SmsManager.getDefault()
                        sms.sendMultipartTextMessage(c.number, null, sms.divideMessage(message), null, null)
                        ok("Text sent to ${c.name}.")
                    } catch (e: Exception) { fail("The text didn't go through: ${e.message}") }
                }
                val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(c.number))).putExtra("sms_body", message)
                val auto = SendHelperService.arm(activity, "sms", c.name, message)
                return if (launch(i)) ok(if (auto) "Sending the text to ${c.name} now." else "Messages app is open with the text to ${c.name}. Tap send.")
                else { SendHelperService.disarm(); fail("Couldn't open Messages.") }
            }
        }
    }

    /** Auto-send (accessibility) status and setup screens. */
    @JavascriptInterface fun autoSendOn(): String = if (SendHelperService.isOn(activity)) "true" else "false"
    @JavascriptInterface fun openAutoSendSettings(): String =
        if (launch(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))) ok("Find Zenix auto-send and turn it on.") else fail("Couldn't open Accessibility settings.")
    @JavascriptInterface fun openAppInfo(): String =
        if (launch(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.packageName)))) ok("ok") else fail("Couldn't open app info.")

    @JavascriptInterface
    fun readMessages(contact: String, count: String): String {
        if (!has(Manifest.permission.READ_SMS)) return fail("I can't read texts in this version, Google blocks that for apps outside the Play Store. Open your Messages app to check.")
        val n = (count.toIntOrNull() ?: 5).coerceIn(1, 15)
        val filter = if (contact.isNotBlank()) findContact(contact)?.let { lastDigits(it.number) } else null
        val out = StringBuilder()
        var found = 0
        val fmt = SimpleDateFormat("EEE h:mm a", Locale.getDefault())
        activity.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"),
            null, null, "date DESC")?.use { c ->
            while (c.moveToNext() && found < n) {
                val addr = c.getString(0) ?: ""
                if (filter != null && lastDigits(addr) != filter) continue
                out.append("From ${nameForNumber(addr)} (${fmt.format(Date(c.getLong(2)))}): ${c.getString(1)}\n")
                found++
            }
        }
        return if (found == 0) ok(if (filter != null) "No texts from $contact." else "No text messages found.") else ok(out.toString().trim())
    }

    // ---------- outbound draft approval ----------
    private fun draftReview(kind: String, prefill: Intent.() -> Unit = {}): String {
        if (activity.isFinishing || activity.isDestroyed || activity.isLocked() ||
            !MainActivity.inForeground || !activity.hasWindowFocus()) return fail("Unlock and open ZENIX to review the draft.")
        val review = Intent(activity, DraftApprovalActivity::class.java)
            .putExtra(DraftApprovalActivity.EXTRA_KIND, kind).apply(prefill)
        return if (launch(review)) ok("Draft review is open. Nothing was sent or saved.")
            else fail("Could not open draft review.")
    }

    @JavascriptInterface
    fun openDraftReview(kind: String): String {
        if (kind !in setOf(DraftApprovalActivity.MAIL, DraftApprovalActivity.INVITE)) return fail("Unknown draft type.")
        return draftReview(kind)
    }

    // voice / tool path: the contact's address is looked up and the email app opens filled in; he presses Send there (unchanged)
    @JavascriptInterface
    fun composeEmail(to: String, subject: String, body: String): String {
        var address = to.trim()
        if (address.isNotEmpty() && !address.contains("@") && has(Manifest.permission.READ_CONTACTS)) {
            activity.contentResolver.query(ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
                "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} LIKE ?", arrayOf("%$address%"), null)?.use { c ->
                if (c.moveToFirst()) address = c.getString(0)
            }
        }
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        if (address.contains("@")) i.putExtra(Intent.EXTRA_EMAIL, arrayOf(address))
        return if (launch(i)) ok("Your email app is open with the email ready. Tap send.") else fail("No email app found.")
    }

    // ---------- calendar ----------
    @JavascriptInterface
    fun checkCalendar(daysFromToday: String, numDays: String): String {
        if (!has(Manifest.permission.READ_CALENDAR)) return fail("Allow Calendar permission so I can check your schedule.")
        val start = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, daysFromToday.toIntOrNull() ?: 0)
        }.timeInMillis
        val end = start + (numDays.toIntOrNull() ?: 1).coerceIn(1, 31) * 86_400_000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, start); android.content.ContentUris.appendId(it, end)
        }.build()
        val fmt = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault())
        val out = StringBuilder()
        activity.contentResolver.query(uri,
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION),
            null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext() && out.length < 1800) {
                val title = c.getString(0) ?: "(no title)"
                val whenTxt = if (c.getInt(2) == 1) "all day " + SimpleDateFormat("EEE d MMM", Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(c.getLong(1)))
                              else fmt.format(Date(c.getLong(1)))
                val loc = c.getString(3)?.takeIf { it.isNotBlank() }?.let { " at $it" } ?: ""
                out.append("$whenTxt: $title$loc\n")
            }
        }
        return ok(if (out.isEmpty()) "Nothing on the calendar for that time." else out.toString().trim())
    }

    /** Reads "2026-11-20T15:00:00+04:00", "2026-11-20T15:00", "2026-11-20 15:00" or just "2026-11-20" (9 am). */
    private fun parseWhen(iso: String): Long? {
        val s = iso.trim()
        try { return OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (_: Exception) { }
        try { return java.time.ZonedDateTime.parse(s).toInstant().toEpochMilli() } catch (_: Exception) { }
        val zone = java.time.ZoneId.systemDefault()
        try { return java.time.LocalDateTime.parse(s.replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli() } catch (_: Exception) { }
        try { return java.time.LocalDate.parse(s).atTime(9, 0).atZone(zone).toInstant().toEpochMilli() } catch (_: Exception) { }
        return null
    }

    // voice / tool path: saved straight to the calendar as before ("Prepare a calendar invite" uses the new review screen)
    @JavascriptInterface
    fun addCalendarEvent(title: String, startIso: String, durationMinutes: String, location: String): String {
        val startMs = parseWhen(startIso) ?: return fail("I didn't understand the date. Use a form like 2026-11-20T15:00.")
        val endMs = startMs + (durationMinutes.toLongOrNull() ?: 60L) * 60_000
        if (has(Manifest.permission.WRITE_CALENDAR) && has(Manifest.permission.READ_CALENDAR)) {
            var calId = -1L
            activity.contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY),
                "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}",
                null, null)?.use { c ->
                while (c.moveToNext()) {
                    if (calId == -1L) calId = c.getLong(0)
                    if (c.getInt(1) == 1) { calId = c.getLong(0); break }
                }
            }
            if (calId != -1L) {
                try {
                    val v = ContentValues().apply {
                        put(CalendarContract.Events.CALENDAR_ID, calId)
                        put(CalendarContract.Events.TITLE, title)
                        put(CalendarContract.Events.DTSTART, startMs)
                        put(CalendarContract.Events.DTEND, endMs)
                        put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                        if (location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, location)
                    }
                    val inserted = activity.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)
                    if (inserted == null) return fail("The calendar didn't confirm it saved the event.")
                    return ok("Added \"$title\" on ${SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault()).format(Date(startMs))}.")
                } catch (_: Exception) { }
            }
        }
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, location)
        return if (launch(i)) ok("The calendar is open with the event filled in. Tap save.") else fail("Couldn't open the calendar.")
    }
}
