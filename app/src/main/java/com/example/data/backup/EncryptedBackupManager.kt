package com.example.data.backup

import android.content.Context
import android.util.Base64
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.security.CryptoPrimitives
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackupPayload(
    val conversations: List<ConversationEntity>,
    val messages: List<MessageEntity>,
    val contacts: List<ContactEntity>,
    val createdAtIso: String
)

sealed class BackupOperationResult {
    data class Success(
        val filePath: String,
        val sizeBytes: Long,
        val conversationsCount: Int,
        val messagesCount: Int,
        val summary: String
    ) : BackupOperationResult()

    data class Restored(
        val payload: BackupPayload,
        val summary: String
    ) : BackupOperationResult()

    data class Failure(val reason: String) : BackupOperationResult()
}

/**
 * End-to-End Encrypted Backup & Restore Manager.
 * Uses PBKDF2WithHmacSHA256 (100,000 iterations) + AES-256-GCM authenticated encryption
 * with a per-backup random 16-byte salt and 12-byte IV.
 */
class EncryptedBackupManager(private val context: Context) {

    private val backupDir: File
        get() = File(context.filesDir, "backups").apply { mkdirs() }

    val defaultBackupFile: File
        get() = File(backupDir, "rabta_encrypted_backup.rabtabak")

    fun exportEncryptedBackup(
        passphraseOr64Key: String,
        conversations: List<ConversationEntity>,
        messages: List<MessageEntity>,
        contacts: List<ContactEntity>,
        includeMediaMetadata: Boolean = true,
        targetFile: File = defaultBackupFile
    ): BackupOperationResult {
        if (passphraseOr64Key.trim().length < 6) {
            return BackupOperationResult.Failure("Backup encryption passphrase must be at least 6 characters.")
        }

        return try {
            val root = JSONObject().apply {
                put("format", "RABTA_E2EE_BACKUP_V1")
                put("createdAtEpoch", System.currentTimeMillis())
                put("includeMediaMetadata", includeMediaMetadata)

                val convArray = JSONArray()
                conversations.forEach { c ->
                    convArray.put(JSONObject().apply {
                        put("id", c.id)
                        put("title", c.title)
                        put("type", c.type)
                        put("lastMessage", c.lastMessage)
                        put("lastMessageTime", c.lastMessageTime)
                        put("lastMessageEpoch", c.lastMessageEpoch)
                        put("unreadCount", c.unreadCount)
                        put("isPinned", c.isPinned)
                        put("isArchived", c.isArchived)
                        put("isMuted", c.isMuted)
                        put("isOnline", c.isOnline)
                        put("recipientPhone", c.recipientPhone)
                        put("groupMembersCount", c.groupMembersCount)
                        put("isAiBot", c.isAiBot)
                        put("disappearingSeconds", c.disappearingSeconds)
                        put("encryptionProtocol", c.encryptionProtocol)
                    })
                }
                put("conversations", convArray)

                val msgArray = JSONArray()
                messages.forEach { m ->
                    msgArray.put(JSONObject().apply {
                        put("messageId", m.messageId)
                        put("chatId", m.chatId)
                        put("senderId", m.senderId)
                        put("senderName", m.senderName)
                        put("content", m.content)
                        put("encryptedPayloadJson", m.encryptedPayloadJson)
                        put("timestamp", m.timestamp)
                        put("timestampEpoch", m.timestampEpoch)
                        put("type", m.type)
                        put("status", m.status)
                        put("isFromMe", m.isFromMe)
                        put("mediaUrl", m.mediaUrl ?: "")
                        put("voiceDurationSeconds", m.voiceDurationSeconds)
                        put("isStarred", m.isStarred)
                        put("isPinned", m.isPinned)
                        put("reaction", m.reaction ?: "")
                        put("transcription", m.transcription ?: "")
                    })
                }
                put("messages", msgArray)

                val contactsArray = JSONArray()
                contacts.forEach { ct ->
                    contactsArray.put(JSONObject().apply {
                        put("id", ct.id)
                        put("name", ct.name)
                        put("phoneNumber", ct.phoneNumber)
                        put("countryName", ct.countryName)
                        put("countryFlag", ct.countryFlag)
                        put("statusBio", ct.statusBio)
                        put("isBlocked", ct.isBlocked)
                        put("isRegisteredOnRabta", ct.isRegisteredOnRabta)
                    })
                }
                put("contacts", contactsArray)
            }

            val plaintext = root.toString().toByteArray(Charsets.UTF_8)
            val salt = CryptoPrimitives.randomBytes(16)
            val key = CryptoPrimitives.pbkdf2Sha256(passphraseOr64Key.trim().toCharArray(), salt)
            val aad = "RABTA_BACKUP_V1".toByteArray(Charsets.UTF_8)
            val (iv, ciphertext) = CryptoPrimitives.aesGcmEncrypt(key, plaintext, aad)
            val checksum = Base64.encodeToString(CryptoPrimitives.sha256(ciphertext), Base64.NO_WRAP)

            val outerEnvelope = JSONObject().apply {
                put("version", 1)
                put("kdf", "PBKDF2WithHmacSHA256")
                put("iterations", 100_000)
                put("cipher", "AES-256-GCM")
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                put("sha256", checksum)
            }

            targetFile.parentFile?.mkdirs()
            targetFile.writeText(outerEnvelope.toString(2), Charsets.UTF_8)

            val kb = maxOf(1L, targetFile.length() / 1024L)
            val summary = "Encrypted Backup Ready ($kb KB • ${conversations.size} chats, ${messages.size} msgs)"
            BackupOperationResult.Success(
                filePath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                conversationsCount = conversations.size,
                messagesCount = messages.size,
                summary = summary
            )
        } catch (e: Exception) {
            BackupOperationResult.Failure("Failed to create encrypted backup: ${e.message}")
        }
    }

