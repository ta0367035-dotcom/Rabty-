package com.example.data

import com.example.data.local.*

/**
 * No demo data. The only pre-created entry is the Rabta AI Assistant chat,
 * which is a real app feature. All people, chats, calls, statuses, tickets
 * and admin users come from real accounts / the device only.
 */
internal object RabtaSeedData {
    fun initialConversations(): List<ConversationEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            ConversationEntity(
                id = "chat_ai",
                title = "Rabta AI Assistant 🤖",
                type = "DIRECT",
                lastMessage = "✨ Ask me anything, transcribe audio, or translate",
                lastMessageTime = "Just now",
                lastMessageEpoch = now,
                unreadCount = 0,
                isPinned = true,
                isOnline = true,
                isAiBot = true,
                recipientPhone = "AI Intelligence",
                encryptionProtocol = ""
            )
        )
    }

    fun initialMessages(): List<MessageEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            MessageEntity(
                messageId = "ai_welcome",
                chatId = "chat_ai",
                senderId = "chat_ai",
                senderName = "Rabta AI Assistant 🤖",
                content = "Assalam o Alaikum! I am Rabta AI Assistant. I can transcribe voice notes, translate messages, or assist with any inquiry.",
                timestamp = "Just now",
                timestampEpoch = now,
                isFromMe = false
            )
        )
    }

    fun initialContacts(): List<ContactEntity> = emptyList()

    fun initialManagedUsers(): List<ManagedUserEntity> = emptyList()

    fun initialTickets(): List<SupportTicketEntity> = emptyList()

    fun initialCalls(): List<CallRecordEntity> = emptyList()

    fun initialStatuses(): List<StatusUpdateEntity> = emptyList()

    // IDs injected by older builds; purged from existing installs on startup.
    val legacyDemoChatIds = listOf(
        "chat_1", "chat_2", "chat_3", "chat_4", "chat_5", "chat_6", "chat_7",
        "chat_announcements"
    )
    val legacyDemoContactIds = listOf("ct_1", "ct_2", "ct_3", "ct_4", "ct_5", "ct_6", "ct_7")
    val legacyDemoUserIds = listOf(
        "u_pending_1", "u_pending_2", "u_approved_1", "u_approved_2", "u_suspended_1"
    )
    val legacyDemoTicketIds = listOf("RABTA-90412", "RABTA-84920")
    val legacyDemoCallIds = listOf("c1", "c2", "c3", "c4")
    val legacyDemoStatusIds = listOf("s1", "s2", "s3")
}
