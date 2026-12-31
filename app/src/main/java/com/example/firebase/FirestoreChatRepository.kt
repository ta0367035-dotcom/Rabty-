package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.contacts.PhoneNumberHelper
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.ConversationType
import com.example.model.MessageStatus
import com.example.model.MessageType
import com.example.security.DeviceKeyManager
import com.example.security.MessageCipher
import com.example.util.PreparedRabtaMedia
import com.example.util.RabtaMediaBlobStore
import com.example.util.RabtaMediaDescriptor
import java.io.File
import org.json.JSONObject
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Keep
@IgnoreExtraProperties
data class FirestoreChatThread(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val title: String = "",
    val type: String = "DIRECT",
    val participantUids: List<String> = emptyList(),
    val participantNames: Map<String, String> = emptyMap(),
    val lastMessage: String = "",
    val lastMessageTime: String = "",
    val lastMessageEpoch: Long = 0L,
    val createdBy: String = "",
    val disappearingSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreChatMessage(
    @DocumentId val id: String = "",
    val messageId: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val receiverId: String = "",
    val content: String = "",
    val encryptedPayloadJson: String = "",
    val timestampLabel: String = "",
    val clientTimestampEpoch: Long = 0L,
    val type: String = "TEXT",
    val deliveryStatus: String = "SENT",
    val mediaUrl: String? = null,
    val voiceDurationSeconds: Int = 0,
    val reaction: String? = null,
    val replyToMessageId: String? = null,
    val replyToSnippet: String? = null,
    val expiresAtEpoch: Long? = null,
    val editedAtEpoch: Long? = null,
    val mediaMimeType: String? = null,
    val mediaSizeBytes: Long = 0L,
    val participantUids: List<String> = emptyList(),
    val deliveredByUids: List<String> = emptyList(),
    val readByUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/** Public profile bits a peer published in the phone-hash directory. */
data class PeerDirectoryProfile(
    val uid: String,
    val displayName: String = "",
    val photoUri: String = "",
    val statusBio: String = "",
    val profilePhotoVisibility: String = "EVERYONE",
    val lastSeenVisibility: String = "EVERYONE"
)

class FirestoreChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val deviceKeyManager: DeviceKeyManager? = null
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = Firebase.auth,
        deviceKeyManager = DeviceKeyManager(context)
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Authenticated Firebase session required for chat sync.")
    }

    fun observeUserChats(uid: String): Flow<List<Conversation>> = flow {
        val query = db.collection(COLLECTION_CHATS)
            .whereArrayContains("participantUids", uid)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                FirestoreChatThread::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )?.toConversationModel(currentUid = uid)
                        }
                        .sortedByDescending { it.remoteSyncedAtEpoch }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, COLLECTION_CHATS, auth)
                    }
                    throw error
                }
        )
    }

    fun observeChatMessages(chatId: String, uid: String): Flow<List<ChatMessage>> = flow {
        val sanitizedId = sanitizeFirestoreDocId(chatId)
        val messagesCol = db.collection(COLLECTION_CHATS)
            .document(sanitizedId)
            .collection(COLLECTION_MESSAGES)
        val query = messagesCol.whereArrayContains("participantUids", uid)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                FirestoreChatMessage::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )?.toChatMessageModel(currentUid = uid)
                        }
                        .sortedBy { it.timestampEpoch }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(
                            exceptionToLog,
                            OperationType.LIST,
                            "$COLLECTION_CHATS/$sanitizedId/$COLLECTION_MESSAGES",
                            auth
                        )
                    }
                    throw error
                }
        )
    }

    /**
     * Publishes this device's identity PUBLIC key to public_keys/{uid} so
     * other installs can encrypt messages to this device (see
     * MessageCipher). The private key never leaves the phone. Best-effort:
     * returns false when signed out, when no device key manager is wired
     * (tests), or when the write fails; callers retry on next login/send.
     */
    @Volatile
    private var publishedKeyForUid: Pair<String, String>? = null

    suspend fun publishOwnPublicKey(): Result<Boolean> {
        val uid = auth.currentUser?.uid ?: return Result.success(false)
        val manager = deviceKeyManager ?: return Result.success(false)
        return try {
            val publicKey = manager.publicKeyBase64()
            if (publishedKeyForUid == uid to publicKey) return Result.success(true)
            val docRef = db.collection(COLLECTION_PUBLIC_KEYS).document(uid)
            val existing = docRef.get().await()
            if (existing.exists() && existing.getString("identityPublicKey") == publicKey) {
                publishedKeyForUid = uid to publicKey
                Result.success(true)
            } else {
                docRef.set(
                    mapOf(
                        "uid" to uid,
                        "identityPublicKey" to publicKey,
                        "keyVersion" to MessageCipher.ENVELOPE_VERSION,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                publishedKeyForUid = uid to publicKey
                Result.success(true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Fetches published identity public keys for [uids]. Our own key comes
     * from this device directly (no server round-trip, no trusting the
     * directory for ourselves). Uids with no published/invalid key are
     * simply absent from the result; the caller must not fall back to
     * plaintext for them.
     */
    private suspend fun fetchRecipientPublicKeys(
        uids: List<String>,
        ownUid: String
    ): Map<String, java.security.PublicKey> {
        val keys = mutableMapOf<String, java.security.PublicKey>()
        for (uid in uids.distinct()) {
            if (uid == ownUid) {
                deviceKeyManager?.let { keys[uid] = it.keyPair().public }
                continue
            }
            val encoded = runCatching {
                db.collection(COLLECTION_PUBLIC_KEYS).document(uid).get().await()
                    .getString("identityPublicKey")
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue
            runCatching { com.example.security.CryptoPrimitives.decodePublicKey(encoded) }
                .getOrNull()?.let { keys[uid] = it }
        }
        return keys
    }

    /**
     * Builds the ciphertext envelope for one message. The plaintext payload
     * JSON carries content + reply snippet + media URL, so none of those
     * are stored readable in Firestore. Fails (no plaintext fallback) when
     * any participant has not published a device key yet, e.g. they are
     * still on an old app version; the message stays pending and is
     * retried by the offline flush once their key exists.
     */
    private suspend fun encryptMessageEnvelope(
        chatId: String,
        senderUid: String,
        messageId: String,
        type: MessageType,
        content: String,
        replyToSnippet: String?,
        mediaUrl: String?,
        participantUids: List<String>
    ): Result<String> {
        if (deviceKeyManager == null) {
            return Result.failure(
                IllegalStateException("Device key manager unavailable; refusing to send plaintext.")
            )
        }
        // Make sure our own key is published so peers can reply to us.
        publishOwnPublicKey()
        val recipients = participantUids.distinct().filter { it.isNotBlank() }
        val keys = fetchRecipientPublicKeys(recipients, senderUid)
        val missing = recipients.filter { it !in keys }
        if (missing.isNotEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "Recipient device key not published yet for ${missing.size} participant(s); " +
                        "message kept pending instead of sending readable text."
                )
            )
        }
        val payloadJson = JSONObject()
            .put("content", content.take(10000))
            .apply {
                replyToSnippet?.takeIf { it.isNotBlank() }
                    ?.let { put("replyToSnippet", it.take(500)) }
                mediaUrl?.takeIf { it.isNotBlank() }
                    ?.let { put("mediaUrl", it.take(2000)) }
            }
            .toString()
        val envelope = MessageCipher.encrypt(
            plaintext = payloadJson.toByteArray(Charsets.UTF_8),
            associatedData = MessageCipher.associatedData(
                chatId, senderUid, messageId, type.name
            ),
            recipients = keys
        )
        if (envelope.length > MAX_ENVELOPE_CHARS) {
            return Result.failure(
                IllegalStateException("Encrypted message too large (${envelope.length} chars).")
            )
        }
        return Result.success(envelope)
    }

    suspend fun ensureChatThread(
        chatId: String,
        title: String,
        type: ConversationType,
        participantUids: List<String>,
        participantNames: Map<String, String> = emptyMap(),
        disappearingSeconds: Long = 0L,
        lastMessage: String = "",
        lastMessageTime: String = "",
        lastMessageEpoch: Long = System.currentTimeMillis()
    ): Result<String> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cleanChatId = sanitizeFirestoreDocId(chatId)
        val normalizedParticipants = (participantUids + uid)
            .map { sanitizeFirestoreDocId(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .take(50)

        val docRef = db.collection(COLLECTION_CHATS).document(cleanChatId)
        return try {
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val createPayload = mapOf<String, Any?>(
                    "chatId" to cleanChatId,
                    "title" to title.trim().ifBlank { "Rabta Chat" }.take(120),
                    "type" to if (type == ConversationType.GROUP) "GROUP" else "DIRECT",
                    "participantUids" to normalizedParticipants,
                    "participantNames" to participantNames.filterKeys { it.isNotBlank() },
                    // Thread preview is never stored readable; the
                    // lastMessage parameter is ignored on purpose.
                    "lastMessage" to "",
                    "lastMessageTime" to lastMessageTime.take(64),
                    "lastMessageEpoch" to lastMessageEpoch,
                    "createdBy" to uid,
                    "disappearingSeconds" to maxOf(0L, disappearingSeconds),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }.mapValues { it.value!! }
                docRef.set(createPayload).await()
            }
            Result.success(cleanChatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun sendMessageToCloud(
        message: ChatMessage,
        conversationTitle: String,
        conversationType: ConversationType,
        participantUids: List<String>,
        participantNames: Map<String, String> = emptyMap(),
        disappearingSeconds: Long = 0L
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        // A message whose only participant is me reaches nobody: the other
        // person is not on Rabta (or the group has no other member). Fail
        // honestly so the message stays "sending" with an error/retry,
        // instead of earning a SENT tick for a delivery that never happens.
        val otherParticipants = participantUids
            .map { sanitizeFirestoreDocId(it) }
            .filter { it.isNotBlank() && it != uid }
            .distinct()
        if (otherParticipants.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "This person is not on Rabta yet, so the message cannot be delivered. " +
                        "Invite them by SIM call or Direct SMS."
                )
            )
        }
        // Local content:// / file:// media addresses exist only on this
        // phone; uploading one would show the other phone nothing. Media
        // must be uploaded as chunks first (uploadChatMedia) and travel
        // as a rabta-media:// descriptor.
        val mediaUrl = message.mediaUrl?.takeIf { it.isNotBlank() }
        if (mediaUrl != null &&
            !RabtaMediaDescriptor.isDescriptor(mediaUrl) &&
            !mediaUrl.startsWith("https://") &&
            !mediaUrl.startsWith("http://")
        ) {
            return Result.failure(
                IllegalStateException(
                    "Media was not uploaded yet, so it cannot be sent. Please attach it again."
                )
            )
        }
        val cleanChatId = sanitizeFirestoreDocId(message.chatId)
        val cleanMsgId = sanitizeFirestoreDocId(message.id)
        val normalizedParticipants = (participantUids + uid)
            .map { sanitizeFirestoreDocId(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .take(50)

        val threadRes = ensureChatThread(
            chatId = cleanChatId,
            title = conversationTitle,
            type = conversationType,
            participantUids = normalizedParticipants,
            participantNames = participantNames,
            disappearingSeconds = disappearingSeconds,
            // Never store readable message text on the thread document.
            // Each device derives its chat-list preview from the decrypted
            // message it syncs locally.
            lastMessage = "",
            lastMessageTime = message.timestamp,
            lastMessageEpoch = message.timestampEpoch
        )
        if (threadRes.isFailure) {
            return Result.failure(threadRes.exceptionOrNull() ?: IllegalStateException("Failed to create chat thread."))
        }

        val chatDocRef = db.collection(COLLECTION_CHATS).document(cleanChatId)
        val msgDocRef = chatDocRef.collection(COLLECTION_MESSAGES).document(cleanMsgId)
        return try {
            val threadSnapshot = chatDocRef.get().await()
            @Suppress("UNCHECKED_CAST")
            val remoteParticipants = (threadSnapshot.get("participantUids") as? List<String>)
                ?.filter { it.isNotBlank() }
                ?.takeIf { uid in it }
                ?: normalizedParticipants

            val safeStatus = if (message.status == MessageStatus.SENDING) MessageStatus.SENT else message.status
            val envelope = encryptMessageEnvelope(
                chatId = cleanChatId,
                senderUid = uid,
                messageId = cleanMsgId,
                type = message.type,
                content = message.content,
                replyToSnippet = message.replyToSnippet,
                mediaUrl = message.mediaUrl,
                participantUids = remoteParticipants
            ).getOrElse { return Result.failure(it) }
            val msgPayload = mapOf<String, Any?>(
                "messageId" to cleanMsgId,
                "chatId" to cleanChatId,
                "senderId" to uid,
                "senderName" to message.senderName.trim().ifBlank { "Rabta User" }.take(80),
                "receiverId" to message.receiverId.take(128).takeIf { it.isNotBlank() },
                // Readable text is never uploaded: content stays empty and
                // the ciphertext envelope carries content/snippet/mediaUrl.
                "content" to "",
                "encryptedPayloadJson" to envelope,
                "timestampLabel" to message.timestamp.take(64),
                "clientTimestampEpoch" to message.timestampEpoch,
                "type" to message.type.name,
                "deliveryStatus" to safeStatus.name,
                "voiceDurationSeconds" to maxOf(0, message.voiceDurationSeconds),
                "reaction" to message.reaction?.take(32)?.takeIf { it.isNotBlank() },
                "replyToMessageId" to message.replyToMessageId?.take(128)?.takeIf { it.isNotBlank() },
                "expiresAtEpoch" to message.expiresAtEpoch,
                "editedAtEpoch" to message.editedAtEpoch,
                "mediaMimeType" to message.mediaMimeType?.take(128)?.takeIf { it.isNotBlank() },
                "mediaSizeBytes" to maxOf(0L, message.mediaSizeBytes),
                "participantUids" to remoteParticipants,
                "deliveredByUids" to emptyList<String>(),
                "readByUids" to emptyList<String>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }

            msgDocRef.set(msgPayload).await()

            chatDocRef.update(
                mapOf(
                    "lastMessage" to "",
                    "lastMessageTime" to message.timestamp.take(64),
                    "lastMessageEpoch" to message.timestampEpoch,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Best-effort push outbox for the free FCM worker (see
            // FCM-FREE-SERVER.md). A failed push-job write must never fail
            // the message itself, and no message text goes into the job.
            runCatching {
                enqueuePushJobs(
                    chatId = cleanChatId,
                    messageId = cleanMsgId,
                    senderUid = uid,
                    senderName = message.senderName,
                    conversationType = conversationType,
                    participantUids = remoteParticipants
                )
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgDocRef.path, auth)
            Result.failure(e)
        }
    }

    /**
     * Writes one push_jobs document per other participant for the free
     * FCM sender worker (GitHub Actions cron, see FCM-FREE-SERVER.md).
     * The job carries no message content, only who/where, so the push
     * notification itself can stay generic ("New message"). Job ids are
     * deterministic and existing jobs are not overwritten, so an offline
     * retry of the same message does not create a duplicate push.
     */
    private suspend fun enqueuePushJobs(
        chatId: String,
        messageId: String,
        senderUid: String,
        senderName: String,
        conversationType: ConversationType,
        participantUids: List<String>
    ) {
        val recipients = participantUids.distinct()
            .filter { it.isNotBlank() && it != senderUid }
        for (recipientUid in recipients) {
            val jobId = com.example.contacts.PhoneNumberHelper
                .sha256Hex("$messageId|$recipientUid")
            val jobRef = db.collection(COLLECTION_PUSH_JOBS).document(jobId)
            if (jobRef.get().await().exists()) continue
            jobRef.set(
                mapOf(
                    "senderId" to senderUid,
                    "recipientUid" to recipientUid,
                    "chatId" to chatId,
                    "senderName" to senderName.trim().ifBlank { "Rabta User" }.take(80),
                    "chatType" to if (conversationType == ConversationType.GROUP) "GROUP" else "DIRECT",
                    "status" to "pending",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    /**
     * WhatsApp-style receipt ack from the receiving device.
     * Records this user in deliveredByUids/readByUids and recomputes
     * deliveryStatus: READ only when every other participant has read,
     * DELIVERED only when every other participant has received.
     * A transaction prevents one group member's DELIVERED ack from
     * downgrading another member's READ (blue ticks never go backwards).
     */
    suspend fun updateMessageStatusInCloud(
        chatId: String,
        messageId: String,
        status: MessageStatus
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (status != MessageStatus.DELIVERED && status != MessageStatus.READ) {
            return Result.success(Unit)
        }
        val cleanChatId = sanitizeFirestoreDocId(chatId)
        val cleanMsgId = sanitizeFirestoreDocId(messageId)
        val docRef = db.collection(COLLECTION_CHATS)
            .document(cleanChatId)
            .collection(COLLECTION_MESSAGES)
            .document(cleanMsgId)
        return try {
            db.runTransaction { transaction ->
                val snap = transaction.get(docRef)
                if (!snap.exists()) return@runTransaction null
                val senderId = snap.getString("senderId").orEmpty()
                if (senderId == uid) return@runTransaction null // never ack own message
                @Suppress("UNCHECKED_CAST")
                val participants = (snap.get("participantUids") as? List<String>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val deliveredBy = (snap.get("deliveredByUids") as? List<String>).orEmpty().toMutableSet()
                @Suppress("UNCHECKED_CAST")
                val readBy = (snap.get("readByUids") as? List<String>).orEmpty().toMutableSet()
                deliveredBy.add(uid)
                if (status == MessageStatus.READ) readBy.add(uid)
                val others = participants.filter { it.isNotBlank() && it != senderId }.toSet()
                val computed = when {
                    others.isNotEmpty() && others.all { it in readBy } -> MessageStatus.READ
                    others.isNotEmpty() && others.all { it in deliveredBy } -> MessageStatus.DELIVERED
                    readBy.isNotEmpty() && others.size <= 1 -> MessageStatus.READ
                    deliveredBy.isNotEmpty() && others.size <= 1 -> MessageStatus.DELIVERED
                    else -> MessageStatus.SENT
                }
                val existing = runCatching {
                    MessageStatus.valueOf(snap.getString("deliveryStatus") ?: "SENT")
                }.getOrDefault(MessageStatus.SENT)
                val finalStatus = if (existing.ordinal > computed.ordinal) existing else computed
                transaction.update(
                    docRef,
                    mapOf(
                        "deliveryStatus" to finalStatus.name,
                        "deliveredByUids" to deliveredBy.toList().take(50),
                        "readByUids" to readBy.toList().take(50),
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

    suspend fun updateMessageContentInCloud(
        chatId: String,
        messageId: String,
        newContent: String,
        editedAtEpoch: Long
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val cleanChatId = sanitizeFirestoreDocId(chatId)
        val cleanMsgId = sanitizeFirestoreDocId(messageId)
        val docRef = db.collection(COLLECTION_CHATS)
            .document(cleanChatId)
            .collection(COLLECTION_MESSAGES)
            .document(cleanMsgId)
        return try {
            val snap = docRef.get().await()
            if (!snap.exists()) return Result.success(Unit)
            @Suppress("UNCHECKED_CAST")
            val participants = (snap.get("participantUids") as? List<String>).orEmpty()
            val type = runCatching {
                MessageType.valueOf(snap.getString("type") ?: "TEXT")
            }.getOrDefault(MessageType.TEXT)
            // Preserve snippet/mediaUrl from the old envelope when readable.
            val oldPayload = decryptEnvelopePayload(
                envelopeJson = snap.getString("encryptedPayloadJson").orEmpty(),
                chatId = cleanChatId,
                senderId = snap.getString("senderId").orEmpty(),
                messageId = cleanMsgId,
                type = type,
                currentUid = uid
            )
            val envelope = encryptMessageEnvelope(
                chatId = cleanChatId,
                senderUid = uid,
                messageId = cleanMsgId,
                type = type,
                content = newContent,
                replyToSnippet = oldPayload?.optString("replyToSnippet")?.takeIf { it.isNotBlank() },
                mediaUrl = oldPayload?.optString("mediaUrl")?.takeIf { it.isNotBlank() },
                participantUids = participants.ifEmpty { listOf(uid) }
            ).getOrElse { return Result.failure(it) }
            docRef.update(
                mapOf(
                    "content" to "",
                    "encryptedPayloadJson" to envelope,
                    "editedAtEpoch" to editedAtEpoch,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun updateMessageReactionInCloud(
        chatId: String,
        messageId: String,
        emoji: String?
    ): Result<Unit> {
        if (auth.currentUser == null) return Result.success(Unit)
        val cleanChatId = sanitizeFirestoreDocId(chatId)
        val cleanMsgId = sanitizeFirestoreDocId(messageId)
        val docRef = db.collection(COLLECTION_CHATS)
            .document(cleanChatId)
            .collection(COLLECTION_MESSAGES)
            .document(cleanMsgId)
        return try {
            docRef.update(
                mapOf(
                    "reaction" to emoji.orEmpty().take(32),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    /** Current cloud thread (participants, names, creator), or null. */
    suspend fun getChatThread(chatId: String): FirestoreChatThread? {
        if (auth.currentUser == null) return null
        val cleanChatId = sanitizeFirestoreDocId(chatId)
        return runCatching {
            val snap = db.collection(COLLECTION_CHATS).document(cleanChatId).get().await()
            if (!snap.exists()) null
            else snap.toObject(
                FirestoreChatThread::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        }.getOrNull()
    }

    /**
     * Adds one member to a group thread. Only the group creator may add
     * members - firestore.rules enforces the same, this check just gives a
     * clear error before writing. Returns the new participant list.
     */
    suspend fun addGroupMember(
        chatId: String,
        memberUid: String,
        memberName: String
    ): Result<List<String>> = updateGroupParticipants(chatId) { thread, uid ->
        when {
            thread.type != "GROUP" -> error("This chat is not a group.")
            thread.createdBy != uid -> error("Only the group creator can add members.")
            memberUid.isBlank() || memberUid == uid -> error("Invalid member.")
            memberUid in thread.participantUids -> error("Already a member of this group.")
            thread.participantUids.size >= 50 -> error("Group is full (50 members).")
            else -> (thread.participantUids + memberUid) to
                (thread.participantNames + (memberUid to memberName.ifBlank { "Rabta User" }.take(80)))
        }
    }

    /** Removes one member from a group. Creator-only (rules enforce it too). */
    suspend fun removeGroupMember(
        chatId: String,
        memberUid: String
    ): Result<List<String>> = updateGroupParticipants(chatId) { thread, uid ->
        when {
            thread.type != "GROUP" -> error("This chat is not a group.")
            thread.createdBy != uid -> error("Only the group creator can remove members.")
            memberUid == uid -> error("Use Leave group to remove yourself.")
            memberUid !in thread.participantUids -> error("That person is not in this group.")
            else -> thread.participantUids.filterNot { it == memberUid } to
                (thread.participantNames - memberUid)
        }
    }

    /**
     * Leaves a group: removes only the signed-in user. If they are the last
     * member the thread document is deleted instead (an empty group cannot
     * exist). Returns the remaining participant list (empty when deleted).
     */
    suspend fun leaveGroup(chatId: String): Result<List<String>> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val cleanChatId = sanitizeFirestoreDocId(chatId)
        val docRef = db.collection(COLLECTION_CHATS).document(cleanChatId)
        return try {
            val remaining = db.runTransaction { transaction ->
                val snap = transaction.get(docRef)
                if (!snap.exists()) error("Group not found.")
                val type = snap.getString("type") ?: "DIRECT"
                if (type != "GROUP") error("This chat is not a group.")
                @Suppress("UNCHECKED_CAST")
                val participants = (snap.get("participantUids") as? List<String>).orEmpty()
                if (uid !in participants) error("You are not in this group.")
                val left = participants.filterNot { it == uid }
                if (left.isEmpty()) {
                    transaction.delete(docRef)
                } else {
                    @Suppress("UNCHECKED_CAST")
                    val names = (snap.get("participantNames") as? Map<String, String>).orEmpty()
                    val updates = mutableMapOf<String, Any>(
                        "participantUids" to left,
                        "participantNames" to (names - uid),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (snap.getString("createdBy") == uid) updates["createdBy"] = left.first()
                    transaction.update(docRef, updates)
                }
                left
            }.await()
            Result.success(remaining)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    /** Shared transaction for creator-managed membership changes. */
    private suspend fun updateGroupParticipants(
        chatId: String,
        change: (thread: FirestoreChatThread, uid: String) -> Pair<List<String>, Map<String, String>>
    ): Result<List<String>> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val cleanChatId = sanitizeFirestoreDocId(chatId)
        val docRef = db.collection(COLLECTION_CHATS).document(cleanChatId)
        return try {
            val updated = db.runTransaction { transaction ->
                val snap = transaction.get(docRef)
                if (!snap.exists()) error("Group not found. Send a message in the group first so it syncs.")
                val thread = snap.toObject(
                    FirestoreChatThread::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: error("Group not found.")
                val (participants, names) = change(thread, uid)
                val cleanParticipants = participants.filter { it.isNotBlank() }.distinct().take(50)
                if (cleanParticipants.isEmpty()) error("A group needs at least one member.")
                transaction.update(
                    docRef,
                    mapOf(
                        "participantUids" to cleanParticipants,
                        "participantNames" to names.filterKeys { it in cleanParticipants },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                cleanParticipants
            }.await()
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun lookupPeerUidByPhone(
        phoneNumber: String,
        defaultDialCode: String = "+92"
    ): String? = lookupPeerProfileByPhone(phoneNumber, defaultDialCode)?.uid

    suspend fun lookupPeerProfileByPhone(
        phoneNumber: String,
        defaultDialCode: String = "+92"
    ): PeerDirectoryProfile? {
        if (auth.currentUser == null) return null
        val e164 = PhoneNumberHelper.normalizeToE164(phoneNumber, defaultDialCode) ?: return null
        val hash = PhoneNumberHelper.sha256Hex(e164)
        return runCatching {
            val snap = db.collection(COLLECTION_DIRECTORY).document(hash).get().await()
            val peerUid = snap.getString("uid")?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val photoVisibility = snap.getString("profilePhotoVisibility") ?: "EVERYONE"
            PeerDirectoryProfile(
                uid = peerUid,
                displayName = snap.getString("displayName").orEmpty(),
                // Never surface a photo the owner set to NOBODY.
                photoUri = if (photoVisibility == "NOBODY") "" else snap.getString("photoUri").orEmpty(),
                statusBio = snap.getString("statusBio").orEmpty(),
                profilePhotoVisibility = snap.getString("profilePhotoVisibility") ?: "EVERYONE",
                lastSeenVisibility = snap.getString("lastSeenVisibility") ?: "EVERYONE"
            )
        }.getOrNull()
    }

    private fun FirestoreChatThread.toConversationModel(currentUid: String): Conversation {
        val effectiveId = chatId.ifBlank { id }
        val resolvedType = runCatching { ConversationType.valueOf(type) }.getOrDefault(ConversationType.DIRECT)
        val resolvedTitle = if (resolvedType == ConversationType.DIRECT) {
            val peerName = participantNames.entries
                .firstOrNull { (k, v) -> k != currentUid && v.isNotBlank() }
                ?.value
            peerName ?: title.ifBlank { "Rabta Chat" }
        } else {
            title.ifBlank { "Rabta Group" }
        }
        val syncedEpoch = updatedAt?.toDate()?.time ?: lastMessageEpoch
        return Conversation(
            id = effectiveId,
            title = resolvedTitle,
            type = resolvedType,
            lastMessage = lastMessage,
            lastMessageTime = lastMessageTime.ifBlank {
                if (lastMessageEpoch > 0L) {
                    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(lastMessageEpoch))
                } else ""
            },
            groupMembersCount = if (resolvedType == ConversationType.GROUP) participantUids.size else 0,
            disappearingSeconds = disappearingSeconds,
            participantUidsCsv = participantUids.joinToString(","),
            remoteSyncedAtEpoch = syncedEpoch
        )
    }

    /**
     * Decrypts a message envelope for this device. Returns the payload
     * JSON (content / replyToSnippet / mediaUrl) or null when there is no
     * envelope or it cannot be read with this device's key.
     */
    private fun decryptEnvelopePayload(
        envelopeJson: String,
        chatId: String,
        senderId: String,
        messageId: String,
        type: MessageType,
        currentUid: String
    ): JSONObject? {
        if (envelopeJson.isBlank()) return null
        val manager = deviceKeyManager ?: return null
        val plainBytes = MessageCipher.decrypt(
            envelopeJson = envelopeJson,
            myUid = currentUid,
            myPrivateKey = manager.keyPair().private,
            associatedData = MessageCipher.associatedData(chatId, senderId, messageId, type.name)
        ) ?: return null
        return runCatching { JSONObject(String(plainBytes, Charsets.UTF_8)) }.getOrNull()
    }

    private fun FirestoreChatMessage.toChatMessageModel(currentUid: String): ChatMessage {
        val effectiveId = messageId.ifBlank { id }
        val epoch = if (clientTimestampEpoch > 0L) clientTimestampEpoch else (createdAt?.toDate()?.time ?: 0L)
        val label = timestampLabel.ifBlank {
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epoch))
        }
        val syncedEpoch = updatedAt?.toDate()?.time ?: epoch
        val messageType = runCatching { MessageType.valueOf(type) }.getOrDefault(MessageType.TEXT)
        // New messages arrive as ciphertext only and are decrypted here on
        // the device. Legacy documents (readable content, no envelope) are
        // shown as stored. An envelope this device cannot read (e.g. sent
        // to a previous install's key) shows an honest placeholder instead
        // of garbage or a fake success.
        val payload = decryptEnvelopePayload(
            envelopeJson = encryptedPayloadJson,
            chatId = chatId,
            senderId = senderId,
            messageId = effectiveId,
            type = messageType,
            currentUid = currentUid
        )
        val resolvedContent = when {
            payload != null -> payload.optString("content")
            encryptedPayloadJson.isNotBlank() -> UNREADABLE_PLACEHOLDER
            else -> content
        }
        val resolvedMediaUrl = payload?.optString("mediaUrl")?.takeIf { it.isNotBlank() }
            ?: if (encryptedPayloadJson.isBlank()) mediaUrl else null
        val resolvedSnippet = payload?.optString("replyToSnippet")?.takeIf { it.isNotBlank() }
            ?: if (encryptedPayloadJson.isBlank()) replyToSnippet else null
        return ChatMessage(
            id = effectiveId,
            chatId = chatId,
            senderId = senderId,
            senderName = senderName.ifBlank { "Rabta User" },
            content = resolvedContent,
            timestamp = label,
            timestampEpoch = epoch,
            type = messageType,
            status = runCatching { MessageStatus.valueOf(deliveryStatus) }.getOrDefault(MessageStatus.SENT),
            isFromMe = senderId == currentUid,
            mediaUrl = resolvedMediaUrl,
            voiceDurationSeconds = voiceDurationSeconds,
            reaction = reaction?.takeIf { it.isNotBlank() },
            replyToMessageId = replyToMessageId,
            replyToSnippet = resolvedSnippet,
            encryptedPayloadJson = encryptedPayloadJson,
            isPendingSync = false,
            expiresAtEpoch = expiresAtEpoch,
            editedAtEpoch = editedAtEpoch,
            mediaMimeType = mediaMimeType,
            mediaSizeBytes = mediaSizeBytes,
            receiverId = receiverId,
            cloudSyncedAtEpoch = syncedEpoch
        )
    }

    fun currentUid(): String? = auth.currentUser?.uid

    /**
     * Uploads prepared chat media (voice/photo/video/document) as encrypted
     * Firestore chunks for [participantUids]. Returns the rabta-media://
     * descriptor to send as the message mediaUrl. The message itself must
     * only be sent after this succeeds, so a failed upload never produces
     * a message the other phone cannot open.
     */
    suspend fun uploadChatMedia(
        prepared: PreparedRabtaMedia,
        participantUids: List<String>,
        onProgress: (sentChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): Result<String> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in first to send media."))
        val others = participantUids.filter { it.isNotBlank() && it != uid }.distinct()
        if (others.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "This person is not on Rabta yet, so media cannot be delivered to them."
                )
            )
        }
        return RabtaMediaBlobStore.upload(
            db = db,
            ownerUid = uid,
            audienceUids = others,
            visibility = "PARTICIPANTS",
            prepared = prepared,
            onProgress = onProgress
        )
    }

    /** Downloads + decrypts chat media into the local cache; returns the file. */
    suspend fun downloadChatMedia(
        context: Context,
        descriptorString: String,
        onProgress: (gotChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): Result<File> = RabtaMediaBlobStore.downloadToCache(context, db, descriptorString, onProgress)

    /** Deletes uploaded media chunks (owner only). */
    suspend fun deleteChatMedia(descriptorString: String?): Result<Unit> =
        RabtaMediaBlobStore.delete(db, descriptorString)

    /**
     * Live poll votes: voterUid -> chosen option index, from
     * chats/{chatId}/messages/{messageId}/poll_votes. Votes used to be
     * edited into the poll message text, which only the poll creator may
     * update, so everybody else's vote silently never synced.
     */
    fun observePollVotes(chatId: String, messageId: String): Flow<Map<String, Int>> = flow {
        val votesCol = db.collection(COLLECTION_CHATS)
            .document(sanitizeFirestoreDocId(chatId))
            .collection(COLLECTION_MESSAGES)
            .document(sanitizeFirestoreDocId(messageId))
            .collection(COLLECTION_POLL_VOTES)
        emitAll(
            votesCol.snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        val voterUid = doc.getString("voterUid")?.takeIf { it.isNotBlank() }
                            ?: doc.id
                        val option = doc.getLong("optionIndex")?.toInt()
                            ?: return@mapNotNull null
                        voterUid to option
                    }.toMap()
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    // A missing rules entry / offline read shows zero votes
                    // rather than crashing the chat; voting itself reports
                    // its own error to the user.
                    emit(emptyMap())
                }
        )
    }

    /**
     * Casts (or, when tapping the same option again, withdraws) my poll
     * vote. One vote document per user, so counts on every phone agree.
     */
    suspend fun voteOnPoll(
        chatId: String,
        messageId: String,
        optionIndex: Int
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in first to vote."))
        val voteRef = db.collection(COLLECTION_CHATS)
            .document(sanitizeFirestoreDocId(chatId))
            .collection(COLLECTION_MESSAGES)
            .document(sanitizeFirestoreDocId(messageId))
            .collection(COLLECTION_POLL_VOTES)
            .document(uid)
        return try {
            val existing = voteRef.get().await()
            val existingOption = existing.getLong("optionIndex")?.toInt()
            if (existing.exists() && existingOption == optionIndex) {
                voteRef.delete().await()
            } else {
                voteRef.set(
                    mapOf(
                        "voterUid" to uid,
                        "optionIndex" to optionIndex,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Vote could not be sent: ${e.localizedMessage ?: "check internet and try again."}"
                )
            )
        }
    }

    /**
     * Account-deletion wipe for cloud chat data, run while still signed in.
     *
     * Deletes, as far as the security rules allow this user to:
     * - public_keys/{uid} (this device's published identity key),
     * - every message this user sent, in every chat they are part of,
     * - direct-chat thread documents and groups where this user is the
     *   only remaining participant,
     * - pending push jobs addressed to or sent by this user.
     * In a group with other members the user is removed from the
     * participant list instead of deleting other people's thread.
     * Other participants' own messages are never touched: Firestore rules
     * (rightly) do not let one user delete another's messages, so a direct
     * chat's incoming messages may remain in the cloud under the other
     * participant. Every failure is collected and returned, not swallowed.
     */
    suspend fun deleteOwnCloudData(uid: String): Result<String> {
        val cleanUid = uid.trim()
        if (cleanUid.isBlank() || auth.currentUser?.uid != cleanUid) {
            return Result.failure(IllegalStateException("Sign in first."))
        }
        val failures = mutableListOf<String>()
        var deletedMessages = 0
        var deletedThreads = 0
        var leftGroups = 0

        try {
            db.collection(COLLECTION_PUBLIC_KEYS).document(cleanUid).delete().await()
            publishedKeyForUid = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += "public key"
        }

        val threads = try {
            db.collection(COLLECTION_CHATS)
                .whereArrayContains("participantUids", cleanUid)
                .get().await().documents
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += "chat list"
            emptyList()
        }

        for (threadDoc in threads) {
            val chatId = threadDoc.id
            try {
                val ownMessages = threadDoc.reference.collection(COLLECTION_MESSAGES)
                    .whereEqualTo("senderId", cleanUid)
                    .get().await().documents
                // Firestore batches cap at 500 writes; chunk well below it.
                ownMessages.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                    deletedMessages += chunk.size
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += "own messages in one chat"
            }

            try {
                @Suppress("UNCHECKED_CAST")
                val participants = (threadDoc.get("participantUids") as? List<String>)
                    .orEmpty().filter { it.isNotBlank() }
                val type = threadDoc.getString("type") ?: "DIRECT"
                val remaining = participants.filterNot { it == cleanUid }
                when {
                    remaining.isEmpty() -> {
                        threadDoc.reference.delete().await()
                        deletedThreads++
                    }
                    type == "GROUP" -> {
                        @Suppress("UNCHECKED_CAST")
                        val names = (threadDoc.get("participantNames") as? Map<String, String>)
                            .orEmpty()
                        threadDoc.reference.update(
                            mapOf(
                                "participantUids" to remaining,
                                "participantNames" to (names - cleanUid),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                        leftGroups++
                    }
                    else -> {
                        // Direct chat: the thread also belongs to the other
                        // person; deleting it would need their messages too.
                        // Our own messages above are already gone.
                        threadDoc.reference.delete().await()
                        deletedThreads++
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += "one chat thread"
            }
        }

        for (field in listOf("recipientUid", "senderId")) {
            try {
                val jobs = db.collection(COLLECTION_PUSH_JOBS)
                    .whereEqualTo(field, cleanUid)
                    .get().await().documents
                jobs.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += "pending notifications"
            }
        }

        val summary = "Deleted $deletedMessages sent messages, " +
            "$deletedThreads chat threads, left $leftGroups groups."
        return if (failures.isEmpty()) {
            Result.success(summary)
        } else {
            Result.failure(
                IllegalStateException(
                    summary + " Could not delete: " +
                        failures.distinct().joinToString(", ") + "."
                )
            )
        }
    }

    companion object {
        const val COLLECTION_CHATS = "chats"
        const val COLLECTION_POLL_VOTES = "poll_votes"
        const val COLLECTION_MESSAGES = "messages"
        const val COLLECTION_DIRECTORY = "rabta_directory"
        const val COLLECTION_PUBLIC_KEYS = "public_keys"
        const val COLLECTION_PUSH_JOBS = "push_jobs"

        /** Firestore rules cap encryptedPayloadJson at 65536 chars. */
        const val MAX_ENVELOPE_CHARS = 60000

        const val UNREADABLE_PLACEHOLDER =
            "\uD83D\uDD12 This message could not be read on this device"

        fun sanitizeFirestoreDocId(rawId: String): String {
            val cleaned = rawId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            return cleaned.ifBlank { "doc_${System.currentTimeMillis()}" }.take(128)
        }

        fun deterministicDirectChatId(uidA: String, uidB: String): String {
            val a = sanitizeFirestoreDocId(uidA)
            val b = sanitizeFirestoreDocId(uidB)
            val pair = listOf(a, b).sorted()
            return "direct_${pair[0]}_${pair[1]}".take(128)
        }
    }
}
