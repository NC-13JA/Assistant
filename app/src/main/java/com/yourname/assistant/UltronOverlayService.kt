package com.yourname.assistant

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class UltronOverlayService : Service() {
    private var wm: WindowManager? = null
    private var bubble: UltronOrbView? = null
    private var menu: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var receiverRegistered = false
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false

    private val voiceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != UltronVoiceService.ACTION_STATUS) return
            bubble?.setLevel(intent.getFloatExtra(UltronVoiceService.EXTRA_LEVEL, .08f))
            bubble?.setMode(intent.getStringExtra(UltronVoiceService.EXTRA_MODE) ?: getSharedPreferences("ultron_modes", MODE_PRIVATE).getString("mode", "normal").orEmpty())
            bubble?.setStatus(intent.getStringExtra(UltronVoiceService.EXTRA_STATUS).orEmpty())
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel("ultron_overlay", "ULTRON floating assistant", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val nb = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "ultron_overlay") else Notification.Builder(this)
        startForeground(
            732,
            nb.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("ULTRON")
                .setContentText("Floating assistant is active")
                .setOngoing(true)
                .build()
        )
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter(UltronVoiceService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(voiceReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(voiceReceiver, filter)
        receiverRegistered = true

        val params = WindowManager.LayoutParams(
            dp(92), dp(92),
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(10)
            y = dp(180)
        }

        val view = UltronOrbView(this).apply {
            contentDescription = "ULTRON animated floating assistant"
            setMode(getSharedPreferences("ultron_modes", MODE_PRIVATE).getString("mode", "normal").orEmpty())
            setStatus("Standby")
            setLevel(.08f)
            setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX
                        downY = e.rawY
                        startX = params.x
                        startY = params.y
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(6)) moved = true
                        params.x = (startX - dx.toInt()).coerceAtLeast(0)
                        params.y = (startY + dy.toInt()).coerceAtLeast(0)
                        try { wm?.updateViewLayout(this, params) } catch (_: Exception) { }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) toggleMenu()
                        true
                    }
                    else -> true
                }
            }
        }
        bubble = view
        try {
            wm?.addView(view, params)
        } catch (_: Exception) {
            bubble = null
            stopSelf()
        }
    }

    private fun toggleMenu() {
        if (menu != null) {
            removeMenu()
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(28, 18, 22))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(180, 40, 55))
            }
        }
        fun item(label: String, action: () -> Unit) {
            panel.addView(TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                minHeight = dp(50)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                isFocusable = true
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(48, 25, 32))
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener {
                    removeMenu()
                    action()
                }
            }, LinearLayout.LayoutParams(dp(190), -2).apply {
                setMargins(0, dp(3), 0, dp(3))
            })
        }
        item(getString(R.string.ultron_mode_blue)) { setMode("normal", announce = true) }
        item(getString(R.string.ultron_mode_red)) { setMode("serious", announce = true) }
        item(getString(R.string.start_chat)) {
            startActivity(
                Intent(this, ChatActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
        item(getString(R.string.ultron_overlay_analyze)) {
            UltronScreenAccessibilityService.capture { image ->
                val intent = Intent(this, ChatActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (image != null) intent.putExtra("screen_image_base64", image)
                else intent.putExtra("screen_capture_error", true)
                startActivity(intent)
            }
        }
        item(getString(R.string.ultron_overlay_hide)) { stopSelf() }
        val p = WindowManager.LayoutParams(
            dp(210), -2,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(8)
            y = dp(245)
        }
        menu = panel
        menuParams = p
        try {
            wm?.addView(panel, p)
        } catch (_: Exception) {
            menu = null
            menuParams = null
        }
    }

    private fun setMode(mode: String, announce: Boolean = false) {
        getSharedPreferences("ultron_modes", MODE_PRIVATE).edit().putString("mode", mode).apply()
        bubble?.setMode(mode)
        val intent = Intent(UltronVoiceService.ACTION_MODE).setPackage(packageName)
            .putExtra(UltronVoiceService.EXTRA_MODE, mode)
            .putExtra(UltronVoiceService.EXTRA_ANNOUNCE_MODE, announce)
        sendBroadcast(intent)
        if (announce) sendBroadcast(Intent(UltronVoiceService.ACTION_STATUS).setPackage(packageName)
            .putExtra(UltronVoiceService.EXTRA_MODE, mode)
            .putExtra(UltronVoiceService.EXTRA_STATUS, if (mode == "serious") getString(R.string.ultron_mode_red_active) else getString(R.string.ultron_mode_blue_active)))
    }

    private fun removeMenu() {
        menu?.let {
            try { wm?.removeView(it) } catch (_: Exception) { }
        }
        menu = null
        menuParams = null
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try { unregisterReceiver(voiceReceiver) } catch (_: Exception) { }
            receiverRegistered = false
        }
        removeMenu()
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) { } }
        bubble = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    override fun onBind(intent: Intent?): IBinder? = null
}
