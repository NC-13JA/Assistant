package com.yourname.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

object RootUpdateManager {
    private const val RELEASE_API = "https://api.github.com/repos/NC-13JA/Assistant/releases/latest"
    private const val PACKAGE = "com.yourname.assistant"
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun checkAndInstall(context: Context, status: (String) -> Unit) {
        val app = context.applicationContext
        executor.execute {
            try {
                main.post { status("Checking GitHub for an update…") }
                val release = JSONObject(readUrl(RELEASE_API))
                val assets = release.optJSONArray("assets") ?: error("Release has no assets")
                var apkUrl: String? = null
                var expectedDigest: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name").endsWith(".apk", true)) {
                        apkUrl = asset.optString("browser_download_url")
                        expectedDigest = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.substringAfter("sha256:")
                        break
                    }
                }
                val url = apkUrl ?: error("No APK asset in the latest GitHub release")
                main.post { status("Downloading verified update…") }
                val apk = File(app.cacheDir, "ultron-update.apk")
                URL(url).openConnection().apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                }.getInputStream().use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
                if (apk.length() < 100_000) error("Downloaded APK is incomplete")
                if (expectedDigest == null) error("Release has no SHA-256 digest; refusing installation")
                val actual = MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedDigest, true)) error("APK SHA-256 verification failed")
                main.post { status("Requesting root installation…") }
                val path = apk.absolutePath.replace("'", "'\\''")
                val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "pm install -r '$path'"))
                val output = process.inputStream.bufferedReader().readText()
                val errorOutput = process.errorStream.bufferedReader().readText()
                val exit = process.waitFor()
                if (exit != 0 || !output.contains("Success")) error((errorOutput + " " + output).trim().ifBlank { "Root installer failed" })
                apk.delete()
                main.post { status("Update installed. Reopen ULTRON.") }
            } catch (e: Exception) {
                main.post { status("Update failed: " + (e.message ?: "unknown error")) }
            }
        }
    }

    private fun readUrl(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 20000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        return try {
            if (connection.responseCode !in 200..299) error("GitHub returned HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }
}
