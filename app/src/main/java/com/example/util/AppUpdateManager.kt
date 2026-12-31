package com.example.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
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
 * Verification (all must pass, otherwise the file is deleted and nothing
 * is installed):
 *  - apkUrl must be an https github.com release URL of THIS repository
 *    (redirects may only land on GitHub's release-asset hosts);
 *  - version.json must carry apkSha256 (64-hex SHA-256 of the release
 *    APK) for any newer version, and the downloaded file must match it;
 *  - the APK's package name must equal this app's package, its
 *    versionCode must be newer (and equal version.json when known), and
 *    its signing certificate must match the installed app's signer.
 *
 * Release checklist: every release must update version.json with
 * versionCode, versionName, apkUrl, apkSha256 and apkSizeBytes of the
 * exact uploaded Rabta.apk, or the update will be refused.
 *
 * IMPORTANT: this whole section (and REQUEST_INSTALL_PACKAGES) must be
 * removed before Play Store submission; Play delivers updates itself.
 */
object AppUpdateManager {

    const val VERSION_JSON_URL =
        "https://raw.githubusercontent.com/ta0367035-dotcom/Rabty-/main/version.json"

    private const val TRUSTED_REPO_PATH_PREFIX = "/ta0367035-dotcom/Rabty-/releases/"
    private val TRUSTED_REDIRECT_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )
    private val SHA256_HEX = Regex("^[a-fA-F0-9]{64}$")

    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String,
        val isNewer: Boolean,
        /** Expected SHA-256 (hex) of the APK, from version.json. */
        val apkSha256: String = "",
        /** Expected APK size in bytes from version.json, 0 = unknown. */
        val apkSizeBytes: Long = 0L
    )

    sealed class CheckResult {
        data class Found(val info: UpdateInfo) : CheckResult()
        data class Failed(val message: String) : CheckResult()
    }

    /**
     * Last successfully checked update. The existing UI calls
     * downloadApk(context, apkUrl) with only the URL, so the expected
     * hash/version from the check are remembered here and enforced during
     * that download. A download without a prior check is refused.
     */
    @Volatile
    private var lastCheckedInfo: UpdateInfo? = null

    /** Only this repository's GitHub release APKs may ever be downloaded. */
    fun isTrustedApkUrl(apkUrl: String): Boolean {
        val url = runCatching { URL(apkUrl) }.getOrNull() ?: return false
        return url.protocol == "https" &&
            url.host == "github.com" &&
            url.path.startsWith(TRUSTED_REPO_PATH_PREFIX) &&
            url.path.endsWith(".apk")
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
            val apkSha256 = json.optString("apkSha256", json.optString("sha256", "")).trim()
            val apkSizeBytes = json.optLong("apkSizeBytes", json.optLong("sizeBytes", 0L))
            if (code <= 0 || apkUrl.isBlank()) {
                return@withContext CheckResult.Failed("Update maloomat adhoori hai")
            }
            if (!isTrustedApkUrl(apkUrl)) {
                return@withContext CheckResult.Failed(
                    "Update ka link bharosay wala nahi hai, download roka gaya"
                )
            }
            val isNewer = code > BuildConfig.VERSION_CODE
            if (isNewer && !SHA256_HEX.matches(apkSha256)) {
                // No expected hash = no way to prove the APK is the one
                // that was published. Refuse instead of trusting the URL.
                return@withContext CheckResult.Failed(
                    "Update ki tasdeeq (hash) maloomat nahi mili, is liye update roka gaya"
                )
            }
            val info = UpdateInfo(
                versionCode = code,
                versionName = name,
                apkUrl = apkUrl,
                notes = notes,
                isNewer = isNewer,
                apkSha256 = apkSha256.lowercase(),
                apkSizeBytes = apkSizeBytes
            )
            lastCheckedInfo = info
            CheckResult.Found(info)
        } catch (e: Exception) {
            CheckResult.Failed(e.message ?: "Internet check karein")
        }
    }

    /** Downloads and verifies the APK described by [info]. */
    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit = {}
    ): File? = downloadAndVerify(context, info, onProgress)

    /**
     * Downloads the APK into cache/updates and returns the file, or null
     * on any failure. Kept for the existing UI: the URL must match the
     * last checked update so its expected hash/version are enforced.
     */
    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit = {}
    ): File? {
        val info = lastCheckedInfo
        if (info == null || info.apkUrl != apkUrl || !info.isNewer) {
            return null
        }
        return downloadAndVerify(context, info, onProgress)
    }

    private suspend fun downloadAndVerify(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "Rabta.apk")
        try {
            if (!isTrustedApkUrl(info.apkUrl)) return@withContext null
            if (!SHA256_HEX.matches(info.apkSha256)) return@withContext null
            if (out.exists()) out.delete()
            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) return@withContext null
            // After redirects the file must still come from GitHub.
            val finalHost = conn.url?.host?.lowercase().orEmpty()
            if (finalHost !in TRUSTED_REDIRECT_HOSTS) {
                conn.disconnect()
                return@withContext null
            }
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
            if (!verifyDownloadedApk(context, out, info)) {
                out.delete()
                return@withContext null
            }
            out
        } catch (e: Exception) {
            runCatching { out.delete() }
            null
        }
    }

    /**
     * Full verification of a downloaded APK: real zip, expected size and
     * SHA-256, same package as this app, newer versionCode matching
     * version.json, and the same signing certificate as the installed app.
     */
    fun verifyDownloadedApk(context: Context, apk: File, info: UpdateInfo): Boolean {
        return try {
            if (!apk.exists() || apk.length() < 1_000_000L) return false
            val head = ByteArray(2)
            apk.inputStream().use { it.read(head) }
            if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) return false
            if (info.apkSizeBytes > 0 && apk.length() != info.apkSizeBytes) return false
            if (!SHA256_HEX.matches(info.apkSha256)) return false
            val actualHash = sha256Hex(apk)
            if (!MessageDigest.isEqual(
                    actualHash.toByteArray(Charsets.US_ASCII),
                    info.apkSha256.lowercase().toByteArray(Charsets.US_ASCII)
                )
            ) return false

            val archiveInfo = packageArchiveInfo(context, apk) ?: return false
            if (archiveInfo.packageName != context.packageName) return false
            val archiveVersion = longVersionCode(archiveInfo)
            if (archiveVersion <= BuildConfig.VERSION_CODE) return false
            if (info.versionCode > 0 && archiveVersion != info.versionCode.toLong()) return false

            val installedSigners = signerCertHashes(
                installedPackageInfo(context) ?: return false
            )
            val archiveSigners = signerCertHashes(archiveInfo)
            installedSigners.isNotEmpty() &&
                archiveSigners.isNotEmpty() &&
                archiveSigners.any { it in installedSigners }
        } catch (e: Exception) {
            false
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

    private fun packageArchiveInfo(context: Context, apk: File): PackageInfo? =
        context.packageManager.getPackageArchiveInfo(apk.absolutePath, signingFlags())

    private fun installedPackageInfo(context: Context): PackageInfo? =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, signingFlags())
        }.getOrNull()

    @Suppress("DEPRECATION")
    private fun longVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signerCertHashes(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners?.toList().orEmpty()
            } else {
                signingInfo.signingCertificateHistory?.toList().orEmpty()
            }
        } else {
            info.signatures?.toList().orEmpty()
        }
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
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

    /**
     * Opens the Android installer for the downloaded APK (installs over
     * the old app). Re-checks package + signer first, so a file swapped
     * after download is still refused.
     */
    fun installApk(context: Context, apk: File) {
        val archiveInfo = packageArchiveInfo(context, apk) ?: return
        if (archiveInfo.packageName != context.packageName) return
        val installedSigners = installedPackageInfo(context)
            ?.let { signerCertHashes(it) }.orEmpty()
        val archiveSigners = signerCertHashes(archiveInfo)
        if (installedSigners.isEmpty() || archiveSigners.none { it in installedSigners }) return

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
