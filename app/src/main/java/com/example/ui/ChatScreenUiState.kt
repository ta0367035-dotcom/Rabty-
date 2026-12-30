package com.example.ui

import com.example.localization.AppLanguage
import com.example.model.ChatMessage
import com.example.model.Conversation

/**
 * Immutable UI state representing a Rabta chat conversation screen, including
 * its message list, loading status, translation state, draft, and errors.
 */
data class ChatScreenUiState(
    val chatId: String = "",
    val conversation: Conversation? = null,
    val messages: List<ChatMessage> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isSending: Boolean = false,
    val isTranslating: Boolean = false,
    val targetTranslationLanguage: AppLanguage? = null,
    val translatedMessages: Map<String, String> = emptyMap(),
    val pinnedMessage: ChatMessage? = null,
    val searchQuery: String = "",
    val searchMatches: List<ChatMessage> = emptyList(),
    val draftText: String = "",
    val errorMessage: String? = null
)
