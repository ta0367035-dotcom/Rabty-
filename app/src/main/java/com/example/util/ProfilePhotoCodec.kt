package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Profile-photo sharing without paid storage.
 *
 * A picked profile photo is a local content:// URI that only exists on the
 * owner's phone, so publishing that string in the Firestore directory showed
 * other users nothing. Instead the photo is shrunk to a small JPEG thumbnail
 * and published as a data URI inside the directory entry itself (free, no
 * Firebase Storage / billing needed). The receiving phone decodes it back
 * into a local file that the image loader can display.
 *
 * Privacy is decided by the caller: with visibility NOBODY nothing is
 * published at all (and firestore.rules rejects a NOBODY entry that still
 * carries a photo).
 */
object ProfilePhotoCodec {

    /** Hard cap for the published string; firestore.rules allows 40000. */
    const val MAX_PUBLISHED_PHOTO_CHARS = 32_000
    private const val DATA_URI_PREFIX = "data:image/jpeg;base64,"

    fun isDataUri(value: String): Boolean = value.startsWith(DATA_URI_PREFIX)

    /**
     * Returns what may be published in rabta_directory for [photoUri]:
     * a web URL as-is, an already-encoded thumbnail as-is, a local
     * content:// or file:// photo as a small JPEG data URI, or "" when
     * there is nothing publishable (blank, unreadable, or NOBODY).
     */
    fun publishablePhotoUri(context: Context?, photoUri: String, visibility: String): String {
        if (visibility == "NOBODY") return ""
        val clean = photoUri.trim()
        if (clean.isBlank()) return ""
        if (clean.startsWith("https://") || clean.startsWith("http://")) {
            return clean.take(500)
        }
        if (isDataUri(clean)) {
            return if (clean.length <= MAX_PUBLISHED_PHOTO_CHARS) clean else ""
        }
        if (context == null) return ""
        return runCatching { encodeLocalPhoto(context, Uri.parse(clean)) }.getOrDefault("")
    }

    private fun encodeLocalPhoto(context: Context, uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return ""
        // Decode bounds first so a huge camera photo never loads full-size.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return ""
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 384) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return ""

        var bitmap = scaleToMax(decoded, 256)
        if (bitmap !== decoded) decoded.recycle()
        // Step quality (then size) down until the data URI fits the cap.
        for (quality in intArrayOf(72, 60, 48, 36)) {
            val encoded = encodeJpeg(bitmap, quality)
            if (encoded.length <= MAX_PUBLISHED_PHOTO_CHARS) {
                bitmap.recycle()
                return encoded
            }
        }
        val smaller = scaleToMax(bitmap, 160)
        if (smaller !== bitmap) bitmap.recycle()
        bitmap = smaller
        val encoded = encodeJpeg(bitmap, 40)
        bitmap.recycle()
        return if (encoded.length <= MAX_PUBLISHED_PHOTO_CHARS) encoded else ""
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

    private fun encodeJpeg(bitmap: Bitmap, quality: Int): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return DATA_URI_PREFIX + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /**
     * Turns a peer's published photo into something the image loader can
     * show: web URLs pass through, a data-URI thumbnail is decoded into
     * filesDir/peer_avatars/<uid>.jpg and its file URI is returned.
     * Returns "" when there is no usable photo.
     */
    fun materializePeerPhoto(context: Context?, peerUid: String, publishedPhoto: String): String {
        val clean = publishedPhoto.trim()
        if (clean.isBlank()) return ""
        if (clean.startsWith("https://") || clean.startsWith("http://")) return clean
        if (!isDataUri(clean) || context == null) return ""
        return runCatching {
            val jpeg = Base64.decode(clean.removePrefix(DATA_URI_PREFIX), Base64.NO_WRAP)
            if (jpeg.isEmpty() || jpeg.size > 64_000) return ""
            val safeUid = peerUid.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(80)
                .ifBlank { "peer" }
            val dir = File(context.filesDir, "peer_avatars").apply { mkdirs() }
            val file = File(dir, "$safeUid.jpg")
            // Only rewrite when the photo actually changed.
            if (!file.exists() || file.length() != jpeg.size.toLong()) {
                file.writeBytes(jpeg)
            }
            Uri.fromFile(file).toString()
        }.getOrDefault("")
    }
}
