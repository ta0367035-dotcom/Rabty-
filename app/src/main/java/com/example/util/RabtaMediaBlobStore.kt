package com.example.util

import android.content.Context
import android.util.Base64
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * Firestore chunk storage for Rabta media (no Firebase Storage / billing).
 *
 * Layout:
 *   media_blobs/{mediaId}                  meta: ownerUid, audienceUids,
 *                                          visibility, kind, mime, size,
 *                                          chunkCount, createdAt, expiresAtEpoch
 *   media_blobs/{mediaId}/chunks/{0000..}  index, data (base64 ciphertext),
 *                                          ownerUid, audienceUids, visibility
 *
 * Chunks are AES-256-GCM ciphertext (see [RabtaMediaTransfer]); the key
 * only exists inside the descriptor that travels with the message/status.
 *
 * firestore.rules must allow this layout (owner creates/deletes, audience
 * or EVERYONE reads). Without those rules every upload/download fails and
 * the UI shows the error instead of pretending the media was sent.
 */
object RabtaMediaBlobStore {

    const val COLLECTION_MEDIA_BLOBS = "media_blobs"
    const val COLLECTION_CHUNKS = "chunks"

    /**
     * Encrypts and uploads [prepared] for [audienceUids] (chat participants
     * or status audience; must include the owner). [visibility] is
     * "PARTICIPANTS" for chat media or the status scope
     * (EVERYONE / MY_CONTACTS / NOBODY). Returns the descriptor string to
     * store as the message/status mediaUrl.
     */
    suspend fun upload(
        db: FirebaseFirestore,
        ownerUid: String,
        audienceUids: List<String>,
        visibility: String,
        prepared: PreparedRabtaMedia,
        expiresAtEpoch: Long = 0L,
        onProgress: (sentChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): Result<String> {
        val audience = (audienceUids + ownerUid)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(200)
        if (ownerUid.isBlank() || audience.size < 1) {
            return Result.failure(IllegalStateException("Sign in first to send media."))
        }
        return try {
            val plainBytes = prepared.file.readBytes()
            if (plainBytes.isEmpty()) {
                return Result.failure(IllegalStateException("That file is empty."))
            }
            val encrypted = RabtaMediaTransfer.encrypt(plainBytes)
            val chunks = mutableListOf<ByteArray>()
            var offset = 0
            while (offset < encrypted.cipherBytes.size) {
                val end = minOf(offset + RabtaMediaLimits.CHUNK_BYTES, encrypted.cipherBytes.size)
                chunks.add(encrypted.cipherBytes.copyOfRange(offset, end))
                offset = end
            }
            val blobRef = db.collection(COLLECTION_MEDIA_BLOBS).document(prepared.mediaId)
            chunks.forEachIndexed { index, chunkBytes ->
                blobRef.collection(COLLECTION_CHUNKS)
                    .document(index.toString().padStart(4, '0'))
                    .set(
                        mapOf(
                            "index" to index,
                            "data" to Base64.encodeToString(chunkBytes, Base64.NO_WRAP),
                            "ownerUid" to ownerUid,
                            "audienceUids" to audience,
                            "visibility" to visibility,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                onProgress(index + 1, chunks.size)
            }
            blobRef.set(
                mapOf<String, Any?>(
                    "mediaId" to prepared.mediaId,
                    "ownerUid" to ownerUid,
                    "audienceUids" to audience,
                    "visibility" to visibility,
                    "kind" to prepared.kind,
                    "mimeType" to prepared.mimeType.take(128),
                    "sizeBytes" to plainBytes.size.toLong(),
                    "chunkCount" to chunks.size,
                    "durationSeconds" to prepared.durationSeconds,
                    "expiresAtEpoch" to expiresAtEpoch,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }.mapValues { it.value!! }
            ).await()
            val descriptor = RabtaMediaDescriptor(
                mediaId = prepared.mediaId,
                kind = prepared.kind,
                mimeType = prepared.mimeType,
                sizeBytes = plainBytes.size.toLong(),
                fileName = prepared.fileName,
                chunkCount = chunks.size,
                sha256Hex = encrypted.sha256Hex,
                keyBase64Url = encrypted.keyBase64Url,
                ivBase64Url = encrypted.ivBase64Url,
                durationSeconds = prepared.durationSeconds
            )
            Result.success(descriptor.encode())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Media upload failed: ${e.localizedMessage ?: "check internet and try again."}"
                )
            )
        }
    }

    /**
     * Downloads, decrypts and caches the media behind [descriptorString].
     * Returns the local file, or a failure with a user-facing reason
     * (deleted, expired, no permission, damaged, offline...).
     */
    suspend fun downloadToCache(
        context: Context,
        db: FirebaseFirestore,
        descriptorString: String,
        onProgress: (gotChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): Result<File> {
        val descriptor = RabtaMediaDescriptor.parse(descriptorString)
            ?: return Result.failure(IllegalStateException("This media link is not valid."))
        RabtaMediaTransfer.cachedFile(context, descriptor)?.let { cached ->
            if (descriptor.sha256Hex.isBlank() ||
                RabtaMediaTransfer.sha256Hex(cached) == descriptor.sha256Hex
            ) {
                return Result.success(cached)
            }
            cached.delete()
        }
        if (descriptor.chunkCount <= 0) {
            return Result.failure(IllegalStateException("This media has no data on the server."))
        }
        return try {
            val blobRef = db.collection(COLLECTION_MEDIA_BLOBS).document(descriptor.mediaId)
            val meta = blobRef.get().await()
            if (!meta.exists()) {
                return Result.failure(
                    IllegalStateException("This media was deleted or has expired.")
                )
            }
            val cipherOut = java.io.ByteArrayOutputStream()
            for (index in 0 until descriptor.chunkCount) {
                val chunkDoc = blobRef.collection(COLLECTION_CHUNKS)
                    .document(index.toString().padStart(4, '0'))
                    .get().await()
                val data = chunkDoc.getString("data")
                    ?: return Result.failure(
                        IllegalStateException("This media was deleted or has expired.")
                    )
                cipherOut.write(Base64.decode(data, Base64.NO_WRAP))
                onProgress(index + 1, descriptor.chunkCount)
            }
            val plain = RabtaMediaTransfer.decrypt(cipherOut.toByteArray(), descriptor)
            val file = RabtaMediaTransfer.cacheFile(context, descriptor)
            file.writeBytes(plain)
            Result.success(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "Media download failed. Check internet and try again."
                )
            )
        }
    }

    /**
     * Deletes the meta doc and every chunk (owner only, enforced by rules).
     * Used when a status is deleted so it disappears from other phones too,
     * not just from the owner's list.
     */
    suspend fun delete(db: FirebaseFirestore, descriptorString: String?): Result<Unit> {
        val descriptor = RabtaMediaDescriptor.parse(descriptorString)
            ?: return Result.success(Unit)
        return try {
            val blobRef = db.collection(COLLECTION_MEDIA_BLOBS).document(descriptor.mediaId)
            val chunkDocs = blobRef.collection(COLLECTION_CHUNKS).get().await()
            for (doc in chunkDocs.documents) {
                doc.reference.delete().await()
            }
            blobRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
