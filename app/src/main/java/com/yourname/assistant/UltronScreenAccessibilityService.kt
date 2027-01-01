package com.yourname.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

class UltronScreenAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile private var active: UltronScreenAccessibilityService? = null
        fun capture(callback: (String?) -> Unit) {
            val service = active
            if (service == null || Build.VERSION.SDK_INT < 30) { callback(null); return }
            service.captureInternal(callback)
        }
    }

    override fun onServiceConnected() { super.onServiceConnected(); active = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun captureInternal(callback: (String?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { callback(null); return }
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                try {
                    val hardware = screenshot.hardwareBuffer
                    val bitmap = Bitmap.wrapHardwareBuffer(hardware, screenshot.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
                    hardware.close()
                    if (bitmap == null) { callback(null); return }
                    val software = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    bitmap.recycle()
                    val out = ByteArrayOutputStream()
                    software.compress(Bitmap.CompressFormat.JPEG, 78, out)
                    software.recycle()
                    callback(android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP))
                } catch (_: Exception) { callback(null) }
            }
            override fun onFailure(errorCode: Int) { callback(null) }
        })
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }
}
