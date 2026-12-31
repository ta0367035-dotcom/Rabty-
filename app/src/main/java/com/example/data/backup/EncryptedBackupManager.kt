package com.example.data.backup

import android.content.Context
import android.util.Base64
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.preferences.RabtaPreferencesManager
import com.example.data.preferences.RabtaUserPreferences
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.VisibilityScope
import com.example.localization.AppLanguage
import com.example.security.CryptoPrimitives
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackupPayload(
    val conversations: List<ConversationEntity>,
    val messages: List<MessageEntity>,
    val contacts: List<ContactEntity>,
    val createdAtIso: String,
    /**
     * Settings + profile snapshot (language, theme, privacy, notification
     * toggles, profile name/bio/photo, blocked sets...). The manager also
     * applies it to preferences during restore; it is exposed here so the
     * caller can see/verify what came back. PIN hashes, app-lock state and
     * the admin-controlled account status are deliberately never backed up.
     */
    val settings: Map<String, String> = emptyMap()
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
 * Encrypted Backup & Restore Manager.
 * PBKDF2WithHmacSHA256 (310,000 iterations for new backups; the iteration
 * count is stored in the envelope and honoured on restore, so older
 * 100k backups still open) + AES-256-GCM with a per-backup random 16-byte
 * salt and 12-byte IV.
 *
 * Media honesty: there is no media-file storage in Rabta yet, so a backup
 * can only carry media *details* (type, duration, mime, size and the local
 * media reference), never the actual photo/video/voice/document file. The
 * include* switches below really do strip those details per media type
 * when turned off; the UI must say "details", not promise the files.
 */
class EncryptedBackupManager(private val context: Context) {

    private val backupDir: File
        get() = File(context.filesDir, "backups").apply { mkdirs() }

    val defaultBackupFile: File
        get() = File(backupDir, "rabta_encrypted_backup.rabtabak")

    companion object {
        const val MIN_PASSPHRASE_LENGTH = 10
        const val PBKDF2_ITERATIONS = 310_000
        private const val LEGACY_MIN_PASSPHRASE_LENGTH = 6
        private val WEAK_PASSPHRASES = setOf(
            "password", "password1", "password123", "1234567890", "123456789",
            "qwerty123", "rabta123", "rabta1234", "letmein123", "iloveyou1"
        )

        /**
         * Strength rule for NEW backups (restore stays lenient so old
         * backups with a 6-character passphrase still open). Returns a
         * user-facing problem, or null when the passphrase is acceptable.
         */
        fun passphraseProblem(passphrase: String): String? {
            val clean = passphrase.trim()
            return when {
                clean.length < MIN_PASSPHRASE_LENGTH ->
                    "Backup passphrase must be at least $MIN_PASSPHRASE_LENGTH characters."
                clean.lowercase() in WEAK_PASSPHRASES ->
                    "That passphrase is too common. Choose a different one."
                clean.toSet().size < 4 ->
                    "Backup passphrase is too simple. Mix different characters."
                !clean.any { it.isLetter() } ->
                    "Backup passphrase must contain letters, not only numbers."
                !clean.any { it.isDigit() || !it.isLetterOrDigit() } ->
                    "Add a number or symbol to your backup passphrase."
                else -> null
            }
        }
    }

    fun exportEncryptedBackup(
        passphraseOr64Key: String,
        conversations: List<ConversationEntity>,
        messages: List<MessageEntity>,
        contacts: List<ContactEntity>,
        includeMediaMetadata: Boolean = true,
        targetFile: File = defaultBackupFile,
        includeImages: Boolean = includeMediaMetadata,
        includeVideos: Boolean = includeMediaMetadata,
        includeVoiceNotes: Boolean = includeMediaMetadata,
        includeDocuments: Boolean = includeMediaMetadata
    ): BackupOperationResult {
        passphraseProblem(passphraseOr64Key)?.let {
            return BackupOperationResult.Failure(it)
        }

        return try {
            var strippedMediaCount = 0
            val root = JSONObject().apply {
                put("format", "RABTA_E2EE_BACKUP_V2")
                put("createdAtEpoch", System.currentTimeMillis())
                put("includeMediaMetadata", includeMediaMetadata)
                put(
                    "mediaSelection", JSONObject().apply {
                        put("images", includeImages)
                        put("videos", includeVideos)
                        put("voiceNotes", includeVoiceNotes)
                        put("documents", includeDocuments)
                        // The actual media files are never in the backup.
                        put("mediaFilesIncluded", false)
                    }
                )

                val convArray = JSONArray()
                conversations.forEach { c ->
                    convArray.put(JSONObject().apply {
                        put("id", c.id)
                        put("title", c.title)
                        put("avatarUrl", c.avatarUrl)
                        put("type", c.type)
                        put("lastMessage", c.lastMessage)
                        put("lastMessageTime", c.lastMessageTime)
                        put("lastMessageEpoch", c.lastMessageEpoch)
                        put("unreadCount", c.unreadCount)
                        put("isPinned", c.isPinned)
                        put("isFavorite", c.isFavorite)
                        put("isArchived", c.isArchived)
                        put("isMuted", c.isMuted)
                        put("isOnline", c.isOnline)
                        put("recipientPhone", c.recipientPhone)
                        // Group members: participant uids are the real list;
                        // the count is derived from them again on restore.
                        put("groupMembersCount", c.groupMembersCount)
                        put("participantUidsCsv", c.participantUidsCsv)
                        put("isAiBot", c.isAiBot)
                        put("disappearingSeconds", c.disappearingSeconds)
                        put("encryptionProtocol", c.encryptionProtocol)
                        put("draftText", c.draftText)
                        put("draftUpdatedAtEpoch", c.draftUpdatedAtEpoch)
                        put("remoteSyncedAtEpoch", c.remoteSyncedAtEpoch)
                    })
                }
                put("conversations", convArray)

                val msgArray = JSONArray()
                messages.forEach { m ->
                    val keepMediaDetails = when (m.type.uppercase()) {
                        "IMAGE" -> includeImages
                        "VIDEO" -> includeVideos
                        "VOICE" -> includeVoiceNotes
                        "DOCUMENT" -> includeDocuments
                        else -> includeMediaMetadata
                    }
                    if (!keepMediaDetails &&
                        (!m.mediaUrl.isNullOrBlank() || m.voiceDurationSeconds > 0 ||
                            m.mediaMimeType.isNullOrBlank().not() || m.mediaSizeBytes > 0)
                    ) {
                        strippedMediaCount++
                    }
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
                        // Media details only, and only when that media type
                        // is switched on. The file itself is not backed up.
                        put("mediaUrl", if (keepMediaDetails) m.mediaUrl ?: "" else "")
                        put("voiceDurationSeconds", if (keepMediaDetails) m.voiceDurationSeconds else 0)
                        put("mediaMimeType", if (keepMediaDetails) m.mediaMimeType ?: "" else "")
                        put("mediaSizeBytes", if (keepMediaDetails) m.mediaSizeBytes else 0L)
                        put("isStarred", m.isStarred)
                        put("isPinned", m.isPinned)
                        put("reaction", m.reaction ?: "")
                        put("replyToMessageId", m.replyToMessageId ?: "")
                        put("replyToSnippet", m.replyToSnippet ?: "")
                        put("transcription", m.transcription ?: "")
                        // Disappearing-message expiry must survive restore;
                        // without it a disappearing message became permanent.
                        put("expiresAtEpoch", m.expiresAtEpoch ?: JSONObject.NULL)
                        put("editedAtEpoch", m.editedAtEpoch ?: JSONObject.NULL)
                        put("receiverId", m.receiverId)
                        put("cloudSyncedAtEpoch", m.cloudSyncedAtEpoch)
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
                        put("normalizedPhone", ct.normalizedPhone)
                        put("syncedAtEpoch", ct.syncedAtEpoch)
                        put("source", ct.source)
                    })
                }
                put("contacts", contactsArray)

                // Settings + profile snapshot (no PIN, no account status).
                val settingsJson = JSONObject()
                readSettingsSnapshot().forEach { (k, v) -> settingsJson.put(k, v) }
                put("settings", settingsJson)
            }

            val plaintext = root.toString().toByteArray(Charsets.UTF_8)
            val salt = CryptoPrimitives.randomBytes(16)
            val key = CryptoPrimitives.pbkdf2Sha256(
                passphraseOr64Key.trim().toCharArray(), salt, PBKDF2_ITERATIONS
            )
            val aad = "RABTA_BACKUP_V1".toByteArray(Charsets.UTF_8)
            val (iv, ciphertext) = CryptoPrimitives.aesGcmEncrypt(key, plaintext, aad)
            val checksum = Base64.encodeToString(CryptoPrimitives.sha256(ciphertext), Base64.NO_WRAP)

            val outerEnvelope = JSONObject().apply {
                put("version", 2)
                put("kdf", "PBKDF2WithHmacSHA256")
                put("iterations", PBKDF2_ITERATIONS)
                put("cipher", "AES-256-GCM")
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                put("sha256", checksum)
            }

            targetFile.parentFile?.mkdirs()
            targetFile.writeText(outerEnvelope.toString(2), Charsets.UTF_8)

            val kb = maxOf(1L, targetFile.length() / 1024L)
            val summary = buildString {
                append("Encrypted Backup Ready ($kb KB • ${conversations.size} chats, ${messages.size} msgs")
                if (strippedMediaCount > 0) {
                    append(" • media details left out for $strippedMediaCount item(s)")
                }
                append(")")
            }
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
        // Restore stays lenient: backups made before the stronger rule used
        // a minimum of 6 characters and must still open.
        if (passphraseOr64Key.trim().length < LEGACY_MIN_PASSPHRASE_LENGTH) {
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

            // Honour the iteration count stored in the envelope (older
            // backups used 100k; ignoring this field broke them once the
            // export strength changed).
            val iterations = outer.optInt("iterations", 100_000).coerceIn(10_000, 2_000_000)
            val key = CryptoPrimitives.pbkdf2Sha256(
                passphraseOr64Key.trim().toCharArray(), salt, iterations
            )
            val aad = "RABTA_BACKUP_V1".toByteArray(Charsets.UTF_8)
            val plaintext = CryptoPrimitives.aesGcmDecrypt(key, iv, ciphertext, aad)
            val root = JSONObject(String(plaintext, Charsets.UTF_8))

            val conversations = mutableListOf<ConversationEntity>()
            val convArray = root.getJSONArray("conversations")
            for (i in 0 until convArray.length()) {
                val c = convArray.getJSONObject(i)
                val participantCsv = c.optString("participantUidsCsv", "")
                val participantCount = participantCsv.split(",").count { it.isNotBlank() }
                conversations.add(
                    ConversationEntity(
                        id = c.getString("id"),
                        title = c.getString("title"),
                        avatarUrl = c.optString("avatarUrl", ""),
                        type = c.optString("type", "DIRECT"),
                        lastMessage = c.optString("lastMessage", ""),
                        lastMessageTime = c.optString("lastMessageTime", ""),
                        lastMessageEpoch = c.optLong("lastMessageEpoch", System.currentTimeMillis()),
                        unreadCount = c.optInt("unreadCount", 0),
                        isPinned = c.optBoolean("isPinned", false),
                        isFavorite = c.optBoolean("isFavorite", false),
                        isArchived = c.optBoolean("isArchived", false),
                        isMuted = c.optBoolean("isMuted", false),
                        isOnline = c.optBoolean("isOnline", false),
                        recipientPhone = c.optString("recipientPhone", ""),
                        // Real count from the restored member list when we
                        // have it; never invent members.
                        groupMembersCount = if (participantCount > 0) participantCount
                        else c.optInt("groupMembersCount", 0),
                        isAiBot = c.optBoolean("isAiBot", false),
                        disappearingSeconds = c.optLong("disappearingSeconds", 0L),
                        encryptionProtocol = c.optString("encryptionProtocol", ""),
                        draftText = c.optString("draftText", ""),
                        draftUpdatedAtEpoch = c.optLong("draftUpdatedAtEpoch", 0L),
                        participantUidsCsv = participantCsv,
                        remoteSyncedAtEpoch = c.optLong("remoteSyncedAtEpoch", 0L)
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
                        replyToMessageId = m.optString("replyToMessageId", "").ifBlank { null },
                        replyToSnippet = m.optString("replyToSnippet", "").ifBlank { null },
                        transcription = m.optString("transcription", "").ifBlank { null },
                        // A restored message must not be re-sent as pending.
                        isPendingSync = false,
                        expiresAtEpoch = if (m.isNull("expiresAtEpoch")) null
                        else m.optLong("expiresAtEpoch", 0L).takeIf { it > 0L },
                        editedAtEpoch = if (m.isNull("editedAtEpoch")) null
                        else m.optLong("editedAtEpoch", 0L).takeIf { it > 0L },
                        mediaMimeType = m.optString("mediaMimeType", "").ifBlank { null },
                        mediaSizeBytes = m.optLong("mediaSizeBytes", 0L),
                        receiverId = m.optString("receiverId", ""),
                        cloudSyncedAtEpoch = m.optLong("cloudSyncedAtEpoch", 0L)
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
                        isRegisteredOnRabta = ct.optBoolean("isRegisteredOnRabta", true),
                        normalizedPhone = ct.optString("normalizedPhone", ""),
                        syncedAtEpoch = ct.optLong("syncedAtEpoch", 0L),
                        source = ct.optString("source", "SEED")
                    )
                )
            }

            val settings = mutableMapOf<String, String>()
            root.optJSONObject("settings")?.let { settingsJson ->
                settingsJson.keys().forEach { k -> settings[k] = settingsJson.optString(k, "") }
            }
            val settingsApplied = settings.isNotEmpty() && applySettingsSnapshot(settings)

            val payload = BackupPayload(
                conversations = conversations,
                messages = messages,
                contacts = contacts,
                createdAtIso = "${root.optLong("createdAtEpoch")}",
                settings = settings
            )
            BackupOperationResult.Restored(
                payload = payload,
                summary = buildString {
                    append("Restored ${conversations.size} chats & ${messages.size} messages securely.")
                    if (settingsApplied) append(" Settings and profile restored too.")
                    else if (settings.isNotEmpty()) append(" Settings could not be applied.")
                }
            )
        } catch (e: Exception) {
            BackupOperationResult.Failure("Incorrect decryption passphrase or invalid backup file.")
        }
    }

    // ---- Settings / profile snapshot -------------------------------------
    // Read and applied through RabtaPreferencesManager so restore does not
    // depend on the caller remembering to do it. Called from IO threads by
    // the repository; the short timeout keeps a stuck DataStore from
    // hanging the backup.

    private fun readSettingsSnapshot(): Map<String, String> {
        val prefs = runCatching {
            runBlocking {
                withTimeoutOrNull(3_000) {
                    RabtaPreferencesManager(context).preferencesFlow.first()
                }
            }
        }.getOrNull() ?: return emptyMap()
        return prefsToSettingsMap(prefs)
    }

    private fun prefsToSettingsMap(p: RabtaUserPreferences): Map<String, String> = mapOf(
        "language" to p.language.code,
        "themeMode" to p.themeMode.name,
        "readReceiptsEnabled" to p.readReceiptsEnabled.toString(),
        "lastSeenVisibility" to p.lastSeenVisibility.name,
        "profilePhotoVisibility" to p.profilePhotoVisibility.name,
        "statusPrivacyScope" to p.statusPrivacyScope.name,
        "disappearingDefaultSeconds" to p.disappearingDefaultSeconds.toString(),
        "securityNotificationsEnabled" to p.securityNotificationsEnabled.toString(),
        "mediaVisibilityEnabled" to p.mediaVisibilityEnabled.toString(),
        "notifyMessages" to p.notifyMessages.toString(),
        "notifyGroups" to p.notifyGroups.toString(),
        "notifyCalls" to p.notifyCalls.toString(),
        "notifySecurityAlerts" to p.notifySecurityAlerts.toString(),
        "encryptedBackupEnabled" to p.encryptedBackupEnabled.toString(),
        "backupEmail" to p.backupEmail,
        "autoSimFallbackEnabled" to p.autoSimFallbackEnabled.toString(),
        "silenceUnknownCallers" to p.silenceUnknownCallers.toString(),
        "enterIsSend" to p.enterIsSend.toString(),
        "chatFontScale" to p.chatFontScale,
        "chatWallpaper" to p.chatWallpaper,
        "blockedUidsCsv" to p.blockedUidsCsv,
        "blockedPhonesCsv" to p.blockedPhonesCsv,
        // Profile (name/phone/email/bio/photo). Account status is
        // admin-controlled and is never restored from a backup file.
        "profileName" to p.currentUserName,
        "profilePhone" to p.currentUserPhone,
        "profileEmail" to p.currentUserEmail,
        "profileBio" to p.currentUserStatusBio,
        "profilePhotoUri" to p.currentUserPhotoUri
    )

    private fun applySettingsSnapshot(settings: Map<String, String>): Boolean {
        return runCatching {
            runBlocking {
                withTimeoutOrNull(5_000) {
                    val mgr = RabtaPreferencesManager(context)
                    val current = mgr.preferencesFlow.first()
                    fun bool(key: String, fallback: Boolean) =
                        settings[key]?.toBooleanStrictOrNull() ?: fallback
                    fun scope(key: String, fallback: VisibilityScope) =
                        runCatching { VisibilityScope.valueOf(settings[key] ?: "") }
                            .getOrDefault(fallback)

                    settings["language"]?.let { code ->
                        AppLanguage.values().find { it.code == code }
                            ?.let { mgr.setLanguage(it) }
                    }
                    settings["themeMode"]?.let { name ->
                        runCatching { ThemeMode.valueOf(name) }.getOrNull()
                            ?.let { mgr.setThemeMode(it) }
                    }
                    mgr.setReadReceipts(bool("readReceiptsEnabled", current.readReceiptsEnabled))
                    mgr.setLastSeenVisibility(scope("lastSeenVisibility", current.lastSeenVisibility))
                    mgr.setProfilePhotoVisibility(
                        scope("profilePhotoVisibility", current.profilePhotoVisibility)
                    )
                    mgr.setStatusPrivacyScope(scope("statusPrivacyScope", current.statusPrivacyScope))
                    settings["disappearingDefaultSeconds"]?.toLongOrNull()
                        ?.let { mgr.setDisappearingDefault(it) }
                    mgr.setSecurityNotifications(
                        bool("securityNotificationsEnabled", current.securityNotificationsEnabled)
                    )
                    mgr.setMediaVisibility(bool("mediaVisibilityEnabled", current.mediaVisibilityEnabled))
                    mgr.updateNotificationSettings(
                        messages = bool("notifyMessages", current.notifyMessages),
                        groups = bool("notifyGroups", current.notifyGroups),
                        calls = bool("notifyCalls", current.notifyCalls),
                        security = bool("notifySecurityAlerts", current.notifySecurityAlerts)
                    )
                    mgr.setEncryptedBackupEnabled(
                        bool("encryptedBackupEnabled", current.encryptedBackupEnabled)
                    )
                    // Backup email comes back unverified: verification is
                    // not implemented, so a backup must not claim it is.
                    settings["backupEmail"]?.let { mgr.setBackupEmail(it) }
                    mgr.setAutoSimFallback(bool("autoSimFallbackEnabled", current.autoSimFallbackEnabled))
                    mgr.setSilenceUnknownCallers(
                        bool("silenceUnknownCallers", current.silenceUnknownCallers)
                    )
                    mgr.setEnterIsSend(bool("enterIsSend", current.enterIsSend))
                    settings["chatFontScale"]?.takeIf { it.isNotBlank() }
                        ?.let { mgr.setChatFontScale(it) }
                    settings["chatWallpaper"]?.takeIf { it.isNotBlank() }
                        ?.let { mgr.setChatWallpaper(it) }
                    if (settings.containsKey("blockedUidsCsv") ||
                        settings.containsKey("blockedPhonesCsv")
                    ) {
                        mgr.setBlockedSets(
                            settings["blockedUidsCsv"] ?: current.blockedUidsCsv,
                            settings["blockedPhonesCsv"] ?: current.blockedPhonesCsv
                        )
                    }
                    // Profile fields only when the backup actually has
                    // them; keep the current account status untouched.
                    if (settings["profileName"].isNullOrBlank().not() ||
                        settings["profilePhone"].isNullOrBlank().not()
                    ) {
                        mgr.updateUserProfile(
                            name = settings["profileName"]?.ifBlank { current.currentUserName }
                                ?: current.currentUserName,
                            phone = settings["profilePhone"] ?: current.currentUserPhone,
                            email = settings["profileEmail"] ?: current.currentUserEmail,
                            bio = settings["profileBio"] ?: current.currentUserStatusBio,
                            status = current.currentUserAccountStatus,
                            photoUri = settings["profilePhotoUri"] ?: current.currentUserPhotoUri
                        )
                    }
                    true
                } ?: false
            }
        }.getOrDefault(false)
    }
}
