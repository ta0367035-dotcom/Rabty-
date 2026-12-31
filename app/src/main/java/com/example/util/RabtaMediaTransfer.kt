package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Real media transfer without Firebase Storage (no billing/card needed).
 *
 * How it works:
 *  1. The picked/recorded file is prepared on this phone (photos are
 *     shrunk to a JPEG, everything else is copied with a hard size cap)
 *     and kept in filesDir/rabta_media/<mediaId>.<ext>.
 *  2. [RabtaMediaBlobStore] encrypts the bytes with a fresh AES-256-GCM
 *     key, splits the ciphertext into base64 chunks and writes them to
 *     Firestore `media_blobs/{mediaId}/chunks/{index}`.
 *  3. Only a small descriptor string travels with the message/status:
 *     `rabta-media://v1/<mediaId>?k=..&m=..&s=..&key=..&iv=..`
 *     For chat messages that descriptor sits inside the already-encrypted
 *     message envelope, so the media key never reaches the server in
 *     readable form and the stored chunks are ciphertext, not the photo.
 *  4. The receiving phone downloads the chunks, decrypts, verifies the
 *     SHA-256 of the plaintext and caches the file locally, so the photo /
 *     video / document / voice note really opens on the other phone.
 *
 * Size limits are deliberate (Firestore free tier, no Storage): they are
 * shown to the user before sending and enforced here, never silently.
 */
object RabtaMediaLimits {
    const val MAX_VOICE_BYTES = 2L * 1024 * 1024          // ~5 min AAC voice note
    const val MAX_VOICE_SECONDS = 300
    const val MAX_PHOTO_BYTES = 1_500_000L                // after JPEG shrink
    const val MAX_VIDEO_BYTES = 8L * 1024 * 1024
    const val MAX_DOCUMENT_BYTES = 5L * 1024 * 1024
    const val MAX_STATUS_VIDEO_SECONDS = 60               // WhatsApp-style 1 minute
    const val MAX_CHAT_VIDEO_SECONDS = 600

    /** Plaintext bytes per Firestore chunk doc (base64 stays < 1 MiB doc cap). */
    const val CHUNK_BYTES = 600_000

    fun limitLabel(kind: String): String = when (kind) {
        "VOICE" -> "Voice notes can be up to 5 minutes (${formatBytes(MAX_VOICE_BYTES)})."
        "IMAGE" -> "Photos are shrunk to at most ${formatBytes(MAX_PHOTO_BYTES)} before sending."
        "VIDEO" -> "Videos can be up to ${formatBytes(MAX_VIDEO_BYTES)}."
        "DOCUMENT" -> "Documents can be up to ${formatBytes(MAX_DOCUMENT_BYTES)}."
        else -> "Files can be up to ${formatBytes(MAX_DOCUMENT_BYTES)}."
    }

    fun maxBytesFor(kind: String): Long = when (kind) {
        "VOICE" -> MAX_VOICE_BYTES
        "IMAGE" -> MAX_PHOTO_BYTES
        "VIDEO" -> MAX_VIDEO_BYTES
        else -> MAX_DOCUMENT_BYTES
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }

    fun formatDuration(totalSeconds: Int): String {
        val s = maxOf(0, totalSeconds)
        return if (s >= 3600) {
            String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
        } else {
            String.format(Locale.US, "%d:%02d", s / 60, s % 60)
        }
    }
}

data class RabtaMediaDescriptor(
    val mediaId: String,
    val kind: String,
    val mimeType: String,
    val sizeBytes: Long,
    val fileName: String,
    val chunkCount: Int,
    val sha256Hex: String,
    val keyBase64Url: String,
    val ivBase64Url: String,
    val durationSeconds: Int = 0
) {
    fun encode(): String {
        val uri = Uri.Builder()
            .scheme("rabta-media")
            .authority("v1")
            .appendPath(mediaId)
            .appendQueryParameter("k", kind)
            .appendQueryParameter("m", mimeType)
            .appendQueryParameter("s", sizeBytes.toString())
            .appendQueryParameter("n", fileName.take(30))
            .appendQueryParameter("c", chunkCount.toString())
            .appendQueryParameter("h", sha256Hex)
            .appendQueryParameter("key", keyBase64Url)
            .appendQueryParameter("iv", ivBase64Url)
            .appendQueryParameter("d", durationSeconds.toString())
            .build()
        return uri.toString()
    }

    companion object {
        fun isDescriptor(value: String?): Boolean =
            value != null && value.startsWith("rabta-media://v1/")

        fun parse(value: String?): RabtaMediaDescriptor? {
            if (!isDescriptor(value)) return null
            return runCatching {
                val uri = Uri.parse(value)
                val mediaId = uri.pathSegments.lastOrNull()?.takeIf { it.isNotBlank() }
                    ?: return null
                RabtaMediaDescriptor(
                    mediaId = mediaId,
                    kind = uri.getQueryParameter("k") ?: "DOCUMENT",
                    mimeType = uri.getQueryParameter("m") ?: "application/octet-stream",
                    sizeBytes = uri.getQueryParameter("s")?.toLongOrNull() ?: 0L,
                    fileName = uri.getQueryParameter("n") ?: "file",
                    chunkCount = uri.getQueryParameter("c")?.toIntOrNull() ?: 0,
                    sha256Hex = uri.getQueryParameter("h") ?: "",
                    keyBase64Url = uri.getQueryParameter("key") ?: "",
                    ivBase64Url = uri.getQueryParameter("iv") ?: "",
                    durationSeconds = uri.getQueryParameter("d")?.toIntOrNull() ?: 0
                )
            }.getOrNull()
        }
    }
}

