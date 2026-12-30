package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE isArchived = 0 ORDER BY isPinned DESC, lastMessageEpoch DESC")
    fun observeActiveConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE isArchived = 1 ORDER BY lastMessageEpoch DESC")
    fun observeArchivedConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, lastMessageEpoch DESC")
    fun observeAllConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT COUNT(*) FROM conversations WHERE isArchived = 1")
    fun observeArchivedCount(): Flow<Int>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, lastMessageEpoch DESC")
    suspend fun getConversationsOnce(): List<ConversationEntity>

    @Query("""
        SELECT * FROM conversations
        WHERE title LIKE '%' || :query || '%'
           OR recipientPhone LIKE '%' || :query || '%'
           OR lastMessage LIKE '%' || :query || '%'
        ORDER BY isPinned DESC, lastMessageEpoch DESC
    """)
    suspend fun searchConversations(query: String): List<ConversationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ConversationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ConversationEntity)

    @Query("UPDATE conversations SET isArchived = :archived WHERE id = :chatId")
    suspend fun setArchived(chatId: String, archived: Boolean)

    @Query("UPDATE conversations SET isPinned = :pinned WHERE id = :chatId")
    suspend fun setPinned(chatId: String, pinned: Boolean)

    @Query("UPDATE conversations SET isFavorite = :favorite WHERE id = :chatId")
    suspend fun setFavorite(chatId: String, favorite: Boolean)

    @Query("UPDATE conversations SET isMuted = :muted WHERE id = :chatId")
    suspend fun setMuted(chatId: String, muted: Boolean)

    @Query("UPDATE conversations SET disappearingSeconds = :seconds WHERE id = :chatId")
    suspend fun setDisappearingTimer(chatId: String, seconds: Long)

    @Query("UPDATE conversations SET lastMessage = :lastMsg, lastMessageTime = :timeStr, lastMessageEpoch = :epoch WHERE id = :chatId")
    suspend fun updateLastMessage(chatId: String, lastMsg: String, timeStr: String, epoch: Long)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :chatId")
    suspend fun clearUnread(chatId: String)

    @Query("UPDATE conversations SET unreadCount = :unreadCount WHERE id = :chatId")
    suspend fun setUnreadCount(chatId: String, unreadCount: Int)

    @Query("UPDATE conversations SET unreadCount = unreadCount + :delta WHERE id = :chatId")
    suspend fun incrementUnread(chatId: String, delta: Int)

    @Query("UPDATE conversations SET draftText = :draftText, draftUpdatedAtEpoch = :draftUpdatedAtEpoch WHERE id = :chatId")
    suspend fun updateDraft(chatId: String, draftText: String, draftUpdatedAtEpoch: Long)

    @Query("UPDATE conversations SET remoteSyncedAtEpoch = :syncedAtEpoch WHERE id = :chatId")
    suspend fun updateRemoteSyncedAt(chatId: String, syncedAtEpoch: Long)

    @Query("UPDATE conversations SET avatarUrl = :avatarUrl WHERE id = :chatId")
    suspend fun updateAvatarUrl(chatId: String, avatarUrl: String)

    @Query("UPDATE conversations SET participantUidsCsv = :participantUidsCsv, remoteSyncedAtEpoch = :syncedAtEpoch WHERE id = :chatId")
    suspend fun updateCloudParticipants(chatId: String, participantUidsCsv: String, syncedAtEpoch: Long)

    @Transaction
    @Query("SELECT * FROM conversations WHERE id = :chatId LIMIT 1")
    fun observeConversationWithMessages(chatId: String): Flow<ConversationWithMessages?>

    @Transaction
    @Query("SELECT * FROM conversations WHERE isArchived = 0 ORDER BY isPinned DESC, lastMessageEpoch DESC")
    suspend fun getActiveConversationsWithMessagesOnce(): List<ConversationWithMessages>

    @Query("DELETE FROM conversations WHERE id = :chatId")
    suspend fun deleteById(chatId: String)

    @Query("SELECT COUNT(*) FROM conversations")
    suspend fun count(): Int
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestampEpoch ASC")
    fun observeMessagesForChat(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestampEpoch DESC LIMIT :limit OFFSET :offset")
    suspend fun getMessagesPaged(chatId: String, limit: Int, offset: Int): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY timestampEpoch ASC")
    suspend fun getAllMessagesOnce(): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY timestampEpoch ASC")
    fun observeAllMessages(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND isFromMe = 0 AND senderId != 'system' AND status != 'READ' ORDER BY timestampEpoch ASC")
    suspend fun getIncomingNotRead(chatId: String): List<MessageEntity>

    @Query("""
        SELECT m.* FROM messages m
        JOIN messages_fts fts ON m.rowid = fts.rowid
        WHERE messages_fts MATCH :ftsQuery
        ORDER BY m.timestampEpoch DESC
        LIMIT :limit
    """)
    suspend fun searchMessagesFts(ftsQuery: String, limit: Int = 60): List<MessageEntity>

    @Query("""
        SELECT * FROM messages
        WHERE content LIKE '%' || :query || '%' OR senderName LIKE '%' || :query || '%'
        ORDER BY timestampEpoch DESC
        LIMIT :limit
    """)
    suspend fun searchMessagesLike(query: String, limit: Int = 60): List<MessageEntity>

    @Query("""
        SELECT m.* FROM messages m
        JOIN messages_fts fts ON m.rowid = fts.rowid
        WHERE m.chatId = :chatId AND messages_fts MATCH :ftsQuery
        ORDER BY m.timestampEpoch ASC
    """)
    suspend fun searchInChatFts(chatId: String, ftsQuery: String): List<MessageEntity>

    @Query("""
        SELECT * FROM messages
        WHERE chatId = :chatId AND content LIKE '%' || :query || '%'
        ORDER BY timestampEpoch ASC
    """)
    suspend fun searchInChatLike(chatId: String, query: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND isPinned = 1 ORDER BY timestampEpoch DESC")
    fun observePinnedMessagesForChat(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE isStarred = 1 ORDER BY timestampEpoch DESC")
    fun observeStarredMessages(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE isPendingSync = 1 ORDER BY timestampEpoch ASC")
    suspend fun getPendingSyncMessages(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(messages: List<MessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity): Long

    @Update
    suspend fun update(message: MessageEntity)

    @Query("UPDATE messages SET status = :status WHERE messageId = :messageId")
    suspend fun updateStatus(messageId: String, status: String)

    @Query("UPDATE messages SET isPendingSync = :pendingSync, status = :status WHERE messageId = :messageId")
    suspend fun updatePendingSyncAndStatus(messageId: String, pendingSync: Boolean, status: String)

    @Query("UPDATE messages SET isPendingSync = 0, cloudSyncedAtEpoch = :syncedAtEpoch, status = :status WHERE messageId = :messageId")
    suspend fun markSyncedToCloud(messageId: String, syncedAtEpoch: Long, status: String)

    @Transaction
    suspend fun upsertSyncedMessages(remoteMessages: List<MessageEntity>) {
        fun rank(statusName: String): Int = when (statusName) {
            "SENDING" -> 0
            "SENT" -> 1
            "DELIVERED" -> 2
            "READ" -> 3
            else -> 1
        }
        remoteMessages.forEach { remote ->
            val existing = getMessageById(remote.messageId)
            if (existing == null) {
                insert(remote)
            } else if (!existing.isPendingSync) {
                val bestStatus = if (rank(existing.status) >= rank(remote.status)) existing.status else remote.status
                update(
                    existing.copy(
                        senderName = remote.senderName.ifBlank { existing.senderName },
                        content = remote.content,
                        status = bestStatus,
                        reaction = remote.reaction,
                        editedAtEpoch = remote.editedAtEpoch ?: existing.editedAtEpoch,
                        receiverId = remote.receiverId.ifBlank { existing.receiverId },
                        cloudSyncedAtEpoch = maxOf(existing.cloudSyncedAtEpoch, remote.cloudSyncedAtEpoch),
                        isPendingSync = false
                    )
                )
            }
        }
    }

    @Query("UPDATE messages SET transcription = :transcription WHERE messageId = :messageId")
    suspend fun updateTranscription(messageId: String, transcription: String)

    @Query("UPDATE messages SET reaction = :reaction WHERE messageId = :messageId")
    suspend fun updateReaction(messageId: String, reaction: String?)

    @Query("UPDATE messages SET isStarred = :starred WHERE messageId = :messageId")
    suspend fun updateStarred(messageId: String, starred: Boolean)

    @Query("UPDATE messages SET isPinned = :pinned WHERE messageId = :messageId")
    suspend fun updatePinned(messageId: String, pinned: Boolean)

    @Query("UPDATE messages SET content = :newContent, editedAtEpoch = :editedAtEpoch WHERE messageId = :messageId")
    suspend fun editMessageContent(messageId: String, newContent: String, editedAtEpoch: Long)

    @Query("DELETE FROM messages WHERE expiresAtEpoch IS NOT NULL AND expiresAtEpoch <= :nowEpoch")
    suspend fun deleteExpiredMessages(nowEpoch: Long): Int

    @Query("DELETE FROM messages WHERE messageId = :messageId")
    suspend fun deleteByMessageId(messageId: String)

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    suspend fun clearChatMessages(chatId: String)

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId")
    suspend fun countForChat(chatId: String): Int

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun count(): Int
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY isRegisteredOnRabta DESC, name ASC")
    fun observeContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE isRegisteredOnRabta = 1 ORDER BY name ASC")
    fun observeRegisteredContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts ORDER BY name ASC")
    suspend fun getAllContactsOnce(): List<ContactEntity>

    @Query("SELECT * FROM contacts WHERE normalizedPhone = :normalizedPhone LIMIT 1")
    suspend fun getByNormalizedPhone(normalizedPhone: String): ContactEntity?

    @Query("SELECT * FROM contacts WHERE isBlocked = 1 ORDER BY name ASC")
    fun observeBlockedContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE name LIKE '%' || :query || '%' OR phoneNumber LIKE '%' || :query || '%' ORDER BY isRegisteredOnRabta DESC, name ASC")
    suspend fun searchContacts(query: String): List<ContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(contacts: List<ContactEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Query("UPDATE contacts SET isBlocked = :blocked WHERE id = :contactId")
    suspend fun setBlocked(contactId: String, blocked: Boolean)

    @Query("UPDATE contacts SET statusBio = :bio WHERE id = :contactId")
    suspend fun updateStatusBio(contactId: String, bio: String)

    @Query("DELETE FROM contacts WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM contacts")
    suspend fun count(): Int
}

@Dao
interface AdminDao {
    @Query("SELECT * FROM managed_users ORDER BY registrationDate DESC")
    fun observeUsers(): Flow<List<ManagedUserEntity>>

    @Query("SELECT * FROM managed_users")
    suspend fun getAllUsersOnce(): List<ManagedUserEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsers(users: List<ManagedUserEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUser(user: ManagedUserEntity)

    @Query("UPDATE managed_users SET accountStatus = :status WHERE id = :userId")
    suspend fun updateUserStatus(userId: String, status: String)

    @Query("DELETE FROM managed_users WHERE id IN (:ids)")
    suspend fun deleteUsersByIds(ids: List<String>)

    @Query("DELETE FROM support_tickets WHERE id IN (:ids)")
    suspend fun deleteTicketsByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM managed_users")
    suspend fun userCount(): Int

    @Query("SELECT * FROM support_tickets ORDER BY id DESC")
    fun observeTickets(): Flow<List<SupportTicketEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTickets(tickets: List<SupportTicketEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTicket(ticket: SupportTicketEntity)

    @Query("UPDATE support_tickets SET adminResponse = :response, status = :status WHERE id = :ticketId")
    suspend fun replyTicket(ticketId: String, response: String, status: String)

    @Query("SELECT COUNT(*) FROM support_tickets")
    suspend fun ticketCount(): Int

    @Query("SELECT * FROM admin_audit_logs ORDER BY id DESC LIMIT 50")
    fun observeAuditLogs(): Flow<List<AdminAuditLogEntity>>

    @Insert
    suspend fun insertAuditLog(log: AdminAuditLogEntity)
}

@Dao
interface CallAndStatusDao {
    @Query("SELECT * FROM call_records ORDER BY timestampEpoch DESC")
    fun observeCalls(): Flow<List<CallRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCalls(calls: List<CallRecordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCall(call: CallRecordEntity)

    @Query("SELECT * FROM status_updates ORDER BY createdAtEpoch DESC")
    fun observeStatuses(): Flow<List<StatusUpdateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStatuses(statuses: List<StatusUpdateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStatus(status: StatusUpdateEntity)

    @Query("UPDATE status_updates SET isViewed = 1 WHERE id = :statusId")
    suspend fun markStatusViewed(statusId: String)

    @Query("DELETE FROM status_updates WHERE createdAtEpoch <= :cutoffEpoch")
    suspend fun deleteExpiredStatuses(cutoffEpoch: Long): Int

    @Query("DELETE FROM status_updates WHERE id = :statusId")
    suspend fun deleteStatusById(statusId: String)

    @Query("DELETE FROM call_records")
    suspend fun clearCalls()

    @Query("DELETE FROM call_records WHERE id IN (:ids)")
    suspend fun deleteCallsByIds(ids: List<String>)

    @Query("DELETE FROM status_updates WHERE id IN (:ids)")
    suspend fun deleteStatusesByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM call_records")
    suspend fun callsCount(): Int

    @Query("SELECT COUNT(*) FROM status_updates")
    suspend fun statusesCount(): Int
}
