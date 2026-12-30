package com.example

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CountryList
import com.example.data.RabtaRepository
import com.example.data.local.RabtaDatabase
import com.example.data.local.StatusUpdateEntity
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.model.ChatMessage
import com.example.model.MessageStatus
import com.example.util.PdfExportUtil
import com.example.util.RabtaNotificationHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RabtaAuditV5Test {

    @Test
    fun `versionName and versionCode match required 5_0_0 release`() {
        assertEquals("5.0.0", BuildConfig.VERSION_NAME)
        assertEquals(50000, BuildConfig.VERSION_CODE)
    }

    @Test
    fun `country list supports global international dial codes and quick select chips`() {
        assertTrue(CountryList.allCountries.size >= 40)
        val quickCodes = CountryList.quickSelectCountries.map { it.code }
        assertTrue(quickCodes.containsAll(listOf("PK", "SA", "AE", "GB", "US")))
        assertEquals("+92", CountryList.defaultCountry.dialCode)
    }

    @Test
    fun `localization resolves phone_number select_country and sim_call_sms across primary languages`() {
        val keys = listOf("phone_number", "select_country", "verify_number_title", "send_otp_btn", "sim_call_sms")
        val langs = listOf(AppLanguage.ENGLISH, AppLanguage.URDU, AppLanguage.ARABIC, AppLanguage.HINDI)
        langs.forEach { lang ->
            keys.forEach { key ->
                val resolved = RabtaStrings.get(key, lang)
                assertNotEquals("Key $key must not render literally for $lang", key, resolved)
                assertTrue(resolved.isNotBlank())
            }
        }
    }

    @Test
    fun `status updates strictly enforce 24 hour TTL purge`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RabtaDatabase.getInstance(app)
        val repo = RabtaRepository(app)

        val now = System.currentTimeMillis()
        val expiredEpoch = now - (25L * 60L * 60L * 1000L)
        val freshEpoch = now - (1L * 60L * 60L * 1000L)

        db.callAndStatusDao().insertStatus(
            StatusUpdateEntity(
                id = "expired_status_v5",
                userId = "u_old",
                userName = "Old Contact",
                textContent = "Expired 25h ago",
                timestamp = "Yesterday",
                createdAtEpoch = expiredEpoch,
                isViewed = false,
                viewCount = 0,
                backgroundHex = 0xFF0A5C36
            )
        )
        db.callAndStatusDao().insertStatus(
            StatusUpdateEntity(
                id = "fresh_status_v5",
                userId = "u_fresh",
                userName = "Fresh Contact",
                textContent = "Still valid",
                timestamp = "1h ago",
                createdAtEpoch = freshEpoch,
                isViewed = false,
                viewCount = 1,
                backgroundHex = 0xFF0A5C36
            )
        )

        val removed = repo.purgeExpiredStatuses()
        assertTrue("Expired status (>24h) should be purged", removed >= 1)
    }

    @Test
    fun `notification helper registers all four Android notification channels`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        RabtaNotificationHelper.ensureChannels(app)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelIds = manager.notificationChannels.map { it.id }

        assertTrue(
            channelIds.containsAll(
                listOf(
                    RabtaNotificationHelper.CHANNEL_MESSAGES,
                    RabtaNotificationHelper.CHANNEL_GROUPS,
                    RabtaNotificationHelper.CHANNEL_CALLS,
                    RabtaNotificationHelper.CHANNEL_SECURITY
                )
            )
        )
    }

    @Test
    fun `deleteAccountData wipes in-memory state and marks onboarding false`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = RabtaRepository(app)

        repo.openOrCreateChatForContact("Wipe Check", "+966500112233")
        assertTrue(repo.conversations.value.isNotEmpty())

        repo.deleteAccountData()

        assertTrue(repo.conversations.value.isEmpty())
        assertTrue(repo.contacts.value.isEmpty())
        assertTrue(repo.messages.value.isEmpty())
        assertFalse(repo.onboardingCompleted.value)
    }

    @Test
    fun `pdf export creates non-empty valid PDF transcript file`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val messages = listOf(
            ChatMessage(
                id = "m1",
                chatId = "chat_pdf",
                senderId = "user_me",
                senderName = "Tanveer",
                content = "Assalam o Alaikum — Rabta v5.0.0 PDF verification.",
                timestamp = "10:00 AM",
                isFromMe = true,
                status = MessageStatus.READ
            ),
            ChatMessage(
                id = "m2",
                chatId = "chat_pdf",
                senderId = "user_ahmad",
                senderName = "Ahmad",
                content = "Walaikum Assalam!",
                timestamp = "10:01 AM",
                isFromMe = false,
                status = MessageStatus.DELIVERED
            )
        )

        val pdfFile = PdfExportUtil.exportChatToPdf(app, "Rabta_Test_Chat", messages)
        assertNotNull(pdfFile)
        assertTrue(pdfFile!!.exists())
        assertTrue(pdfFile.length() > 100L)
        val header = pdfFile.readBytes().take(4).toByteArray().decodeToString()
        assertEquals("%PDF", header)
        pdfFile.delete()
    }
}
