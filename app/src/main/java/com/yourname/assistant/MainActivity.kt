package com.yourname.assistant

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.animation.ValueAnimator
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.content.pm.ResolveInfo
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : Activity() {
    private data class AppEntry(val label: String, val packageName: String, val icon: android.graphics.drawable.Drawable)
    private lateinit var grid: GridLayout
    private lateinit var count: TextView
    private lateinit var empty: TextView
    private lateinit var search: EditText
    private var apps: List<AppEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = getColor(R.color.hud_background)
        window.navigationBarColor = getColor(R.color.hud_background)
        createUi()
        loadApps()
    }

    private fun createUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
            setBackgroundColor(getColor(R.color.hud_background))
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(label(getString(R.string.app_name), 27f, R.color.hud_text, true))
        heading.addView(label(getString(R.string.launcher_subtitle), 12f, R.color.hud_muted))
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("● ONLINE", 10f, R.color.hud_cyan, true))
        root.addView(header)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(getColor(R.color.hud_surface), dp(20).toFloat())
        }
        hero.addView(AvatarView(this), LinearLayout.LayoutParams(dp(108), dp(108)))
        val heroInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
        heroInfo.addView(label("ASSISTANT", 17f, R.color.hud_cyan, true))
        heroInfo.addView(label(getString(R.string.assistant_status), 10f, R.color.hud_muted))
        val chat = TextView(this).apply {
            text = getString(R.string.start_chat)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(4, 15, 27))
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = rounded(getColor(R.color.hud_cyan), dp(24).toFloat())
            setOnClickListener { startActivity(Intent(this@MainActivity, ChatActivity::class.java)) }
        }
        heroInfo.addView(chat, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        val voice = TextView(this).apply {
            text = getString(R.string.ultron_voice_button)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = rounded(Color.rgb(105, 20, 30), dp(24).toFloat())
            setOnClickListener { startActivity(Intent(this@MainActivity, VoiceActivity::class.java)) }
        }
        heroInfo.addView(voice, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        hero.addView(heroInfo, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        val appHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(18), dp(2), dp(7))
        }
        appHeader.addView(label(getString(R.string.all_apps), 18f, R.color.hud_text, true), LinearLayout.LayoutParams(0, -2, 1f))
        count = label("", 11f, R.color.hud_muted)
        appHeader.addView(count)
        root.addView(appHeader)

        search = EditText(this).apply {
            hint = getString(R.string.search_apps)
            textSize = 14f
            setSingleLine(true)
            setTextColor(getColor(R.color.hud_text))
            setHintTextColor(getColor(R.color.hud_muted))
            setPadding(dp(14), dp(4), dp(14), dp(4))
            background = rounded(getColor(R.color.hud_surface_alt), dp(14).toFloat())
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(46)))
        grid = GridLayout(this).apply { columnCount = 4 }
        empty = label(getString(R.string.no_apps), 13f, R.color.hud_muted).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(28), 0, dp(28))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(grid); addView(empty) }
        val scroll = ScrollView(this).apply { clipToPadding = false; addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })

        val defaultLauncher = TextView(this).apply {
            text = getString(R.string.set_default)
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(getColor(R.color.hud_cyan))
            setPadding(dp(10), dp(12), dp(10), dp(7))
            setOnClickListener { requestHomeRole() }
        }
        root.addView(defaultLauncher)
        root.addView(label(getString(R.string.launcher_hint), 10f, R.color.hud_muted).apply { gravity = Gravity.CENTER })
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
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(3), dp(9), dp(3), dp(9))
                isClickable = true
                isFocusable = true
                contentDescription = entry.label
                setOnClickListener { openApp(entry.packageName) }
                background = selectableBackground()
            }
            tile.addView(ImageView(this).apply {
                setImageDrawable(entry.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(46), dp(46)))
            tile.addView(label(entry.label, 11f, R.color.hud_text).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(5), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply { width = 0; height = -2; setMargins(dp(2), dp(2), dp(2), dp(2)) }
            grid.addView(tile, params)
        }
    }

    private fun openApp(packageName: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) {
            Toast.makeText(this, R.string.app_open_error, Toast.LENGTH_SHORT).show()
            return
        }
        try { startActivity(intent) } catch (_: Exception) {
            Toast.makeText(this, R.string.app_open_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestHomeRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val manager = getSystemService(RoleManager::class.java)
            if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME), 501)
                return
            }
        }
        try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        catch (_: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(getColor(color))
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun rounded(color: Int, radius: Float) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private fun selectableBackground(): android.graphics.drawable.Drawable {
        val value = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
        return if (value.resourceId != 0) getDrawable(value.resourceId)!! else rounded(getColor(R.color.hud_surface), dp(10).toFloat())
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

private class AvatarView(context: android.content.Context) : View(context) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f; color = Color.rgb(66, 217, 255) }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(14, 48, 76) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(38, 66, 217, 255) }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(66, 217, 255) }
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 4200
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * 0.32f
        canvas.drawCircle(cx, cy, radius * 1.35f, glow)
        canvas.drawCircle(cx, cy, radius, core)
        canvas.drawCircle(cx, cy, radius, ring)
        val orbit = radius * 1.2f
        canvas.drawCircle(cx + cos(phase.toDouble()).toFloat() * orbit, cy + sin(phase.toDouble()).toFloat() * orbit * 0.45f, 4f, light)
        canvas.drawArc(RectF(cx - radius * .78f, cy - radius * .78f, cx + radius * .78f, cy + radius * .78f), phase * 57.3f, 115f, false, ring)
        canvas.drawRoundRect(cx - radius * .48f, cy - 7f, cx + radius * .48f, cy - 2f, 3f, 3f, light)
        canvas.drawRoundRect(cx - radius * .48f, cy + 4f, cx + radius * .48f, cy + 9f, 3f, 3f, light)
    }
}
