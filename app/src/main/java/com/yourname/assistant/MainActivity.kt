package com.yourname.assistant

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private data class AppEntry(val label: String, val packageName: String, val icon: android.graphics.drawable.Drawable)
    private lateinit var grid: GridLayout
    private lateinit var count: TextView
    private lateinit var empty: TextView
    private lateinit var search: EditText
    private lateinit var orb: UltronOrbView
    private lateinit var voiceStatus: TextView
    private lateinit var voiceButton: TextView
    private var pendingVoiceStart = false
    private var apps: List<AppEntry> = emptyList()
    private var receiverRegistered = false

    private val voiceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != UltronVoiceService.ACTION_STATUS) return
            val status = intent.getStringExtra(UltronVoiceService.EXTRA_STATUS) ?: getString(R.string.ultron_waiting)
            voiceStatus.text = status
            orb.setLevel(intent.getFloatExtra(UltronVoiceService.EXTRA_LEVEL, .08f))
            intent.getStringExtra(UltronVoiceService.EXTRA_MODE)?.let { orb.setMode(it) }
                ?: orb.setMode(getSharedPreferences("ultron_modes", MODE_PRIVATE).getString("mode", "normal").orEmpty())
            val isStopped = status.contains("stopped", true) || status.contains("توقف")
            voiceButton.text = getString(if (isStopped) R.string.ultron_start else R.string.ultron_stop_button)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(4, 2, 4)
        window.navigationBarColor = Color.rgb(4, 2, 4)
        createUi()
        loadApps()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(UltronVoiceService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(voiceReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(voiceReceiver, filter)
        receiverRegistered = true
    }

    override fun onStop() {
        if (receiverRegistered) { unregisterReceiver(voiceReceiver); receiverRegistered = false }
        super.onStop()
    }

    private fun toggleVoice() {
        val needed = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            pendingVoiceStart = true
            requestPermissions(needed.toTypedArray(), 701)
            return
        }
        if (voiceButton.text == getString(R.string.ultron_stop_button)) {
            stopService(Intent(this, UltronVoiceService::class.java))
            voiceButton.text = getString(R.string.ultron_start)
            voiceStatus.text = getString(R.string.ultron_stopped)
        } else startUltron()
    }

    private fun setUltronMode(mode: String) {
        getSharedPreferences("ultron_modes", MODE_PRIVATE).edit().putString("mode", mode).apply()
        orb.setMode(mode)
        sendBroadcast(Intent(UltronVoiceService.ACTION_MODE).setPackage(packageName)
            .putExtra(UltronVoiceService.EXTRA_MODE, mode)
            .putExtra(UltronVoiceService.EXTRA_ANNOUNCE_MODE, true))
        val label = if (mode == "serious") getString(R.string.ultron_mode_red_active)
            else getString(R.string.ultron_mode_blue_active)
        voiceStatus.text = label
        sendBroadcast(Intent(UltronVoiceService.ACTION_STATUS).setPackage(packageName)
            .putExtra(UltronVoiceService.EXTRA_MODE, mode)
            .putExtra(UltronVoiceService.EXTRA_STATUS, label))
    }

    private fun startUltron() {
        val intent = Intent(this, UltronVoiceService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            voiceButton.text = getString(R.string.ultron_stop_button)
            voiceStatus.text = getString(R.string.ultron_waiting)
        } catch (_: Exception) {
            voiceStatus.text = getString(R.string.ultron_service_error)
            voiceButton.text = getString(R.string.ultron_start)
        }
    }

    private fun createUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(8))
            setBackgroundColor(Color.rgb(4, 2, 4))
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titleBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(label("ULTRON", 27f, Color.WHITE, true))
        titleBlock.addView(label("VOICE INTELLIGENCE SYSTEM", 10f, Color.rgb(170, 135, 140)))
        header.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("● ACTIVE", 10f, Color.rgb(255, 65, 75), true))
        root.addView(header)

        orb = UltronOrbView(this)
        root.addView(orb, LinearLayout.LayoutParams(-1, dp(260)).apply { topMargin = dp(4) })
        voiceStatus = label(getString(R.string.ultron_waiting), 14f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(1), dp(4), dp(12))
        }
        root.addView(voiceStatus)

        val toolsToggle = TextView(this).apply {
            text = getString(R.string.ultron_tools)
            textSize = 13f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(18), dp(10), dp(18), dp(10))
            background = rounded(Color.rgb(125, 24, 34), dp(22).toFloat())
        }
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            alpha = 0f
        }
        val primaryActions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
        }
        val secondaryActions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
        }
        val modeActions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
        }
        toolsToggle.text = "⌄  ${getString(R.string.ultron_tools)}"
        toolsToggle.minHeight = dp(44)
        toolsToggle.setOnClickListener {
            if (actions.visibility != View.VISIBLE) {
                toolsToggle.text = "⌃  ${getString(R.string.ultron_tools)}"
                actions.visibility = View.VISIBLE
                actions.alpha = 0f
                actions.translationY = -dp(8).toFloat()
                actions.animate().alpha(1f).translationY(0f).setDuration(190).start()
            } else {
                toolsToggle.text = "⌄  ${getString(R.string.ultron_tools)}"
                actions.animate().alpha(0f).translationY(-dp(6).toFloat()).setDuration(150)
                    .withEndAction { actions.visibility = View.GONE; actions.translationY = 0f }
                    .start()
            }
        }
        voiceButton = TextView(this).apply {
            text = getString(R.string.ultron_start)
            textSize = 12f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.rgb(125, 24, 34), dp(22).toFloat())
            setOnClickListener { toggleVoice() }
        }
        primaryActions.addView(voiceButton, actionParams())
        val chat = TextView(this).apply {
            text = getString(R.string.start_chat)
            textSize = 12f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.rgb(92, 18, 27), dp(22).toFloat())
            setOnClickListener { startActivity(Intent(this@MainActivity, ChatActivity::class.java)) }
        }
        primaryActions.addView(chat, actionParams())
        val floating = TextView(this).apply {
            text = getString(R.string.ultron_float_button)
            textSize = 11f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rounded(Color.rgb(125, 24, 34), dp(22).toFloat())
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    val service = Intent(this@MainActivity, UltronOverlayService::class.java)
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
                }
            }
        }
        primaryActions.addView(floating, actionParams())
        val screenAccess = TextView(this).apply {
            text = getString(R.string.ultron_screen_permission)
            textSize = 10f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rounded(Color.rgb(75, 20, 30), dp(22).toFloat())
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        secondaryActions.addView(screenAccess, actionParams())
        val rootUpdate = TextView(this).apply {
            text = getString(R.string.ultron_root_update)
            textSize = 11f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.rgb(105, 35, 42), dp(22).toFloat())
            setOnClickListener {
                RootUpdateManager.checkAndInstall(this@MainActivity) { message ->
                    voiceStatus.text = message
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                }
            }
        }
        secondaryActions.addView(rootUpdate, actionParams())
        val rootLogs = TextView(this).apply {
            text = getString(R.string.ultron_root_logs)
            textSize = 11f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rounded(Color.rgb(75, 20, 30), dp(22).toFloat())
            setOnClickListener {
                startActivity(Intent(this@MainActivity, UltronDiagnosticsActivity::class.java))
            }
        }
        secondaryActions.addView(rootLogs, actionParams())
        val blueMode = TextView(this).apply {
            text = getString(R.string.ultron_mode_blue)
            textSize = 10f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(7), dp(8), dp(7), dp(8))
            background = rounded(Color.rgb(25, 80, 145), dp(22).toFloat())
            setOnClickListener { setUltronMode("normal") }
        }
        modeActions.addView(blueMode, actionParams())
        val redMode = TextView(this).apply {
            text = getString(R.string.ultron_mode_red)
            textSize = 10f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(7), dp(8), dp(7), dp(8))
            background = rounded(Color.rgb(145, 28, 38), dp(22).toFloat())
            setOnClickListener { setUltronMode("serious") }
        }
        modeActions.addView(redMode, actionParams())
        orb.setMode(getSharedPreferences("ultron_modes", MODE_PRIVATE).getString("mode", "normal").orEmpty())
        actions.addView(primaryActions, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        actions.addView(secondaryActions, LinearLayout.LayoutParams(-1, -2))
        actions.addView(modeActions, LinearLayout.LayoutParams(-1, -2))
        root.addView(toolsToggle, LinearLayout.LayoutParams(-1, dp(46)).apply { bottomMargin = dp(5) })
        root.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val appHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), dp(2), dp(6))
        }
        appHeader.addView(label(getString(R.string.all_apps), 17f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
        count = label("", 11f, Color.LTGRAY)
        appHeader.addView(count)
        root.addView(appHeader)

        search = EditText(this).apply {
            hint = getString(R.string.search_apps); textSize = 14f; setSingleLine(true)
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            setPadding(dp(14), dp(3), dp(14), dp(3))
            background = rounded(Color.rgb(25, 18, 22), dp(13).toFloat())
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(42)))
        grid = GridLayout(this).apply { columnCount = 4 }
        empty = label(getString(R.string.no_apps), 13f, Color.LTGRAY).apply {
            gravity = Gravity.CENTER; visibility = View.GONE; setPadding(0, dp(24), 0, dp(24))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(grid); addView(empty) }
        val scroll = ScrollView(this).apply { clipToPadding = false; addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(3) })

        val defaultLauncher = TextView(this).apply {
            text = getString(R.string.set_default); gravity = Gravity.CENTER; textSize = 12f
            setTextColor(Color.rgb(255, 75, 85)); setPadding(dp(8), dp(8), dp(8), dp(3))
            setOnClickListener { requestHomeRole() }
        }
        root.addView(defaultLauncher)
        root.addView(label(getString(R.string.launcher_hint), 9f, Color.GRAY).apply { gravity = Gravity.CENTER })
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        setContentView(root)
    }

    private fun loadApps() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved: List<ResolveInfo> = packageManager.queryIntentActivities(intent, 0)
        apps = resolved.filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { AppEntry(it.loadLabel(packageManager).toString(), it.activityInfo.packageName, it.loadIcon(packageManager)) }
            .sortedBy { it.label.lowercase() }
        render(search.text?.toString().orEmpty())
    }

    private fun render(query: String) {
        grid.removeAllViews()
        val shown = apps.filter { AppFilter.matches(query, it.label, it.packageName) }
        count.text = getString(R.string.apps_count, shown.size)
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        shown.forEach { entry ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(3), dp(7), dp(3), dp(7)); isClickable = true; isFocusable = true
                contentDescription = entry.label
                setOnClickListener { openApp(entry.packageName) }
            }
            tile.addView(ImageView(this).apply { setImageDrawable(entry.icon); scaleType = ImageView.ScaleType.FIT_CENTER },
                LinearLayout.LayoutParams(dp(43), dp(43)))
            tile.addView(label(entry.label, 10f, Color.WHITE).apply {
                gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(4), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
            val params = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f))
                .apply { width = 0; height = -2; setMargins(dp(2), dp(1), dp(2), dp(1)) }
            grid.addView(tile, params)
        }
    }

    private fun openApp(packageName: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) { Toast.makeText(this, R.string.app_open_error, Toast.LENGTH_SHORT).show(); return }
        try { startActivity(intent) } catch (_: Exception) { Toast.makeText(this, R.string.app_open_error, Toast.LENGTH_SHORT).show() }
    }

    private fun requestHomeRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val manager = getSystemService(RoleManager::class.java)
            if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME), 501); return
            }
        }
        try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        catch (_: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 701) {
            val audioGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val notificationsGranted = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (audioGranted && pendingVoiceStart) {
                pendingVoiceStart = false
                startUltron()
                if (!notificationsGranted) {
                    Toast.makeText(this, "لإظهار الإشعار الدائم، اسمح بإشعارات ULTRON من إعدادات التطبيق.", Toast.LENGTH_LONG).show()
                }
            } else {
                pendingVoiceStart = false
                voiceStatus.text = getString(R.string.ultron_permission)
            }
        }
    }

    private fun actionParams() = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
        setMargins(dp(3), dp(2), dp(3), dp(2))
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun rounded(color: Int, radius: Float) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color); cornerRadius = radius
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
