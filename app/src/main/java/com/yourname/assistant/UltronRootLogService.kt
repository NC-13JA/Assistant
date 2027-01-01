package com.yourname.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class UltronRootLogService : Service() {
    companion object {
        @Volatile var isRunning = false
            private set
    }
    private var process: Process? = null
    private var worker: Thread? = null
    private val active = AtomicBoolean(false)
    @Volatile private var lastAlertAt = 0L

    override fun onCreate() {
        super.onCreate()
        val nm=getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(NotificationChannel("ultron_root_logs","ULTRON diagnostics",NotificationManager.IMPORTANCE_LOW))
        val nb=if(Build.VERSION.SDK_INT>=26) Notification.Builder(this,"ultron_root_logs") else Notification.Builder(this)
        startForeground(733,nb.setSmallIcon(android.R.drawable.ic_menu_info_details).setContentTitle("ULTRON diagnostics").setContentText("Local device logs are being recorded").setOngoing(true).build())
        active.set(true); isRunning=true
        worker=Thread {
            try {
                process=ProcessBuilder("su","-c","logcat -b all -v threadtime").redirectErrorStream(true).start()
                process!!.inputStream.bufferedReader().useLines { lines ->
                    val file=File(filesDir,"ultron-device.log")
                    lines.forEach { line ->
                        if (!active.get()) return@forEach
                        if (line.contains("FATAL EXCEPTION", true) || line.contains("ANR in", true) || line.contains("Fatal signal", true)) {
                            val now = System.currentTimeMillis()
                            if (now - lastAlertAt > 30_000L) {
                                lastAlertAt = now
                                val nm = getSystemService(NotificationManager::class.java)
                                val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "ultron_root_logs") else Notification.Builder(this)
                                nm.notify(734, builder.setSmallIcon(android.R.drawable.ic_dialog_alert)
                                    .setContentTitle("ULTRON detected a device error")
                                    .setContentText(line.take(180))
                                    .setStyle(Notification.BigTextStyle().bigText(line.take(1000)))
                                    .setAutoCancel(true).build())
                            }
                        }
                        try {
                            if (file.exists() && file.length()>4L*1024*1024) {
                                val old=File(filesDir,"ultron-device.previous.log")
                                old.delete(); file.renameTo(old)
                            }
                            FileOutputStream(file,true).use { it.write((line+"\n").toByteArray()) }
                        } catch (_:Exception) {}
                    }
                }
            } catch (_:Exception) { }
            finally { isRunning=false; stopSelf() }
        }.apply { name="ULTRON-Root-Logcat"; start() }
    }

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int=START_STICKY
    override fun onDestroy() {
        active.set(false)
        try { process?.destroy() } catch (_:Exception) {}
        worker?.interrupt()
        isRunning=false
        super.onDestroy()
    }
    override fun onBind(intent:Intent?):IBinder?=null
}