    fun restoreEncryptedBackup(
        passphraseOr64Key: String,
        sourceFile: File = defaultBackupFile
    ): BackupOperationResult {
        if (!sourceFile.exists()) {
            return BackupOperationResult.Failure("No encrypted backup file found on device.")
        }
        if (passphraseOr64Key.trim().length < 6) {
            return BackupOperationResult.Failure("Please enter your backup decryption passphrase.")
        }

        return try {
            val outer = JSONObject(sourceFile.readText(Charsets.UTF_8))
            val salt = Base64.decode(outer.getString("salt"), Base64.NO_WRAP)
            val iv = Base64.decode(outer.getString("iv"), Base64.NO_WRAP)
            val ciphertext = Base64.decode(outer.getString("ciphertext"), Base64.NO_WRAP)
            val expectedHash = outer.getString("sha256")
            val actualHash = Base64.encodeToString(CryptoPrimitives.sha256(ciphertext), Base64.NO_WRAP)

            if (expectedHash != actualHash) {
                return BackupOperationResult.Failure("Backup file integrity check failed (corrupted or tampered file).")
            }

            val key = CryptoPrimitives.pbkdf2Sha256(passphraseOr64Key.trim().toCharArray(), salt)
            val aad = "RABTA_BACKUP_V1".toByteArray(Charsets.UTF_8)
            val plaintext = CryptoPrimitives.aesGcmDecrypt(key, iv, ciphertext, aad)
            val root = JSONObject(String(plaintext, Charsets.UTF_8))

            val conversations = mutableListOf<ConversationEntity>()
            val convArray = root.getJSONArray("conversations")
            for (i in 0 until convArray.length()) {
                val c = convArray.getJSONObject(i)
                conversations.add(
                    ConversationEntity(
                        id = c.getString("id"),
                        title = c.getString("title"),
                        type = c.optString("type", "DIRECT"),
                        lastMessage = c.optString("lastMessage", ""),
                        lastMessageTime = c.optString("lastMessageTime", ""),
                        lastMessageEpoch = c.optLong("lastMessageEpoch", System.currentTimeMillis()),
                        unreadCount = c.optInt("unreadCount", 0),
                        isPinned = c.optBoolean("isPinned", false),
                        isArchived = c.optBoolean("isArchived", false),
                        isMuted = c.optBoolean("isMuted", false),
                        isOnline = c.optBoolean("isOnline", false),
                        recipientPhone = c.optString("recipientPhone", ""),
                        groupMembersCount = c.optInt("groupMembersCount", 0),
                        isAiBot = c.optBoolean("isAiBot", false),
                        disappearingSeconds = c.optLong("disappearingSeconds", 0L),
                        encryptionProtocol = c.optString("encryptionProtocol", "")
                    )
                )
            }

            val messages = mutableListOf<MessageEntity>()
            val msgArray = root.getJSONArray("messages")
            for (i in 0 until msgArray.length()) {
                val m = msgArray.getJSONObject(i)
                messages.add(
                    MessageEntity(
                        messageId = m.getString("messageId"),
                        chatId = m.getString("chatId"),
                        senderId = m.getString("senderId"),
                        senderName = m.getString("senderName"),
                        content = m.getString("content"),
                        encryptedPayloadJson = m.optString("encryptedPayloadJson", ""),
                        timestamp = m.optString("timestamp", "Restored"),
                        timestampEpoch = m.optLong("timestampEpoch", System.currentTimeMillis()),
                        type = m.optString("type", "TEXT"),
                        status = m.optString("status", "READ"),
                        isFromMe = m.optBoolean("isFromMe", false),
                        mediaUrl = m.optString("mediaUrl", "").ifBlank { null },
                        voiceDurationSeconds = m.optInt("voiceDurationSeconds", 0),
                        isStarred = m.optBoolean("isStarred", false),
                        isPinned = m.optBoolean("isPinned", false),
                        reaction = m.optString("reaction", "").ifBlank { null },
                        transcription = m.optString("transcription", "").ifBlank { null }
                    )
                )
            }

            val contacts = mutableListOf<ContactEntity>()
            val contactsArray = root.optJSONArray("contacts") ?: JSONArray()
            for (i in 0 until contactsArray.length()) {
                val ct = contactsArray.getJSONObject(i)
                contacts.add(
                    ContactEntity(
                        id = ct.getString("id"),
                        name = ct.getString("name"),
                        phoneNumber = ct.getString("phoneNumber"),
                        countryName = ct.optString("countryName", "Pakistan"),
                        countryFlag = ct.optString("countryFlag", "🇵🇰"),
                        statusBio = ct.optString("statusBio", "Available on Rabta"),
                        isBlocked = ct.optBoolean("isBlocked", false),
                        isRegisteredOnRabta = ct.optBoolean("isRegisteredOnRabta", true)
                    )
                )
            }

            val payload = BackupPayload(
                conversations = conversations,
                messages = messages,
                contacts = contacts,
                createdAtIso = "${root.optLong("createdAtEpoch")}"
            )
            BackupOperationResult.Restored(
                payload = payload,
                summary = "Restored ${conversations.size} chats & ${messages.size} messages securely."
            )
        } catch (e: Exception) {
            BackupOperationResult.Failure("Incorrect decryption passphrase or invalid backup file.")
        }
    }
}
