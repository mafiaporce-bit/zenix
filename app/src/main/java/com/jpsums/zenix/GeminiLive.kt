package com.jpsums.zenix

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Gemini Live ("Live mode"): one live line to Google that hears him and speaks back.
 *
 * This class only moves sound and messages:
 *  - the microphone (16 kHz PCM) goes up as realtimeInput.audio; her voice (24 kHz PCM) comes down and is played here;
 *  - everything else in a server message (what was said, tool calls, "interrupted", session notes) is handed to the page
 *    with the sound taken out, as window.zenixGLMsg(json). The page decides what to do (and is where it is tested).
 *
 * Echo: the mic is opened on the phone's "call" path with echo cancelling, and her voice is played as call audio on the
 * loudspeaker, so she doesn't hear herself and he can talk over her. With "halfDuplex" the mic is simply not sent while she talks.
 *
 * The API key is only ever held in memory here and is never logged.
 */
class GeminiLive(private val activity: MainActivity) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(8, TimeUnit.SECONDS).build()

    @Volatile private var ws: WebSocket? = null
    @Volatile private var gen = 0                    // every start/stop gets a new number; old threads and old lines notice and quit
    @Volatile private var ready = false              // Google confirmed the setup
    @Volatile private var rec: AudioRecord? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var halfDuplex = false
    @Volatile private var micOff = false             // muted by him
    @Volatile private var lastPlayAt = 0L
    @Volatile private var speaking = false
    @Volatile private var dropping = false           // he tapped "quiet": the rest of this answer is not played
    @Volatile var inBytes = 0L; private set          // sound sent / received this session, for the cost estimate
    @Volatile var outBytes = 0L; private set
    private val queue = LinkedBlockingQueue<ByteArray>()
    private var prevMode = AudioManager.MODE_NORMAL
    private var prevSpeaker = false
    private var routed = false

    private fun js(code: String) = activity.runJs(code)
    private fun event(name: String, detail: String = "") = js("window.zenixGL && window.zenixGL(${JSONObject.quote(name)}, ${JSONObject.quote(detail)})")
    fun running() = gen > 0 && (ws != null || rec != null)

    /** Opens the line and sends the setup. The microphone and the speaker start when Google answers "setupComplete". */
    fun start(key: String, setupJson: String, half: Boolean): String {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return "Allow the microphone for Zenix first."
        if (key.isBlank()) return "Add your Gemini key first."
        stopInternal(false)
        halfDuplex = half; micOff = false; dropping = false; inBytes = 0; outBytes = 0
        gen++
        connect(key, setupJson, gen)
        return ""
    }

    /** Same conversation, new line (Google closes a line after about ten minutes; the setup carries the resume handle). */
    fun reconnect(key: String, setupJson: String): String {
        if (gen == 0) return "Live mode is not running."
        try { ws?.close(1000, "reconnect") } catch (_: Exception) {}
        ws = null; ready = false
        connect(key, setupJson, gen)
        return ""
    }

    private fun connect(key: String, setupJson: String, my: Int) {
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        val req = Request.Builder().url(url).header("x-goog-api-key", key).build()   // the key travels in a header, not in the address
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (my != gen || ws !== webSocket) { webSocket.close(1000, null); return }
                webSocket.send(setupJson)
            }
            override fun onMessage(webSocket: WebSocket, text: String) { if (my == gen && ws === webSocket) handle(text, my) }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { if (my == gen && ws === webSocket) handle(bytes.utf8(), my) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { try { webSocket.close(1000, null) } catch (_: Exception) {} }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (my != gen || ws !== webSocket) return
                ws = null; ready = false
                event("closed", "$code ${reason.take(200)}".trim())
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (my != gen || ws !== webSocket) return
                ws = null; ready = false
                val body = try { response?.body?.string()?.take(200) ?: "" } catch (_: Exception) { "" }
                event("closed", "${response?.code ?: ""} ${t.message ?: ""} $body".trim().take(260))
            }
        })
    }

    /** One message from Google: the sound is played here, the rest goes to the page. */
    private fun handle(text: String, my: Int) {
        val m = try { JSONObject(text) } catch (_: Exception) { return }
        if (m.has("setupComplete")) {
            ready = true
            if (rec == null) startAudio(my)
        }
        val sc = m.optJSONObject("serverContent")
        if (sc != null) {
            if (sc.optBoolean("interrupted")) stopPlayback()      // he talked over her: quiet at once
            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) for (i in 0 until parts.length()) {
                val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                val data = inline.optString("data")
                if (data.isNotEmpty() && !dropping) try {
                    val pcm = Base64.decode(data, Base64.DEFAULT)
                    outBytes += pcm.size
                    queue.offer(pcm)
                } catch (_: Exception) {}
                inline.remove("data")                             // the page never gets the sound itself
            }
            if (sc.optBoolean("turnComplete") || sc.optBoolean("interrupted")) dropping = false
        }
        js("window.zenixGLMsg && window.zenixGLMsg(${JSONObject.quote(m.toString())})")
    }

    private fun headsetOn(am: AudioManager): Boolean = try {
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= 31 && (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }
    } catch (_: Exception) { false }

    /** Call-style sound on the loudspeaker (that is what makes the phone's echo cancelling work). Earphones are left alone. */
    private fun route(on: Boolean) {
        val am = activity.getSystemService(AudioManager::class.java)
        try {
            if (on && !routed) {
                prevMode = am.mode; @Suppress("DEPRECATION") run { prevSpeaker = am.isSpeakerphoneOn }
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                if (!headsetOn(am)) {
                    if (Build.VERSION.SDK_INT >= 31) am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { am.setCommunicationDevice(it) }
                    else @Suppress("DEPRECATION") run { am.isSpeakerphoneOn = true }
                }
                routed = true
            } else if (!on && routed) {
                if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else @Suppress("DEPRECATION") run { am.isSpeakerphoneOn = prevSpeaker }
                am.mode = prevMode
                routed = false
            }
        } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun startAudio(my: Int) {
        activity.runOnUiThread { route(true) }
        // her voice
        val outMin = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(24000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(outMin, 24000)).setTransferMode(AudioTrack.MODE_STREAM).build()
        } catch (e: Exception) { event("error", "The phone couldn't open its speaker for Live mode."); return }
        track = t
        try { t.play() } catch (_: Exception) {}
        thread(name = "zenix-live-voice") {
            while (my == gen) {
                val pcm = try { queue.poll(120, TimeUnit.MILLISECONDS) } catch (_: Exception) { null }
                if (pcm != null) {
                    if (!speaking) { speaking = true; event("speaking") }
                    try { t.write(pcm, 0, pcm.size) } catch (_: Exception) {}
                    lastPlayAt = System.currentTimeMillis()
                } else if (speaking && System.currentTimeMillis() - lastPlayAt > 350) { speaking = false; event("listening") }
            }
        }
        // his voice
        val size = maxOf(AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 6400)
        val r = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        } catch (_: Exception) { null }
        if (r == null) { event("error", "The microphone is busy or not allowed."); return }
        rec = r
        var aec: AcousticEchoCanceler? = null; var ns: NoiseSuppressor? = null
        try { if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(r.audioSessionId)?.also { it.enabled = true } } catch (_: Throwable) {}
        try { if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(r.audioSessionId)?.also { it.enabled = true } } catch (_: Throwable) {}
        try { r.startRecording() } catch (_: Exception) { event("error", "The microphone could not start."); return }
        event("ready", if (aec != null) "echo cancelling on" else "no echo cancelling on this phone")
        thread(name = "zenix-live-mic") {
            val buf = ByteArray(1280)   // 40 ms
            var paused = false
            try {
                while (my == gen && rec === r) {
                    val n = try { r.read(buf, 0, buf.size) } catch (_: Exception) { -1 }
                    if (n < 0) break
                    if (n == 0) continue
                    val line = ws
                    val hold = micOff || (halfDuplex && (speaking || !queue.isEmpty()))
                    if (line == null || !ready) continue
                    if (hold) {
                        // tell Google the microphone went quiet (once), so it doesn't wait on half a sentence
                        if (!paused) { paused = true; line.send("{\"realtimeInput\":{\"audioStreamEnd\":true}}") }
                        continue
                    }
                    paused = false
                    inBytes += n
                    line.send("{\"realtimeInput\":{\"audio\":{\"data\":\"" + Base64.encodeToString(buf, 0, n, Base64.NO_WRAP) + "\",\"mimeType\":\"audio/pcm;rate=16000\"}}}")
                    // loudness for the orb
                    var sum = 0.0; var k = 0
                    while (k + 1 < n) { val v = ((buf[k + 1].toInt() shl 8) or (buf[k].toInt() and 0xff)).toShort().toDouble(); sum += v * v; k += 2 }
                    val lv = (Math.sqrt(sum / (n / 2).coerceAtLeast(1)) / 32768.0 * 9.0).coerceIn(0.0, 1.0)
                    js("window.zenixRms && window.zenixRms(${"%.2f".format(java.util.Locale.US, lv)}, 0, 0, 0)")
                }
            } finally {
                try { aec?.release() } catch (_: Exception) {}
                try { ns?.release() } catch (_: Exception) {}
                try { r.stop() } catch (_: Exception) {}
                try { r.release() } catch (_: Exception) {}
            }
        }
    }

    private fun stopPlayback() {
        queue.clear()
        val t = track ?: return
        try { t.pause(); t.flush(); t.play() } catch (_: Exception) {}
    }

    /** He tapped the orb while she talks: quiet now (the page also tells Google with a short text). */
    fun hush() { dropping = true; stopPlayback() }
    fun setMic(on: Boolean) { micOff = !on }
    fun sendJson(json: String): Boolean = try { val l = ws; l != null && ready && l.send(json) } catch (_: Exception) { false }
    fun stats(): String = JSONObject().put("inSec", inBytes / 32000.0).put("outSec", outBytes / 48000.0).put("running", running()).put("ready", ready).toString()

    fun stop() = stopInternal(true)
    private fun stopInternal(tell: Boolean) {
        if (gen == 0 && ws == null && rec == null) return
        gen++
        ready = false
        try { ws?.close(1000, "bye") } catch (_: Exception) {}
        ws = null
        rec = null          // the mic thread sees this, stops and frees the microphone
        queue.clear()
        val t = track; track = null
        try { t?.pause(); t?.flush(); t?.release() } catch (_: Exception) {}
        speaking = false
        activity.runOnUiThread { route(false) }
        if (tell) event("stopped")
    }
}
