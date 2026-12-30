package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "conversations",
    indices = [
        Index(value = ["isArchived"]),
        Index(value = ["lastMessageEpoch"])
    ]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val avatarUrl: String = "",
    val type: String = "DIRECT", // DIRECT, GROUP
    val lastMessage: String = "",
    val lastMessageTime: String = "",
    val lastMessageEpoch: Long = System.currentTimeMillis(),
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val isMuted: Boolean = false,
    val isOnline: Boolean = false,
    val recipientPhone: String = "",
    val groupMembersCount: Int = 0,
    val isAiBot: Boolean = false,
    val disappearingSeconds: Long = 0L,
    val encryptionProtocol: String = "", // No encryption claim until verified on two phones
    val draftText: String = "",
    val draftUpdatedAtEpoch: Long = 0L,
    val participantUidsCsv: String = "",
    val remoteSyncedAtEpoch: Long = 0L
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["chatId", "timestampEpoch"]),
        Index(value = ["messageId"], unique = true),
        Index(value = ["chatId", "isPinned"]),
        Index(value = ["isStarred"]),
        Index(value = ["isPendingSync"]),
        Index(value = ["expiresAtEpoch"])
    ]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "rowid")
    val rowId: Long = 0L,
    val messageId: String,
    val chatId: String,
    val senderId: String,
    val senderName: String,
    val content: String,
    val encryptedPayloadJson: String = "", // Reserved for a future device-to-device envelope; empty today
    val timestamp: String,
    val timestampEpoch: Long = System.currentTimeMillis(),
    val type: String = "TEXT",
    val status: String = "READ",
    val isFromMe: Boolean = false,
    val mediaUrl: String? = null,
    val voiceDurationSeconds: Int = 0,
    val isStarred: Boolean = false,
    val isPinned: Boolean = false,
    val reaction: String? = null,
    val replyToMessageId: String? = null,
    val replyToSnippet: String? = null,
    val transcription: String? = null,
    val isPendingSync: Boolean = false,
    val expiresAtEpoch: Long? = null,
    val editedAtEpoch: Long? = null,
    val mediaMimeType: String? = null,
    val mediaSizeBytes: Long = 0L,
    val receiverId: String = "",
    val cloudSyncedAtEpoch: Long = 0L
)

data class ConversationWithMessages(
    @Embedded val conversation: ConversationEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "chatId"
    )
    val messages: List<MessageEntity>
)

@Entity(tableName = "messages_fts")
@Fts4(contentEntity = MessageEntity::class)
data class MessageFtsEntity(
    val chatId: String,
    val senderName: String,
    val content: String
)

@Entity(
    tableName = "contacts",
    indices = [
        Index(value = ["name"]),
        Index(value = ["phoneNumber"]),
        Index(value = ["normalizedPhone"])
    ]
)
data class ContactEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phoneNumber: String,
    val countryName: String = "Pakistan",
    val countryFlag: String = "🇵🇰",
    val statusBio: String = "Available on Rabta",
    val isBlocked: Boolean = false,
    val isRegisteredOnRabta: Boolean = true,
    val normalizedPhone: String = "",
    val syncedAtEpoch: Long = 0L,
    val source: String = "SEED"
)

@Entity(
    tableName = "managed_users",
    indices = [Index(value = ["accountStatus"])]
)
data class ManagedUserEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phoneNumber: String,
    val countryName: String,
    val countryDialCode: String,
    val countryFlag: String,
    val countryCode: String,
    val email: String = "",
    val accountStatus: String = "APPROVAL_PENDING",
    val otpVerified: Boolean = true,
    val registrationDate: String = "Nov 12, 2026"
)

@Entity(
    tableName = "support_tickets",
    indices = [Index(value = ["status"])]
)
data class SupportTicketEntity(
    @PrimaryKey val id: String,
    val fullName: String,
    val email: String,
    val phone: String,
    val category: String,
    val subject: String,
    val description: String,
    val status: String = "SUBMITTED",
    val createdAt: String = "Nov 12, 2026",
    val adminResponse: String? = null
)

@Entity(tableName = "admin_audit_logs")
data class AdminAuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val adminEmail: String,
    val action: String,
    val targetId: String,
    val timestamp: String,
    val details: String
)

@Entity(tableName = "call_records")
data class CallRecordEntity(
    @PrimaryKey val id: String,
    val contactName: String,
    val contactPhone: String,
    val type: String,
    val direction: String,
    val timestamp: String,
    val timestampEpoch: Long = System.currentTimeMillis(),
    val durationSeconds: Int = 0,
    val simSlotUsed: Int? = null
)

@Entity(tableName = "status_updates")
data class StatusUpdateEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val userName: String,
    val textContent: String,
    val timestamp: String,
    val createdAtEpoch: Long = System.currentTimeMillis(),
    val isViewed: Boolean = false,
    val viewCount: Int = 0,
    val backgroundHex: Long = 0xFF085429,
    val mediaUrl: String? = null,
    val userAvatar: String = "",
    // Viewer display names joined with '\n' (own status viewers list, WhatsApp-style)
    val viewersCsv: String = ""
)
