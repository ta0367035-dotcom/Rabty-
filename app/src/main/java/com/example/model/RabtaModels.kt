package com.example.model

enum class AccountStatus {
    REGISTRATION_PENDING,
    OTP_PENDING,
    VERIFIED,
    APPROVAL_PENDING,
    APPROVED,
    REJECTED,
    SUSPENDED
}

data class Country(
    val name: String,
    val dialCode: String,
    val flag: String,
    val code: String
)

data class RabtaUser(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val country: Country,
    val email: String = "",
    val statusBio: String = "Available on Rabta",
    val avatarUrl: String = "",
    val accountStatus: AccountStatus = AccountStatus.APPROVED,
    val isOnline: Boolean = false,
    val lastSeen: String = "Just now",
    val registrationDate: String = "Nov 11, 2026",
    val isAdmin: Boolean = false
)

enum class MessageType {
    TEXT,
    VOICE,
    IMAGE,
    VIDEO,
    DOCUMENT,
    LOCATION,
    CONTACT,
    POLL
}

enum class MessageStatus {
    SENDING,
    SENT,
    DELIVERED,
    READ
}

data class ChatMessage(
    val id: String,
    val chatId: String,
    val senderId: String,
    val senderName: String,
    val content: String,
    val timestamp: String,
    val timestampEpoch: Long = System.currentTimeMillis(),
    val type: MessageType = MessageType.TEXT,
    val status: MessageStatus = MessageStatus.READ,
    val isFromMe: Boolean = false,
    val mediaUrl: String? = null,
    val voiceDurationSeconds: Int = 0,
    val isStarred: Boolean = false,
    val isPinned: Boolean = false,
    val reaction: String? = null,
    val replyToMessageId: String? = null,
    val replyToSnippet: String? = null,
    val transcription: String? = null,
    val isTranscribing: Boolean = false,
    val encryptedPayloadJson: String = "",
    val isPendingSync: Boolean = false,
    val expiresAtEpoch: Long? = null,
    val editedAtEpoch: Long? = null,
    val mediaMimeType: String? = null,
    val mediaSizeBytes: Long = 0L,
    val receiverId: String = "",
    val cloudSyncedAtEpoch: Long = 0L,
    val isViewOnce: Boolean = false, // WhatsApp view-once: media opens once, then hidden
    val viewOnceOpened: Boolean = false
)

enum class ConversationType {
    DIRECT,
    GROUP
}

