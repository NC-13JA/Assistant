package com.yourname.assistant

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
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
    private var bubble: TextView? = null
    private var menu: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("ultron_overlay", "ULTRON floating assistant", NotificationManager.IMPORTANCE_LOW))
        val nb = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "ultron_overlay") else Notification.Builder(this)
        startForeground(732, nb.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("ULTRON").setContentText("Floating assistant is active").setOngoing(true).build())
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = TextView(this).apply {
            text = "U"; textSize = 23f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(125,8,22)); setStroke(dp(2), Color.rgb(255,65,75)) }
            elevation = dp(10).toFloat(); contentDescription = "ULTRON menu"
        }
        val params = WindowManager.LayoutParams(dp(58), dp(58),
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END; x = dp(10); y = dp(180) }
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX=e.rawX; downY=e.rawY; startX=params.x; startY=params.y; moved=false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx=e.rawX-downX; val dy=e.rawY-downY
                    if (kotlin.math.abs(dx)+kotlin.math.abs(dy)>dp(6)) moved=true
                    params.x=(startX-dx.toInt()).coerceAtLeast(0); params.y=(startY+dy.toInt()).coerceAtLeast(0)
                    wm?.updateViewLayout(view,params); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) toggleMenu(); true }
                else -> true
            }
        }
        bubble=view
        wm?.addView(view,params)
    }

    private fun toggleMenu() {
        if (menu != null) { removeMenu(); return }
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(10),dp(8),dp(10),dp(8))
            background=GradientDrawable().apply { setColor(Color.rgb(28,18,22)); cornerRadius=dp(16).toFloat(); setStroke(dp(1),Color.rgb(180,40,55)) }
        }
        fun item(label:String, action:()->Unit) {
            panel.addView(TextView(this).apply {
                text=label; textSize=14f; setTextColor(Color.WHITE); gravity=Gravity.CENTER
                setPadding(dp(14),dp(11),dp(14),dp(11))
                setOnClickListener { removeMenu(); action() }
            },LinearLayout.LayoutParams(dp(190),-2))
        }
        item(getString(R.string.start_chat)) {
            startActivity(Intent(this,ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        item(getString(R.string.ultron_overlay_analyze)) {
            UltronScreenAccessibilityService.capture { image ->
                val intent=Intent(this,ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (image != null) intent.putExtra("screen_image_base64",image)
                else intent.putExtra("screen_capture_error",true)
                startActivity(intent)
            }
        }
        item(getString(R.string.ultron_overlay_hide)) { stopSelf() }
        val p=WindowManager.LayoutParams(dp(210),-2,
            if (Build.VERSION.SDK_INT>=26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply { gravity=Gravity.TOP or Gravity.END; x=dp(8); y=dp(245) }
        menu=panel; menuParams=p
        try { wm?.addView(panel,p) } catch (_:Exception) { menu=null; menuParams=null }
    }

    private fun removeMenu() { menu?.let { try { wm?.removeView(it) } catch (_:Exception) {} }; menu=null; menuParams=null }
    override fun onDestroy() { removeMenu(); bubble?.let { try { wm?.removeView(it) } catch (_:Exception) {} }; bubble=null; super.onDestroy() }
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    override fun onBind(intent:Intent?):IBinder?=null
}