package com.yourname.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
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
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors

class UltronVoiceService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_STATUS = "com.yourname.assistant.ULTRON_STATUS"
        const val EXTRA_STATUS = "status"
        const val EXTRA_LEVEL = "level"
        const val EXTRA_MODE = "mode"
        const val EXTRA_ANNOUNCE_MODE = "announce_mode"
        const val ACTION_MODE = "com.yourname.assistant.ULTRON_MODE"
        const val ACTION_STOP = "com.yourname.assistant.ULTRON_STOP"
        private const val CHANNEL = "ultron_voice_v2"
        private const val NOTIFICATION_ID = 731
        private const val MAX_SEGMENT_MS = 60_000L
        private const val SILENCE_FINALIZE_MS = 2_000L
        private const val SEGMENT_FINALIZE_GRACE_MS = 4_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var awake = false
    private var busy = false
    private var stopped = false
    private var listening = false
    private var lastNotificationText = ""
    private var retryCount = 0
    private var retryPending = false
    private var seriousMode = false
    private val segmentTimeout = Runnable {
        if (!stopped && listening && !busy) {
            publish("60-second voice segment reached — processing…", .18f)
            try { recognizer?.stopListening() } catch (_: Exception) {
                listening = false
                scheduleListen(recreateRecognizer = true)
            }
            handler.postDelayed({
                if (!stopped && listening && !busy) {
                    listening = false
                    try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { }
                    recognizer = null
                    scheduleListen(recreateRecognizer = true)
                }
            }, SEGMENT_FINALIZE_GRACE_MS)
        }
    }
    private val modeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != ACTION_MODE) return
            applyMode(intent.getStringExtra(EXTRA_MODE) ?: "normal", intent.getBooleanExtra(EXTRA_ANNOUNCE_MODE, false))
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Waiting for “Ultron”"))
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(modeReceiver, android.content.IntentFilter(ACTION_MODE), RECEIVER_NOT_EXPORTED) else registerReceiver(modeReceiver, android.content.IntentFilter(ACTION_MODE))
        seriousMode = getSharedPreferences("ultron_modes", MODE_PRIVATE).getString("mode", "normal") == "serious"
        tts = TextToSpeech(this, this)
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(listener) }
            listen()
        } else {
            publish("Speech recognition unavailable — retrying…", 0f)
            scheduleListen(recreateRecognizer = true)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopUltron()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "ULTRON persistent notifications", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "ULTRON voice assistant status" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ULTRON voice mode").setContentText(message).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).setPriority(Notification.PRIORITY_DEFAULT).build()
    }

    private fun publish(message: String, level: Float) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra(EXTRA_STATUS, message).putExtra(EXTRA_LEVEL, level))
        if (message != lastNotificationText) {
            lastNotificationText = message
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
        }
    }

    private fun listen() {
        if (stopped || busy || listening) return
        if (recognizer == null) {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                publish("Speech recognition unavailable — retrying…", 0f)
                scheduleListen(recreateRecognizer = true)
                return
            }
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(listener) }
        }
        listening = true
        handler.removeCallbacks(segmentTimeout)
        handler.postDelayed(segmentTimeout, MAX_SEGMENT_MS)
        val language = if (Locale.getDefault().language == "ar") "ar-SA" else Locale.getDefault().toLanguageTag()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            // Ask the platform recognizer to close a speech segment after 2 seconds of silence.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_FINALIZE_MS)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_FINALIZE_MS)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            listening = false
            scheduleListen(recreateRecognizer = true)
        }
    }

    private fun scheduleListen(recreateRecognizer: Boolean = false) {
        if (stopped || retryPending) return
        retryPending = true
        // Keep recovery alive for the whole user-controlled listening session.
        // Backoff is bounded so transient Android recognizer failures do not permanently stop ULTRON.
        retryCount = (retryCount + 1).coerceAtMost(6)
        val delay = (650L * (1L shl (retryCount - 1))).coerceAtMost(30_000L)
        publish("Speech recognition reconnecting (attempt $retryCount)…", 0f)
        handler.postDelayed({
            retryPending = false
            if (stopped) return@postDelayed
            if (recreateRecognizer) {
                try { recognizer?.cancel() } catch (_: Exception) { }
                try { recognizer?.destroy() } catch (_: Exception) { }
                recognizer = if (SpeechRecognizer.isRecognitionAvailable(this)) {
                    SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(listener) }
                } else null
            }
            listen()
        }, delay)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { publish(if (awake) "Listening for your command…" else "Waiting for “Ultron”", .08f) }
        override fun onBeginningOfSpeech() { publish(if (awake) "Listening…" else "Waiting for “Ultron”", .35f) }
        override fun onRmsChanged(rmsdB: Float) { publish(if (awake) "Listening…" else "Waiting for “Ultron”", ((rmsdB + 2f) / 14f).coerceIn(.05f, 1f)) }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onError(error: Int) {
            handler.removeCallbacks(segmentTimeout)
            listening = false
            if (!stopped) {
                // Recognition windows end on silence and may report transient errors during app changes.
                publish("Voice standby — reconnecting…", 0f)
                scheduleListen(recreateRecognizer = error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
            }
        }
        override fun onResults(results: Bundle?) {
            handler.removeCallbacks(segmentTimeout)
            listening = false
            retryCount = 0
            val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.maxByOrNull { it.length }.orEmpty().lowercase(Locale.ROOT).trim()
            handle(words)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val words = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.maxByOrNull { it.length }.orEmpty().lowercase(Locale.ROOT).trim()
            if (!awake && wakeWord(words)) {
                awake = true
                publish("Ultron activated", .7f)
            }
            if (awake && stopWord(words)) stopUltron()
        }
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun normalize(s: String): String {
        val plain = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return plain.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ى', 'ي').replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun wakeWord(s: String): Boolean {
        val n = normalize(s)
        return n.contains("ultron") || n.contains("اولترون") || n.contains("الترون")
    }

    private fun stopWord(s: String): Boolean {
        val n = normalize(s)
        return (n.contains("ultron") && (n.contains("stop") || n.contains("توقف") || n.contains("اوقف") || n.contains("اسكت"))) ||
            ((n.contains("اولترون") || n.contains("الترون")) && (n.contains("توقف") || n.contains("اوقف") || n.contains("اسكت")))
    }

    private fun handle(text: String) {
        if (stopped) return
        if (stopWord(text)) { stopUltron(); return }
        if (!awake) {
            if (wakeWord(text)) {
                awake = true
                say(if (Locale.getDefault().language == "ar") "أنا معك، كيف أساعدك؟" else "I'm here. How can I help?")
            } else {
                publish("Waiting for “Ultron”", .05f)
                scheduleListen()
            }
            return
        }
        if (text.isBlank()) { listen(); return }
        if (wakeWord(text) && normalize(text).let { it == "ultron" || it == "اولترون" || it == "الترون" }) {
            say(if (isArabic(text)) "تفضل، أنا أسمعك. قل ما تريد فحصه أو تنفيذه." else "I'm listening. Tell me what you want me to check or do.")
            return
        }

        when (UltronCommandRouter.resolve(text)) {
            UltronCommandRouter.Action.STOP -> stopUltron()
            UltronCommandRouter.Action.GREETING ->
                say(if (isArabic(text)) "أهلاً، أنا معك. ما الذي تريدني أن أفعله؟" else "Hello. I'm ready. What would you like me to do?")
            UltronCommandRouter.Action.RED_MODE -> applyMode("serious", announce = true)
            UltronCommandRouter.Action.BLUE_MODE -> applyMode("normal", announce = true)
            UltronCommandRouter.Action.FULL_SCAN,
            UltronCommandRouter.Action.ERROR_SCAN,
            UltronCommandRouter.Action.ROOT_CHECK,
            UltronCommandRouter.Action.MEMORY_CHECK,
            UltronCommandRouter.Action.STORAGE_CHECK,
            UltronCommandRouter.Action.CPU_CHECK,
            UltronCommandRouter.Action.BATTERY_CHECK,
            UltronCommandRouter.Action.NETWORK_CHECK,
            UltronCommandRouter.Action.LOG_CHECK -> runDeviceCheck(text, UltronCommandRouter.resolve(text))
            UltronCommandRouter.Action.OPEN_APP -> openRequestedApp(text)
            UltronCommandRouter.Action.CHAT -> ask(text)
        }
    }

    /**
     * Voice requests reach the same read-only diagnostic collector used by the diagnostics screen.
     * Shell commands are fixed in DeviceLogAnalyzer; neither speech nor model output can supply shell text.
     */
    private fun runDeviceCheck(spoken: String, action: UltronCommandRouter.Action) {
        if (busy) return
        busy = true
        val label = when (action) {
            UltronCommandRouter.Action.ROOT_CHECK -> "Root / KernelSU"
            UltronCommandRouter.Action.MEMORY_CHECK -> "RAM / memory"
            UltronCommandRouter.Action.STORAGE_CHECK -> "Storage"
            UltronCommandRouter.Action.CPU_CHECK -> "CPU"
            UltronCommandRouter.Action.BATTERY_CHECK -> "Battery"
            UltronCommandRouter.Action.NETWORK_CHECK -> "Network"
            UltronCommandRouter.Action.LOG_CHECK -> "System logs"
            else -> "Full device diagnostics"
        }
        publish(if (isArabic(spoken)) "بدأ فحص $label وجمع بيانات حقيقية من الهاتف…" else "Running $label check and collecting live device data…", .2f)
        worker.execute {
            val report = try {
                when (action) {
                    UltronCommandRouter.Action.FULL_SCAN,
                    UltronCommandRouter.Action.ERROR_SCAN -> DeviceLogAnalyzer.collect()
                    UltronCommandRouter.Action.ROOT_CHECK -> DeviceLogAnalyzer.quickCheck("root_check")
                    UltronCommandRouter.Action.MEMORY_CHECK -> DeviceLogAnalyzer.quickCheck("memory_check")
                    UltronCommandRouter.Action.STORAGE_CHECK -> DeviceLogAnalyzer.quickCheck("storage_check")
                    UltronCommandRouter.Action.CPU_CHECK -> DeviceLogAnalyzer.quickCheck("cpu_check")
                    UltronCommandRouter.Action.BATTERY_CHECK -> DeviceLogAnalyzer.quickCheck("battery_check")
                    UltronCommandRouter.Action.NETWORK_CHECK -> DeviceLogAnalyzer.quickCheck("network_check")
                    UltronCommandRouter.Action.LOG_CHECK -> DeviceLogAnalyzer.quickCheck("log_check")
                    else -> "No diagnostic action was selected."
                }
            } catch (e: Exception) {
                "Diagnostic collection failed: ${e.message ?: e.javaClass.simpleName}"
            }
            handler.post {
                if (stopped) return@post
                val analysisPrompt = if (isArabic(spoken)) {
                    "نفّذ الآن تحليل نتائج الفحص الفعلية التالية. اذكر ما تم فحصه، حالة Root، الأخطاء المؤكدة، التحذيرات، وما يحتاج إلى تحقق. لا تفترض وجود مشكلة من دون دليل، ولا تقترح أو تنفذ تغييرات على النظام."
                } else {
                    "Analyze the actual device-check results below. State what was checked, root status, confirmed errors, warnings, and what needs verification. Do not infer faults without evidence and do not suggest or perform system modifications."
                }
                ask(analysisPrompt, report)
            }
        }
    }

    private fun handleModeCommand(spoken: String): Boolean {
        val n = normalize(spoken)
        val red = listOf("serious mode", "red mode", "activate red", "deep mode", "الوضع الجاد", "الوضع الاحمر", "النظام الاحمر", "فعل الوضع الجاد", "شغل الوضع الاحمر").any { n.contains(normalize(it)) }
        val blue = listOf("normal mode", "blue mode", "activate blue", "الوضع العادي", "الوضع الازرق", "النظام الازرق", "فعل الوضع العادي", "شغل الوضع الازرق").any { n.contains(normalize(it)) }
        if (!red && !blue) return false
        applyMode(if (red) "serious" else "normal", announce = true)
        return true
    }

    private fun applyMode(mode: String, announce: Boolean) {
        seriousMode = mode == "serious"
        getSharedPreferences("ultron_modes", MODE_PRIVATE).edit().putString("mode", mode).apply()
        publish(if (seriousMode) "RED · SERIOUS MODE" else "BLUE · NORMAL MODE", .18f)
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_MODE, mode))
        if (announce) say(if (seriousMode) { if (Locale.getDefault().language == "ar") "تم تفعيل الوضع الأحمر. سأتعامل مع طلباتك بجدية." else "Red serious mode activated. I will handle your requests in serious mode." } else { if (Locale.getDefault().language == "ar") "تم تفعيل الوضع الأزرق. عدنا إلى الوضع العادي." else "Blue normal mode activated. Back to normal mode." })
    }

    private fun openRequestedApp(spoken: String): Boolean {
        val n = normalize(spoken)
        val prefixes = listOf("افتح", "شغل", "قم بفتح", "open", "launch", "start", "run")
        val prefix = prefixes.firstOrNull { n.startsWith(it + " ") } ?: return false
        val target = n.removePrefix(prefix).trim()
        if (target.isBlank()) return false

        val known = listOf(
            "واتساب" to listOf("com.whatsapp"),
            "whatsapp" to listOf("com.whatsapp"),
            "كروم" to listOf("com.android.chrome"),
            "chrome" to listOf("com.android.chrome"),
            "يوتيوب" to listOf("com.google.android.youtube"),
            "youtube" to listOf("com.google.android.youtube"),
            "الكاميرا" to listOf("com.android.camera", "com.google.android.GoogleCamera"),
            "camera" to listOf("com.android.camera", "com.google.android.GoogleCamera"),
            "الاعدادات" to listOf("com.android.settings"),
            "settings" to listOf("com.android.settings"),
            "تيك توك" to listOf("com.zhiliaoapp.musically"),
            "tiktok" to listOf("com.zhiliaoapp.musically"),
            "خرائط" to listOf("com.google.android.apps.maps"),
            "maps" to listOf("com.google.android.apps.maps")
        )
        val packageNames = known.firstOrNull { target.contains(it.first) }?.second
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val installed = packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        val match = installed.firstOrNull { info ->
            val label = normalize(info.loadLabel(packageManager).toString())
            (packageNames?.contains(info.activityInfo.packageName) == true) ||
                (label.isNotBlank() && (label == target || label.contains(target) || target.contains(label)))
        }
        if (match == null) {
            say(if (isArabic(spoken)) "لم أجد تطبيق $target مثبتاً على الجهاز." else "I couldn't find the installed app $target.")
            return true
        }
        val launch = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
        if (launch == null) {
            say(if (isArabic(spoken)) "لا أستطيع فتح هذا التطبيق من قائمة التطبيقات." else "This app has no launch screen.")
            return true
        }
        try {
            publish(if (isArabic(spoken)) "جارٍ فتح $target" else "Opening $target", 0f)
            try { recognizer?.cancel() } catch (_: Exception) { }
            listening = false
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            // Keep ULTRON awake and listening while the requested app is in foreground.
            scheduleListen()
        } catch (_: Exception) {
            stopped = false
            say(if (isArabic(spoken)) "تعذر فتح التطبيق." else "I couldn't open that app.")
        }
        return true
    }

    private fun isArabic(text: String) = text.any { it in '\u0600'..'\u06FF' }

    private fun ask(prompt: String, deviceReport: String? = null) {
        busy = true
        publish(if (isArabic(prompt)) "جارٍ التفكير…" else "Thinking…", .25f)
        worker.execute {
            try {
                val prefs = getSharedPreferences("assistant_chat", MODE_PRIVATE)
                val provider = prefs.getInt("provider_index", 0).coerceIn(0, 3)
                val ids = listOf("groq", "gemini", "xai", "ollama")
                val bases = listOf(
                    "https://api.groq.com/openai/v1",
                    "https://generativelanguage.googleapis.com/v1beta/openai",
                    "https://api.x.ai/v1",
                    "http://localhost:11434"
                )
                val id = ids[provider]
                val local = id == "ollama"
                val model = prefs.getString("model_$id", null).orEmpty()
                    .ifBlank { if (id == "groq") "llama-3.3-70b-versatile" else "" }
                val key = SecureKeyStore.get(this, id).orEmpty()
                if (model.isBlank() || (!local && key.isBlank())) {
                    throw IllegalStateException("Configure your AI provider in Assistant Chat.")
                }
                val languageRule = if (isArabic(prompt))
                    "The user is speaking Arabic. Answer entirely in clear natural Arabic."
                else "Reply in the language used by the user."
                val systemInstruction = "You are ULTRON, a capable Android voice assistant. $languageRule " +
                    "For ordinary questions, answer helpfully. Device actions are performed only by the app's fixed, read-only diagnostic tools. " +
                    "Never claim to have checked, changed, opened, fixed, or executed anything unless the app supplies an actual result. " +
                    "When device diagnostic data is supplied, analyze only that evidence, separate confirmed findings from possible causes, explain unavailable permissions clearly, and never invent values. " +
                    "Do not output shell commands, do not request arbitrary command execution, and do not recommend destructive changes as an automatic fix."
                val messages = JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemInstruction))
                    .put(JSONObject().put("role", "user").put("content",
                        if (deviceReport.isNullOrBlank()) prompt
                        else prompt + "\\n\\n[ACTUAL DEVICE DIAGNOSTIC RESULTS — READ ONLY]\\n" + deviceReport.take(12000)))
                val body = JSONObject().put("model", model).put("messages", messages)
                if (local) body.put("stream", false)
                val endpoint = bases[provider] + if (local) "/api/chat" else "/chat/completions"
                val parsed = if (local) {
                    OllamaHttp.request("/api/chat", body, 120000)
                } else {
                    val conn = URL(endpoint).openConnection() as HttpURLConnection
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 18000
                    conn.readTimeout = 120000
                    if (key.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $key")
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    conn.disconnect()
                    if (code !in 200..299) throw IllegalStateException("HTTP $code: " + raw.take(300))
                    JSONObject(raw)
                }
                val answer = if (local) parsed.getJSONObject("message").getString("content")
                    else parsed.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                handler.post { say(answer) }
            } catch (e: Exception) {
                handler.post {
                    say(if (isArabic(prompt)) "حدث خطأ أثناء تنفيذ الطلب: ${e.message ?: "فشل الاتصال"}"
                        else "Request failed: ${e.message ?: "network error"}")
                }
            }
        }
    }

    private fun say(text: String) {
        if (stopped) return
        // Never leave the recognizer active while ULTRON is speaking (prevents self-capture).
        if (listening) {
            try { recognizer?.cancel() } catch (_: Exception) { }
            listening = false
        }
        handler.removeCallbacks(segmentTimeout)
        busy = true
        publish(text, .55f)
        val engine = tts
        if (engine == null) { busy = false; listen(); return }
        if (isArabic(text)) engine.language = Locale("ar") else engine.language = Locale.getDefault()
        engine.setPitch(if (seriousMode) 0.86f else 1.0f)
        engine.setSpeechRate(if (seriousMode) 0.92f else 1.0f)
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ultron-${System.currentTimeMillis()}")
        if (result == TextToSpeech.ERROR) { busy = false; listen() }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = if (Locale.getDefault().language == "ar") Locale("ar") else Locale.getDefault()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { publish("Ultron speaking…", .65f) }
                override fun onDone(utteranceId: String?) { handler.post { busy = false; listen() } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { handler.post { busy = false; listen() } }
            })
        }
    }

    private fun stopUltron() {
        if (stopped) return
        stopped = true
        awake = false
        busy = false
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel() } catch (_: Exception) { }
        try { tts?.stop() } catch (_: Exception) { }
        publish("Ultron stopped. Tap voice mode to start again.", 0f)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        try { unregisterReceiver(modeReceiver) } catch (_: Exception) { }
        stopped = true
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { }
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) { }
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
