package com.jpsums.zenix

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Sends a deliberately approved single prompt to the user's OpenAI relay. */
class OpenAiAskActivity : Activity() {
    companion object {
        const val EXTRA_PROMPT = "openai_prompt"
        const val EXTRA_ANSWER = "openai_answer"
        internal const val SECRET = "openai_relay_v1"
    }
    private val net = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(48, TimeUnit.SECONDS).build()
    private val worker = Executors.newSingleThreadExecutor()
    private var pending: java.util.concurrent.Future<*>? = null
    private var generation = 0
    private var inFlight = false
    private lateinit var status: TextView
    private lateinit var go: Button
    private lateinit var promptView: EditText
    private lateinit var endpointView: EditText
    private lateinit var deviceToken: EditText
    private lateinit var destination: TextView
    private var config: Config? = null

    private data class Config(val url: HttpUrl, val token: String)
    private data class Reply(val text: String, val partial: Boolean)

    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun usable() = unlocked() && !isFinishing && !isDestroyed && hasWindowFocus()
    private fun parseEndpoint(raw: String): HttpUrl? {
        val u = raw.trim().toHttpUrlOrNull() ?: return null
        if (!u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty() ||
            u.encodedPath != "/v1/zenix/ask" || u.query != null || u.fragment != null) return null
        return u
    }
    private fun readConfig(): Config? = try {
        val j = JSONObject(SecretStore.get(this, SECRET))
        val endpoint = parseEndpoint(j.getString("endpoint"))
        val token = j.getString("token")
        if (endpoint != null && token.matches(Regex("[a-zA-Z0-9_-]{32,128}"))) Config(endpoint, token) else null
    } catch (_: Exception) { null }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!unlocked()) { finish(); return }
        config = readConfig()
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad,pad,pad,pad) }
        fun label(value: String, size: Float): TextView = TextView(this).apply {
            text=value; textSize=size; root.addView(this)
        }
        fun button(value: String, action: () -> Unit): Button = Button(this).apply {
            text=value; setOnClickListener { action() }; root.addView(this)
        }
        fun input(hintText: String, max: Int, kind: Int, value: String): EditText = EditText(this).apply {
            hint=hintText
            filters=arrayOf(InputFilter.LengthFilter(max))
            inputType=kind
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            setText(value)
            root.addView(this)
        }
        label("Ask OpenAI directly",24f)
        label("Review the exact prompt. Only this text goes to your relay and OpenAI. No ZENIX history, Gmail, memory or tools are attached. API charges may apply.",15f)
        destination = label("",15f)
        promptView = input("Prompt to send",4000,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            intent.getStringExtra(EXTRA_PROMPT).orEmpty().take(4000))
        go=button("Send this prompt to OpenAI",::ask)
        status=label("",15f)
        status.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        label("OpenAI relay setup",20f)
        label("Use the HTTPS endpoint and device token from the server you control. Do not paste the OpenAI API key here.",14f)
        endpointView=input("https://your-server/v1/zenix/ask",400,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,config?.url?.toString().orEmpty())
        deviceToken=input("Device access token (not OpenAI API key)",128,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,"")
        button("Save connection",::saveConfig)
        button("Forget connection") {
            if (!usable() || inFlight) return@button
            if (!SecretStore.put(this, SECRET, "")) { status.text="Could not clear the connection."; return@button }
            config=null; deviceToken.setText(""); endpointView.setText(""); showDestination()
            status.text="Connection removed from this phone. Revoke the device token on your server if needed."
        }
        button("Back to ZENIX") { finish() }
        setContentView(ScrollView(this).apply { addView(root) })
        showDestination()
    }

    private fun showDestination(){
        destination.text=config?.let { "Saved relay: ${it.url.host}:${it.url.port}" } ?: "Not connected. Save a relay connection below."
        go.isEnabled=config!=null&&!inFlight
    }

    private fun saveConfig(){
        if(!usable()||inFlight) return
        val endpoint=parseEndpoint(endpointView.text.toString())
        val entered=deviceToken.text.toString().trim()
        val token=if(entered.isEmpty()&&endpoint==config?.url) config?.token.orEmpty() else entered
        if(endpoint==null||!token.matches(Regex("[A-Za-z0-9_-]{32,128}"))||token.startsWith("sk-")){
            status.text="Enter a valid HTTPS relay endpoint and device token. Never enter an OpenAI API key."
            return
        }
        if(!SecretStore.put(this,SECRET,JSONObject().put("endpoint",endpoint.toString()).put("token",token).toString())){
            status.text="Secure connection storage is unavailable."; return
        }
        config=Config(endpoint,token);deviceToken.setText("");showDestination()
        status.text="Connection saved on this phone. It has not been tested yet."
    }

    private fun ask(){
        val c=config?:return
        if(!usable()||inFlight) return
        val prompt=promptView.text.toString().trim()
        if(prompt.isBlank()||prompt.length>4000){status.text="Enter 1–4000 characters.";return}
        val attempt=++generation
        inFlight=true;showDestination();status.text="Waiting for OpenAI…"
        pending=worker.submit {
            try {
                val answer=call(c,prompt)
                runOnUiThread {
                    if(attempt!=generation||!usable()) return@runOnUiThread
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_ANSWER, "OpenAI" +
                        (if(answer.partial) " (partial answer)" else "") + "\n\n" + answer.text))
                    finish()
                }
            } catch (error: Exception){
                runOnUiThread {
                    if(attempt!=generation||!usable()) return@runOnUiThread
                    inFlight=false;showDestination()
                    status.text=when((error as? RelayError)?.code){
                        401 -> "Device token rejected. Check your ZENIX relay setup."
                        429 -> "The relay request limit was reached."
                        503,504 -> "OpenAI is busy or timed out. Try later."
                        else -> "No OpenAI answer was received. Check the relay, model, and API project."
                    }
                }
            }
        }
    }

    private class RelayError(val code:Int): IOException()
    private fun call(c: Config, prompt: String): Reply {
        val body=JSONObject().put("prompt",prompt).toString().toRequestBody("application/json".toMediaType())
        val request=Request.Builder().url(c.url).header("Authorization","Bearer ${c.token}").post(body).build()
        net.newCall(request).execute().use {
            if(!it.isSuccessful) throw RelayError(it.code)
            val source=it.body?.source()?:throw IOException()
            if(source.request(262_145)) throw IOException()
            val parsed=JSONObject(source.readUtf8())
            val text=parsed.optString("answer").trim()
            if(text.isBlank()||text.length>14000) throw IOException()
            return Reply(text,parsed.optBoolean("partial"))
        }
    }

    override fun onStop(){
        generation++
        pending?.cancel(true);net.dispatcher.cancelAll()
        if(::promptView.isInitialized){
            inFlight=false;promptView.setText("");deviceToken.setText("");showDestination()
        }
        super.onStop()
    }
    override fun onDestroy(){net.dispatcher.cancelAll();worker.shutdownNow();super.onDestroy()}
}
