package com.voiceassistant.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var chat: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var status: TextView
    private lateinit var mic: Button
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var player: MediaPlayer? = null
    private val history = JSONArray()
    private var listening = false
    private var busy = false

    private val prefs by lazy { getSharedPreferences("cfg", MODE_PRIVATE) }
    private fun cfg(k: String, d: String = "") = prefs.getString(k, d)?.takeIf { it.isNotBlank() } ?: d
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        tts = TextToSpeech(this, this)
        if (cfg("gk").isEmpty()) showSettings()
    }

    // ---------- UI ----------
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F6F7F9"))
            setPadding(dp(16), dp(36), dp(16), dp(16))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply {
            text = "Voice Assistant"; textSize = 20f; setTextColor(Color.parseColor("#111827"))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Button(this).apply { text = "Settings"; setOnClickListener { showSettings() } })
        root.addView(top)

        chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(chat) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        status = TextView(this).apply {
            text = "Tap the mic and talk"; gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#6B7280")); setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        mic = Button(this).apply {
            text = "🎤"; textSize = 32f
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#4F46E5")) }
            setOnClickListener { onMic() }
        }
        root.addView(mic, LinearLayout.LayoutParams(dp(88), dp(88)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        setContentView(root)
    }

    private fun bubble(text: String, mine: Boolean) {
        val tv = TextView(this).apply {
            this.text = text; textSize = 16f
            setTextColor(Color.parseColor("#111827"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor(if (mine) "#E0E7FF" else "#E5E7EB"))
            }
        }
        val lp = LinearLayout.LayoutParams(-2, -2).apply {
            topMargin = dp(6); gravity = if (mine) Gravity.END else Gravity.START
            if (mine) marginStart = dp(48) else marginEnd = dp(48)
        }
        chat.addView(tv, lp)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun setStatus(s: String) = runOnUiThread { status.text = s }

    private fun showSettings() {
        fun field(hint: String, key: String, def: String = "", secret: Boolean = false) =
            EditText(this).apply {
                this.hint = hint; setText(cfg(key, def)); setSingleLine()
                if (secret) inputType = 0x81 // text password
            }
        val gk = field("Gemini API key", "gk", secret = true)
        val gm = field("Gemini model", "gm", "gemini-2.5-flash")
        val ek = field("ElevenLabs API key", "ek", secret = true)
        val ev = field("ElevenLabs voice ID", "ev", "21m00Tcm4TlvDq8ikWAM")
        val lg = field("Language (e.g. en-US)", "lg", "en-US")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
            listOf(gk, gm, ek, ev, lg).forEach { addView(it) }
        }
        AlertDialog.Builder(this).setTitle("Settings").setView(box)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("gk", gk.text.toString().trim()).putString("gm", gm.text.toString().trim())
                    .putString("ek", ek.text.toString().trim()).putString("ev", ev.text.toString().trim())
                    .putString("lg", lg.text.toString().trim()).apply()
                tts?.language = Locale.forLanguageTag(cfg("lg", "en-US"))
            }.setNegativeButton("Cancel", null).show()
    }

    // ---------- Speech input ----------
    private fun onMic() {
        if (busy) { player?.stop(); tts?.stop(); finishTurn(); return }
        if (listening) { recognizer?.stopListening(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        startListening()
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "No speech recognition service found on this phone"; return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) { listening = true; status.text = "Listening…" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(e: Int) { listening = false; status.text = "Didn't catch that (error $e). Tap to retry." }
                override fun onResults(r: Bundle?) {
                    listening = false
                    val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!t.isNullOrBlank()) handle(t) else status.text = "Tap the mic and talk"
                }
                override fun onPartialResults(p: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, cfg("lg", "en-US"))
        }
        recognizer?.startListening(i)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) startListening()
        else status.text = "Microphone permission is required"
    }

    // ---------- Gemini + ElevenLabs ----------
    private fun handle(text: String) {
        busy = true
        bubble(text, true)
        status.text = "Thinking…"
        Thread {
            try {
                if (cfg("gk").isEmpty()) throw Exception("Add your Gemini API key in Settings")
                val reply = askGemini(text)
                runOnUiThread { bubble(reply, false) }
                setStatus("Speaking…")
                speak(reply)
            } catch (e: Exception) {
                runOnUiThread { bubble("⚠️ ${e.message}", false) }
                finishTurn()
            }
        }.start()
    }

    private fun finishTurn() = runOnUiThread { busy = false; status.text = "Tap the mic and talk" }

    private fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, ByteArray> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 15000; c.readTimeout = 60000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val bytes = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        return code to bytes
    }

    private fun askGemini(text: String): String {
        history.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text))))
        while (history.length() > 20) { history.remove(0); history.remove(0) }
        try {
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                    "You are a friendly voice assistant. Reply in 1-3 short spoken sentences. No markdown, no lists, no emojis."))))
                .put("contents", history)
            val url = "https://generativelanguage.googleapis.com/v1beta/models/${cfg("gm", "gemini-2.5-flash")}:generateContent?key=${cfg("gk")}"
            val (code, bytes) = post(url, mapOf("Content-Type" to "application/json"), body.toString())
            val j = JSONObject(String(bytes))
            if (code !in 200..299) throw Exception(j.optJSONObject("error")?.optString("message") ?: "Gemini error $code")
            val parts = j.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
            val out = sb.toString().ifBlank { "Sorry, I have no answer." }
            history.put(JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", out))))
            return out
        } catch (e: Exception) {
            history.remove(history.length() - 1)
            throw e
        }
    }

    private fun speak(text: String) {
        if (cfg("ek").isNotEmpty()) {
            try {
                val body = JSONObject().put("text", text).put("model_id", "eleven_multilingual_v2").toString()
                val (code, bytes) = post(
                    "https://api.elevenlabs.io/v1/text-to-speech/${cfg("ev", "21m00Tcm4TlvDq8ikWAM")}",
                    mapOf("xi-api-key" to cfg("ek"), "Content-Type" to "application/json", "Accept" to "audio/mpeg"), body)
                if (code !in 200..299) throw Exception(String(bytes).take(150))
                val f = File(cacheDir, "reply.mp3").also { it.writeBytes(bytes) }
                runOnUiThread { play(f, text) }
                return
            } catch (e: Exception) {
                runOnUiThread { bubble("(ElevenLabs failed: ${e.message} — using phone voice)", false) }
            }
        }
        runOnUiThread { deviceSpeak(text) }
    }

    private fun play(f: File, fallbackText: String) {
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(f.absolutePath)
                setOnCompletionListener { finishTurn() }
                setOnErrorListener { _, _, _ -> deviceSpeak(fallbackText); true }
                prepare(); start()
            }
        } catch (e: Exception) { deviceSpeak(fallbackText) }
    }

    private fun deviceSpeak(text: String) {
        val t = tts
        if (t == null) { finishTurn(); return }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u")
    }

    override fun onInit(s: Int) {
        tts?.language = Locale.forLanguageTag(cfg("lg", "en-US"))
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { finishTurn() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { finishTurn() }
        })
    }

    override fun onDestroy() {
        recognizer?.destroy(); player?.release(); tts?.shutdown()
        super.onDestroy()
    }
}
