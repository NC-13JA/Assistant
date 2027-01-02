package com.yourname.assistant

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Local-only Ollama transport with a KernelSU/Termux curl fallback. */
internal object OllamaHttp {
    fun request(path: String, body: JSONObject?, readTimeoutMs: Int = 45000): JSONObject {
        var lastError: Exception? = null
        for (host in listOf("http://127.0.0.1:11434", "http://localhost:11434")) {
            try {
                val connection = URL(host + path).openConnection() as HttpURLConnection
                connection.requestMethod = if (body == null) "GET" else "POST"
                connection.connectTimeout = 8000
                connection.readTimeout = readTimeoutMs
                if (body != null) {
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                connection.disconnect()
                if (code !in 200..299) throw IllegalStateException("HTTP " + code + ": " + raw.take(500))
                return JSONObject(raw)
            } catch (e: Exception) {
                lastError = e
            }
        }
        try {
            return requestThroughRoot(path, body, readTimeoutMs)
        } catch (rootError: Exception) {
            throw IllegalStateException(
                "Ollama loopback failed (" + (lastError?.message ?: "no response") + "); " +
                    "KernelSU/Termux fallback failed (" + (rootError.message ?: "root request failed") + "). " +
                    "Confirm Ollama is running in Termux and approve ULTRON in KernelSU.",
                rootError
            )
        }
    }

    private fun requestThroughRoot(path: String, body: JSONObject?, readTimeoutMs: Int): JSONObject {
        val timeoutSeconds = ((readTimeoutMs.toLong().coerceAtLeast(45000L) + 30000L) / 1000L).coerceAtLeast(60L)
        val url = "http://127.0.0.1:11434" + path
        val dataArg = if (body == null) "" else " -H 'Content-Type: application/json' --data-binary @-"
        val methodArg = if (body == null) "" else " -X POST"
        val command = "/data/data/com.termux/files/usr/bin/curl -sS --connect-timeout 15 --max-time " +
            timeoutSeconds + methodArg + dataArg + " '" + url + "' -w '\\n__ULTRON_HTTP__:%{http_code}'"
        val process = try {
            ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        } catch (e: Exception) {
            throw IllegalStateException("Could not start KernelSU root shell: " + (e.message ?: "su unavailable"), e)
        }
        if (body != null) {
            process.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        } else {
            process.outputStream.close()
        }
        val finished = process.waitFor(timeoutSeconds + 20L, TimeUnit.SECONDS)
        if (!finished) {
            process.destroy()
            if (process.isAlive) process.destroyForcibly()
            throw IllegalStateException("Root Ollama request timed out")
        }
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val marker = "\n__ULTRON_HTTP__:"
        val markerIndex = output.lastIndexOf(marker)
        if (process.exitValue() != 0 || markerIndex < 0) {
            throw IllegalStateException(output.takeLast(1200).ifBlank {
                "Root curl failed with exit " + process.exitValue()
            })
        }
        val status = output.substring(markerIndex + marker.length).trim().take(3).toIntOrNull() ?: 0
        val raw = output.substring(0, markerIndex)
        if (status !in 200..299) throw IllegalStateException("Root curl HTTP " + status + ": " + raw.take(500))
        return JSONObject(raw)
    }
}
