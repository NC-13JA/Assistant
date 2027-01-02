package com.yourname.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.TimeUnit

class UltronDiagnosticsActivity : Activity() {
    private lateinit var reportView: TextView
    private lateinit var runButton: Button
    @Volatile private var latestReport: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(4, 2, 4)
        window.navigationBarColor = Color.rgb(4, 2, 4)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            setBackgroundColor(Color.rgb(4, 2, 4))
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.ultron_diagnostics_title)
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.ultron_diagnostics_hint)
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(7), 0, dp(12))
        })
        runButton = Button(this).apply {
            text = getString(R.string.ultron_diagnostics_run)
            setOnClickListener { runDiagnostics() }
        }
        root.addView(runButton, LinearLayout.LayoutParams(-1, dp(52)))
        val copyButton = Button(this).apply {
            text = getString(R.string.ultron_diagnostics_copy)
            setOnClickListener {
                if (latestReport.isBlank()) {
                    Toast.makeText(this@UltronDiagnosticsActivity, R.string.ultron_diagnostics_empty, Toast.LENGTH_SHORT).show()
                } else {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ULTRON device diagnostics", latestReport))
                    Toast.makeText(this@UltronDiagnosticsActivity, R.string.ultron_diagnostics_copied, Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(copyButton, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(5) })
        reportView = TextView(this).apply {
            text = getString(R.string.ultron_diagnostics_ready)
            textSize = 12f
            setTextColor(Color.rgb(225, 225, 225))
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(22, 18, 21))
            textDirection = View.TEXT_DIRECTION_LOCALE
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(reportView) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        setContentView(root)
    }

    private fun runDiagnostics() {
        runButton.isEnabled = false
        runButton.text = getString(R.string.ultron_diagnostics_running)
        reportView.text = getString(R.string.ultron_diagnostics_collecting)
        Thread({
            val report = DeviceLogAnalyzer.collect()
            runOnUiThread {
                latestReport = report
                reportView.text = report
                runButton.isEnabled = true
                runButton.text = getString(R.string.ultron_diagnostics_run_again)
            }
        }, "ULTRON-Device-Diagnostics").start()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

internal object DeviceLogAnalyzer {
    private data class CommandResult(val output: String, val error: String? = null)
    private val sensitivePatterns = listOf(
        Regex("(?i)(api[_-]?key|access[_-]?token|refresh[_-]?token|password|passwd|authorization)(\\s*[:=]\\s*)([^\\s,;]+)"),
        Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+"),
        Regex("(?i)(https?://[^\\s:@/]+:)[^\\s@/]+@")
    )

    /**
     * Runs only fixed, read-only commands. The category is selected by UltronCommandRouter;
     * no text produced by speech recognition or an AI model is ever passed to a shell.
     */
    fun quickCheck(category: String): String {
        val script = when (category) {
            "root_check" -> "echo '===== effective identity ====='; id; echo '===== su binary ====='; command -v su; echo '===== KernelSU daemon ====='; command -v ksud 2>&1; for f in /data/adb/ksu/bin/ksud /data/adb/ksud /data/adb/ksu/ksud; do [ -x \"\$f\" ] && echo \"KernelSU daemon found: \$f\"; done; echo '===== KernelSU data ====='; ls -ld /data/adb/ksu 2>&1; echo '===== SELinux ====='; getenforce 2>&1"
            "memory_check" -> "echo '===== RAM ====='; cat /proc/meminfo; echo '===== memory summary ====='; dumpsys meminfo 2>&1 | head -n 100"
            "storage_check" -> "echo '===== filesystems ====='; df -h 2>&1; echo '===== data mount ====='; grep ' /data ' /proc/mounts 2>&1"
            "cpu_check" -> "echo '===== CPU ====='; grep -E '^(Processor|model name|Hardware|processor)' /proc/cpuinfo 2>&1 | head -n 50; echo '===== online cores ====='; cat /sys/devices/system/cpu/online 2>&1; echo '===== load ====='; cat /proc/loadavg"
            "battery_check" -> "echo '===== battery service ====='; dumpsys battery 2>&1; echo '===== power supply ====='; for f in /sys/class/power_supply/battery/capacity /sys/class/power_supply/battery/status /sys/class/power_supply/battery/health /sys/class/power_supply/battery/temperature /sys/class/power_supply/battery/voltage_now; do [ -r \"\$f\" ] && echo \"\$f: \$(cat \"\$f\")\"; done"
            "network_check" -> "echo '===== addresses ====='; ip addr 2>&1; echo '===== routes ====='; ip route 2>&1; echo '===== DNS ====='; getprop | grep -i dns"
            "log_check" -> "logcat -b all -d -v threadtime -t 1200 2>&1 | grep -Ei 'FATAL EXCEPTION|fatal signal|ANR in|watchdog|avc: denied|kernel panic|oom-kill|out of memory| E/| W/' | tail -n 160"
            else -> return "Unknown diagnostic category: $category"
        }
        val result = command(script, if (category == "log_check") 20 else 12)
        val root = command("id", 5)
        val rootOk = root.output.contains("uid=0") && root.error == null
        return buildString {
            appendLine("ULTRON targeted device check: $category")
            appendLine("Root permission: " + if (rootOk) "GRANTED (uid=0)" else "NOT CONFIRMED")
            appendLine("Mode: read-only; no settings or files were changed.")
            if (!rootOk) appendLine("Root check detail: " + redact(root.output.ifBlank { root.error ?: "No response from su" }))
            if (result.error != null) appendLine("Command note: " + redact(result.error))
            appendLine("Collected data:")
            appendLine(redact(result.output).ifBlank { "(No output returned)" }.take(18000))
        }
    }

    fun collect(): String {
        val started = System.currentTimeMillis()
        val root = command("id")
        val rootOk = root.output.contains("uid=0") && root.error == null
        val sections = linkedMapOf<String, CommandResult>()
        if (!rootOk) {
            sections["Root"] = CommandResult(root.output, root.error ?: "Root shell did not return uid=0")
        } else {
            sections["سجلات أندرويد logcat (كل القنوات، آخر 2500 سطر)"] = command("logcat -b all -d -v threadtime -t 2500", 20)
            sections["سجل النواة dmesg"] = command("dmesg", 12)
            sections["سجلات أعطال النواة المحفوظة pstore"] =
                command("for f in /sys/fs/pstore/*; do [ -f \"\$f\" ] || continue; echo \"===== \$f =====\"; cat \"\$f\" 2>/dev/null; done", 10)
            sections["خصائص أندرويد والنظام getprop"] = command("getprop", 12)
            sections["معلومات المعالج والنواة"] = command("echo '===== uname ====='; uname -a; echo '===== cpuinfo ====='; cat /proc/cpuinfo", 10)
            sections["الذاكرة"] = command("cat /proc/meminfo", 8)
            sections["التخزين"] = command("df -h 2>&1", 10)
            sections["نقاط تركيب الأقسام"] = command("cat /proc/mounts", 8)
            sections["حالة SELinux وسياق الروت"] = command("getenforce 2>&1; id; cat /proc/self/attr/current 2>&1", 8)
            sections["العمليات الجارية"] = command("ps -A -o USER,PID,PPID,NAME,ARGS 2>&1", 10)
            sections["واجهات الشبكة والمسارات"] = command("ip addr 2>&1; echo '===== routes ====='; ip route 2>&1; echo '===== listeners ====='; ss -lntup 2>&1", 10)
            sections["قائمة خدمات أندرويد"] = command("dumpsys -l 2>&1", 10)
            sections["خدمة الحرارة"] = command("dumpsys thermalservice 2>&1", 10)
            sections["خدمة البطارية"] = command("dumpsys battery 2>&1", 10)
        }
        val combined = sections.values.joinToString("\n") { it.output }
        val errors = combined.lineSequence().filter { isError(it) }.map { redact(it).take(500) }.distinct().take(80).toList()
        val warnings = combined.lineSequence().filter { isWarning(it) && !isError(it) }
            .map { redact(it).take(400) }.distinct().take(50).toList()
        val duration = (System.currentTimeMillis() - started) / 1000
        val out = StringBuilder()
        out.appendLine("ULTRON — تقرير تشخيص الهاتف")
        out.appendLine("وقت الفحص: " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()))
        out.appendLine("مدة جمع البيانات: ${duration} ثانية")
        out.appendLine("Root access: " + if (rootOk) "ممنوح (uid=0)" else "غير مؤكد")
        out.appendLine("طريقة الفحص: قراءة فقط؛ لم تُحذف السجلات ولم تُعدّل إعدادات النظام.")
        out.appendLine()
        if (!rootOk) {
            out.appendLine("فحص صلاحية Root")
            out.appendLine(redact(root.output.ifBlank { root.error ?: "لم تُرجع su أي نتيجة" }))
            out.appendLine("امنح ULTRON صلاحية المستخدم الخارق من KernelSU ثم أعد الفحص.")
        }
        out.appendLine("الملخص")
        out.appendLine("أسطر الأخطاء ذات الأولوية العالية: ${errors.size}")
        out.appendLine("أسطر التحذير: ${warnings.size}")
        out.appendLine("ملاحظة: الأعداد تمثل الأسطر المتطابقة الفريدة في العينة، ولا تعني بالضرورة عدد الحوادث المؤكدة.")
        out.appendLine()
        out.appendLine("الأخطاء")
        if (errors.isEmpty()) out.appendLine("لم تُعثر على أنماط أخطاء قاتلة مطابقة في عينة السجلات المجموعة.")
        else errors.forEach { out.appendLine("• " + it) }
        out.appendLine()
        out.appendLine("التحذيرات")
        if (warnings.isEmpty()) out.appendLine("لم تُعثر على أنماط تحذير مطابقة في عينة السجلات المجموعة.")
        else warnings.forEach { out.appendLine("• " + it) }
        sections.forEach { (name, result) ->
            out.appendLine()
            out.appendLine("===== $name =====")
            if (result.error != null) out.appendLine("ملاحظة الجمع: " + redact(result.error))
            val safe = redact(result.output)
            out.appendLine(if (safe.isBlank()) "(لا توجد نتيجة أو أن الوصول مرفوض)" else safe.take(24000))
            if (safe.length > 24000) out.appendLine("[تم اختصار هذا القسم للعرض]")
        }
        out.appendLine()
        out.appendLine("تفسير النتائج")
        out.appendLine("هذا تحليل أولي يعتمد على أنماط معروفة. قد يكون السطر عابراً أو غير مرتبط بالمشكلة؛ تحقق من توقيته والعملية التي أصدرته وتكراره قبل تغيير أي إعداد.")
        out.appendLine("قد تمنع النواة أو SELinux قراءة بعض رسائل النواة حتى مع Root. غياب نتائج dmesg أو pstore لا يثبت عدم وقوع خلل في النواة.")
        return redact(out.toString()).take(180000)
    }

    private fun command(shell: String, timeoutSeconds: Long = 12): CommandResult {
        return try {
            val capture = java.io.File.createTempFile("ultron-diagnostics-", ".txt")
            try {
                val process = ProcessBuilder("su", "-c", shell).redirectErrorStream(true).redirectOutput(capture).start()
                val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroy()
                    if (process.isAlive) process.destroyForcibly()
                    return CommandResult("", "Timed out after ${timeoutSeconds}s")
                }
                val output = capture.readText()
                if (process.exitValue() == 0) CommandResult(output)
                else CommandResult(output, "Command exit code ${process.exitValue()}")
            } finally {
                capture.delete()
            }
        } catch (e: Exception) {
            CommandResult("", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun isError(line: String): Boolean =
        Regex("(?i)\\b(FATAL EXCEPTION|fatal signal|ANR in|system_server.*(crash|fatal)|watchdog.*(killing|timeout)|E/|avc: denied|kernel panic|oom-kill|out of memory)\\b").containsMatchIn(line)

    private fun isWarning(line: String): Boolean =
        Regex("(?i)\\b(W/|warn(ing)?|denied|timeout|dropped|thermal throttling|low memory)\\b").containsMatchIn(line)

    private fun redact(value: String): String {
        var safe = value
        safe = Regex("(?i)(api[_-]?key|access[_-]?token|refresh[_-]?token|password|passwd|authorization)(\\s*[:=]\\s*)([^\\s,;]+)")
            .replace(safe) { it.groupValues[1] + it.groupValues[2] + "[REDACTED]" }
        safe = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+").replace(safe) { it.groupValues[1] + "[REDACTED]" }
        safe = Regex("(?i)(https?://[^\\s:@/]+:)[^\\s@/]+@").replace(safe) { it.groupValues[1] + "[REDACTED]@" }
        return safe
    }
}
