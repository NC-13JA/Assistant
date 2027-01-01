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

private object DeviceLogAnalyzer {
    private data class CommandResult(val output: String, val error: String? = null)
    private val sensitivePatterns = listOf(
        Regex("(?i)(api[_-]?key|access[_-]?token|refresh[_-]?token|password|passwd|authorization)(\\s*[:=]\\s*)([^\\s,;]+)"),
        Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+"),
        Regex("(?i)(https?://[^\\s:@/]+:)[^\\s@/]+@")
    )

    fun collect(): String {
        val started = System.currentTimeMillis()
        val root = command("id")
        val rootOk = root.output.contains("uid=0") && root.error == null
        val sections = linkedMapOf<String, CommandResult>()
        if (!rootOk) {
            sections["Root"] = CommandResult(root.output, root.error ?: "Root shell did not return uid=0")
        } else {
            sections["Android logcat (all buffers, latest 2500 lines)"] = command("logcat -b all -d -v threadtime -t 2500", 20)
            sections["Kernel dmesg"] = command("dmesg", 12)
            sections["Kernel persistent crash records (pstore)"] =
                command("for f in /sys/fs/pstore/*; do [ -f \"\$f\" ] || continue; echo \"===== \$f =====\"; cat \"\$f\" 2>/dev/null; done", 10)
            sections["Memory"] = command("cat /proc/meminfo", 8)
            sections["Storage"] = command("df -h /data /system /vendor 2>&1", 8)
            sections["Thermal service"] = command("dumpsys thermalservice 2>&1", 10)
            sections["Battery service"] = command("dumpsys battery 2>&1", 10)
        }
        val combined = sections.values.joinToString("\n") { it.output }
        val errors = combined.lineSequence().filter { isError(it) }.map { redact(it).take(500) }.distinct().take(80).toList()
        val warnings = combined.lineSequence().filter { isWarning(it) && !isError(it) }
            .map { redact(it).take(400) }.distinct().take(50).toList()
        val duration = (System.currentTimeMillis() - started) / 1000
        val out = StringBuilder()
        out.appendLine("ULTRON — DEVICE DIAGNOSTICS")
        out.appendLine("Generated: " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()))
        out.appendLine("Collection time: ${duration}s")
        out.appendLine("Root access: " + if (rootOk) "GRANTED (uid=0)" else "NOT CONFIRMED")
        out.appendLine("Mode: read-only collection; no log deletion or system changes.")
        out.appendLine()
        if (!rootOk) {
            out.appendLine("ROOT CHECK")
            out.appendLine(redact(root.output.ifBlank { root.error ?: "No output from su" }))
            out.appendLine("Grant ULTRON superuser access in KernelSU, then run the scan again.")
        }
        out.appendLine("SUMMARY")
        out.appendLine("High-priority error lines: ${errors.size}")
        out.appendLine("Warning lines: ${warnings.size}")
        out.appendLine("Note: counts are unique matching lines in the collected sample, not confirmed incident totals.")
        out.appendLine()
        out.appendLine("ERRORS")
        if (errors.isEmpty()) out.appendLine("No matching fatal/error signatures were found in the collected sample.")
        else errors.forEach { out.appendLine("• " + it) }
        out.appendLine()
        out.appendLine("WARNINGS")
        if (warnings.isEmpty()) out.appendLine("No matching warning signatures were found in the collected sample.")
        else warnings.forEach { out.appendLine("• " + it) }
        sections.forEach { (name, result) ->
            out.appendLine()
            out.appendLine("===== $name =====")
            if (result.error != null) out.appendLine("Collection note: " + redact(result.error))
            val safe = redact(result.output)
            out.appendLine(if (safe.isBlank()) "(No output or access denied)" else safe.take(24000))
            if (safe.length > 24000) out.appendLine("[Section truncated for display]")
        }
        out.appendLine()
        out.appendLine("INTERPRETATION")
        out.appendLine("This is a rule-based first pass. A matching log line may be transient or unrelated; confirm its timestamp, process and repeated occurrence before changing settings.")
        out.appendLine("Kernel messages can be restricted by the device kernel or SELinux even with root. Missing dmesg/pstore output does not prove that no kernel fault occurred.")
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
