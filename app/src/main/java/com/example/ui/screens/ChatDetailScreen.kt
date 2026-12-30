package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.RabtaAiService
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.model.*
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.theme.*
import com.example.util.PdfExportUtil
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatDetailScreen(
    viewModel: RabtaViewModel,
    chatId: String,
    language: AppLanguage,
    isEmbeddedPane: Boolean = false
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    if (!isEmbeddedPane) {
        BackHandler { viewModel.navigateBackFromChat() }
    }

    LaunchedEffect(chatId) {
        viewModel.setActiveChatForState(chatId)
    }
    // Leaving this chat stops READ receipts for it (only DELIVERED after).
    DisposableEffect(chatId, isEmbeddedPane) {
        onDispose {
            if (!isEmbeddedPane) viewModel.onChatClosed(chatId)
        }
    }

    val uiState by viewModel.chatScreenUiState.collectAsStateWithLifecycle()
    val conversations by viewModel.repository.conversations.collectAsStateWithLifecycle()
    val archived by viewModel.repository.archivedConversations.collectAsStateWithLifecycle()
    val isOnline by viewModel.isNetworkOnline.collectAsStateWithLifecycle()
    val prefs by viewModel.repository.userPreferences.collectAsStateWithLifecycle()
    val contacts by viewModel.repository.contacts.collectAsStateWithLifecycle()
    val chat = uiState.conversation
        ?: (conversations + archived).find { it.id == chatId }
        ?: conversations.firstOrNull()
        ?: Conversation(id = chatId, title = "Rabta Chat")
    val messageList = uiState.messages

    val targetPhone = chat.recipientPhone.ifEmpty { "+92 301 9876543" }
    val cleanTargetPhone = targetPhone.replace(" ", "")
    val matchingContact = remember(contacts, chat.title, cleanTargetPhone, chat.type, chat.isAiBot) {
        if (chat.type != ConversationType.DIRECT || chat.isAiBot) null
        else contacts.find {
            (cleanTargetPhone.isNotBlank() && it.phoneNumber.replace(" ", "") == cleanTargetPhone) ||
                it.name.equals(chat.title, true)
        }
    }
    val isContactBlocked = matchingContact?.isBlocked == true
    val messageFontSizeSp = when (prefs.chatFontScale) {
        "Small" -> 13f
        "Large" -> 18f
        else -> 15f
    }

    val inChatQuery = uiState.searchQuery
    val inChatMatches = uiState.searchMatches
    var showInChatSearch by remember { mutableStateOf(false) }
    var currentMatchIdx by remember { mutableStateOf(0) }

    val pinnedMessage = uiState.pinnedMessage

    var inputMessage by remember(chatId) { mutableStateOf(uiState.draftText.ifEmpty { chat.draftText }) }
    LaunchedEffect(chatId, uiState.draftText, chat.draftText) {
        val draft = uiState.draftText.ifEmpty { chat.draftText }
        if (inputMessage.isEmpty() && draft.isNotEmpty()) {
            inputMessage = draft
        }
    }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingTimer by remember { mutableStateOf(0) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showChatMenu by remember { mutableStateOf(false) }
    var showAiImageDialog by remember { mutableStateOf(false) }
    var showPrivacyInfoDialog by remember { mutableStateOf(false) }
    var showContactInfoDialog by remember { mutableStateOf(false) }
    var showTranslateLanguageDialog by remember { mutableStateOf(false) }
    var showContactShareDialog by remember { mutableStateOf(false) }
    var showPollCreatorDialog by remember { mutableStateOf(false) }
    var forwardingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessageForActions by remember { mutableStateOf<ChatMessage?>(null) }
    var replyingToMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var fullscreenImageUrl by remember { mutableStateOf<String?>(null) }
    var playingVoiceId by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.sendChatMessage(
                chatId = chatId,
                content = "📷 Photo",
                type = MessageType.IMAGE,
                mediaUrl = uri.toString(),
                replyToMessageId = replyingToMessage?.id,
                replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
            )
            replyingToMessage = null
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.sendChatMessage(
                chatId = chatId,
                content = "🎥 Video Attachment",
                type = MessageType.VIDEO,
                mediaUrl = uri.toString(),
                mediaMimeType = "video/*",
                replyToMessageId = replyingToMessage?.id,
                replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
            )
            replyingToMessage = null
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val (docName, docSize) = resolveDocumentMetadata(context, uri)
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            viewModel.sendChatMessage(
                chatId = chatId,
                content = "📄 Document: $docName",
                type = MessageType.DOCUMENT,
                mediaUrl = uri.toString(),
                mediaMimeType = mime,
                mediaSizeBytes = docSize,
                replyToMessageId = replyingToMessage?.id,
                replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
            )
            replyingToMessage = null
        }
    }

    // Microphone: ask RECORD_AUDIO at runtime before starting a voice note.
    val recordAudioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isRecordingVoice = true
        } else {
            Toast.makeText(context, "Microphone permission is needed for voice notes", Toast.LENGTH_LONG).show()
        }
    }

    // Camera: ask CAMERA at runtime, then capture a real photo to cache and send it.
    var cameraPhotoUri by remember { mutableStateOf<Uri?>(null) }
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = cameraPhotoUri
        if (success && uri != null) {
            viewModel.sendChatMessage(
                chatId = chatId,
                content = "📷 Photo",
                type = MessageType.IMAGE,
                mediaUrl = uri.toString(),
                replyToMessageId = replyingToMessage?.id,
                replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
            )
            replyingToMessage = null
        }
        cameraPhotoUri = null
    }
    val startCameraCapture: () -> Unit = {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "rabta_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        cameraPhotoUri = uri
        cameraCaptureLauncher.launch(uri)
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCameraCapture()
        } else {
            Toast.makeText(context, "Camera permission is needed to take a photo", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(messageList.size) {
        if (messageList.isNotEmpty() && !showInChatSearch) {
            listState.animateScrollToItem(messageList.size - 1)
        }
    }

    LaunchedEffect(isRecordingVoice) {
        if (isRecordingVoice) {
            recordingTimer = 0
            while (isRecordingVoice) {
                delay(1000)
                recordingTimer++
            }
        }
    }

    LaunchedEffect(playingVoiceId) {
        val currentId = playingVoiceId ?: return@LaunchedEffect
        val dur = messageList.find { it.id == currentId }?.voiceDurationSeconds?.coerceIn(3, 15) ?: 5
        delay(dur * 1000L)
        if (playingVoiceId == currentId) playingVoiceId = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RabtaGreenPrimary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    if (!isEmbeddedPane) {
                        IconButton(
                            onClick = { viewModel.navigateBackFromChat() },
                            modifier = Modifier.testTag("btn_chat_back")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                title = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showContactInfoDialog = true }
                            .testTag("chat_header_info"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(RabtaGreenSecondary)
                                .clickable { showContactInfoDialog = true }
                                .testTag("chat_header_avatar"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (chat.avatarUrl.isNotBlank()) {
                                AsyncImage(
                                    model = chat.avatarUrl,
                                    contentDescription = chat.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else if (chat.type == ConversationType.GROUP) {
                                Icon(Icons.Default.Groups, contentDescription = chat.title, tint = Color.White, modifier = Modifier.size(20.dp))
                            } else {
                                Text(
                                    text = chat.title.take(1).uppercase(),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = chat.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subText = when {
                            chat.isAiBot -> "Rabta AI • Active"
                            chat.type == ConversationType.GROUP -> "${chat.groupMembersCount} members • Tap for info"
                            chat.isOnline -> "online"
                            else -> "Tap for contact info"
                        }
                        Text(
                            text = subText,
                            fontSize = 11.sp,
                            color = RabtaGoldLight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            showTranslateLanguageDialog = true
                        },
                        modifier = Modifier.testTag("btn_translate_chat")
                    ) {
                        Icon(
                            Icons.Default.Translate,
                            contentDescription = RabtaStrings.get("translate_chat", language)
                        )
                    }
                    IconButton(
                        onClick = { viewModel.startCall(chat.title, targetPhone, CallType.VIDEO) },
                        modifier = Modifier.testTag("action_video_call")
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = "Internet video call (coming soon)")
                    }
                    IconButton(
                        onClick = { viewModel.startCall(chat.title, targetPhone, CallType.AUDIO) },
                        modifier = Modifier.testTag("action_audio_call")
                    ) {
                        Icon(Icons.Default.Call, contentDescription = "Internet voice call (coming soon)")
                    }
                    Box {
                        IconButton(
                            onClick = { showChatMenu = true },
                            modifier = Modifier.testTag("btn_chat_more")
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Chat Options")
                        }
                        DropdownMenu(expanded = showChatMenu, onDismissRequest = { showChatMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(RabtaStrings.get("translate_chat", language)) },
                                leadingIcon = { Icon(Icons.Default.Translate, contentDescription = null, tint = RabtaGreenPrimary) },
                                onClick = { showChatMenu = false; showTranslateLanguageDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Search in Chat") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                onClick = { showChatMenu = false; showInChatSearch = !showInChatSearch }
                            )
                            DropdownMenuItem(
                                text = { Text("Dual-SIM Call") },
                                leadingIcon = { Icon(Icons.Default.PhoneInTalk, contentDescription = null, tint = RabtaSimBlue) },
                                onClick = { showChatMenu = false; viewModel.promptSimCall(chat.title, targetPhone) }
                            )
                            DropdownMenuItem(
                                text = { Text("Direct SMS") },
                                leadingIcon = { Icon(Icons.Default.Sms, contentDescription = null, tint = RabtaSimAmber) },
                                onClick = { showChatMenu = false; viewModel.promptSimSms(chat.title, targetPhone) }
                            )
                            DropdownMenuItem(
                                text = { Text(if (chat.type == ConversationType.GROUP) "Group Info" else "Contact Info") },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                onClick = { showChatMenu = false; showContactInfoDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Message Privacy") },
                                leadingIcon = { Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = RabtaGreenPrimary) },
                                onClick = { showChatMenu = false; showPrivacyInfoDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Export Chat PDF") },
                                leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = RabtaGreenPrimary) },
                                onClick = {
                                    showChatMenu = false
                                    val pdf = PdfExportUtil.exportChatToPdf(context, chat.title, messageList)
                                    if (pdf != null) PdfExportUtil.openOrSharePdf(context, pdf)
                                    else Toast.makeText(context, "PDF export failed", Toast.LENGTH_SHORT).show()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (chat.isArchived) "Unarchive Chat" else "Archive Chat") },
                                leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                                onClick = {
                                    showChatMenu = false
                                    val archiving = !chat.isArchived
                                    viewModel.repository.setConversationArchived(chat.id, archiving)
                                    if (archiving) viewModel.navigateBackFromChat()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Clear Chat") },
                                leadingIcon = { Icon(Icons.Default.DeleteSweep, contentDescription = null) },
                                onClick = {
                                    showChatMenu = false
                                    viewModel.repository.clearChatMessages(chatId)
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Loading / Translating Progress Indicator
            if (uiState.isLoading || uiState.isTranslating) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_loading_indicator"),
                    color = RabtaGreenPrimary
                )
            }

            // Dismissible Translation or Chat Error Banner
            uiState.errorMessage?.let { errMsg ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_error_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = errMsg,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { viewModel.clearChatError() },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Dismiss error",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Active Chat Translation Banner
            uiState.targetTranslationLanguage?.let { targetLang ->
                Surface(
                    color = RabtaGreenPrimary.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_translation_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Translate,
                            contentDescription = null,
                            tint = RabtaGreenPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (uiState.isTranslating) {
                                RabtaStrings.get("translating", language)
                            } else {
                                "${RabtaStrings.get("translated_to", language)} ${targetLang.nativeName} (${targetLang.displayName})"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = RabtaGreenPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { viewModel.clearChatTranslation(chatId) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.testTag("btn_show_original_chat")
                        ) {
                            Text(
                                text = RabtaStrings.get("show_original", language),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = RabtaGreenPrimary
                            )
                        }
                    }
                }
            }

            // In-Chat FTS4 Search Bar
            AnimatedVisibility(visible = showInChatSearch) {
                Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = inChatQuery,
                            onValueChange = {
                                currentMatchIdx = 0
                                viewModel.updateInChatSearch(chatId, it)
                            },
                            placeholder = { Text("Find in messages...", fontSize = 13.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("in_chat_search_input")
                        )
                        if (inChatMatches.isNotEmpty()) {
                            Text(
                                text = "${currentMatchIdx + 1}/${inChatMatches.size}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            IconButton(onClick = {
                                currentMatchIdx = (currentMatchIdx + 1) % inChatMatches.size
                                val targetId = inChatMatches[currentMatchIdx].id
                                val listIdx = messageList.indexOfFirst { it.id == targetId }
                                if (listIdx >= 0) coroutineScope.launch { listState.animateScrollToItem(listIdx) }
                            }) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match")
                            }
                        }
                        IconButton(onClick = {
                            showInChatSearch = false
                            viewModel.updateInChatSearch(chatId, "")
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Close search")
                        }
                    }
                }
            }

            // Offline Auto-Fallback Banner for Simple SIM Call & Direct SMS
            if (!isOnline && prefs.autoSimFallbackEnabled && !chat.isAiBot) {
                Surface(
                    color = RabtaSimAmber.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("offline_sim_fallback_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.WifiOff,
                            contentDescription = null,
                            tint = RabtaSimAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = RabtaStrings.get("offline_sim_notice", language),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                viewModel.promptSimCall(
                                    chat.title,
                                    targetPhone,
                                    fallbackReason = "No internet — calling via cellular SIM"
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("btn_banner_sim_call")
                        ) {
                            Text("SIM Call", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RabtaSimBlue)
                        }
                        TextButton(
                            onClick = {
                                viewModel.promptSimSms(
                                    chat.title,
                                    targetPhone,
                                    initialSmsBody = inputMessage,
                                    fallbackReason = "Offline mode — send your message as Direct SMS"
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("btn_banner_direct_sms")
                        ) {
                            Text("Direct SMS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RabtaSimAmber)
                        }
                    }
                }
            }

            // Blocked Contact Banner
            if (isContactBlocked && matchingContact != null) {
                Surface(
                    color = RabtaCallRed.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("blocked_contact_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Block, contentDescription = null, tint = RabtaCallRed, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "You blocked ${chat.title}. Unblock to resume messaging.",
                            fontSize = 12.sp,
                            color = RabtaCallRed,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { viewModel.repository.toggleBlockedContact(matchingContact.id, false) },
                            modifier = Modifier.testTag("btn_unblock_inline")
                        ) {
                            Text("Unblock", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = RabtaGreenPrimary)
                        }
                    }
                }
            }

            // Clickable privacy + disappearing status banner
            Box(
                modifier = Modifier.fillMaxWidth().padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = RabtaGold.copy(alpha = 0.14f),
                    modifier = Modifier.clickable { showPrivacyInfoDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFFB45309), modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        val disappearingTag = when (chat.disappearingSeconds) {
                            86400L -> " • Disappearing 24h"
                            604800L -> " • Disappearing 7d"
                            else -> ""
                        }
                        Text(
                            text = "Protected in transit via Firebase$disappearingTag • Tap for details",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Pinned Message Banner (persisted in Room)
            AnimatedVisibility(visible = pinnedMessage != null) {
                pinnedMessage?.let { pinned ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val idx = messageList.indexOfFirst { it.id == pinned.id }
                                if (idx >= 0) coroutineScope.launch { listState.animateScrollToItem(idx) }
                            }
                            .testTag("pinned_message_banner")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = "Pinned",
                                tint = RabtaGreenPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Pinned by ${pinned.senderName}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = RabtaGreenPrimary)
                                Text(pinned.content, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(
                                onClick = { viewModel.repository.togglePinMessage(chatId, pinned.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Unpin message", modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            // Message List
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messageList.size >= 20) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { viewModel.loadEarlierMessages(chatId) }) {
                                Text("Load earlier messages", fontSize = 12.sp, color = RabtaGreenPrimary)
                            }
                        }
                    }
                }

                if (messageList.isEmpty() && !uiState.isLoading) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Send an encrypted message to start chatting with ${chat.title}.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                items(messageList, key = { it.id }) { msg ->
                    val isMatched = inChatQuery.isNotBlank() && inChatMatches.any { it.id == msg.id }
                    val isSelected = selectedMessageForActions?.id == msg.id
                    MessageBubble(
                        message = msg,
                        translatedText = uiState.translatedMessages[msg.id],
                        showSenderName = chat.type == ConversationType.GROUP && !msg.isFromMe,
                        highlightQuery = inChatQuery,
                        isHighlightedMatch = isMatched || isSelected,
                        isPlayingAudio = playingVoiceId == msg.id,
                        messageFontSizeSp = messageFontSizeSp,
                        onBubbleTap = {
                            selectedMessageForActions = if (isSelected) null else msg
                        },
                        onImageTap = { url -> fullscreenImageUrl = url },
                        onToggleVoicePlay = {
                            playingVoiceId = if (playingVoiceId == msg.id) null else msg.id
                        },
                        onVotePoll = { optIndex ->
                            viewModel.votePollOption(chatId, msg.id, optIndex)
                        },
                        onTranscribe = { viewModel.repository.transcribeMessage(chatId, msg.id) }
                    )
                }
            }

            // Message Action & Emoji Bar (when a message is selected)
            AnimatedVisibility(visible = selectedMessageForActions != null) {
                val targetMsg = selectedMessageForActions
                Surface(tonalElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            listOf("❤️", "👍", "😂", "😮", "😢", "🙏").forEach { emoji ->
                                Text(
                                    text = emoji,
                                    fontSize = 22.sp,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            targetMsg?.let { m ->
                                                val nextReaction = if (m.reaction == emoji) null else emoji
                                                viewModel.repository.reactToMessage(chatId, m.id, nextReaction)
                                            }
                                            selectedMessageForActions = null
                                        }
                                        .padding(6.dp)
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            TextButton(onClick = {
                                replyingToMessage = targetMsg
                                selectedMessageForActions = null
                            }) {
                                Icon(Icons.Default.Reply, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Reply", fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = {
                                    targetMsg?.let { m -> viewModel.translateMessageInChat(chatId, m, language) }
                                    selectedMessageForActions = null
                                },
                                modifier = Modifier.testTag("btn_translate_single_message")
                            ) {
                                Icon(Icons.Default.Translate, contentDescription = null, tint = RabtaGreenPrimary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(RabtaStrings.get("translate_msg", language), fontSize = 12.sp, color = RabtaGreenPrimary)
                            }
                            TextButton(onClick = {
                                targetMsg?.let { m ->
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val textToCopy = uiState.translatedMessages[m.id] ?: m.content
                                    cb.setPrimaryClip(ClipData.newPlainText("Rabta Message", textToCopy))
                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                }
                                selectedMessageForActions = null
                            }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copy", fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = {
                                    forwardingMessage = targetMsg
                                    selectedMessageForActions = null
                                },
                                modifier = Modifier.testTag("btn_msg_forward")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(RabtaStrings.get("forward", language), fontSize = 12.sp)
                            }
                            if (targetMsg?.isFromMe == true && targetMsg.type == MessageType.TEXT) {
                                TextButton(
                                    onClick = {
                                        editingMessage = targetMsg
                                        selectedMessageForActions = null
                                    },
                                    modifier = Modifier.testTag("btn_msg_edit")
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(RabtaStrings.get("edit", language), fontSize = 12.sp)
                                }
                            }
                            TextButton(onClick = {
                                targetMsg?.let { m -> viewModel.repository.toggleStarMessage(chatId, m.id) }
                                selectedMessageForActions = null
                            }) {
                                Icon(
                                    if (targetMsg?.isStarred == true) Icons.Default.Star else Icons.Default.StarOutline,
                                    contentDescription = null,
                                    tint = RabtaGoldDark,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (targetMsg?.isStarred == true) "Unstar" else "Star", fontSize = 12.sp)
                            }
                            TextButton(onClick = {
                                targetMsg?.let { m -> viewModel.repository.togglePinMessage(chatId, m.id) }
                                selectedMessageForActions = null
                            }) {
                                Icon(
                                    Icons.Default.PushPin,
                                    contentDescription = null,
                                    tint = RabtaGreenPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(if (targetMsg?.isPinned == true) "Unpin" else "Pin", fontSize = 11.sp)
                            }
                            TextButton(onClick = {
                                targetMsg?.let { m -> viewModel.repository.deleteMessageForMe(chatId, m.id) }
                                selectedMessageForActions = null
                            }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = RabtaCallRed, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", fontSize = 12.sp, color = RabtaCallRed)
                            }
                        }
                    }
                }
            }

            // Reply Preview Banner above Composer
            AnimatedVisibility(visible = replyingToMessage != null) {
                replyingToMessage?.let { rep ->
                    Surface(
                        color = RabtaGreenPrimary.copy(alpha = 0.1f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.width(3.dp).height(28.dp).background(RabtaGreenPrimary))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rep.senderName, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RabtaGreenPrimary)
                                Text(rep.content, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { replyingToMessage = null }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel Reply", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // Quick Emoji Panel
            AnimatedVisibility(visible = showEmojiPicker) {
                Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("😀", "😂", "❤️", "👍", "🙏", "🎉", "🇵🇰", "🌙", "✨", "📞", "🤝", "✅").forEach { em ->
                            Text(
                                text = em,
                                fontSize = 22.sp,
                                modifier = Modifier
                                    .clickable { inputMessage += em }
                                    .padding(4.dp)
                            )
                        }
                    }
                }
            }

            // Attachments Sheet (2 organized WhatsApp-style rows)
            AnimatedVisibility(visible = showAttachmentMenu) {
                Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 6.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            AttachmentIcon(Icons.Default.Image, "Photo", Color(0xFF9333EA)) {
                                showAttachmentMenu = false
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                            AttachmentIcon(Icons.Default.Videocam, "Video", Color(0xFF2563EB)) {
                                showAttachmentMenu = false
                                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            }
                            AttachmentIcon(Icons.Default.Description, "Document", Color(0xFF4F46E5)) {
                                showAttachmentMenu = false
                                documentPicker.launch(arrayOf("application/pdf", "text/*", "application/*"))
                            }
                            AttachmentIcon(Icons.Default.Contacts, "Contact", Color(0xFF0EA5E9)) {
                                showAttachmentMenu = false
                                showContactShareDialog = true
                            }
                            AttachmentIcon(Icons.Default.Poll, RabtaStrings.get("poll", language), RabtaGreenPrimary) {
                                showAttachmentMenu = false
                                showPollCreatorDialog = true
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            AttachmentIcon(Icons.Default.CameraAlt, "Camera", Color(0xFF0F766E)) {
                                showAttachmentMenu = false
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    startCameraCapture()
                                } else {
                                    cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                            AttachmentIcon(Icons.Default.LocationOn, "Location", Color(0xFF16A34A)) {
                                showAttachmentMenu = false
                                viewModel.sendChatMessage(
                                    chatId = chatId,
                                    content = "📍 Shared Pin: Islamabad (33.72° N, 73.05° E)",
                                    type = MessageType.LOCATION,
                                    replyToMessageId = replyingToMessage?.id,
                                    replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
                                )
                                replyingToMessage = null
                            }
                            AttachmentIcon(Icons.Default.AutoAwesome, "AI Sticker", RabtaGoldDark) {
                                showAttachmentMenu = false
                                showAiImageDialog = true
                            }
                            AttachmentIcon(Icons.Default.Sms, "Direct SMS", RabtaSimAmber) {
                                showAttachmentMenu = false
                                viewModel.promptSimSms(
                                    chat.title,
                                    targetPhone,
                                    initialSmsBody = inputMessage,
                                    fallbackReason = if (!isOnline) "Offline mode — send your message as Direct SMS" else null
                                )
                            }
                            AttachmentIcon(Icons.Default.PictureAsPdf, "PDF Export", Color(0xFFDC2626)) {
                                showAttachmentMenu = false
                                val pdf = PdfExportUtil.exportChatToPdf(context, chat.title, messageList)
                                if (pdf != null) PdfExportUtil.openOrSharePdf(context, pdf)
                            }
                        }
                    }
                }
            }

            // Bottom Composer
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!isEmbeddedPane) Modifier.navigationBarsPadding() else Modifier)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRecordingVoice) {
                        IconButton(
                            onClick = { isRecordingVoice = false },
                            modifier = Modifier.testTag("btn_cancel_voice_note")
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Cancel Voice", tint = RabtaCallRed)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(RabtaCallRed))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Recording: 00:${if (recordingTimer < 10) "0$recordingTimer" else recordingTimer}",
                                fontSize = 14.sp,
                                color = RabtaCallRed
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                val duration = if (recordingTimer > 0) recordingTimer else 5
                                isRecordingVoice = false
                                viewModel.sendChatMessage(
                                    chatId = chatId,
                                    content = "🎤 Voice message (0:${if (duration < 10) "0$duration" else duration})",
                                    type = MessageType.VOICE,
                                    voiceDuration = duration,
                                    replyToMessageId = replyingToMessage?.id,
                                    replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
                                )
                                replyingToMessage = null
                            },
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(RabtaGreenPrimary).testTag("btn_send_voice_note")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Voice", tint = Color.White)
                        }
                    } else {
                        IconButton(
                            onClick = {
                                showEmojiPicker = !showEmojiPicker
                                if (showEmojiPicker) showAttachmentMenu = false
                            },
                            modifier = Modifier.size(40.dp).testTag("btn_emoji_picker")
                        ) {
                            Icon(Icons.Outlined.Mood, contentDescription = "Emoji", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(
                            onClick = {
                                showAttachmentMenu = !showAttachmentMenu
                                if (showAttachmentMenu) showEmojiPicker = false
                            },
                            modifier = Modifier.size(40.dp).testTag("btn_attachment")
                        ) {
                            Icon(Icons.Default.AttachFile, contentDescription = "Attach", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedTextField(
                            value = inputMessage,
                            onValueChange = {
                                inputMessage = it
                                viewModel.repository.saveConversationDraft(chatId, it)
                            },
                            placeholder = {
                                Text(
                                    when {
                                        isContactBlocked -> "Unblock contact to send message"
                                        chat.isAiBot -> "Ask Rabta AI..."
                                        else -> RabtaStrings.get("type_message", language)
                                    },
                                    fontSize = 14.sp
                                )
                            },
                            enabled = !isContactBlocked,
                            keyboardOptions = if (prefs.enterIsSend) {
                                KeyboardOptions(imeAction = ImeAction.Send)
                            } else {
                                KeyboardOptions.Default
                            },
                            keyboardActions = if (prefs.enterIsSend) {
                                KeyboardActions(onSend = {
                                    if (!isContactBlocked && inputMessage.isNotBlank()) {
                                        val text = inputMessage.trim()
                                        inputMessage = ""
                                        viewModel.sendChatMessage(
                                            chatId = chatId,
                                            content = text,
                                            type = MessageType.TEXT,
                                            replyToMessageId = replyingToMessage?.id,
                                            replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
                                        )
                                        replyingToMessage = null
                                    }
                                })
                            } else {
                                KeyboardActions.Default
                            },
                            modifier = Modifier.weight(1f).testTag("chat_text_input"),
                            shape = RoundedCornerShape(24.dp),
                            maxLines = 4
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        if (inputMessage.isNotBlank()) {
                            IconButton(
                                enabled = !isContactBlocked,
                                onClick = {
                                    val text = inputMessage.trim()
                                    inputMessage = ""
                                    viewModel.sendChatMessage(
                                        chatId = chatId,
                                        content = text,
                                        type = MessageType.TEXT,
                                        replyToMessageId = replyingToMessage?.id,
                                        replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
                                    )
                                    replyingToMessage = null
                                },
                                modifier = Modifier.size(48.dp).clip(CircleShape).background(RabtaGreenPrimary).testTag("btn_send_message")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
                            }
                        } else {
                            IconButton(
                                enabled = !isContactBlocked,
                                onClick = {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                        isRecordingVoice = true
                                    } else {
                                        recordAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                modifier = Modifier.size(48.dp).clip(CircleShape).background(RabtaGreenPrimary).testTag("btn_record_voice")
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = "Record Voice", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showContactInfoDialog) {
        val starredCount = remember(messageList) { messageList.count { it.isStarred } }
        AlertDialog(
            onDismissRequest = { showContactInfoDialog = false },
            title = {
                Text(
                    if (chat.type == ConversationType.GROUP) "Group Info" else "Contact Info",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(RabtaGreenSecondary)
                            .align(Alignment.CenterHorizontally),
                        contentAlignment = Alignment.Center
                    ) {
                        if (chat.avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = chat.avatarUrl,
                                contentDescription = chat.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(chat.title.take(1).uppercase(), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(chat.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = RabtaGreenPrimary)
                    val profileBio = matchingContact?.statusBio.orEmpty()
                    if (profileBio.isNotBlank()) {
                        Text(profileBio, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (chat.recipientPhone.isNotBlank()) {
                        Text(chat.recipientPhone, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (chat.type == ConversationType.GROUP) {
                        Text("${chat.groupMembersCount} Encrypted Group Participants", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { showContactInfoDialog = false; viewModel.startCall(chat.title, targetPhone, CallType.AUDIO) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Internet", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { showContactInfoDialog = false; viewModel.promptSimCall(chat.title, targetPhone) },
                            modifier = Modifier.weight(1f)
                        ) { Text("SIM Call", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { showContactInfoDialog = false; viewModel.promptSimSms(chat.title, targetPhone) },
                            modifier = Modifier.weight(1f)
                        ) { Text("SMS", fontSize = 12.sp) }
                    }

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Favorite Chat", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = chat.isFavorite,
                            onCheckedChange = { viewModel.repository.setConversationFavorite(chat.id, it) },
                            modifier = Modifier.testTag("switch_chat_favorite")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Mute Notifications", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = chat.isMuted,
                            onCheckedChange = { viewModel.repository.setConversationMuted(chat.id, it) }
                        )
                    }

                    Text("Disappearing Messages Timer", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0L to "Off", 86400L to "24 Hours", 604800L to "7 Days").forEach { (sec, label) ->
                            FilterChip(
                                selected = chat.disappearingSeconds == sec,
                                onClick = { viewModel.repository.setChatDisappearingTimer(chat.id, sec) },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            showContactInfoDialog = false
                            viewModel.navigateTo(Screen.STARRED_MESSAGES)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("btn_info_starred_messages")
                    ) {
                        Icon(Icons.Default.Star, contentDescription = null, tint = RabtaGoldDark, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Starred Messages ($starredCount)", fontSize = 12.sp, color = RabtaGoldDark)
                    }
                    OutlinedButton(
                        onClick = { showContactInfoDialog = false; showPrivacyInfoDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Message Privacy", fontSize = 12.sp)
                    }
                    if (matchingContact != null) {
                        OutlinedButton(
                            onClick = {
                                viewModel.repository.toggleBlockedContact(matchingContact.id, !matchingContact.isBlocked)
                                showContactInfoDialog = false
                            },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (matchingContact.isBlocked) RabtaGreenPrimary else RabtaCallRed
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("btn_info_block_toggle")
                        ) {
                            Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (matchingContact.isBlocked) "Unblock ${chat.title}" else "Block ${chat.title}", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showContactInfoDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPrivacyInfoDialog) {
        val info = remember(chatId) { viewModel.repository.getChatEncryptionInfo(chatId) }
        AlertDialog(
            onDismissRequest = { showPrivacyInfoDialog = false },
            icon = { Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = RabtaGreenPrimary, modifier = Modifier.size(36.dp)) },
            title = { Text("Message Privacy", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(info.protocolName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = RabtaGreenPrimary)
                    Text(
                        "Privacy protection for messages is still being checked on real phones, so no promise is made here yet.",
                        fontSize = 12.sp
                    )
                    Text(
                        "Never share your SMS verification code with anyone.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyInfoDialog = false }) { Text("Done") }
            }
        )
    }

    if (showAiImageDialog) {
        var stickerPrompt by remember { mutableStateOf("Emerald crescent & gold calligraphy sticker") }
        AlertDialog(
            onDismissRequest = { showAiImageDialog = false },
            title = { Text("Create AI Sticker", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = stickerPrompt, onValueChange = { stickerPrompt = it }, label = { Text("Prompt") }) },
            confirmButton = {
                Button(
                    onClick = {
                        showAiImageDialog = false
                        viewModel.sendAiGeneratedSticker(chatId, stickerPrompt)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary)
                ) { Text("Generate & Send") }
            },
            dismissButton = { TextButton(onClick = { showAiImageDialog = false }) { Text("Cancel") } }
        )
    }

    if (showTranslateLanguageDialog) {
        var langSearch by remember { mutableStateOf("") }
        val filteredLanguages = remember(langSearch) {
            val q = langSearch.trim()
            if (q.isEmpty()) AppLanguage.values().toList()
            else AppLanguage.values().filter {
                it.displayName.contains(q, ignoreCase = true) ||
                    it.nativeName.contains(q, ignoreCase = true) ||
                    it.code.contains(q, ignoreCase = true)
            }
        }
        val translateSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTranslateLanguageDialog = false },
            sheetState = translateSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Translate, contentDescription = null, tint = RabtaGreenPrimary)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = RabtaStrings.get("translate_chat", language),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (uiState.targetTranslationLanguage != null) {
                        TextButton(onClick = {
                            showTranslateLanguageDialog = false
                            viewModel.clearChatTranslation(chatId)
                        }) {
                            Text(RabtaStrings.get("show_original", language), color = RabtaGreenPrimary)
                        }
                    }
                    TextButton(onClick = { showTranslateLanguageDialog = false }) {
                        Text("Close")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = langSearch,
                    onValueChange = { langSearch = it },
                    placeholder = { Text(RabtaStrings.get("search_languages", language), fontSize = 13.sp) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_translate_lang_search")
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    items(filteredLanguages, key = { it.code }) { targetLang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showTranslateLanguageDialog = false
                                    viewModel.translateChatConversation(chatId, targetLang)
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                                .testTag("chat_translate_option_${targetLang.code}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = targetLang.nativeName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = targetLang.displayName,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }
        }
    }

    fullscreenImageUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { fullscreenImageUrl = null },
            title = { Text("Encrypted Photo", fontWeight = FontWeight.Bold) },
            text = {
                AsyncImage(
                    model = url,
                    contentDescription = "Full size photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(12.dp))
                )
            },
            confirmButton = {
                TextButton(onClick = { fullscreenImageUrl = null }) { Text("Close") }
            }
        )
    }

    if (showContactShareDialog) {
        AlertDialog(
            onDismissRequest = { showContactShareDialog = false },
            title = { Text("Share Contact Card", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (contacts.isEmpty()) {
                        Text("No contacts cached yet. Sync contacts in Settings first.", fontSize = 13.sp)
                    } else {
                        contacts.forEach { ct ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    viewModel.sendChatMessage(
                                        chatId = chatId,
                                        content = "👤 Contact Card\n${ct.name}\n${ct.phoneNumber}",
                                        type = MessageType.CONTACT,
                                        replyToMessageId = replyingToMessage?.id,
                                        replyToSnippet = replyingToMessage?.let { "${it.senderName}: ${it.content.take(50)}" }
                                    )
                                    replyingToMessage = null
                                    showContactShareDialog = false
                                }
                            ) {
                                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(ct.countryFlag, fontSize = 18.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(ct.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        Text(ct.phoneNumber, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showContactShareDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPollCreatorDialog) {
        var pollQuestion by remember { mutableStateOf("") }
        var opt1 by remember { mutableStateOf("") }
        var opt2 by remember { mutableStateOf("") }
        var opt3 by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPollCreatorDialog = false },
            title = { Text("Create WhatsApp-Style Poll", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pollQuestion,
                        onValueChange = { pollQuestion = it },
                        label = { Text("Poll Question") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("poll_question_input")
                    )
                    OutlinedTextField(
                        value = opt1,
                        onValueChange = { opt1 = it },
                        label = { Text("Option 1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("poll_opt1_input")
                    )
                    OutlinedTextField(
                        value = opt2,
                        onValueChange = { opt2 = it },
                        label = { Text("Option 2") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("poll_opt2_input")
                    )
                    OutlinedTextField(
                        value = opt3,
                        onValueChange = { opt3 = it },
                        label = { Text("Option 3 (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("poll_opt3_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pollQuestion.isNotBlank() && opt1.isNotBlank() && opt2.isNotBlank(),
                    onClick = {
                        viewModel.sendPollMessage(chatId, pollQuestion, listOf(opt1, opt2, opt3))
                        showPollCreatorDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    modifier = Modifier.testTag("btn_send_poll")
                ) { Text("Send Poll") }
            },
            dismissButton = {
                TextButton(onClick = { showPollCreatorDialog = false }) { Text("Cancel") }
            }
        )
    }

    forwardingMessage?.let { srcMsg ->
        val otherChats = remember(conversations, chatId) { conversations.filter { it.id != chatId } }
        AlertDialog(
            onDismissRequest = { forwardingMessage = null },
            title = { Text("Forward Message To...", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    otherChats.forEach { targetConv ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth().clickable {
                                viewModel.forwardChatMessage(targetConv.id, srcMsg)
                                Toast.makeText(context, "Forwarded to ${targetConv.title}", Toast.LENGTH_SHORT).show()
                                forwardingMessage = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(targetConv.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null, tint = RabtaGreenPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { forwardingMessage = null }) { Text("Cancel") }
            }
        )
    }

    editingMessage?.let { editTarget ->
        var editedText by remember(editTarget.id) { mutableStateOf(editTarget.content) }
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text("Edit Message", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    label = { Text("Updated message") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("edit_message_input")
                )
            },
            confirmButton = {
                Button(
                    enabled = editedText.isNotBlank(),
                    onClick = {
                        viewModel.editChatMessage(chatId, editTarget.id, editedText)
                        editingMessage = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    modifier = Modifier.testTag("btn_save_edited_message")
                ) { Text("Save Edit") }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun MessageBubble(
    message: ChatMessage,
    translatedText: String? = null,
    showSenderName: Boolean = false,
    highlightQuery: String = "",
    isHighlightedMatch: Boolean = false,
    isPlayingAudio: Boolean = false,
    messageFontSizeSp: Float = 15f,
    onBubbleTap: () -> Unit,
    onImageTap: (String) -> Unit = {},
    onToggleVoicePlay: () -> Unit = {},
    onVotePoll: (Int) -> Unit = {},
    onTranscribe: () -> Unit
) {
    val isOut = message.isFromMe
    val isDark = MaterialTheme.colorScheme.background == RabtaDarkBackground
    val bubbleColor = if (isOut) {
        if (isDark) RabtaDarkChatBubbleOut else RabtaLightChatBubbleOut
    } else {
        if (isDark) RabtaDarkChatBubbleIn else RabtaLightChatBubbleIn
    }

    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        contentAlignment = if (isOut) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isOut) 16.dp else 4.dp,
                bottomEnd = if (isOut) 4.dp else 16.dp
            ),
            color = if (isHighlightedMatch) RabtaGold.copy(alpha = 0.25f) else bubbleColor,
            shadowElevation = 1.dp,
            modifier = Modifier.widthIn(max = 310.dp).clickable { onBubbleTap() }
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (showSenderName) {
                    Text(
                        text = message.senderName,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = RabtaGreenPrimary,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                message.replyToSnippet?.let { snippet ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                    ) {
                        Text(
                            text = snippet,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(6.dp)
                        )
                    }
                }

                if (!message.mediaUrl.isNullOrBlank() && message.type == MessageType.IMAGE) {
                    AsyncImage(
                        model = message.mediaUrl,
                        contentDescription = "Shared photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onImageTap(message.mediaUrl) }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                val parsedPoll = remember(message.type, message.content) {
                    if (message.type == MessageType.POLL) RabtaPollCodec.parse(message.content) else null
                }

                if (message.type == MessageType.VOICE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleVoicePlay,
                            modifier = Modifier.size(36.dp).clip(CircleShape).background(RabtaGreenPrimary)
                        ) {
                            Icon(
                                if (isPlayingAudio) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlayingAudio) "Pause voice" else "Play voice",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = if (isPlayingAudio) "Playing Voice Note..." else message.content,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (isPlayingAudio) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    color = RabtaGreenPrimary
                                )
                            }
                        }
                    }
                    if (message.transcription != null) {
                        Text("\"${message.transcription}\"", fontSize = 12.sp, color = RabtaGreenPrimary, modifier = Modifier.padding(top = 4.dp))
                    } else if (message.isTranscribing) {
                        Text("Transcribing...", fontSize = 11.sp, color = RabtaGreenPrimary)
                    } else {
                        TextButton(onClick = onTranscribe, contentPadding = PaddingValues(0.dp)) {
                            Text("Transcribe Voice Note", fontSize = 11.sp, color = RabtaGreenPrimary)
                        }
                    }
                } else if (parsedPoll != null) {
                    Text(
                        text = parsedPoll.question,
                        fontSize = messageFontSizeSp.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val total = maxOf(1, parsedPoll.totalVotes)
                    parsedPoll.options.forEach { opt ->
                        val fraction = if (parsedPoll.totalVotes == 0) 0f else opt.votes.toFloat() / total.toFloat()
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (opt.selectedByMe) RabtaGreenPrimary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .border(
                                    width = if (opt.selectedByMe) 1.dp else 0.dp,
                                    color = if (opt.selectedByMe) RabtaGreenPrimary else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onVotePoll(opt.index) }
                                .testTag("poll_option_${message.id}_${opt.index}")
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (opt.selectedByMe) "✓ ${opt.label}" else opt.label,
                                        fontSize = (messageFontSizeSp - 1f).sp,
                                        fontWeight = if (opt.selectedByMe) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${opt.votes}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RabtaGreenPrimary
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    color = RabtaGreenPrimary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                                )
                            }
                        }
                    }
                    Text(
                        text = "${parsedPoll.totalVotes} vote(s) • Tap an option to vote",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                } else if (!translatedText.isNullOrBlank()) {
                    Text(
                        text = highlightKeyword(translatedText, highlightQuery),
                        fontSize = messageFontSizeSp.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Original: ${message.content}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    if (message.type == MessageType.DOCUMENT || message.type == MessageType.VIDEO || message.type == MessageType.CONTACT) {
                        val badgeIcon = when (message.type) {
                            MessageType.DOCUMENT -> Icons.Default.Description
                            MessageType.VIDEO -> Icons.Default.Videocam
                            else -> Icons.Default.Contacts
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 3.dp)) {
                            Icon(badgeIcon, contentDescription = message.type.name, tint = RabtaGreenPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = message.type.name,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = RabtaGreenPrimary
                            )
                            if (message.mediaSizeBytes > 0L) {
                                Text(
                                    text = " • ${maxOf(1L, message.mediaSizeBytes / 1024L)} KB",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Text(
                        text = highlightKeyword(message.content, highlightQuery),
                        fontSize = messageFontSizeSp.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.End).padding(top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (message.isStarred) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Starred",
                            tint = RabtaGoldDark,
                            modifier = Modifier.size(13.dp).padding(end = 4.dp)
                        )
                    }
                    message.reaction?.let { Text(it, fontSize = 12.sp, modifier = Modifier.padding(end = 6.dp)) }
                    if (message.editedAtEpoch != null && message.type != MessageType.POLL) {
                        Text(
                            text = "Edited • ",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(text = message.timestamp, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (isOut) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = when (message.status) {
                                MessageStatus.SENDING -> Icons.Default.Schedule
                                MessageStatus.SENT -> Icons.Default.Done
                                MessageStatus.DELIVERED, MessageStatus.READ -> Icons.Default.DoneAll
                            },
                            contentDescription = message.status.name,
                            tint = if (message.status == MessageStatus.READ) Color(0xFF53BDEB) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun resolveDocumentMetadata(context: Context, uri: Uri): Pair<String, Long> {
    var name = "Document"
    var size = 0L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
    }
    return name to size
}

@Composable
fun AttachmentIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick)) {
        Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, fontSize = 11.sp)
    }
}
