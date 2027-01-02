package com.yourname.assistant

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

object RootUpdateManager {
    private const val ARTIFACT_URL = "https://nightly.link/NC-13JA/Assistant/workflows/build/feature%2Follama-local-integration/ULTRON-v0.7.2.zip"
    private const val PACKAGE = "com.yourname.assistant"
    private const val EXPECTED_APK_SHA256 = ""
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun checkAndInstall(context: Context, status: (String) -> Unit) {
        val app = context.applicationContext
        executor.execute {
            var archive: File? = null
            var apk: File? = null
            try {
                main.post { status("Checking the latest successful GitHub build…") }
                archive = File(app.cacheDir, "ultron-build.zip")
                val connection = URL(ARTIFACT_URL).openConnection() as HttpURLConnection
                connection.connectTimeout = 20000
                connection.readTimeout = 90000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "ULTRON-Android-Updater")
                try {
                    if (connection.responseCode !in 200..299) error("Build download returned HTTP ${connection.responseCode}")
                    connection.inputStream.use { input -> FileOutputStream(archive).use { output -> input.copyTo(output) } }
                } finally { connection.disconnect() }
                if (archive.length() < 100_000) error("Downloaded build archive is incomplete")

                main.post { status("Extracting APK…") }
                apk = File(app.cacheDir, "ultron-update.apk")
                var extracted = false
                ZipInputStream(archive.inputStream().buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory && entry.name.substringAfterLast('/').equals("app-debug.apk", true)) {
                            FileOutputStream(apk).use { output -> zip.copyTo(output) }
                            extracted = true
                            break
                        }
                        zip.closeEntry()
                    }
                }
                if (!extracted || apk.length() < 100_000) error("APK was not found in the latest build")

                main.post { status("Verifying APK SHA-256…") }
                val actualSha256 = sha256(apk)
                if (EXPECTED_APK_SHA256.isNotBlank() &&
                    !actualSha256.equals(EXPECTED_APK_SHA256, ignoreCase = true)
                ) {
                    error("APK SHA-256 mismatch. Installation cancelled.")
                }

                val candidate = if (Build.VERSION.SDK_INT >= 33) {
                    app.packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    app.packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_ACTIVITIES)
                } ?: error("Downloaded file is not a valid Android APK")
                if (candidate.packageName != PACKAGE) error("Package identity mismatch; installation cancelled")
                val installed = app.packageManager.getPackageInfo(PACKAGE, 0)
                val candidateVersion = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode else @Suppress("DEPRECATION") candidate.versionCode.toLong()
                val installedVersion = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else @Suppress("DEPRECATION") installed.versionCode.toLong()
                if (candidateVersion <= installedVersion) error("No newer build is available")
                main.post { status("Requesting root installation… Android will verify the APK signature.") }

                val path = apk.absolutePath.replace("'", "'\\''")
                val process = ProcessBuilder("su", "-c", "pm install -r '$path'")
                    .redirectErrorStream(true)
                    .start()
                val output = process.inputStream.bufferedReader().use { it.readText() }
                val exit = process.waitFor()
                if (exit != 0 || !output.contains("Success")) {
                    error(output.trim().ifBlank { "Root installer failed (exit code $exit)" })
                }
                main.post { status("Update installed successfully. Reopen ULTRON.") }
            } catch (e: Exception) {
                main.post { status("Update failed: " + (e.message ?: "unknown error")) }
            } finally {
                archive?.delete()
                apk?.delete()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}