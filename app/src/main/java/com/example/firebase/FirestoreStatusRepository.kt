package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.model.StatusUpdate
import com.example.util.PreparedRabtaMedia
import com.example.util.RabtaMediaBlobStore
import com.example.util.RabtaMediaDescriptor
import java.io.File
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Keep
@IgnoreExtraProperties
data class FirestoreStatusDoc(
    @DocumentId val id: String = "",
    val statusId: String = "",
    val ownerUid: String = "",
    val ownerName: String = "",
    val ownerAvatarUrl: String = "",
    val textContent: String = "",
    val mediaUrl: String? = null,
    val backgroundHex: Long = 0xFF085429,
    val createdAtEpoch: Long = 0L,
    val expiresAtEpoch: Long = 0L,
    // EVERYONE | MY_CONTACTS | NOBODY (owner's status privacy at post time)
    val visibility: String = "MY_CONTACTS",
    // Owner + resolved contact uids allowed to see MY_CONTACTS/NOBODY statuses.
    val audienceUids: List<String> = emptyList(),
    val viewerUids: List<String> = emptyList(),
    val viewerNames: Map<String, String> = emptyMap(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Cloud sync for 24-hour status updates.
 *
 * Before this, statuses were local-only: nobody else ever saw them and the
 * viewers list could never fill. A status doc lives in `statuses/{statusId}`,
 * carries an explicit audience (owner + contact uids resolved through the
 * phone-hash directory), expires 24h after creation (filtered on read and
 * deleted opportunistically by the owner), and records viewers by uid+name
 * so the owner sees a real "Seen by" list.
 */
class FirestoreStatusRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = Firebase.auth
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Authenticated Firebase session required for status sync.")
    }

    /**
     * Statuses visible to [uid]: docs whose audience contains the user
     * (own + MY_CONTACTS posts from people who have the user in contacts)
     * plus EVERYONE posts. Expired docs are filtered out here so a status
     * never shows past 24 hours even if nobody deleted the doc yet.
     */
    fun observeVisibleStatuses(uid: String): Flow<List<StatusUpdate>> = flow {
        val audienceQuery = db.collection(COLLECTION_STATUSES)
            .whereArrayContains("audienceUids", uid)
        val everyoneQuery = db.collection(COLLECTION_STATUSES)
            .whereEqualTo("visibility", "EVERYONE")
        emitAll(
            combine(
                audienceQuery.snapshots().map { it.documents },
                everyoneQuery.snapshots().map { it.documents }
            ) { audienceDocs, everyoneDocs ->
                val now = System.currentTimeMillis()
                (audienceDocs + everyoneDocs)
                    .distinctBy { it.id }
                    .mapNotNull { doc ->
                        doc.toObject(
                            FirestoreStatusDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )?.toStatusModel(currentUid = uid)
                    }
                    .filter { it.createdAtEpoch + STATUS_TTL_MILLIS > now }
                    .sortedByDescending { it.createdAtEpoch }
            }.catch { error ->
                if (error is CancellationException) throw error
                val exceptionToLog = error as? Exception
                if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, COLLECTION_STATUSES, auth)
                }
                throw error
            }
        )
    }

    suspend fun postStatus(
        status: StatusUpdate,
        visibility: String,
        audienceUids: List<String>
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cleanId = FirestoreChatRepository.sanitizeFirestoreDocId(status.id)
        val audience = (audienceUids + uid)
            .map { FirestoreChatRepository.sanitizeFirestoreDocId(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(200)
        // A local content:// photo uri is meaningless (and private) on other
        // phones. Photo/video status media must be uploaded as chunks first
        // (uploadStatusMedia) and travel as a rabta-media:// descriptor.
        // Fail loudly instead of silently stripping the media, so the user
        // never believes a photo status was posted when only text went out.
        val rawMedia = status.mediaUrl?.takeIf { it.isNotBlank() }
        if (rawMedia != null &&
            !RabtaMediaDescriptor.isDescriptor(rawMedia) &&
            !rawMedia.startsWith("http://") &&
            !rawMedia.startsWith("https://")
        ) {
            return Result.failure(
                IllegalStateException(
                    "Status photo/video was not uploaded yet, so it cannot be posted. " +
                        "Please attach it again."
                )
            )
        }
        val publishableMedia = rawMedia
        val publishableAvatar = status.userAvatar
            .takeIf { it.startsWith("http://") || it.startsWith("https://") }
            .orEmpty()
        val payload = mapOf<String, Any?>(
            "statusId" to cleanId,
            "ownerUid" to uid,
            "ownerName" to status.userName.trim().ifBlank { "Rabta User" }.take(80),
            "ownerAvatarUrl" to publishableAvatar.take(500),
            "textContent" to status.textContent.take(700),
            "mediaUrl" to publishableMedia?.take(1000),
            "backgroundHex" to status.backgroundHex,
            "createdAtEpoch" to status.createdAtEpoch,
            "expiresAtEpoch" to (status.createdAtEpoch + STATUS_TTL_MILLIS),
            "visibility" to visibility,
            "audienceUids" to audience,
            "viewerUids" to emptyList<String>(),
            "viewerNames" to emptyMap<String, String>(),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }.mapValues { it.value!! }
        val docRef = db.collection(COLLECTION_STATUSES).document(cleanId)
        return try {
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    /** Record that the current user saw [statusId] (owner sees name in viewers). */
    suspend fun markStatusViewedInCloud(statusId: String, viewerName: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val cleanId = FirestoreChatRepository.sanitizeFirestoreDocId(statusId)
        val docRef = db.collection(COLLECTION_STATUSES).document(cleanId)
        return try {
            db.runTransaction { transaction ->
                val snap = transaction.get(docRef)
                if (!snap.exists()) return@runTransaction null
                if (snap.getString("ownerUid") == uid) return@runTransaction null
                @Suppress("UNCHECKED_CAST")
                val viewers = (snap.get("viewerUids") as? List<String>).orEmpty()
                if (uid in viewers) return@runTransaction null
                @Suppress("UNCHECKED_CAST")
                val names = (snap.get("viewerNames") as? Map<String, String>).orEmpty().toMutableMap()
                names[uid] = viewerName.trim().ifBlank { "Rabta User" }.take(80)
                transaction.update(
                    docRef,
                    mapOf(
                        "viewerUids" to (viewers + uid).distinct().take(500),
                        "viewerNames" to names,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                null
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    fun currentUid(): String? = auth.currentUser?.uid

    /**
     * Uploads status photo/video as encrypted Firestore chunks for
     * [audienceUids] with the owner's [visibility] scope. Returns the
     * rabta-media:// descriptor to post as the status mediaUrl. Video
     * duration (max 60s) and size limits are enforced while preparing.
     */
    suspend fun uploadStatusMedia(
        prepared: PreparedRabtaMedia,
        visibility: String,
        audienceUids: List<String>,
        expiresAtEpoch: Long,
        onProgress: (sentChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): Result<String> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in first to post a status."))
        return RabtaMediaBlobStore.upload(
            db = db,
            ownerUid = uid,
            audienceUids = audienceUids,
            visibility = visibility,
            prepared = prepared,
            expiresAtEpoch = expiresAtEpoch,
            onProgress = onProgress
        )
    }

    /** Downloads + decrypts status media into the local cache; returns the file. */
    suspend fun downloadStatusMedia(
        context: Context,
        descriptorString: String,
        onProgress: (gotChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): Result<File> = RabtaMediaBlobStore.downloadToCache(context, db, descriptorString, onProgress)

    /** True when the status document really exists on the server. */
    suspend fun statusExistsInCloud(statusId: String): Boolean {
        if (auth.currentUser == null) return false
        val cleanId = FirestoreChatRepository.sanitizeFirestoreDocId(statusId)
        return runCatching {
            db.collection(COLLECTION_STATUSES).document(cleanId).get().await().exists()
        }.getOrDefault(false)
    }

    /**
     * Deletes the status document AND its media chunks, so a deleted
     * status disappears from other phones too instead of living on there
     * until the 24-hour expiry.
     */
    suspend fun deleteStatusInCloud(statusId: String): Result<Unit> {
        if (auth.currentUser == null) return Result.success(Unit)
        val cleanId = FirestoreChatRepository.sanitizeFirestoreDocId(statusId)
        val docRef = db.collection(COLLECTION_STATUSES).document(cleanId)
        return try {
            val mediaDescriptor = runCatching {
                docRef.get().await().getString("mediaUrl")
            }.getOrNull()
            docRef.delete().await()
            // Best-effort chunk cleanup; the status doc is already gone, so
            // nobody can discover the descriptor any more.
            RabtaMediaBlobStore.delete(db, mediaDescriptor)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path, auth)
            Result.failure(e)
        }
    }

    private fun FirestoreStatusDoc.toStatusModel(currentUid: String): StatusUpdate {
        val effectiveId = statusId.ifBlank { id }
        val viewerNameList = viewerUids.mapNotNull { viewerNames[it]?.takeIf { n -> n.isNotBlank() } }
        return StatusUpdate(
            id = effectiveId,
            userId = ownerUid,
            userName = ownerName.ifBlank { "Rabta User" },
            userAvatar = ownerAvatarUrl,
            textContent = textContent,
            mediaUrl = mediaUrl,
            timestamp = if (createdAtEpoch > 0L) {
                SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(createdAtEpoch))
            } else "",
            createdAtEpoch = createdAtEpoch,
            isViewed = ownerUid == currentUid || currentUid in viewerUids,
            viewCount = viewerUids.size,
            viewers = viewerNameList,
            backgroundHex = backgroundHex
        )
    }

    companion object {
        const val COLLECTION_STATUSES = "statuses"
        const val STATUS_TTL_MILLIS = 24L * 60L * 60L * 1000L
    }
}
