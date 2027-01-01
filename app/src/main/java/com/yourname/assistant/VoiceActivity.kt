package com.yourname.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.sin

class VoiceActivity : Activity(), TextToSpeech.OnInitListener {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private lateinit var orb: UltronOrbView
    private lateinit var state: TextView
    private lateinit var stopButton: Button
    private var awake = false
    private var speaking = false
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        buildUi()
        tts = TextToSpeech(this, this)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 701)
        } else startWakeListening()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(30), dp(22), dp(24))
            setBackgroundColor(android.graphics.Color.rgb(5, 3, 5))
        }
        val top = TextView(this).apply {
            text = "●  ULTRON  /  VOICE AI"
            textSize = 12f
            letterSpacing = .22f
            setTextColor(android.graphics.Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(top)
        root.addView(TextView(this).apply {
            text = "ULTRON"
            textSize = 35f
            letterSpacing = .16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26) })
        orb = UltronOrbView(this)
        root.addView(orb, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(16); bottomMargin = dp(16)
        })
        state = TextView(this).apply {
            text = getString(R.string.ultron_waiting)
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
        }
        root.addView(state, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(20) })
        stopButton = Button(this).apply {
            text = getString(R.string.ultron_close)
            isAllCaps = false
            setOnClickListener { finish() }
        }
        root.addView(stopButton, LinearLayout.LayoutParams(-1, dp(48)))
        setContentView(root)
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) tts?.language = Locale.getDefault()
    }

    private fun startWakeListening() {
        if (destroyed || isFinishing || speaking) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            state.text = getString(R.string.ultron_no_speech)
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(listener) }
        }
        state.text = if (awake) getString(R.string.ultron_listening) else getString(R.string.ultron_waiting)
        orb.setLevel(if (awake) .25f else .08f)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try { recognizer?.startListening(intent) } catch (_: Exception) { scheduleListen() }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() { orb.setLevel(.35f) }
        override fun onRmsChanged(rmsdB: Float) { orb.setLevel(((rmsdB + 2f) / 14f).coerceIn(.05f, 1f)) }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() { orb.setLevel(.08f) }
        override fun onError(error: Int) { scheduleListen() }
        override fun onResults(results: Bundle?) {
            val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
            handleRecognized(said)
        }
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun isWakeWord(text: String) = text.contains("ultron") || text.contains("أولترون") || text.contains("الترون")

    private fun handleRecognized(text: String) {
        if (destroyed) return
        if (!awake) {
            if (isWakeWord(text)) {
                awake = true
                speak(getString(R.string.ultron_ready)) { startWakeListening() }
            } else scheduleListen()
            return
        }
        if (text.contains("ultron stop") || text.contains("stop ultron") ||
            text.contains("أولترون توقف") || text.contains("الترون توقف")) {
            awake = false
            speak(getString(R.string.ultron_stopped)) { startWakeListening() }
            return
        }
        if (text.isBlank()) { scheduleListen(); return }
        askUltron(text)
    }

    private fun askUltron(prompt: String) {
        val prefs = getSharedPreferences("assistant_chat", MODE_PRIVATE)
        val provider = prefs.getInt("provider_index", 0)
        val ids = listOf("groq", "gemini", "xai")
        val bases = listOf(
            "https://api.groq.com/openai/v1",
            "https://generativelanguage.googleapis.com/v1beta/openai",
            "https://api.x.ai/v1"
        )
        val id = ids.getOrElse(provider) { "groq" }
        val base = bases.getOrElse(provider) { bases[0] }
        val model = prefs.getString("model_$id", null).orEmpty().ifBlank {
            if (id == "groq") "llama-3.3-70b-versatile" else ""
        }
        val key = SecureKeyStore.get(this, id).orEmpty()
        if (key.isBlank() || model.isBlank()) {
            speak(getString(R.string.ultron_setup_needed)) {
                startActivity(Intent(this, ChatActivity::class.java))
                finish()
            }
            return
        }
        state.text = getString(R.string.ultron_thinking)
        speaking = true
        worker.execute {
            try {
                val body = JSONObject()
                    .put("model", model)
                    .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", "You are Ultron, a concise and helpful voice assistant. Reply naturally and briefly.")).put(JSONObject().put("role", "user").put("content", prompt)))
                    .put("temperature", .65)
                val conn = URL("$base/chat/completions").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 18000
                conn.readTimeout = 45000
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val answer = JSONObject(raw).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
                runOnUiThread {
                    speaking = false
                    state.text = answer
                    speak(answer) { startWakeListening() }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    speaking = false
                    state.text = getString(R.string.ultron_error, e.message ?: "network")
                    scheduleListen()
                }
            }
        }
    }

    private fun speak(text: String, after: () -> Unit) {
        state.text = text
        val engine = tts
        if (engine == null) { after(); return }
        speaking = true
        engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                handler.post { speaking = false; if (!destroyed) after() }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handler.post { speaking = false; if (!destroyed) after() }
            }
        })
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ultron_reply") == TextToSpeech.ERROR) {
            speaking = false
            after()
        }
    }

    private fun scheduleListen() {
        if (destroyed) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ startWakeListening() }, 650)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 701 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startWakeListening()
        else state.text = getString(R.string.ultron_permission)
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

private class UltronOrbView(context: android.content.Context) : View(context) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var level = .08f
    private var phase = 0f
    private val animator = android.animation.ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 6000; repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    init { animator.start() }
    fun setLevel(value: Float) { level = value.coerceIn(0f, 1f); postInvalidateOnAnimation() }
    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(width, height) * (.36f + level * .025f)
        p.color = android.graphics.Color.argb((25 + level * 55).toInt(), 255, 20, 30)
        p.style = android.graphics.Paint.Style.FILL
        canvas.drawCircle(cx, cy, r * 1.25f, p)
        p.color = android.graphics.Color.rgb(110, 20, 28)
        p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 1.5f
        for (lat in -3..3) {
            val y = cy + lat * r / 4f
            val half = kotlin.math.sqrt((r * r - (y - cy) * (y - cy)).coerceAtLeast(0f))
            canvas.drawOval(cx - half, y - 13, cx + half, y + 13, p)
        }
        for (i in 0 until 12) {
            val a = i * Math.PI / 12.0 + phase
            val x = cx + cos(a).toFloat() * r
            canvas.drawLine(x, cy - r, x, cy + r, p)
        }
        p.color = android.graphics.Color.argb(130, 255, 65, 75)
        p.strokeWidth = 1.1f
        val nodes = ArrayList<Pair<Float, Float>>()
        for (row in 0..8) for (col in 0..11) {
            val lat = -Math.PI / 2 + row * Math.PI / 8
            val lon = col * Math.PI * 2 / 12 + phase
            val x = cx + (r * cos(lat) * cos(lon)).toFloat()
            val y = cy + (r * sin(lat)).toFloat()
            nodes.add(x to y)
        }
        for (row in 0..8) for (col in 0..11) {
            val index = row * 12 + col
            val a = nodes[index]
            val b = nodes[row * 12 + (col + 1) % 12]
            canvas.drawLine(a.first, a.second, b.first, b.second, p)
            if (row < 8) {
                val c = nodes[(row + 1) * 12 + col]
                canvas.drawLine(a.first, a.second, c.first, c.second, p)
            }
        }
        p.style = android.graphics.Paint.Style.FILL
        p.color = android.graphics.Color.WHITE
        canvas.drawCircle(cx, cy, 18f + level * 7f, p)
        p.color = android.graphics.Color.argb(150, 255, 30, 35)
        canvas.drawCircle(cx, cy, 34f + level * 14f, p)
    }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
}
