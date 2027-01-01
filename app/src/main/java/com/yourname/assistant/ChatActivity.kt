package com.yourname.assistant

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

private data class AiProvider(val id: String, val title: String, val base: String, val defaultModel: String) {
    fun chatUrl() = "$base/chat/completions"
    fun modelsUrl() = "$base/models"
}

class ChatActivity : Activity() {
    private val providers = listOf(
        AiProvider("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        AiProvider("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash"),
        AiProvider("xai", "xAI Grok", "https://api.x.ai/v1", "grok-2-latest")
    )
    private val worker = Executors.newSingleThreadExecutor()
    private val history = JSONArray()
    private lateinit var providerSpinner: Spinner
    private lateinit var modelInput: EditText
    private lateinit var keyInput: EditText
    private lateinit var messageInput: EditText
    private lateinit var transcript: LinearLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private var busy = false

    private val arabic get() = resources.configuration.locales[0].language == "ar"
    private fun s(ar: String, en: String) = if (arabic) ar else en

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 13, 25)
        window.navigationBarColor = Color.rgb(5, 13, 25)
        buildScreen()
        loadProviderSettings()
        addBubble(s("مرحباً! اختر مزوّد الذكاء الاصطناعي وأدخل مفتاح API الخاص بك لبدء المحادثة.", "Hello! Choose an AI provider and enter your API key to start chatting."), false)
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(5, 13, 25))
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        val title = TextView(this).apply {
            text = s("محادثة المساعد", "Assistant Chat")
            textSize = 23f
            setTextColor(Color.rgb(75, 220, 255))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        root.addView(title)
        status = TextView(this).apply {
            text = s("المفتاح يُحفظ مشفّراً على هذا الجهاز.", "Your key is encrypted and stored on this device.")
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(4), 0, dp(10))
        }
        root.addView(status)
        providerSpinner = Spinner(this)
        providerSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, providers.map { it.title })
        root.addView(providerSpinner, LinearLayout.LayoutParams(-1, dp(46)))
        modelInput = field(s("اسم النموذج", "Model name"), false)
        root.addView(modelInput, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(7) })
        keyInput = field(s("مفتاح API", "API key"), true)
        keyInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        root.addView(keyInput, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(7) })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val save = button(s("حفظ المفتاح", "Save key"))
        val discover = button(s("جلب النماذج", "Fetch models"))
        actions.addView(save, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(5) })
        actions.addView(discover, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(5) })
        root.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        save.setOnClickListener { saveKey() }
        discover.setOnClickListener { fetchModels() }
        providerSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                modelInput.setText(providers[position].defaultModel)
                keyInput.setText(SecureKeyStore.get(this@ChatActivity, providers[position].id))
            }
        }
        scroll = ScrollView(this).apply { isFillViewport = true }
        transcript = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        scroll.addView(transcript)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        val composer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        messageInput = EditText(this).apply {
            hint = s("اكتب رسالتك...", "Write a message...")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
            minLines = 1
            maxLines = 4
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = panel()
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        val send = button(s("إرسال", "Send"))
        composer.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(send, LinearLayout.LayoutParams(dp(82), dp(48)).apply { marginStart = dp(8) })
        root.addView(composer)
        send.setOnClickListener { sendMessage() }
        setContentView(root)
    }

    private fun field(hintText: String, secret: Boolean): EditText = EditText(this).apply {
        hint = hintText
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
        textSize = 14f
        setSingleLine(true)
        setPadding(dp(12), 0, dp(12), 0)
        background = panel()
        inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    }

    private fun button(textValue: String) = Button(this).apply {
        text = textValue
        textSize = 12f
        isAllCaps = false
        setTextColor(Color.rgb(4, 17, 29))
        backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(65, 211, 247))
    }

    private fun panel() = android.graphics.drawable.GradientDrawable().apply {
        setColor(Color.rgb(18, 34, 51))
        cornerRadius = dp(12).toFloat()
        setStroke(dp(1), Color.rgb(40, 82, 108))
    }

    private fun loadProviderSettings() {
        val selected = getPreferences(MODE_PRIVATE).getInt("provider_index", 0).coerceIn(providers.indices)
        providerSpinner.setSelection(selected)
        modelInput.setText(getPreferences(MODE_PRIVATE).getString("model_" + providers[selected].id, providers[selected].defaultModel))
        keyInput.setText(SecureKeyStore.get(this, providers[selected].id))
    }

    private fun currentProvider() = providers[providerSpinner.selectedItemPosition.coerceIn(providers.indices)]

    private fun saveKey() {
        val provider = currentProvider()
        val key = keyInput.text.toString().trim()
        if (key.isBlank()) {
            status.text = s("أدخل مفتاح API أولاً.", "Enter an API key first.")
            return
        }
        try {
            SecureKeyStore.put(this, provider.id, key)
            getPreferences(MODE_PRIVATE).edit()
                .putInt("provider_index", providerSpinner.selectedItemPosition)
                .putString("model_" + provider.id, modelInput.text.toString().trim())
                .apply()
            status.text = s("تم حفظ المفتاح مشفّراً.", "API key saved with encryption.")
            Toast.makeText(this, s("تم الحفظ", "Saved"), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            status.text = s("تعذّر حفظ المفتاح: ", "Could not save key: ") + (e.message ?: "error")
        }
    }

    private fun fetchModels() {
        val provider = currentProvider()
        val key = keyInput.text.toString().trim().ifBlank { SecureKeyStore.get(this, provider.id) ?: "" }
        if (key.isBlank()) { status.text = s("أدخل المفتاح أولاً.", "Enter the API key first."); return }
        setBusy(true, s("جارٍ جلب النماذج...", "Fetching available models..."))
        worker.execute {
            try {
                val response = request(provider.modelsUrl(), key, null)
                val data = response.optJSONArray("data") ?: JSONArray()
                val names = (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id") }.filter { it.isNotBlank() }
                runOnUiThread {
                    setBusy(false, if (names.isEmpty()) s("لم يُرجع المزود قائمة نماذج؛ أدخل اسم النموذج يدوياً.", "Provider returned no model list; enter a model name manually.") else s("تم العثور على ${names.size} نموذجاً.", "Found ${names.size} models."))
                    if (names.isNotEmpty()) {
                        val chosen = names.firstOrNull { it == modelInput.text.toString() } ?: names.first()
                        modelInput.setText(chosen)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { setBusy(false, s("فشل جلب النماذج: ", "Model discovery failed: ") + (e.message ?: "network error")) }
            }
        }
    }

    private fun sendMessage() {
        val prompt = messageInput.text.toString().trim()
        if (prompt.isBlank() || busy) return
        val provider = currentProvider()
        val key = keyInput.text.toString().trim().ifBlank { SecureKeyStore.get(this, provider.id) ?: "" }
        val model = modelInput.text.toString().trim().ifBlank { provider.defaultModel }
        if (key.isBlank()) { status.text = s("احفظ مفتاح API أولاً.", "Save an API key first."); return }
        if (SecureKeyStore.get(this, provider.id).isNullOrBlank()) SecureKeyStore.put(this, provider.id, key)
        getPreferences(MODE_PRIVATE).edit().putInt("provider_index", providerSpinner.selectedItemPosition).putString("model_" + provider.id, model).apply()
        messageInput.setText("")
        addBubble(prompt, true)
        history.put(JSONObject().put("role", "user").put("content", prompt))
        setBusy(true, s("يفكر...", "Thinking..."))
        worker.execute {
            try {
                val body = JSONObject().put("model", model).put("messages", history)
                    .put("temperature", 0.7).put("stream", false)
                val response = request(provider.chatUrl(), key, body)
                val answer = response.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                history.put(JSONObject().put("role", "assistant").put("content", answer))
                runOnUiThread { addBubble(answer, false); setBusy(false, s("متصل · ${provider.title}", "Connected · ${provider.title}")) }
            } catch (e: Exception) {
                if (history.length() > 0) history.remove(history.length() - 1)
                runOnUiThread { setBusy(false, s("حدث خطأ: ", "Request failed: ") + (e.message ?: "unknown error")) }
            }
        }
    }

    private fun request(url: String, apiKey: String, body: JSONObject?): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = if (body == null) "GET" else "POST"
        connection.connectTimeout = 20000
        connection.readTimeout = 45000
        connection.setRequestProperty("Authorization", "Bearer $apiKey")
        connection.setRequestProperty("Content-Type", "application/json")
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) {
            val message = try { JSONObject(text).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
            throw IllegalStateException("HTTP $code: " + (message?.takeIf { it.isNotBlank() } ?: text.take(500)))
        }
        return JSONObject(text)
    }

    private fun addBubble(message: String, user: Boolean) {
        val bubble = TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (user) Color.rgb(20, 91, 122) else Color.rgb(22, 39, 57))
                cornerRadius = dp(16).toFloat()
            }
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (user) Gravity.END else Gravity.START
            addView(bubble, LinearLayout.LayoutParams(-2, -2).apply { width = (resources.displayMetrics.widthPixels * .78f).toInt() })
        }
        transcript.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setBusy(value: Boolean, message: String) {
        busy = value
        status.text = message
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}

private object SecureKeyStore {
    private const val alias = "assistant_api_key_aes"
    private const val prefs = "secure_provider_keys"

    fun put(activity: Activity, provider: String, value: String) {
        val key = getOrCreateKey()
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        activity.getSharedPreferences(prefs, Activity.MODE_PRIVATE).edit()
            .putString(provider, android.util.Base64.encodeToString(packed, android.util.Base64.NO_WRAP)).apply()
    }

    fun get(activity: Activity, provider: String): String? {
        val packedText = activity.getSharedPreferences(prefs, Activity.MODE_PRIVATE).getString(provider, null) ?: return null
        return try {
            val packed = android.util.Base64.decode(packedText, android.util.Base64.NO_WRAP)
            val iv = packed.copyOfRange(0, 12)
            val encrypted = packed.copyOfRange(12, packed.size)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, getOrCreateKey(), javax.crypto.spec.GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

    private fun getOrCreateKey(): java.security.Key {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null)
        if (existing != null) return existing
        val generator = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(alias, android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