/** A media file prepared on this phone, ready to upload as chunks. */
data class PreparedRabtaMedia(
    val mediaId: String,
    val kind: String,
    val mimeType: String,
    val fileName: String,
    val file: File,
    val durationSeconds: Int = 0
) {
    val sizeBytes: Long get() = file.length()
}

object RabtaMediaTransfer {

    fun newMediaId(): String =
        "media_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

    fun mediaDir(context: Context): File =
        File(context.filesDir, "rabta_media").apply { mkdirs() }

    fun extensionFor(mimeType: String, fileName: String): String {
        val fromName = fileName.substringAfterLast('.', "")
            .lowercase(Locale.US)
            .filter { it.isLetterOrDigit() }
            .take(5)
        if (fromName.isNotBlank()) return fromName
        return when (mimeType.lowercase(Locale.US)) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "video/mp4" -> "mp4"
            "video/3gpp" -> "3gp"
            "video/quicktime" -> "mov"
            "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
            "audio/mpeg" -> "mp3"
            "audio/ogg" -> "ogg"
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            else -> "bin"
        }
    }

    fun cacheFile(context: Context, descriptor: RabtaMediaDescriptor): File =
        File(mediaDir(context), "${descriptor.mediaId}.${extensionFor(descriptor.mimeType, descriptor.fileName)}")

    /** Local plaintext copy if this phone already has the media. */
    fun cachedFile(context: Context, descriptor: RabtaMediaDescriptor): File? {
        val file = cacheFile(context, descriptor)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun sha256Hex(file: File): String {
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

    // --- Encryption (AES-256-GCM; key travels only inside the descriptor) ---

    class EncryptedMedia(
        val cipherBytes: ByteArray,
        val keyBase64Url: String,
        val ivBase64Url: String,
        val sha256Hex: String
    )

    fun encrypt(plainBytes: ByteArray): EncryptedMedia {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return EncryptedMedia(
            cipherBytes = cipher.doFinal(plainBytes),
            keyBase64Url = Base64.encodeToString(key, Base64.URL_SAFE or Base64.NO_WRAP),
            ivBase64Url = Base64.encodeToString(iv, Base64.URL_SAFE or Base64.NO_WRAP),
            sha256Hex = sha256Hex(plainBytes)
        )
    }

    fun decrypt(cipherBytes: ByteArray, descriptor: RabtaMediaDescriptor): ByteArray {
        val key = Base64.decode(descriptor.keyBase64Url, Base64.URL_SAFE)
        val iv = Base64.decode(descriptor.ivBase64Url, Base64.URL_SAFE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(cipherBytes)
        require(descriptor.sha256Hex.isBlank() || sha256Hex(plain) == descriptor.sha256Hex) {
            "Downloaded media is damaged (checksum mismatch). Please try again."
        }
        return plain
    }

    // --- Preparing picked / recorded media (call on an IO dispatcher) ---

    /**
     * Shrinks a picked photo to a JPEG of at most [RabtaMediaLimits.MAX_PHOTO_BYTES]
     * (max side 1280px) so it can travel as Firestore chunks. Throws
     * [IllegalStateException] with a user-facing message when unreadable.
     */
    fun preparePhoto(context: Context, uri: Uri): PreparedRabtaMedia {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Could not read that photo. Please pick it again.")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalStateException("That file is not a readable photo.")
        }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1280) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: throw IllegalStateException("That file is not a readable photo.")

        var bitmap = scaleToMax(decoded, 1280)
        if (bitmap !== decoded) decoded.recycle()
        var jpeg: ByteArray? = null
        for (quality in intArrayOf(82, 72, 62, 52, 42)) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= RabtaMediaLimits.MAX_PHOTO_BYTES) {
                jpeg = out.toByteArray()
                break
            }
            jpeg = out.toByteArray()
        }
        if (jpeg == null || jpeg.size > RabtaMediaLimits.MAX_PHOTO_BYTES) {
            val smaller = scaleToMax(bitmap, 800)
            if (smaller !== bitmap) bitmap.recycle()
            bitmap = smaller
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 45, out)
            jpeg = out.toByteArray()
        }
        bitmap.recycle()
        val finalJpeg = jpeg ?: throw IllegalStateException("Could not prepare that photo.")
        if (finalJpeg.size > RabtaMediaLimits.MAX_PHOTO_BYTES) {
            throw IllegalStateException(
                "Photo is too large even after shrinking. ${RabtaMediaLimits.limitLabel("IMAGE")}"
            )
        }
        val mediaId = newMediaId()
        val file = File(mediaDir(context), "$mediaId.jpg")
        file.writeBytes(finalJpeg)
        return PreparedRabtaMedia(
            mediaId = mediaId,
            kind = "IMAGE",
            mimeType = "image/jpeg",
            fileName = "photo.jpg",
            file = file
        )
    }

    private fun scaleToMax(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            maxOf(1, (bitmap.width * ratio).toInt()),
            maxOf(1, (bitmap.height * ratio).toInt()),
            true
        )
    }

    /** Duration of a picked video in seconds, or -1 when unreadable. */
    fun videoDurationSeconds(context: Context, uri: Uri): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val millis = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: -1L
            if (millis < 0L) -1 else ((millis + 999L) / 1000L).toInt()
        } catch (e: Exception) {
            -1
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Copies a picked video/document into the media cache with a hard size
     * cap. Throws [IllegalStateException] with a clear, user-facing limit
     * message instead of silently sending something the other phone
     * cannot open.
     */
    fun preparePickedFile(
        context: Context,
        uri: Uri,
        kind: String,
        displayName: String,
        maxDurationSeconds: Int = 0
    ): PreparedRabtaMedia {
        val mime = context.contentResolver.getType(uri)
            ?: if (kind == "VIDEO") "video/mp4" else "application/octet-stream"
        var durationSeconds = 0
        if (kind == "VIDEO") {
            durationSeconds = videoDurationSeconds(context, uri)
            if (durationSeconds < 0) {
                throw IllegalStateException("Could not read that video. Please pick another one.")
            }
            if (maxDurationSeconds > 0 && durationSeconds > maxDurationSeconds) {
                throw IllegalStateException(
                    "Video is ${RabtaMediaLimits.formatDuration(durationSeconds)} long. " +
                        "Only videos up to ${RabtaMediaLimits.formatDuration(maxDurationSeconds)} can be sent here."
                )
            }
        }
        val maxBytes = RabtaMediaLimits.maxBytesFor(kind)
        val mediaId = newMediaId()
        val safeName = displayName.ifBlank {
            if (kind == "VIDEO") "video.${extensionFor(mime, "")}" else "document.${extensionFor(mime, "")}"
        }
        val file = File(mediaDir(context), "$mediaId.${extensionFor(mime, safeName)}")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not read that file. Please pick it again.")
        var total = 0L
        try {
            input.use { stream ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            throw IllegalStateException(
                                "File is too large (${RabtaMediaLimits.formatBytes(total)}). " +
                                    RabtaMediaLimits.limitLabel(kind)
                            )
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        if (total == 0L) {
            file.delete()
            throw IllegalStateException("That file is empty.")
        }
        return PreparedRabtaMedia(
            mediaId = mediaId,
            kind = kind,
            mimeType = mime,
            fileName = safeName,
            file = file,
            durationSeconds = durationSeconds
        )
    }

    /** Moves a finished voice-note recording into the media cache. */
    fun prepareVoiceNote(context: Context, recordedFile: File, durationSeconds: Int): PreparedRabtaMedia {
        if (!recordedFile.exists() || recordedFile.length() == 0L) {
            throw IllegalStateException("Voice note was empty. Please record again.")
        }
        if (durationSeconds < 1) {
            throw IllegalStateException("Voice note is too short. Hold and speak a little longer.")
        }
        if (recordedFile.length() > RabtaMediaLimits.MAX_VOICE_BYTES) {
            throw IllegalStateException(
                "Voice note is too large. ${RabtaMediaLimits.limitLabel("VOICE")}"
            )
        }
        val mediaId = newMediaId()
        val file = File(mediaDir(context), "$mediaId.m4a")
        recordedFile.copyTo(file, overwrite = true)
        recordedFile.delete()
        return PreparedRabtaMedia(
            mediaId = mediaId,
            kind = "VOICE",
            mimeType = "audio/mp4",
            fileName = "voice-note.m4a",
            file = file,
            durationSeconds = durationSeconds
        )
    }

    /** Opens a downloaded media file in the phone's viewer/player app. */
    fun openMediaFile(context: Context, file: File, mimeType: String): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
