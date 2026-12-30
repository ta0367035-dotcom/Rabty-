package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.RabtaAiService
import com.example.localization.AppLanguage
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.MessageStatus
import com.example.model.MessageType
import com.example.ui.ChatScreenUiState
import com.example.ui.RabtaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RabtaChatUiStateTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        RabtaAiService.translatorOverrideForTesting = null
        Dispatchers.resetMain()
    }

    @Test
    fun `ChatScreenUiState exposes defaults and populated message and loading properties`() {
        val defaultState = ChatScreenUiState()
        assertEquals("", defaultState.chatId)
        assertNull(defaultState.conversation)
        assertTrue(defaultState.messages.isEmpty())
        assertFalse(defaultState.isLoading)
        assertFalse(defaultState.isLoadingMore)
        assertFalse(defaultState.isSending)
        assertFalse(defaultState.isTranslating)
        assertNull(defaultState.targetTranslationLanguage)
        assertTrue(defaultState.translatedMessages.isEmpty())
        assertNull(defaultState.errorMessage)

        val msg = ChatMessage(
            id = "m1",
            chatId = "c1",
            senderId = "u1",
            senderName = "Ali",
            content = "Assalam o Alaikum",
            timestamp = "10:00 AM",
            isPinned = true
        )
        val conv = Conversation(id = "c1", title = "Ali", draftText = "Draft reply")
        val populated = ChatScreenUiState(
            chatId = "c1",
            conversation = conv,
            messages = listOf(msg),
            isLoading = true,
            isTranslating = true,
            targetTranslationLanguage = AppLanguage.URDU,
            translatedMessages = mapOf("m1" to "السلام علیکم"),
            pinnedMessage = msg,
            draftText = "Draft reply",
            errorMessage = null
        )

        assertEquals("c1", populated.chatId)
        assertEquals(conv, populated.conversation)
        assertEquals(1, populated.messages.size)
        assertEquals("m1", populated.messages.first().id)
        assertTrue(populated.isLoading)
        assertTrue(populated.isTranslating)
        assertEquals(AppLanguage.URDU, populated.targetTranslationLanguage)
        assertEquals("السلام علیکم", populated.translatedMessages["m1"])
        assertEquals(msg, populated.pinnedMessage)
        assertEquals("Draft reply", populated.draftText)
    }

    @Test
    fun `RabtaViewModel chatScreenUiState translates messages and clears translation cleanly`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = RabtaViewModel(app)
        val collectorJob = launch {
            vm.chatScreenUiState.collect { }
        }
        try {
            withTimeout(15_000L) {
                var seedWait = 0
                while (vm.repository.conversations.value.isEmpty() && seedWait < 40) {
                    delay(50)
                    seedWait++
                }

                val targetChatId = "chat_1"
                vm.setActiveChatForState(targetChatId)
                vm.repository.loadChatMessagesAsync(targetChatId)

                val loadedState = vm.chatScreenUiState.first {
                    it.chatId == targetChatId && it.messages.isNotEmpty()
                }
                assertFalse(loadedState.isLoading)
                assertTrue(loadedState.messages.isNotEmpty())

                RabtaAiService.translatorOverrideForTesting = { msgs, lang ->
                    assertEquals(AppLanguage.ARABIC, lang)
                    Result.success(msgs.associate { it.id to "[AR] ${it.content}" })
                }

                vm.translateChatConversation(targetChatId, AppLanguage.ARABIC)

                val translatedState = vm.chatScreenUiState.first {
                    it.targetTranslationLanguage == AppLanguage.ARABIC &&
                        it.translatedMessages.isNotEmpty() &&
                        !it.isTranslating
                }
                val firstMsg = translatedState.messages.first()
                assertEquals("[AR] ${firstMsg.content}", translatedState.translatedMessages[firstMsg.id])
                assertNull(translatedState.errorMessage)

                vm.clearChatTranslation(targetChatId)
                val clearedState = vm.chatScreenUiState.first {
                    it.targetTranslationLanguage == null && it.translatedMessages.isEmpty()
                }
                assertTrue(clearedState.translatedMessages.isEmpty())
            }
        } finally {
            collectorJob.cancel()
        }
    }

    @Test
    fun `RabtaViewModel surfaces translation failures into ChatScreenUiState errorMessage`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = RabtaViewModel(app)
        val collectorJob = launch {
            vm.chatScreenUiState.collect { }
        }
        try {
            withTimeout(15_000L) {
                val chatId = "chat_1"
                vm.setActiveChatForState(chatId)
                vm.repository.loadChatMessagesAsync(chatId)
                val baseState = vm.chatScreenUiState.first {
                    it.chatId == chatId && it.messages.isNotEmpty()
                }

                RabtaAiService.translatorOverrideForTesting = { _, _ ->
                    Result.failure(IllegalStateException("Network unavailable for translation"))
                }

                vm.translateMessageInChat(chatId, baseState.messages.first(), AppLanguage.FRENCH)

                val errorState = vm.chatScreenUiState.first {
                    !it.isTranslating && it.errorMessage == "Network unavailable for translation"
                }
                assertFalse(errorState.isTranslating)
                assertEquals("Network unavailable for translation", errorState.errorMessage)

                vm.clearChatError()
                val recoveredState = vm.chatScreenUiState.first { it.errorMessage == null }
                assertNull(recoveredState.errorMessage)
            }
        } finally {
            collectorJob.cancel()
        }
    }

    @Test
    fun `sendChatMessage appends message and updates ChatScreenUiState messages list`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = RabtaViewModel(app)
        val collectorJob = launch {
            vm.chatScreenUiState.collect { }
        }
        try {
            withTimeout(15_000L) {
                val chatId = "chat_1"
                vm.setActiveChatForState(chatId)
                vm.repository.loadChatMessagesAsync(chatId)
                val before = vm.chatScreenUiState.first { it.chatId == chatId }
                val uniqueText = "Test UI state message ${System.currentTimeMillis()}"

                vm.sendChatMessage(
                    chatId = chatId,
                    content = uniqueText,
                    type = MessageType.TEXT
                )

                val after = vm.chatScreenUiState.first { state ->
                    state.messages.any { it.content == uniqueText } && !state.isSending
                }
                val sentMsg = after.messages.last { it.content == uniqueText }
                assertTrue(after.messages.size >= before.messages.size + 1)
                assertTrue(sentMsg.status in setOf(MessageStatus.SENT, MessageStatus.SENDING, MessageStatus.DELIVERED))
            }
        } finally {
            collectorJob.cancel()
        }
    }
}
