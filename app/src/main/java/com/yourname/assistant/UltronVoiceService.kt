package com.yourname.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class UltronVoiceService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_STATUS = "com.yourname.assistant.ULTRON_STATUS"
        const val EXTRA_STATUS = "status"
        const val EXTRA_LEVEL = "level"
        const val ACTION_STOP = "com.yourname.assistant.ULTRON_STOP"
        private const val CHANNEL = "ultron_voice"
        private const val NOTIFICATION_ID = 731
    }

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var awake = false
    private var busy = false
    private var stopped = false
    private var lastNotificationText = ""

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Waiting for “Ultron”"))
        tts = TextToSpeech(this, this)
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(listener) }
            listen()
        } else publish("Speech recognition unavailable", 0f)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            awake = false
            publish("Waiting for “Ultron”", 0f)
            listen()
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Ultron voice assistant", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Ultron is active").setContentText(message).setOngoing(true).build()
    }

    private fun publish(message: String, level: Float) {
        val i = Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra(EXTRA_STATUS, message).putExtra(EXTRA_LEVEL, level)
        sendBroadcast(i)
        if (message != lastNotificationText) {
            lastNotificationText = message
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, notification(message))
        }
    }

    private fun listen() {
        if (stopped || busy) return
        handler.postDelayed({
            if (stopped || busy) return@postDelayed
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            try { recognizer?.startListening(intent) } catch (_: Exception) { retry() }
        }, 350)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { publish(if (awake) "Listening…" else "Waiting for “Ultron”", .08f) }
        override fun onBeginningOfSpeech() { publish(if (awake) "Listening…" else "Waiting for “Ultron”", .35f) }
        override fun onRmsChanged(rmsdB: Float) { publish(if (awake) "Listening…" else "Waiting for “Ultron”", ((rmsdB + 2f) / 14f).coerceIn(.05f, 1f)) }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onError(error: Int) { retry() }
        override fun onResults(results: Bundle?) {
            val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().lowercase(Locale.ROOT)
            handle(words)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val words = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().lowercase(Locale.ROOT)
            if (!awake && wakeWord(words)) {
                awake = true
                publish("Ultron activated", .7f)
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun wakeWord(s: String) = s.contains("ultron") || s.contains("أولترون") || s.contains("الترون")

    private fun handle(text: String) {
        if (stopped) return
        if (!awake) {
            if (wakeWord(text)) {
                awake = true
                say("I'm here. How can I help?")
            } else retry()
            return
        }
        if (text.contains("ultron stop") || text.contains("stop ultron") ||
            text.contains("أولترون توقف") || text.contains("الترون توقف")) {
            awake = false
            say("Voice conversation stopped. Say Ultron when you need me.")
            return
        }
        if (text.isBlank()) { retry(); return }
        if (text.trim() == "ultron" || text.trim() == "أولترون" || text.trim() == "الترون") {
            say("I'm here. How can I help?")
            return
        }
        ask(text)
    }

    private fun ask(prompt: String) {
        busy = true
        publish("Thinking…", .25f)
        worker.execute {
            try {
                val prefs = getSharedPreferences("assistant_chat", MODE_PRIVATE)
                val provider = prefs.getInt("provider_index", 0)
                val ids = listOf("groq", "gemini", "xai")
                val bases = listOf("https://api.groq.com/openai/v1", "https://generativelanguage.googleapis.com/v1beta/openai", "https://api.x.ai/v1")
                val id = ids.getOrElse(provider) { "groq" }
                val model = prefs.getString("model_$id", null).orEmpty().ifBlank { if (id == "groq") "llama-3.3-70b-versatile" else "" }
                val key = SecureKeyStore.get(this, id).orEmpty()
                if (key.isBlank() || model.isBlank()) throw IllegalStateException("Open Assistant Chat and configure an API key and model.")
                val body = JSONObject().put("model", model).put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", "You are Ultron, a helpful voice assistant. Answer naturally and concisely."))
                    .put(JSONObject().put("role", "user").put("content", prompt)))
                val conn = URL(bases[provider.coerceIn(0, 2)] + "/chat/completions").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.connectTimeout = 18000; conn.readTimeout = 45000
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.setRequestProperty("Content-Type", "application/json"); conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val answer = JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                handler.post { say(answer) }
            } catch (e: Exception) {
                handler.post { say("I encountered a problem: ${e.message ?: "request failed"}") }
            }
        }
    }

    private fun say(text: String) {
        busy = true
        publish(text, .55f)
        val engine = tts
        if (engine == null) { busy = false; retry(); return }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ultron-${System.currentTimeMillis()}")
        if (result == TextToSpeech.ERROR) { busy = false; retry() }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { publish("Ultron speaking…", .65f) }
                override fun onDone(utteranceId: String?) { handler.post { busy = false; retry() } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { handler.post { busy = false; retry() } }
            })
        }
    }

    private fun retry() {
        if (!stopped) {
            busy = false
            listen()
        }
    }

    override fun onDestroy() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts?.stop(); tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