data class Conversation(
    val id: String,
    val title: String,
    val avatarUrl: String = "",
    val type: ConversationType = ConversationType.DIRECT,
    val lastMessage: String = "",
    val lastMessageTime: String = "",
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val isMuted: Boolean = false,
    val isOnline: Boolean = false,
    val isTyping: Boolean = false,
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

data class GroupMember(
    val uid: String,
    val name: String,
    val isMe: Boolean = false,
    val isCreator: Boolean = false
)

data class ContactItem(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val countryName: String = "Pakistan",
    val countryFlag: String = "🇵🇰",
    val statusBio: String = "Available on Rabta",
    val isBlocked: Boolean = false,
    val isRegisteredOnRabta: Boolean = true
)

enum class CallType {
    AUDIO,
    VIDEO,
    GROUP_AUDIO,
    GROUP_VIDEO,
    SIM_CALL
}

enum class CallDirection {
    INCOMING,
    OUTGOING,
    MISSED
}

data class CallRecord(
    val id: String,
    val contactName: String,
    val contactPhone: String,
    val contactAvatar: String = "",
    val type: CallType = CallType.AUDIO,
    val direction: CallDirection = CallDirection.OUTGOING,
    val timestamp: String = "Today, 10:45 AM",
    val durationSeconds: Int = 42,
    val simSlotUsed: Int? = null
)

data class StatusUpdate(
    val id: String,
    val userId: String,
    val userName: String,
    val userAvatar: String = "",
    val textContent: String = "",
    val mediaUrl: String? = null,
    val timestamp: String = "25 minutes ago",
    val createdAtEpoch: Long = System.currentTimeMillis(),
    val isViewed: Boolean = false,
    val viewCount: Int = 18,
    val viewers: List<String> = emptyList(),
    val backgroundHex: Long = 0xFF085429
)

enum class TicketCategory {
    REGISTRATION,
    OTP,
    ACCOUNT_APPROVAL,
    MESSAGING,
    GROUPS,
    STATUS,
    AUDIO_CALLS,
    VIDEO_CALLS,
    SIM_CALL,
    SMS,
    BACKUP,
    SECURITY,
    OTHER
}

enum class TicketStatus {
    SUBMITTED,
    UNDER_REVIEW,
    IN_PROGRESS,
    RESOLVED,
    CLOSED
}

data class SupportTicket(
    val id: String,
    val fullName: String,
    val email: String,
    val phone: String,
    val category: TicketCategory,
    val subject: String,
    val description: String,
    val status: TicketStatus = TicketStatus.SUBMITTED,
    val createdAt: String = "Nov 11, 2026",
    val adminResponse: String? = null
)

data class SimSlotInfo(
    val slotIndex: Int, // 0 = SIM 1, 1 = SIM 2
    val subscriptionId: Int,
    val displayName: String,
    val carrierName: String,
    val numberHint: String = ""
) {
    val label: String get() = "SIM ${slotIndex + 1} • $carrierName"
}

enum class SmsDeliveryState {
    IDLE,
    SENDING,
    SENT,
    DELIVERED,
    FAILED,
    FALLBACK_COMPOSER
}

data class SearchResultsBundle(
    val query: String = "",
    val contacts: List<ContactItem> = emptyList(),
    val directChats: List<Conversation> = emptyList(),
    val groupChats: List<Conversation> = emptyList(),
    val matchingMessages: List<ChatMessage> = emptyList()
) {
    val isEmpty: Boolean
        get() = contacts.isEmpty() && directChats.isEmpty() && groupChats.isEmpty() && matchingMessages.isEmpty()
}

data class AdminAuditLog(
    val id: Long,
    val adminEmail: String,
    val action: String,
    val targetId: String,
    val timestamp: String,
    val details: String
)

data class AdminSessionState(
    val isAuthenticated: Boolean = false,
    val adminEmail: String = "",
    val role: String = "SUPER_ADMIN",
    val expiresAtEpoch: Long = 0L,
    val lastAuthError: String? = null
)

data class LinkedDeviceSession(
    val id: String,
    val deviceName: String,
    val platform: String,
    val lastActive: String,
    val location: String
)

data class ChatEncryptionInfo(
    val chatId: String,
    val protocolName: String,
    val safetyNumber: String,
    val localIdentityFingerprint: String,
    val groupKeyId: Int? = null,
    val zeroKnowledgeVerified: Boolean = false
)

data class PollOptionItem(
    val index: Int,
    val label: String,
    val votes: Int,
    val selectedByMe: Boolean
)

data class ParsedPoll(
    val question: String,
    val options: List<PollOptionItem>
) {
    val totalVotes: Int get() = options.sumOf { it.votes }
}

object RabtaPollCodec {
    private const val HEADER_PREFIX = "📊 Poll:"

    fun encode(question: String, options: List<PollOptionItem>): String {
        val cleanQ = question.trim().ifBlank { "Quick Poll" }
        val lines = options.map { opt ->
            val marker = if (opt.selectedByMe) "●" else "○"
            val check = if (opt.selectedByMe) " ✓" else ""
            "$marker ${opt.label.trim()} (${opt.votes})$check"
        }
        return "$HEADER_PREFIX $cleanQ\n${lines.joinToString("\n")}"
    }

    fun createNew(question: String, rawOptions: List<String>): String {
        val cleanOpts = rawOptions.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(6)
        val finalOpts = if (cleanOpts.size >= 2) cleanOpts else listOf("Yes", "No")
        return encode(
            question = question,
            options = finalOpts.mapIndexed { idx, label ->
                PollOptionItem(index = idx, label = label, votes = 0, selectedByMe = false)
            }
        )
    }

    fun parse(content: String): ParsedPoll? {
        val lines = content.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty() || !lines.first().startsWith(HEADER_PREFIX)) return null
        val question = lines.first().removePrefix(HEADER_PREFIX).trim()
        val optionRegex = Regex("""^[●○]\s*(.+?)\s*\((\d+)\)(\s*✓)?$""")
        val options = lines.drop(1).mapIndexedNotNull { idx, line ->
            val match = optionRegex.matchEntire(line) ?: return@mapIndexedNotNull null
            val label = match.groupValues[1].trim()
            val votes = match.groupValues[2].toIntOrNull() ?: 0
            val selected = line.startsWith("●") || match.groupValues[3].isNotBlank()
            PollOptionItem(index = idx, label = label, votes = votes, selectedByMe = selected)
        }
        if (options.size < 2) return null
        return ParsedPoll(question = question, options = options)
    }

    fun toggleVote(content: String, optionIndex: Int): String? {
        val parsed = parse(content) ?: return null
        if (optionIndex !in parsed.options.indices) return null
        val updated = parsed.options.map { opt ->
            if (opt.index == optionIndex) {
                val nextSelected = !opt.selectedByMe
                val nextVotes = if (nextSelected) opt.votes + 1 else maxOf(0, opt.votes - 1)
                opt.copy(votes = nextVotes, selectedByMe = nextSelected)
            } else {
                opt
            }
        }
        return encode(parsed.question, updated)
    }
}

