package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * In-app update for Rabta (testing phase, like My Work Tracking).
 *
 * The app polls a small version.json hosted in the GitHub repository and,
 * when a newer versionCode is published there, downloads Rabta.apk from the
 * matching GitHub Release and hands it to the Android installer. The user
 * never has to download an APK by hand.
 *
 * IMPORTANT: this whole section (and REQUEST_INSTALL_PACKAGES) must be
 * removed before Play Store submission; Play delivers updates itself.
 */
object AppUpdateManager {

    const val VERSION_JSON_URL =
        "https://raw.githubusercontent.com/ta0367035-dotcom/Rabty-/main/version.json"

    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String,
        val isNewer: Boolean
    )

    sealed class CheckResult {
        data class Found(val info: UpdateInfo) : CheckResult()
        data class Failed(val message: String) : CheckResult()
    }

    suspend fun checkForUpdate(): CheckResult = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(VERSION_JSON_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode !in 200..299) {
                return@withContext CheckResult.Failed("Server jawab nahi de raha (${conn.responseCode})")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            val code = json.optInt("versionCode", 0)
            val name = json.optString("versionName", "")
            val apkUrl = json.optString("apkUrl", "")
            val notes = json.optString("notes", "")
            if (code <= 0 || apkUrl.isBlank()) {
                return@withContext CheckResult.Failed("Update maloomat adhoori hai")
            }
            CheckResult.Found(
                UpdateInfo(
                    versionCode = code,
                    versionName = name,
                    apkUrl = apkUrl,
                    notes = notes,
                    isNewer = code > BuildConfig.VERSION_CODE
                )
            )
        } catch (e: Exception) {
            CheckResult.Failed(e.message ?: "Internet check karein")
        }
    }

    /** Downloads the APK into cache/updates and returns the file, or null on failure. */
    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit = {}
    ): File? = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val out = File(dir, "Rabta.apk")
            if (out.exists()) out.delete()
            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) onProgress(((done * 100) / total).toInt())
                    }
                }
            }
            // A real APK is a zip starting with PK and well over 1 MB.
            if (out.length() < 1_000_000L) return@withContext null
            val head = ByteArray(2)
            out.inputStream().use { it.read(head) }
            if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) return@withContext null
            out
        } catch (e: Exception) {
            null
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun unknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )

    /** Opens the Android installer for the downloaded APK (installs over the old app). */
    fun installApk(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
