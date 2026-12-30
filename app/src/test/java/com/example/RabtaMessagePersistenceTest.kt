package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.RabtaRepository
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.RabtaDatabase
import com.example.model.MessageStatus
import com.example.model.MessageType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RabtaMessagePersistenceTest {

    private lateinit var context: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `room stores messages relationally drafts pin star edit and media metadata offline across reopen`(): Unit = runBlocking {
        val dbName = "test_chat_schema_v4.db"
        context.getDatabasePath(dbName).delete()

        val db1 = Room.databaseBuilder(context, RabtaDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

        val now = System.currentTimeMillis()
        val conv = ConversationEntity(
            id = "chat_offline_v4",
            title = "Salman Tariq",
            recipientPhone = "+923001122334",
            lastMessage = "Initial offline message",
            lastMessageTime = "10:00 AM",
            lastMessageEpoch = now,
            disappearingSeconds = 86400L
        )
        db1.conversationDao().upsert(conv)

        val msg1 = MessageEntity(
            messageId = "msg_v4_1",
            chatId = "chat_offline_v4",
            senderId = "user_me",
            senderName = "Me",
            content = "Voice briefing from Islamabad",
            encryptedPayloadJson = """{"protocol":"DOUBLE_RATCHET","msgNum":1}""",
            timestamp = "10:01 AM",
            timestampEpoch = now + 1,
            type = "VOICE",
            status = "SENDING",
            isFromMe = true,
            mediaUrl = "content://media/audio/91",
            voiceDurationSeconds = 18,
            isPendingSync = true,
            expiresAtEpoch = now + 86_400_000L,
            mediaMimeType = "audio/mp4",
            mediaSizeBytes = 48_120L
        )
        val msg2 = MessageEntity(
            messageId = "msg_v4_2",
            chatId = "chat_offline_v4",
            senderId = "peer_salman",
            senderName = "Salman Tariq",
            content = "Copy that, reviewing now.",
            timestamp = "10:02 AM",
            timestampEpoch = now + 2,
            replyToMessageId = "msg_v4_1",
            replyToSnippet = "Voice briefing from Islamabad"
        )
        db1.messageDao().insertAll(listOf(msg1, msg2))

        // Persist draft, pin, star, reaction, and edit
        db1.conversationDao().updateDraft("chat_offline_v4", "Drafting offline reply...", now + 5)
        db1.messageDao().updatePinned("msg_v4_1", true)
        db1.messageDao().updateStarred("msg_v4_2", true)
        db1.messageDao().updateReaction("msg_v4_2", "👍")
        db1.messageDao().editMessageContent("msg_v4_1", "Voice briefing from Islamabad (updated)", now + 10)

        db1.close()

        // Reopen database cleanly
        val db2 = Room.databaseBuilder(context, RabtaDatabase::class.java, dbName)
            .addMigrations(
                RabtaDatabase.MIGRATION_1_2,
                RabtaDatabase.MIGRATION_2_3,
                RabtaDatabase.MIGRATION_3_4,
                RabtaDatabase.MIGRATION_4_5,
                RabtaDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()

        val withMsgs = db2.conversationDao().observeConversationWithMessages("chat_offline_v4").first()
        assertNotNull(withMsgs)
        assertEquals("Drafting offline reply...", withMsgs!!.conversation.draftText)
        assertEquals(2, withMsgs.messages.size)

        val pinned = db2.messageDao().observePinnedMessagesForChat("chat_offline_v4").first()
        assertEquals(1, pinned.size)
        assertEquals("Voice briefing from Islamabad (updated)", pinned.first().content)
        assertEquals("audio/mp4", pinned.first().mediaMimeType)
        assertEquals(48_120L, pinned.first().mediaSizeBytes)
        assertNotNull(pinned.first().editedAtEpoch)

        val starred = db2.messageDao().observeStarredMessages().first()
        assertEquals(1, starred.size)
        assertEquals("👍", starred.first().reaction)
        assertEquals("msg_v4_1", starred.first().replyToMessageId)

        val pending = db2.messageDao().getPendingSyncMessages()
        assertEquals(1, pending.size)
        assertEquals("msg_v4_1", pending.first().messageId)

        // Simulate network reconnect flush & disappearing expiration cleanup
        db2.messageDao().updatePendingSyncAndStatus("msg_v4_1", false, MessageStatus.DELIVERED.name)
        assertTrue(db2.messageDao().getPendingSyncMessages().isEmpty())

        val expired = MessageEntity(
            messageId = "msg_expired_1",
            chatId = "chat_offline_v4",
            senderId = "user_me",
            senderName = "Me",
            content = "Ephemeral secret",
            timestamp = "9:00 AM",
            timestampEpoch = now - 10_000L,
            expiresAtEpoch = now - 1_000L
        )
        db2.messageDao().insert(expired)
        val deletedCount = db2.messageDao().deleteExpiredMessages(now)
        assertEquals(1, deletedCount)
        assertEquals(2, db2.messageDao().countForChat("chat_offline_v4"))

        db2.close()
        context.getDatabasePath(dbName).delete()
    }

    @Test
    fun `repository persists rapid unique messages drafts and pin toggles into room`(): Unit = runBlocking {
        val repo = RabtaRepository(context)
        delay(350)

        val chatId = "chat_1"
        repo.saveConversationDraft(chatId, "Unfinished offline message")
        assertTrue(repo.conversations.value.find { it.id == chatId }?.draftText == "Unfinished offline message")

        repo.sendMessage(chatId, "Rapid first message", type = MessageType.TEXT)
        repo.sendMessage(chatId, "Rapid second message", type = MessageType.TEXT)
        delay(200)

        val msgs = repo.messages.value[chatId].orEmpty()
        val first = msgs.find { it.content == "Rapid first message" }
        val second = msgs.find { it.content == "Rapid second message" }
        assertNotNull(first)
        assertNotNull(second)
        assertTrue(first!!.id != second!!.id)
        assertEquals("", repo.conversations.value.find { it.id == chatId }?.draftText)

        repo.togglePinMessage(chatId, second.id)
        repo.editMessage(chatId, first.id, "Rapid first message (edited)")
        delay(200)

        val db = RabtaDatabase.getInstance(context)
        val storedSecond = db.messageDao().getMessageById(second.id)
        val storedFirst = db.messageDao().getMessageById(first.id)
        assertTrue(storedSecond?.isPinned == true)
        assertEquals("Rapid first message (edited)", storedFirst?.content)
        assertNotNull(storedFirst?.editedAtEpoch)
    }

    @Test
    fun `room migration 3 to 4 upgrades conversations and messages tables cleanly`() {
        val dbName = "test_migration_v3_to_v4.db"
        context.getDatabasePath(dbName).delete()

        val callback = object : SupportSQLiteOpenHelper.Callback(3) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS conversations (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        avatarUrl TEXT NOT NULL,
                        type TEXT NOT NULL,
                        lastMessage TEXT NOT NULL,
                        lastMessageTime TEXT NOT NULL,
                        lastMessageEpoch INTEGER NOT NULL,
                        unreadCount INTEGER NOT NULL,
                        isPinned INTEGER NOT NULL,
                        isArchived INTEGER NOT NULL,
                        isMuted INTEGER NOT NULL,
                        isOnline INTEGER NOT NULL,
                        recipientPhone TEXT NOT NULL,
                        groupMembersCount INTEGER NOT NULL,
                        isAiBot INTEGER NOT NULL,
                        disappearingSeconds INTEGER NOT NULL,
                        encryptionProtocol TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS messages (
                        rowid INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        messageId TEXT NOT NULL,
                        chatId TEXT NOT NULL,
                        senderId TEXT NOT NULL,
                        senderName TEXT NOT NULL,
                        content TEXT NOT NULL,
                        encryptedPayloadJson TEXT NOT NULL,
                        timestamp TEXT NOT NULL,
                        timestampEpoch INTEGER NOT NULL,
                        type TEXT NOT NULL,
                        status TEXT NOT NULL,
                        isFromMe INTEGER NOT NULL,
                        mediaUrl TEXT,
                        voiceDurationSeconds INTEGER NOT NULL,
                        isStarred INTEGER NOT NULL,
                        isPinned INTEGER NOT NULL,
                        reaction TEXT,
                        replyToMessageId TEXT,
                        replyToSnippet TEXT,
                        transcription TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO conversations VALUES (
                        'c_legacy', 'Legacy Chat', '', 'DIRECT', 'Salaam', '9:00 AM', 1000, 0, 0, 0, 0, 1, '+923001112233', 0, 0, 0, 'Signal'
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO messages (messageId, chatId, senderId, senderName, content, encryptedPayloadJson, timestamp, timestampEpoch, type, status, isFromMe, voiceDurationSeconds, isStarred, isPinned)
                    VALUES ('m_legacy', 'c_legacy', 'user_me', 'Me', 'Salaam', '{}', '9:00 AM', 1000, 'TEXT', 'READ', 1, 0, 0, 0)
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val sqliteDb = helper.writableDatabase
        RabtaDatabase.MIGRATION_3_4.migrate(sqliteDb)

        sqliteDb.query("SELECT draftText, draftUpdatedAtEpoch FROM conversations WHERE id = 'c_legacy'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("", c.getString(0))
            assertEquals(0L, c.getLong(1))
        }
        sqliteDb.query("SELECT isPendingSync, mediaSizeBytes FROM messages WHERE messageId = 'm_legacy'").use { m ->
            assertTrue(m.moveToFirst())
            assertEquals(0, m.getInt(0))
            assertEquals(0L, m.getLong(1))
        }
        sqliteDb.query("PRAGMA index_list('messages')").use { idxCursor ->
            val indexes = mutableListOf<String>()
            val col = idxCursor.getColumnIndex("name")
            while (idxCursor.moveToNext()) {
                if (col >= 0) indexes += idxCursor.getString(col)
            }
            assertTrue(indexes.contains("index_messages_chatId_isPinned"))
            assertTrue(indexes.contains("index_messages_isStarred"))
            assertTrue(indexes.contains("index_messages_isPendingSync"))
            assertTrue(indexes.contains("index_messages_expiresAtEpoch"))
        }

        helper.close()
        context.getDatabasePath(dbName).delete()
    }

    @Test
    fun `room migration 4 to 5 adds sync metadata columns cleanly`() {
        val dbName = "test_migration_v4_to_v5.db"
        context.getDatabasePath(dbName).delete()

        val callback = object : SupportSQLiteOpenHelper.Callback(4) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS conversations (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        avatarUrl TEXT NOT NULL,
                        type TEXT NOT NULL,
                        lastMessage TEXT NOT NULL,
                        lastMessageTime TEXT NOT NULL,
                        lastMessageEpoch INTEGER NOT NULL,
                        unreadCount INTEGER NOT NULL,
                        isPinned INTEGER NOT NULL,
                        isArchived INTEGER NOT NULL,
                        isMuted INTEGER NOT NULL,
                        isOnline INTEGER NOT NULL,
                        recipientPhone TEXT NOT NULL,
                        groupMembersCount INTEGER NOT NULL,
                        isAiBot INTEGER NOT NULL,
                        disappearingSeconds INTEGER NOT NULL,
                        encryptionProtocol TEXT NOT NULL,
                        draftText TEXT NOT NULL,
                        draftUpdatedAtEpoch INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS messages (
                        rowid INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        messageId TEXT NOT NULL,
                        chatId TEXT NOT NULL,
                        senderId TEXT NOT NULL,
                        senderName TEXT NOT NULL,
                        content TEXT NOT NULL,
                        encryptedPayloadJson TEXT NOT NULL,
                        timestamp TEXT NOT NULL,
                        timestampEpoch INTEGER NOT NULL,
                        type TEXT NOT NULL,
                        status TEXT NOT NULL,
                        isFromMe INTEGER NOT NULL,
                        mediaUrl TEXT,
                        voiceDurationSeconds INTEGER NOT NULL,
                        isStarred INTEGER NOT NULL,
                        isPinned INTEGER NOT NULL,
                        reaction TEXT,
                        replyToMessageId TEXT,
                        replyToSnippet TEXT,
                        transcription TEXT,
                        isPendingSync INTEGER NOT NULL,
                        expiresAtEpoch INTEGER,
                        editedAtEpoch INTEGER,
                        mediaMimeType TEXT,
                        mediaSizeBytes INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO conversations VALUES (
                        'c_v4', 'Salman', '', 'DIRECT', 'Hello', '9:00 AM', 1000, 0, 0, 0, 0, 1, '+923001112233', 0, 0, 0, 'Signal', '', 0
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO messages (messageId, chatId, senderId, senderName, content, encryptedPayloadJson, timestamp, timestampEpoch, type, status, isFromMe, voiceDurationSeconds, isStarred, isPinned, isPendingSync, mediaSizeBytes)
                    VALUES ('m_v4', 'c_v4', 'uid_1', 'Alice', 'Hello', '{}', '9:00 AM', 1000, 'TEXT', 'SENT', 1, 0, 0, 0, 0, 0)
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val sqliteDb = helper.writableDatabase
        RabtaDatabase.MIGRATION_4_5.migrate(sqliteDb)

        sqliteDb.query("SELECT participantUidsCsv, remoteSyncedAtEpoch FROM conversations WHERE id = 'c_v4'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("", c.getString(0))
            assertEquals(0L, c.getLong(1))
        }
        sqliteDb.query("SELECT receiverId, cloudSyncedAtEpoch FROM messages WHERE messageId = 'm_v4'").use { m ->
            assertTrue(m.moveToFirst())
            assertEquals("", m.getString(0))
            assertEquals(0L, m.getLong(1))
        }

        helper.close()
        context.getDatabasePath(dbName).delete()
    }

    @Test
    fun `upsertSyncedMessages merges cloud updates while preserving local pending sync and starred flags`(): Unit = runBlocking {
        val dbName = "test_cloud_merge_v5.db"
        context.getDatabasePath(dbName).delete()

        val db = Room.databaseBuilder(context, RabtaDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

        val now = System.currentTimeMillis()
        db.messageDao().insertAll(
            listOf(
                MessageEntity(
                    messageId = "msg_local_synced",
                    chatId = "direct_a_b",
                    senderId = "alice",
                    senderName = "Alice",
                    receiverId = "bob",
                    content = "Original",
                    timestamp = "10:00 AM",
                    timestampEpoch = now,
                    status = MessageStatus.READ.name,
                    isFromMe = true,
                    isStarred = true,
                    isPendingSync = false
                ),
                MessageEntity(
                    messageId = "msg_local_pending",
                    chatId = "direct_a_b",
                    senderId = "alice",
                    senderName = "Alice",
                    content = "Queued offline",
                    timestamp = "10:01 AM",
                    timestampEpoch = now + 100,
                    status = MessageStatus.SENDING.name,
                    isFromMe = true,
                    isPendingSync = true
                )
            )
        )

        db.messageDao().upsertSyncedMessages(
            listOf(
                MessageEntity(
                    messageId = "msg_local_synced",
                    chatId = "direct_a_b",
                    senderId = "alice",
                    senderName = "Alice",
                    content = "Updated from cloud",
                    timestamp = "10:00 AM",
                    timestampEpoch = now,
                    status = MessageStatus.SENT.name, // Lower than local READ; should NOT regress
                    reaction = "👍",
                    cloudSyncedAtEpoch = now + 500
                ),
                MessageEntity(
                    messageId = "msg_local_pending",
                    chatId = "direct_a_b",
                    senderId = "alice",
                    senderName = "Alice",
                    content = "Should not overwrite pending local",
                    timestamp = "10:01 AM",
                    timestampEpoch = now + 100,
                    status = MessageStatus.SENT.name
                ),
                MessageEntity(
                    messageId = "msg_remote_new",
                    chatId = "direct_a_b",
                    senderId = "bob",
                    senderName = "Bob",
                    receiverId = "alice",
                    content = "Incoming peer reply",
                    timestamp = "10:02 AM",
                    timestampEpoch = now + 200,
                    status = MessageStatus.SENT.name,
                    isFromMe = false,
                    cloudSyncedAtEpoch = now + 500
                )
            )
        )

        val mergedSynced = db.messageDao().getMessageById("msg_local_synced")!!
        assertEquals("Updated from cloud", mergedSynced.content)
        assertEquals("READ", mergedSynced.status)
        assertTrue(mergedSynced.isStarred)
        assertEquals("👍", mergedSynced.reaction)
        assertEquals(now + 500, mergedSynced.cloudSyncedAtEpoch)

        val pending = db.messageDao().getMessageById("msg_local_pending")!!
        assertEquals("Queued offline", pending.content)
        assertTrue(pending.isPendingSync)

        val remoteNew = db.messageDao().getMessageById("msg_remote_new")
        assertNotNull(remoteNew)
        assertEquals("Incoming peer reply", remoteNew!!.content)

        db.close()
        context.getDatabasePath(dbName).delete()
    }

    @Test
    fun `room migration 5 to 6 adds isFavorite column on conversations cleanly`() {
        val dbName = "test_migration_v5_to_v6.db"
        context.getDatabasePath(dbName).delete()

        val callback = object : SupportSQLiteOpenHelper.Callback(5) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS conversations (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        avatarUrl TEXT NOT NULL,
                        type TEXT NOT NULL,
                        lastMessage TEXT NOT NULL,
                        lastMessageTime TEXT NOT NULL,
                        lastMessageEpoch INTEGER NOT NULL,
                        unreadCount INTEGER NOT NULL,
                        isPinned INTEGER NOT NULL,
                        isArchived INTEGER NOT NULL,
                        isMuted INTEGER NOT NULL,
                        isOnline INTEGER NOT NULL,
                        recipientPhone TEXT NOT NULL,
                        groupMembersCount INTEGER NOT NULL,
                        isAiBot INTEGER NOT NULL,
                        disappearingSeconds INTEGER NOT NULL,
                        encryptionProtocol TEXT NOT NULL,
                        draftText TEXT NOT NULL,
                        draftUpdatedAtEpoch INTEGER NOT NULL,
                        participantUidsCsv TEXT NOT NULL,
                        remoteSyncedAtEpoch INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO conversations VALUES (
                        'c_v5', 'Tariq', '', 'DIRECT', 'Salaam', '9:00 AM', 1000, 0, 0, 0, 0, 1, '+923001112233', 0, 0, 0, 'Signal', '', 0, 'uid1', 1000
                    )
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val sqliteDb = helper.writableDatabase
        RabtaDatabase.MIGRATION_5_6.migrate(sqliteDb)

        sqliteDb.query("SELECT isFavorite FROM conversations WHERE id = 'c_v5'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0, c.getInt(0))
        }

        helper.close()
        context.getDatabasePath(dbName).delete()
    }
}
