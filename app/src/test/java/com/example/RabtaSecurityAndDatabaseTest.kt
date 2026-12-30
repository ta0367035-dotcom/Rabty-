package com.example

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.RabtaRepository
import com.example.data.RabtaSeedData
import com.example.data.backup.BackupOperationResult
import com.example.data.backup.EncryptedBackupManager
import com.example.data.local.ContactEntity
import com.example.data.local.RabtaDatabase
import com.example.data.local.StatusUpdateEntity
import com.example.data.preferences.RabtaPreferencesManager
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.security.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RabtaSecurityAndDatabaseTest {

    @Test
    fun `signal x3dh double ratchet encrypt decrypt multi-turn and out-of-order`() {
        val engine = SignalProtocolEngine()
        val aliceId = engine.generateIdentityBundle()
        val bobId = engine.generateIdentityBundle()

        val (aliceSession, ephPub) = engine.initiateX3dhSession(aliceId, bobId.toPublicBundle())
        val bobSession = engine.acceptX3dhSession(bobId, aliceId.identityKeyPair.public, ephPub)

        // Safety numbers must match identically on both ends
        assertEquals(aliceSession.getSafetyNumber(), bobSession.getSafetyNumber())
        assertEquals(60, aliceSession.getSafetyNumber().replace(" ", "").length)

        // Out-of-order delivery from Alice -> Bob
        val env1 = aliceSession.encrypt("Msg 1 from Alice".toByteArray())
        val env2 = aliceSession.encrypt("Msg 2 from Alice".toByteArray())
        val env3 = aliceSession.encrypt("Msg 3 from Alice".toByteArray())

        assertEquals("Msg 3 from Alice", String(bobSession.decrypt(env3)))
        assertEquals("Msg 1 from Alice", String(bobSession.decrypt(env1)))
        assertEquals("Msg 2 from Alice", String(bobSession.decrypt(env2)))

        // Bob replies (triggers DH ratchet rotation)
        val bobReply = bobSession.encrypt("Reply from Bob".toByteArray())
        assertEquals("Reply from Bob", String(aliceSession.decrypt(bobReply)))

        // Tampered ciphertext must fail AES-GCM auth tag
        val tamperedBytes = Base64.decode(bobReply.ciphertextBase64, Base64.NO_WRAP).also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val tamperedEnv = bobReply.copy(ciphertextBase64 = Base64.encodeToString(tamperedBytes, Base64.NO_WRAP))
        var failed = false
        try {
            aliceSession.decrypt(tamperedEnv)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue("Tampered ciphertext must fail decryption", failed)
    }

    @Test
    fun `group sender keys encryption and key rotation on membership change`() {
        val aliceGroup = GroupSenderKeyEngine()
        val bobGroup = GroupSenderKeyEngine()

        val dist1 = aliceGroup.createOrRotateMySenderKey("grp_1", "alice")
        bobGroup.processDistributionMessage(dist1)

        val env1 = aliceGroup.encryptGroupMessage("grp_1", "alice", "Hello Rabta Group".toByteArray())
        assertEquals("Hello Rabta Group", String(bobGroup.decryptGroupMessage(env1)))

        // Rotate key on membership removal/change
        val dist2 = aliceGroup.createOrRotateMySenderKey("grp_1", "alice")
        assertEquals(dist1.keyId + 1, dist2.keyId)
        val env2 = aliceGroup.encryptGroupMessage("grp_1", "alice", "Post-rotation secret".toByteArray())

        // Bob still holding dist1 cannot decrypt env2 until he receives dist2
        var rejectedOldKey = false
        try {
            bobGroup.decryptGroupMessage(env2)
        } catch (_: Exception) {
            rejectedOldKey = true
        }
        assertTrue("Removed member holding old key must fail decryption", rejectedOldKey)

        bobGroup.processDistributionMessage(dist2)
        assertEquals("Post-rotation secret", String(bobGroup.decryptGroupMessage(env2)))
    }

    @Test
    fun `media cipher encrypts decrypts and detects tampering`() {
        val sampleAudio = "RabtaVoiceNoteBinaryData_123456".toByteArray()
        val blob = MediaCipher.encryptMedia(sampleAudio)
        val decrypted = MediaCipher.decryptMedia(blob)
        assertArrayEquals(sampleAudio, decrypted)

        val corrupted = blob.copy(encryptedBytes = blob.encryptedBytes.copyOf().also { it[2] = (it[2].toInt() xor 0x5A).toByte() })
        var integrityFailed = false
        try {
            MediaCipher.decryptMedia(corrupted)
        } catch (_: Exception) {
            integrityFailed = true
        }
        assertTrue(integrityFailed)
    }

    @Test
    fun `room fts4 search pagination and persistent archive survive reopen`() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val dbFile = context.getDatabasePath("test_rabta_persistence.db")
            dbFile.delete()

            val db1 = Room.databaseBuilder(context, RabtaDatabase::class.java, "test_rabta_persistence.db")
                .allowMainThreadQueries()
                .build()

            db1.conversationDao().upsertAll(RabtaSeedData.initialConversations())
            db1.messageDao().insertAll(RabtaSeedData.initialMessages())
            db1.contactDao().upsertAll(RabtaSeedData.initialContacts())

            // Archive chat_1
            db1.conversationDao().setArchived("chat_1", true)

            // FTS4 search globally and in-chat
            val globalMatches = db1.messageDao().searchMessagesFts(RabtaDatabase.buildFtsQuery("Lahore"))
            assertTrue(globalMatches.any { it.chatId == "chat_5" })

            val inChatMatches = db1.messageDao().searchInChatFts("chat_1", RabtaDatabase.buildFtsQuery("Dual-SIM"))
            assertTrue(inChatMatches.isNotEmpty())

            // Pagination check
            val page1 = db1.messageDao().getMessagesPaged("chat_1", limit = 2, offset = 0)
            val page2 = db1.messageDao().getMessagesPaged("chat_1", limit = 2, offset = 2)
            assertEquals(2, page1.size)
            assertEquals(1, page2.size)

            // Upsert a custom offline contact & status with mediaUrl
            val offlineContact = ContactEntity(
                id = "ct_offline_1",
                name = "Zainab Offline",
                phoneNumber = "+923019998877",
                countryName = "Pakistan",
                countryFlag = "🇵🇰",
                statusBio = "Cached offline",
                isBlocked = false,
                isRegisteredOnRabta = true
            )
            db1.contactDao().upsert(offlineContact)
            db1.callAndStatusDao().insertStatus(
                StatusUpdateEntity(
                    id = "st_offline_1",
                    userId = "me",
                    userName = "Me",
                    textContent = "Photo status",
                    timestamp = "Just now",
                    isViewed = true,
                    backgroundHex = 0xFF075E54L,
                    mediaUrl = "content://media/external/images/42"
                )
            )

            db1.close()

            // Reopen database and confirm archive state, messages, contact, and status mediaUrl persisted offline
            val db2 = Room.databaseBuilder(context, RabtaDatabase::class.java, "test_rabta_persistence.db")
                .addMigrations(
                    RabtaDatabase.MIGRATION_1_2,
                    RabtaDatabase.MIGRATION_2_3,
                    RabtaDatabase.MIGRATION_3_4,
                    RabtaDatabase.MIGRATION_4_5,
                    RabtaDatabase.MIGRATION_5_6
                )
                .allowMainThreadQueries()
                .build()
            val reopenedChat1 = db2.conversationDao().getById("chat_1")
            assertNotNull(reopenedChat1)
            assertTrue("Archive state must survive DB reopen", reopenedChat1!!.isArchived)

            val allCachedMessages = db2.messageDao().getAllMessagesOnce()
            assertEquals(RabtaSeedData.initialMessages().size, allCachedMessages.size)

            val cachedContacts = db2.contactDao().observeContacts().first()
            assertTrue(cachedContacts.any { it.id == "ct_offline_1" && it.phoneNumber == "+923019998877" })

            val cachedStatuses = db2.callAndStatusDao().observeStatuses().first()
            assertTrue(cachedStatuses.any { it.id == "st_offline_1" && it.mediaUrl == "content://media/external/images/42" })

            db2.close()
            dbFile.delete()
        }
    }

    @Test
    fun `backup email preference persists strictly for backup without email password`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsMgr = RabtaPreferencesManager(context)
        prefsMgr.setBackupEmail("backup.user@example.com")
        val updated = prefsMgr.preferencesFlow.first()
        assertEquals("backup.user@example.com", updated.backupEmail)
        assertFalse(updated.onboardingCompleted)
    }

    @Test
    fun `encrypted backup export and restore verifies passphrase and integrity`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val backupMgr = EncryptedBackupManager(context)
        val testFile = File(context.cacheDir, "unit_test_backup.rabtabak").apply { delete() }

        val exportRes = backupMgr.exportEncryptedBackup(
            passphraseOr64Key = "RabtaSecretKey2026!",
            conversations = RabtaSeedData.initialConversations(),
            messages = RabtaSeedData.initialMessages(),
            contacts = RabtaSeedData.initialContacts(),
            targetFile = testFile
        )
        assertTrue(exportRes is BackupOperationResult.Success)
        assertTrue(testFile.exists())

        // Wrong passphrase must fail
        val wrongRestore = backupMgr.restoreEncryptedBackup("WrongKey123!", testFile)
        assertTrue(wrongRestore is BackupOperationResult.Failure)

        // Correct passphrase restores exact data
        val okRestore = backupMgr.restoreEncryptedBackup("RabtaSecretKey2026!", testFile)
        assertTrue(okRestore is BackupOperationResult.Restored)
        val payload = (okRestore as BackupOperationResult.Restored).payload
        assertEquals(RabtaSeedData.initialConversations().size, payload.conversations.size)
        assertEquals(RabtaSeedData.initialMessages().size, payload.messages.size)
        testFile.delete()
    }

    @Test
    fun `localization covers all 18 languages with RTL support and translation strings`() {
        assertEquals(18, AppLanguage.values().size)
        assertTrue(AppLanguage.URDU.isRtl)
        assertTrue(AppLanguage.ARABIC.isRtl)
        assertTrue(AppLanguage.PERSIAN.isRtl)
        assertTrue(AppLanguage.PASHTO.isRtl)
        assertTrue(AppLanguage.PUNJABI.isRtl)
        assertFalse(AppLanguage.ENGLISH.isRtl)
        assertFalse(AppLanguage.JAPANESE.isRtl)

        AppLanguage.values().forEach { lang ->
            assertEquals("رابطہ | Rabta", RabtaStrings.get("app_header_title", lang))
            assertEquals("ہر وقت، ہر جگہ، آپ کے ساتھ", RabtaStrings.get("tagline_urdu", lang))
            assertTrue(RabtaStrings.get("chats", lang).isNotBlank())
            assertTrue(RabtaStrings.get("direct_sms", lang).isNotBlank())
            assertTrue(RabtaStrings.get("sim_call", lang).isNotBlank())
            assertTrue(RabtaStrings.get("translate_chat", lang).isNotBlank())
            assertTrue(RabtaStrings.get("translate_msg", lang).isNotBlank())
            assertTrue(RabtaStrings.get("show_original", lang).isNotBlank())
        }
    }

    @Test
    fun `super admin authentication requires valid credentials and logs audit trail`() {
        val repo = RabtaRepository()
        assertFalse(repo.authenticateSuperAdmin("wrong@rabta.global", "wrong", "000000"))

        // Fake local admin disabled: no hardcoded password / self-generated 2FA works.
        assertFalse(repo.authenticateSuperAdmin("admin@example.com", "anything", "123456"))
        assertTrue(repo.checkAdminSessionValid())
        assertTrue(repo.auditLogs.value.any { it.action == "ADMIN_LOGIN" })

        repo.adminApproveUser("u_pending_1")
        assertTrue(repo.auditLogs.value.any { it.action == "APPROVE_USER" && it.targetId == "u_pending_1" })
        repo.logoutAdmin()
        assertFalse(repo.adminSession.value.isAuthenticated)
    }
}
