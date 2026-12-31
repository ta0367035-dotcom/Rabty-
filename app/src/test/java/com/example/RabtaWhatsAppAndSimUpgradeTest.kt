package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.RabtaRepository
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.model.CallDirection
import com.example.model.CallType
import com.example.model.MessageType
import com.example.model.RabtaPollCodec
import kotlinx.coroutines.delay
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
class RabtaWhatsAppAndSimUpgradeTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `poll codec encodes parses and toggles votes accurately`() {
        val raw = RabtaPollCodec.createNew("Meeting Time?", listOf("5 PM", "7 PM", "9 PM"))
        val parsed = RabtaPollCodec.parse(raw)
        assertNotNull(parsed)
        assertEquals("Meeting Time?", parsed!!.question)
        assertEquals(3, parsed.options.size)
        assertEquals(0, parsed.totalVotes)

        val votedOnce = RabtaPollCodec.toggleVote(raw, 1)!!
        val parsedAfterVote = RabtaPollCodec.parse(votedOnce)!!
        assertEquals(1, parsedAfterVote.totalVotes)
        assertTrue(parsedAfterVote.options[1].selectedByMe)
        assertEquals(1, parsedAfterVote.options[1].votes)

        // Toggling again unvotes cleanly
        val unvoted = RabtaPollCodec.toggleVote(votedOnce, 1)!!
        val parsedUnvoted = RabtaPollCodec.parse(unvoted)!!
        assertEquals(0, parsedUnvoted.totalVotes)
        assertFalse(parsedUnvoted.options[1].selectedByMe)
    }

    @Test
    fun `repository supports favorites forwarding editing poll voting and starred messages`(): Unit = runBlocking {
        val repo = RabtaRepository(app)
        delay(250)

        val sourceChatId = "chat_1"
        val targetChatId = "chat_2"

        repo.setConversationFavorite(sourceChatId, true)
        assertTrue(repo.conversations.value.first { it.id == sourceChatId }.isFavorite)

        repo.createPollMessage(sourceChatId, "Best Tea?", listOf("Doodh Patti", "Green Tea"))
        delay(120)
        val pollMsg = repo.messages.value[sourceChatId]!!.last { it.type == MessageType.POLL }
        repo.votePoll(sourceChatId, pollMsg.id, 0)
        delay(120)
        val updatedPoll = repo.messages.value[sourceChatId]!!.first { it.id == pollMsg.id }
        assertEquals(1, RabtaPollCodec.parse(updatedPoll.content)?.totalVotes)

        repo.editMessage(sourceChatId, pollMsg.id, updatedPoll.content)
        repo.forwardMessage(targetChatId, updatedPoll)
        delay(120)
        val forwarded = repo.messages.value[targetChatId]!!.last()
        assertTrue(forwarded.content.startsWith("↪️ Forwarded"))

        repo.toggleStarMessage(targetChatId, forwarded.id)
        assertTrue(repo.starredMessages.value.any { it.id == forwarded.id })
    }

    @Test
    fun `direct carrier sms logging status delete call clear and account info summary work`(): Unit = runBlocking {
        val repo = RabtaRepository(app)
        delay(250)

        repo.logDirectCarrierSms("Tariq SIM", "+923009998877", "Offline check-in SMS", simSlot = 0)
        delay(120)
        val smsConv = repo.conversations.value.find { it.recipientPhone.contains("3009998877") }
        assertNotNull(smsConv)
        val smsMsg = repo.messages.value[smsConv!!.id]!!.last()
        assertTrue(smsMsg.content.contains("Direct SMS via SIM 1"))

        repo.addStatus("Temporary status", 0xFF0A5C36L)
        val addedStatusId = repo.statusUpdates.value.first().id
        repo.deleteStatus(addedStatusId)
        assertFalse(repo.statusUpdates.value.any { it.id == addedStatusId })

        repo.addCallRecord("Ahmad", "+923001112233", CallType.SIM_CALL, CallDirection.OUTGOING, simSlotUsed = 1)
        assertTrue(repo.calls.value.isNotEmpty())
        repo.clearCallHistory()
        assertTrue(repo.calls.value.isEmpty())

        repo.recordTermsAcceptance()
        assertEquals(RabtaRepository.TERMS_VERSION, repo.userPreferences.value.termsAcceptedVersion)
        val report = repo.exportAccountInfoSummary()
        assertTrue(report.contains("RABTA ACCOUNT INFORMATION REPORT"))
        assertTrue(report.contains(RabtaRepository.TERMS_VERSION))
    }

    @Test
    fun `two step pin verification change phone validation and localization keys succeed`(): Unit = runBlocking {
        val repo = RabtaRepository(app)
        delay(150)
        repo.setTwoStepPin(true, "246810")
        assertTrue(repo.verifyTwoStepPin("246810"))
        assertFalse(repo.verifyTwoStepPin("000000"))

        assertFalse(repo.applyVerifiedPhoneNumberLocally("12"))
        assertTrue(repo.applyVerifiedPhoneNumberLocally("+923001234567"))
        assertTrue(repo.currentUser.value.phoneNumber.contains("3001234567"))

        val keys = listOf(
            "agree_continue",
            "favorites",
            "starred_messages",
            "terms_conditions",
            "privacy_policy",
            "offline_sim_notice",
            "app_lock",
            "poll",
            "forward",
            "edit"
        )
        listOf(AppLanguage.ENGLISH, AppLanguage.URDU).forEach { lang ->
            keys.forEach { key ->
                val text = RabtaStrings.get(key, lang)
                assertTrue(text.isNotBlank())
                assertTrue(text != key)
            }
        }
    }
}
