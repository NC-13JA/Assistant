package com.yourname.assistant

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Local-only Ollama transport. Root fallback is deliberately disabled by default. */
internal object OllamaHttp {
    private const val TAG = "OllamaHttp"
    // Set true only for controlled diagnostics; Termux curl may be inaccessible to the root shell.
    private const val ENABLE_ROOT_FALLBACK = false
    private const val ROOT_FALLBACK_HOST = "http://127.0.0.1:11434"
    private val hosts = listOf("http://127.0.0.1:11434", "http://localhost:11434")

    fun request(path: String, body: JSONObject?, readTimeoutMs: Int = 45000): JSONObject {
        val base = try {
            findHealthyHost()
        } catch (healthError: Exception) {
            if (ENABLE_ROOT_FALLBACK) {
                Log.w(TAG, "Root fallback explicitly enabled after failed health check", healthError)
                return requestThroughRoot(path, body, readTimeoutMs)
            }
            throw healthError
        }
        val url = base + path
        val started = System.nanoTime()
        var phase = "connect"
        var reachedOllama = false
        var connection: HttpURLConnection? = null
        try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.connectTimeout = 8000
            connection.readTimeout = readTimeoutMs
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                phase = "write"
                Log.i(TAG, "request address=$url phase=$phase reachedOllama=false")
                connection.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                    it.flush()
                }
            } else {
                Log.i(TAG, "request address=$url phase=$phase reachedOllama=false")
                connection.connect()
            }
            phase = "read"
            val code = connection.responseCode
            reachedOllama = true
            Log.i(TAG, "request address=$url phase=$phase http=$code reachedOllama=true elapsedMs=${elapsedMs(started)}")
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Ollama HTTP $code: " + raw.take(1200))
            return JSONObject(raw)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "request address=$url phase=$phase reachedOllama=$reachedOllama elapsedMs=${elapsedMs(started)} error=${e.javaClass.simpleName}: ${e.message}", e)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "request address=$url phase=$phase reachedOllama=$reachedOllama elapsedMs=${elapsedMs(started)} error=${e.javaClass.simpleName}: ${e.message}", e)
            throw IllegalStateException("تعذر الاتصال بخادم Ollama على $url أثناء مرحلة $phase: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun findHealthyHost(): String {
        var lastError: Exception? = null
        for (host in hosts) {
            val url = "$host/api/version"
            val started = System.nanoTime()
            var connection: HttpURLConnection? = null
            var phase = "connect"
            try {
                connection = URL(url).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 2000
                connection.readTimeout = 2000
                connection.setRequestProperty("Accept", "application/json")
                Log.i(TAG, "health address=$url phase=$phase timeoutMs=2000 reachedOllama=false")
                phase = "read"
                val code = connection.responseCode
                Log.i(TAG, "health address=$url phase=$phase http=$code reachedOllama=true elapsedMs=${elapsedMs(started)}")
                // Any HTTP response proves a listener exists; endpoint errors must remain visible.
                return host
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "health address=$url phase=$phase reachedOllama=false elapsedMs=${elapsedMs(started)} error=${e.javaClass.simpleName}: ${e.message}", e)
            } finally {
                connection?.disconnect()
            }
        }
        throw IllegalStateException(
            "Ollama غير مُشغَّل في Termux أو غير قابل للوصول من ULTRON. " +
                "فشل GET /api/version على 127.0.0.1 وlocalhost خلال مهلة 2 ثانية. " +
                "آخر خطأ: ${lastError?.javaClass?.simpleName}: ${lastError?.message}"
        )
    }

    @Suppress("unused")
    private fun requestThroughRoot(path: String, body: JSONObject?, readTimeoutMs: Int): JSONObject {
        val timeoutSeconds = ((readTimeoutMs.toLong().coerceAtLeast(45000L) + 30000L) / 1000L).coerceAtLeast(60L)
        val url = ROOT_FALLBACK_HOST + path
        val dataArg = if (body == null) "" else " -H 'Content-Type: application/json' --data-binary @-"
        val methodArg = if (body == null) "" else " -X POST"
        val command = "/data/data/com.termux/files/usr/bin/curl -sS --connect-timeout 2 --max-time " +
            timeoutSeconds + methodArg + dataArg + " '" + url + "' -w '\\n__ULTRON_HTTP__:%{http_code}'"
        val started = System.nanoTime()
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        if (body != null) process.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        else process.outputStream.close()
        if (!process.waitFor(timeoutSeconds + 20L, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw IllegalStateException("Root Ollama request timed out")
        }
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val marker = "\n__ULTRON_HTTP__:"
        val markerIndex = output.lastIndexOf(marker)
        if (process.exitValue() != 0 || markerIndex < 0) {
            throw IllegalStateException(output.takeLast(1200).ifBlank { "Root curl failed with exit ${process.exitValue()}" })
        }
        val status = output.substring(markerIndex + marker.length).trim().take(3).toIntOrNull() ?: 0
        val raw = output.substring(0, markerIndex)
        Log.i(TAG, "root request address=$url phase=read http=$status reachedOllama=${status > 0} elapsedMs=${elapsedMs(started)}")
        if (status !in 200..299) throw IllegalStateException("Ollama HTTP $status: " + raw.take(1200))
        return JSONObject(raw)
    }

    private fun elapsedMs(started: Long): Long =
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
}
