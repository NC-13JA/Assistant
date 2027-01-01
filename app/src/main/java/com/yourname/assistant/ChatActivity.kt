package com.yourname.assistant

import android.app.Activity
import android.content.Intent
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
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

private data class AiProvider(
    val id: String,
    val titleRes: Int,
    val base: String,
    val defaultModel: String
) {
    fun chatUrl() = "$base/chat/completions"
    fun modelsUrl() = "$base/models"
}

class ChatActivity : Activity() {
    private val providers = listOf(
        AiProvider("groq", R.string.provider_groq, "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        AiProvider("gemini", R.string.provider_gemini, "https://generativelanguage.googleapis.com/v1beta/openai", ""),
        AiProvider("xai", R.string.provider_xai, "https://api.x.ai/v1", ""),
        AiProvider("ollama", R.string.provider_ollama, "http://localhost:11434", "jarvis-direct:latest")
    )
    private val nonChatHints = listOf(
        "whisper", "tts", "orpheus", "guard", "embed",
        "moderation", "transcri", "speech", "image", "rerank"
    )

    private fun isChatModel(id: String) = nonChatHints.none { id.lowercase().contains(it) }

    private val worker = Executors.newSingleThreadExecutor()
    private var history = JSONArray()
    private lateinit var providerSpinner: Spinner
    private lateinit var modelSpinner: Spinner
    private lateinit var keyInput: EditText
    private lateinit var messageInput: EditText
    private lateinit var transcript: LinearLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private var busy = false
    private var pendingScreenshot: String? = null
    private val PICK_MODEL_FILE = 4107

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 13, 25)
        window.navigationBarColor = Color.rgb(5, 13, 25)
        buildScreen()
        loadProviderSettings()
        showWelcome()
        handleIncomingScreenIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingScreenIntent(intent)
    }

    private fun handleIncomingScreenIntent(intent: Intent?) {
        val image = intent?.getStringExtra("screen_image_base64")
        if (!image.isNullOrBlank()) {
            pendingScreenshot = image
            status.text = getString(R.string.ultron_screen_ready)
            messageInput.setText(getString(R.string.ultron_screen_prompt))
        } else if (intent?.getBooleanExtra("screen_capture_error", false) == true) {
            status.text = getString(R.string.ultron_screen_enable_accessibility)
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(5, 13, 25))
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = getString(R.string.chat_title)
            textSize = 23f
            setTextColor(Color.rgb(75, 220, 255))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        heading.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val clear = button(getString(R.string.chat_clear))
        heading.addView(clear, LinearLayout.LayoutParams(dp(78), dp(40)))
        clear.setOnClickListener { clearConversation() }
        root.addView(heading)

        status = TextView(this).apply {
            text = getString(R.string.chat_key_storage)
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(4), 0, dp(10))
        }
        root.addView(status)
        providerSpinner = Spinner(this)
        providerSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            providers.map { getString(it.titleRes) }
        )
        root.addView(providerSpinner, LinearLayout.LayoutParams(-1, dp(46)))
        modelSpinner = Spinner(this)
        root.addView(modelSpinner, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(7) })
        setModelOptions(emptyList(), null)
        keyInput = field(getString(R.string.chat_api_key_hint), true)
        keyInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        root.addView(keyInput, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(7) })

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val save = button(getString(R.string.chat_save_key))
        val discover = button(getString(R.string.chat_fetch_models))
        val browse = button(getString(R.string.ollama_browse_model))
        actions.addView(save, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(4) })
        actions.addView(discover, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        actions.addView(browse, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(4) })
        root.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        save.setOnClickListener { if (currentProvider().id == "ollama") status.text = getString(R.string.ollama_no_key_needed) else saveKey() }
        discover.setOnClickListener { fetchModels() }
        browse.setOnClickListener { openModelFilePicker() }

        providerSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val provider = providers[position]
                val savedModel = getSharedPreferences("assistant_chat", MODE_PRIVATE).getString("model_" + provider.id, null)
                loadModelsFor(provider)
                keyInput.setText(SecureKeyStore.get(this@ChatActivity, provider.id))
                val local = provider.id == "ollama"
                keyInput.visibility = if (local) View.GONE else View.VISIBLE
                save.visibility = if (local) View.GONE else View.VISIBLE
                browse.visibility = if (local) View.VISIBLE else View.GONE
                status.text = if (local) getString(R.string.ollama_local_hint) else getString(R.string.chat_key_storage)
                if (local) {
                    // Refresh the installed local model list whenever Ollama is selected.
                    providerSpinner.post { fetchModels() }
                }
            }
        }

        scroll = ScrollView(this).apply { isFillViewport = true }
        transcript = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        scroll.addView(transcript)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        messageInput = EditText(this).apply {
            hint = getString(R.string.chat_message_hint)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
            minLines = 1
            maxLines = 4
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = panel()
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        val screen = button(getString(R.string.chat_analyze_screen))
        val send = button(getString(R.string.chat_send))
        composer.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(screen, LinearLayout.LayoutParams(dp(92), dp(48)).apply { marginStart = dp(5) })
        composer.addView(send, LinearLayout.LayoutParams(dp(72), dp(48)).apply { marginStart = dp(5) })
        root.addView(composer)
        screen.setOnClickListener { captureCurrentScreen() }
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
        val selected = getSharedPreferences("assistant_chat", MODE_PRIVATE).getInt("provider_index", 0).coerceIn(providers.indices)
        providerSpinner.setSelection(selected)
        val provider = providers[selected]
        keyInput.setText(SecureKeyStore.get(this, provider.id))
    }

    private fun currentProvider() = providers[providerSpinner.selectedItemPosition.coerceIn(providers.indices)]


    private fun selectedModel(): String = modelSpinner.selectedItem?.toString()?.trim().orEmpty()

    private fun loadModelsFor(provider: AiProvider) {
        val prefs = getSharedPreferences("assistant_chat", MODE_PRIVATE)
        val cached = try {
            val json = JSONArray(prefs.getString("models_" + provider.id, "[]"))
            (0 until json.length()).mapNotNull { json.optString(it).takeIf { value -> value.isNotBlank() } }
        } catch (_: Exception) { emptyList() }
        val saved = prefs.getString("model_" + provider.id, provider.defaultModel)
        setModelOptions(cached, saved)
    }

    private fun setModelOptions(models: List<String>, selected: String?) {
        val options = if (models.isNotEmpty()) models else listOf(selected?.takeIf { it.isNotBlank() } ?: getString(R.string.chat_fetch_models))
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, options).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        modelSpinner.adapter = adapter
        modelSpinner.setSelection(options.indexOf(selected).takeIf { it >= 0 } ?: 0)
        modelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (models.isNotEmpty()) {
                    getSharedPreferences("assistant_chat", MODE_PRIVATE).edit()
                        .putString("model_" + currentProvider().id, options[position]).apply()
                }
            }
        }
    }

    private fun showWelcome() {
        addBubble(getString(R.string.chat_welcome), false)
    }

    private fun clearConversation() {
        if (busy) return
        history = JSONArray()
        transcript.removeAllViews()
        showWelcome()
        status.text = getString(R.string.chat_key_storage)
    }

    private fun saveKey() {
        val provider = currentProvider()
        val key = keyInput.text.toString().trim()
        if (key.isBlank()) {
            status.text = getString(R.string.chat_enter_key)
            return
        }
        try {
            SecureKeyStore.put(this, provider.id, key)
            getSharedPreferences("assistant_chat", MODE_PRIVATE).edit()
                .putInt("provider_index", providerSpinner.selectedItemPosition)
                .putString("model_" + provider.id, selectedModel())
                .apply()
            status.text = getString(R.string.chat_key_saved)
            Toast.makeText(this, R.string.chat_saved_toast, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            status.text = getString(R.string.chat_save_failed, e.message ?: "error")
        }
    }

    private fun fetchModels() {
        val provider = currentProvider()
        val key = keyInput.text.toString().trim().ifBlank { SecureKeyStore.get(this, provider.id) ?: "" }
        if (provider.id == "ollama") {
            setBusy(true, getString(R.string.ollama_fetching))
            worker.execute {
                try {
                    val response = requestOllama("/api/tags", null)
                    val data = response.optJSONArray("models") ?: JSONArray()
                    val names = (0 until data.length())
                        .mapNotNull { data.optJSONObject(it)?.optString("name")?.takeIf { name -> name.isNotBlank() } }
                        .distinct()
                    runOnUiThread {
                        if (names.isEmpty()) setBusy(false, getString(R.string.chat_models_empty))
                        else {
                            val current = selectedModel()
                            val chosen = names.firstOrNull { it == current } ?: names.first()
                            getSharedPreferences("assistant_chat", MODE_PRIVATE).edit()
                                .putString("models_ollama", JSONArray(names).toString())
                                .putString("model_ollama", chosen).apply()
                            setModelOptions(names, chosen)
                            setBusy(false, getString(R.string.chat_models_found, names.size, chosen))
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { setBusy(false, getString(R.string.ollama_connection_failed, e.message ?: "connection error")) }
                }
            }
            return
        }
        if (key.isBlank()) {
            status.text = getString(R.string.chat_enter_key)
            return
        }
        setBusy(true, getString(R.string.chat_fetching_models))
        worker.execute {
            try {
                val response = request(provider.modelsUrl(), key, null)
                val data = response.optJSONArray("data") ?: response.optJSONArray("models") ?: JSONArray()
                val names = (0 until data.length())
                    .mapNotNull { data.optJSONObject(it)?.optString("id") }
                    .filter { it.isNotBlank() }.distinct().sorted()
                runOnUiThread {
                    if (names.isEmpty()) setBusy(false, getString(R.string.chat_models_empty))
                    else {
                        val current = selectedModel()
                        val chosen = names.firstOrNull { it == current } ?: names.first()
                        getSharedPreferences("assistant_chat", MODE_PRIVATE).edit()
                            .putString("models_" + provider.id, JSONArray(names).toString())
                            .putString("model_" + provider.id, chosen).apply()
                        setModelOptions(names, chosen)
                        setBusy(false, getString(R.string.chat_models_found, names.size, chosen))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { setBusy(false, getString(R.string.chat_models_failed, e.message ?: "network error")) }
            }
        }
    }

    private fun openModelFilePicker() {
        if (currentProvider().id != "ollama") {
            status.text = getString(R.string.ollama_browse_only_local)
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, PICK_MODEL_FILE)
        } catch (e: Exception) {
            status.text = getString(R.string.ollama_picker_failed, e.message ?: "file picker unavailable")
        }
    }

    @Deprecated("Legacy result API retained for compatibility with the current Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_MODEL_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val name = queryDisplayName(uri) ?: "local-model.gguf"
        if (!name.lowercase().endsWith(".gguf")) {
            status.text = getString(R.string.ollama_gguf_required)
            return
        }
        importGgufModel(uri, name)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) { null }
    }

    private fun importGgufModel(uri: Uri, fileName: String) {
        val safeBase = fileName.dropLast(5).lowercase()
            .replace(Regex("[^a-z0-9._-]+"), "-").trim('-', '.', '_')
            .take(48).ifBlank { "local-model" }
        val importId = System.currentTimeMillis().toString()
        val storedFileName = "ultron-$safeBase-$importId.gguf"
        val modelName = "ultron-$safeBase-$importId:latest"
        setBusy(true, getString(R.string.ollama_copying_model, fileName))
        worker.execute {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, storedFileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ULTRON")
                }
                val destination = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create a file in Downloads/ULTRON")
                val input = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Cannot read the selected file")
                val output = contentResolver.openOutputStream(destination, "w")
                    ?: throw IllegalStateException("Cannot write the model file")
                input.use { source ->
                    output.use { target ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            target.write(buffer, 0, count)
                        }
                        target.flush()
                    }
                }
                val modelPath = "/storage/emulated/0/Download/ULTRON/$storedFileName"
                val body = JSONObject().put("name", modelName)
                    .put("modelfile", "FROM $modelPath").put("stream", false)
                val response = requestOllama("/api/create", body, 6 * 60 * 60 * 1000)
                val error = response.optString("error")
                if (error.isNotBlank()) throw IllegalStateException(error)
                runOnUiThread {
                    val prefs = getSharedPreferences("assistant_chat", MODE_PRIVATE)
                    val cached = try {
                        val arr = JSONArray(prefs.getString("models_ollama", "[]"))
                        (0 until arr.length()).map { arr.optString(it) }
                    } catch (_: Exception) { emptyList() }
                    val names = (cached + modelName).distinct()
                    prefs.edit().putString("models_ollama", JSONArray(names).toString())
                        .putString("model_ollama", modelName).apply()
                    setModelOptions(names, modelName)
                    setBusy(false, getString(R.string.ollama_model_imported, modelName))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setBusy(false, getString(R.string.ollama_import_failed, e.message ?: "unknown error"))
                }
            }
        }
    }

    private fun captureCurrentScreen() {
        status.text = getString(R.string.ultron_screen_capturing)
        UltronScreenAccessibilityService.capture { image ->
            runOnUiThread {
                if (image == null) {
                    status.text = getString(R.string.ultron_screen_enable_accessibility)
                    try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) { }
                } else {
                    pendingScreenshot = image
                    status.text = getString(R.string.ultron_screen_ready)
                    Toast.makeText(this, R.string.ultron_screen_ready, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun sendMessage() {
        val prompt = messageInput.text.toString().trim().ifBlank { if (pendingScreenshot != null) getString(R.string.ultron_screen_prompt) else "" }
        if (prompt.isBlank() || busy) return
        val provider = currentProvider()
        val key = keyInput.text.toString().trim().ifBlank { SecureKeyStore.get(this, provider.id) ?: "" }
        val model = selectedModel()
        val screenImage = pendingScreenshot
        if (model.isBlank()) { status.text = getString(R.string.chat_pick_model); return }
        if (provider.id != "ollama" && key.isBlank()) { status.text = getString(R.string.chat_save_key_first); return }
        if (provider.id != "ollama" && SecureKeyStore.get(this, provider.id).isNullOrBlank()) SecureKeyStore.put(this, provider.id, key)
        getSharedPreferences("assistant_chat", MODE_PRIVATE).edit()
            .putInt("provider_index", providerSpinner.selectedItemPosition)
            .putString("model_" + provider.id, model).apply()
        messageInput.setText("")
        pendingScreenshot = null
        val userBubble = addBubble(if (screenImage != null) "$prompt\\n[Screen image attached]" else prompt, true)
        history.put(JSONObject().put("role", "user").put("content", prompt))
        setBusy(true, getString(R.string.chat_thinking))
        worker.execute {
            try {
                val recentMessages = JSONArray()
                val firstMessage = (history.length() - 20).coerceAtLeast(0)
                for (index in firstMessage until history.length()) {
                    val item = history.getJSONObject(index)
                    if (screenImage != null && index == history.length() - 1) {
                        if (provider.id == "ollama") throw IllegalStateException(getString(R.string.ollama_image_not_supported))
                        val content = JSONArray()
                            .put(JSONObject().put("type", "text").put("text", prompt))
                            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$screenImage")))
                        recentMessages.put(JSONObject().put("role", "user").put("content", content))
                    } else recentMessages.put(item)
                }
                val answer: String
                if (provider.id == "ollama") {
                    val localBody = JSONObject().put("model", model).put("messages", recentMessages)
                        .put("stream", false).put("options", JSONObject().put("temperature", 0.7))
                    val response = requestOllama("/api/chat", localBody)
                    answer = response.getJSONObject("message").getString("content")
                } else {
                    val body = JSONObject().put("model", model).put("messages", recentMessages)
                        .put("temperature", 0.7).put("stream", false)
                    val response = request(provider.chatUrl(), key, body)
                    answer = response.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content")
                }
                history.put(JSONObject().put("role", "assistant").put("content", answer))
                runOnUiThread {
                    addBubble(answer, false)
                    setBusy(false, getString(R.string.chat_connected, getString(provider.titleRes)))
                }
            } catch (e: Exception) {
                if (history.length() > 0) history.remove(history.length() - 1)
                runOnUiThread {
                    transcript.removeView(userBubble)
                    setBusy(false, getString(R.string.chat_request_failed, e.message ?: "unknown error"))
                }
            }
        }
    }

    /**
     * Try both Android loopback host spellings. Some Android resolver/network
     * configurations handle localhost differently from the numeric loopback.
     * No external host or network is used.
     */
    private fun requestOllama(path: String, body: JSONObject?, readTimeoutMs: Int = 45000): JSONObject {
        val hosts = listOf("http://127.0.0.1:11434", "http://localhost:11434")
        var lastError: Exception? = null
        for (host in hosts) {
            try {
                return request(host + path, "", body, readTimeoutMs)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            "Cannot reach local Ollama at 127.0.0.1 or localhost: " +
                (lastError?.message ?: "connection failed"),
            lastError
        )
    }

    private fun request(url: String, apiKey: String, body: JSONObject?, readTimeoutMs: Int = 45000): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = if (body == null) "GET" else "POST"
        connection.connectTimeout = 20000
        connection.readTimeout = readTimeoutMs
        if (apiKey.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer $apiKey")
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
            val message = try {
                JSONObject(text).optJSONObject("error")?.optString("message")
            } catch (_: Exception) {
                null
            }
            throw IllegalStateException("HTTP $code: " + (message?.takeIf { it.isNotBlank() } ?: text.take(500)))
        }
        return JSONObject(text)
    }

    private fun addBubble(message: String, user: Boolean): LinearLayout {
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
            addView(
                bubble,
                LinearLayout.LayoutParams(-2, -2).apply {
                    width = (resources.displayMetrics.widthPixels * .78f).toInt()
                }
            )
        }
        transcript.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return row
    }

    private fun setBusy(value: Boolean, message: String) {
        busy = value
        status.text = message
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}

internal object SecureKeyStore {
    private const val alias = "assistant_api_key_aes"
    private const val prefs = "secure_provider_keys"

    fun put(activity: android.content.Context, provider: String, value: String) {
        val key = getOrCreateKey()
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        activity.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE).edit()
            .putString(provider, android.util.Base64.encodeToString(packed, android.util.Base64.NO_WRAP)).apply()
    }

    fun get(activity: android.content.Context, provider: String): String? {
        val packedText = activity.getSharedPreferences(prefs, Activity.MODE_PRIVATE).getString(provider, null) ?: return null
        return try {
            val packed = android.util.Base64.decode(packedText, android.util.Base64.NO_WRAP)
            val iv = packed.copyOfRange(0, 12)
            val encrypted = packed.copyOfRange(12, packed.size)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, getOrCreateKey(), javax.crypto.spec.GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateKey(): java.security.Key {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null)
        if (existing != null) return existing
        val generator = javax.crypto.KeyGenerator.getInstance(
            android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(
            alias,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
