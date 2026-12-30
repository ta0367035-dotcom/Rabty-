package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CountryList
import com.example.data.RabtaAiService
import com.example.data.RabtaRepository
import com.example.model.AccountStatus
import com.example.model.CallType
import com.example.model.ChatMessage
import com.example.model.MessageType
import com.example.util.PdfExportUtil
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Rabta", appName)
  }

  @Test
  fun `verify countries and default country is Pakistan`() {
    val defaultCountry = CountryList.defaultCountry
    assertEquals("Pakistan", defaultCountry.name)
    assertEquals("+92", defaultCountry.dialCode)
    assertEquals("🇵🇰", defaultCountry.flag)
    assertTrue(CountryList.allCountries.isNotEmpty())
  }

  @Test
  fun `verify rabta repository initialization and messaging`() {
    val repo = RabtaRepository()
    val user = repo.currentUser.value
    assertNotNull(user)
    assertEquals(AccountStatus.APPROVED, user.accountStatus)

    // Test sending message
    repo.sendMessage("chat_ai", "Testing Rabta messaging engine")
    val chatMessages = repo.messages.value["chat_ai"]
    assertNotNull(chatMessages)
    assertTrue(chatMessages!!.any { it.content == "Testing Rabta messaging engine" })
  }

  @Test
  fun `verify pdf transcript generation`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val sampleMessages = listOf(
      ChatMessage(
        id = "m1",
        chatId = "chat_ai",
        senderId = "user_me",
        senderName = "Tanveer Nazam",
        content = "Testing PDF Export from Rabta",
        timestamp = "10:00 AM",
        isFromMe = true
      )
    )
    val pdfFile = PdfExportUtil.exportChatToPdf(context, "Ahmad Khan", sampleMessages)
    assertNotNull(pdfFile)
    assertTrue(pdfFile!!.exists())
    assertTrue(pdfFile.length() > 0)
  }

  @Test
  fun `verify audio transcription and ai chatbot`() = runBlocking {
    val voiceMsg = ChatMessage(
      id = "v1",
      chatId = "chat_5",
      senderId = "chat_5",
      senderName = "Ali Raza",
      content = "Voice note from Lahore conference",
      timestamp = "7:18 PM",
      type = MessageType.VOICE,
      voiceDurationSeconds = 45
    )
    val transcript = RabtaAiService.transcribeVoiceNote(voiceMsg)
    assertNotNull(transcript)
    assertTrue(transcript.isNotBlank())

    val aiResponse = RabtaAiService.generateAiChatResponse("Hello Rabta AI", emptyList())
    assertNotNull(aiResponse)
    assertTrue(aiResponse.content.contains("Rabta AI"))
  }

  @Test
  fun `verify support ticket generation and admin resolution`() {
    val repo = RabtaRepository()
    val ticketId = repo.submitSupportTicket(
      fullName = "Test User",
      email = "test@example.com",
      phone = "+92 300 0000000",
      category = com.example.model.TicketCategory.SIM_CALL,
      subject = "Test SIM Inquiry",
      description = "Inquiry regarding cellular SIM dial-out"
    )
    assertTrue(ticketId.startsWith("RABTA-"))

    val ticket = repo.supportTickets.value.find { it.id == ticketId }
    assertNotNull(ticket)

    repo.adminReplyTicket(ticketId, "Inquiry resolved", com.example.model.TicketStatus.RESOLVED)
    val resolvedTicket = repo.supportTickets.value.find { it.id == ticketId }
    assertEquals(com.example.model.TicketStatus.RESOLVED, resolvedTicket?.status)
  }

  @Test
  fun `verify call record creation`() {
    val repo = RabtaRepository()
    val initialCalls = repo.calls.value.size
    repo.addCallRecord("Sara Malik", "+92 321 4567890", CallType.SIM_CALL)
    assertEquals(initialCalls + 1, repo.calls.value.size)
  }

  @Test
  fun `verify no demo conversations are seeded`() {
    val repo = RabtaRepository()
    val allIds = (repo.conversations.value + repo.archivedConversations.value).map { it.id }
    assertEquals(listOf("chat_ai"), allIds)
    assertTrue(repo.contacts.value.isEmpty())
    assertTrue(repo.calls.value.isEmpty())
    assertTrue(repo.statusUpdates.value.isEmpty())
    allIds.forEach { chatId ->
      val msgs = repo.messages.value[chatId]
      assertTrue("Conversation $chatId should have initial messages", !msgs.isNullOrEmpty())
    }
  }

  @Test
  fun `verify reply, star toggle, delete message, and pin mute unread controls`() {
    val repo = RabtaRepository()
    val initialMsgs = repo.messages.value["chat_ai"].orEmpty()
    assertTrue(initialMsgs.isNotEmpty())
    val firstId = initialMsgs.first().id

    // Star toggle
    repo.toggleStarMessage("chat_ai", firstId)
    assertTrue(repo.messages.value["chat_ai"]!!.first { it.id == firstId }.isStarred)
    repo.toggleStarMessage("chat_ai", firstId)
    assertTrue(!repo.messages.value["chat_ai"]!!.first { it.id == firstId }.isStarred)

    // Reply metadata
    repo.sendMessage(
      chatId = "chat_ai",
      content = "Reply check",
      replyToMessageId = firstId,
      replyToSnippet = "Quoted snippet"
    )
    val sentReply = repo.messages.value["chat_ai"]!!.last()
    assertEquals(firstId, sentReply.replyToMessageId)
    assertEquals("Quoted snippet", sentReply.replyToSnippet)

    // Delete message for me
    repo.deleteMessageForMe("chat_ai", sentReply.id)
    assertTrue(repo.messages.value["chat_ai"]!!.none { it.id == sentReply.id })

    // Mute, unread, pin controls
    repo.setConversationMuted("chat_ai", true)
    assertTrue(repo.conversations.value.first { it.id == "chat_ai" }.isMuted)
    repo.setConversationUnread("chat_ai", 3)
    assertEquals(3, repo.conversations.value.first { it.id == "chat_ai" }.unreadCount)
    repo.setConversationPinned("chat_ai", true)
    assertTrue(repo.conversations.value.first { it.id == "chat_ai" }.isPinned)
  }

  @Test
  fun `verify group creation description members and status view reply flow`() {
    val repo = RabtaRepository()
    val groupId = repo.createGroup(
      title = "Rabta QA Team",
      description = "Testing group chats & sender keys",
      memberNames = listOf("Ahmad Khan", "Sara Malik")
    )
    val createdGroup = repo.conversations.value.find { it.id == groupId }
    assertNotNull(createdGroup)
    assertEquals(3, createdGroup!!.groupMembersCount)
    assertEquals("Testing group chats & sender keys", createdGroup.lastMessage)

    repo.addStatus("QA status", 0xFF085429)
    val status = repo.statusUpdates.value.first()
    // Own status: already viewed by me, view count starts at 0 and only
    // real viewers recorded in Firestore increase it.
    assertTrue(status.isViewed)
    assertEquals(0, status.viewCount)
    repo.markStatusViewed(status.id)
    val updatedStatus = repo.statusUpdates.value.first { it.id == status.id }
    assertTrue(updatedStatus.isViewed)
    assertEquals(0, updatedStatus.viewCount)

    val targetChatId = repo.replyToStatus(updatedStatus, "Great update!")
    val msgs = repo.messages.value[targetChatId].orEmpty()
    assertTrue(msgs.any { it.content == "Great update!" && it.replyToMessageId == status.id })
  }
}
