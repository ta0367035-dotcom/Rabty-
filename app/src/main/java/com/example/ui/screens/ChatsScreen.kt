package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MarkChatRead
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.model.ContactItem
import com.example.model.Conversation
import com.example.model.ConversationType
import com.example.model.MessageStatus
import com.example.ui.MainTab
import com.example.ui.components.RabtaOutlinedNumberField
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.theme.*
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale

private enum class ChatFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    FAVORITES("Favorites"),
    GROUPS("Groups"),
    PINNED("Pinned")
}

@Composable
fun ChatsScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage,
    onOpenChat: (String) -> Unit = { viewModel.openChat(it) },
    useEmbeddedContactChat: Boolean = false
) {
    val context = LocalContext.current
    val conversations by viewModel.repository.conversations.collectAsState()
    val allMessages by viewModel.repository.messages.collectAsState()
    val archivedCount by viewModel.repository.archivedCount.collectAsState()
    val contacts by viewModel.repository.contacts.collectAsState()
    val prefs by viewModel.repository.userPreferences.collectAsState()
    val isSyncingContacts by viewModel.isSyncingContacts.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ChatFilter.ALL) }
    var showNewChatDialog by remember { mutableStateOf(false) }

    val filteredChats = remember(conversations, searchQuery, activeFilter) {
        conversations.filter { conv ->
            val matchesQuery = searchQuery.isBlank() ||
                conv.title.contains(searchQuery, ignoreCase = true) ||
                conv.lastMessage.contains(searchQuery, ignoreCase = true) ||
                conv.recipientPhone.contains(searchQuery, ignoreCase = true)

            val matchesFilter = when (activeFilter) {
                ChatFilter.ALL -> true
                ChatFilter.UNREAD -> conv.unreadCount > 0
                ChatFilter.FAVORITES -> conv.isFavorite
                ChatFilter.GROUPS -> conv.type == ConversationType.GROUP
                ChatFilter.PINNED -> conv.isPinned
            }
            matchesQuery && matchesFilter
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 84.dp)
        ) {
            // Quick Search + FTS Trigger
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(RabtaStrings.get("search_hint", language), fontSize = 13.sp) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear")
                                }
                            } else {
                                IconButton(
                                    onClick = { viewModel.navigateTo(Screen.SEARCH) },
                                    modifier = Modifier.testTag("btn_open_search")
                                ) {
                                    Icon(
                                        Icons.Default.ManageSearch,
                                        contentDescription = "Search all chats",
                                        tint = RabtaGreenPrimary
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_search_input"),
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            focusedBorderColor = RabtaGreenPrimary,
                            unfocusedBorderColor = Color.Transparent
                        ),
                        singleLine = true
                    )
                }
            }

            // WhatsApp-style Quick Filter Chips
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ChatFilter.values()) { filter ->
                        val unreadChatsCount = if (filter == ChatFilter.UNREAD) {
                            conversations.count { it.unreadCount > 0 }
                        } else 0
                        val chipLabel = if (filter == ChatFilter.UNREAD && unreadChatsCount > 0) {
                            "${filter.label} ($unreadChatsCount)"
                        } else {
                            filter.label
                        }
                        FilterChip(
                            selected = activeFilter == filter,
                            onClick = { activeFilter = filter },
                            label = { Text(chipLabel, fontSize = 12.sp) },
                            modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            // Persistent Archived Chats Row
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.navigateTo(Screen.ARCHIVED_CHATS) }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("row_archived_chats"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Archive,
                        contentDescription = RabtaStrings.get("archived", language),
                        tint = RabtaGreenPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(20.dp))
                    Text(
                        text = RabtaStrings.get("archived", language),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (archivedCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = RabtaGreenPrimary.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "$archivedCount",
                                fontSize = 12.sp,
                                color = RabtaGreenPrimary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 64.dp)
                )
            }

            if (filteredChats.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.Forum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No conversations match this filter", fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(onClick = {
                            activeFilter = ChatFilter.ALL
                            searchQuery = ""
                        }) {
                            Text("Show All Chats", color = RabtaGreenPrimary)
                        }
                    }
                }
            } else {
                // Active Chats
                items(filteredChats, key = { it.id }) { chat ->
                    ChatItemRow(
                        chat = chat,
                        lastOutgoingStatus = allMessages[chat.id]
                            ?.lastOrNull { it.isFromMe }
                            ?.takeIf { last ->
                                // Only tick when my message is the latest one.
                                allMessages[chat.id]?.lastOrNull()?.id == last.id
                            }?.status,
                        profileBio = contacts.find {
                            it.phoneNumber.replace(" ", "") == chat.recipientPhone.replace(" ", "") ||
                                it.name.equals(chat.title, true)
                        }?.statusBio.orEmpty(),
                        onClick = { onOpenChat(chat.id) },
                        onArchive = {
                            viewModel.repository.setConversationArchived(chat.id, true)
                            Toast.makeText(context, "Archived ${chat.title}", Toast.LENGTH_SHORT).show()
                        },
                        onTogglePin = {
                            viewModel.repository.setConversationPinned(chat.id, !chat.isPinned)
                        },
                        onToggleFavorite = {
                            val nextFav = !chat.isFavorite
                            viewModel.repository.setConversationFavorite(chat.id, nextFav)
                            Toast.makeText(
                                context,
                                if (nextFav) "Added ${chat.title} to Favorites" else "Removed ${chat.title} from Favorites",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onToggleMute = {
                            val nextMute = !chat.isMuted
                            viewModel.repository.setConversationMuted(chat.id, nextMute)
                            Toast.makeText(
                                context,
                                if (nextMute) "Muted notifications for ${chat.title}" else "Unmuted ${chat.title}",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onToggleRead = {
                            val nextUnread = if (chat.unreadCount > 0) 0 else 1
                            viewModel.repository.setConversationUnread(chat.id, nextUnread)
                        },
                        onSimCall = {
                            viewModel.promptSimCall(chat.title, chat.recipientPhone.ifBlank { "+92 301 9876543" })
                        },
                        onDirectSms = {
                            viewModel.promptSimSms(chat.title, chat.recipientPhone.ifBlank { "+92 301 9876543" })
                        },
                        onDeleteChat = {
                            viewModel.repository.deleteConversation(chat.id)
                            Toast.makeText(context, "Deleted ${chat.title}", Toast.LENGTH_SHORT).show()
                        }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(start = 76.dp)
                    )
                }
            }

            // Privacy Footer Notice
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = RabtaGoldDark,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Chats are protected in transit via Firebase",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // FAB - New Chat
        FloatingActionButton(
            onClick = { showNewChatDialog = true },
            containerColor = RabtaGreenPrimary,
            contentColor = Color.White,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("fab_new_chat")
        ) {
            Icon(
                imageVector = Icons.Default.ChatBubble,
                contentDescription = RabtaStrings.get("new_chat", language),
                modifier = Modifier.size(24.dp)
            )
        }
    }

    if (showNewChatDialog) {
        NewChatDialog(
            contacts = contacts,
            isSyncingContacts = isSyncingContacts,
            syncSummary = prefs.lastContactSyncSummary,
            onSyncContacts = { viewModel.syncPhoneContactsNow() },
            onDismiss = { showNewChatDialog = false },
            onSelectContact = { name, phone ->
                showNewChatDialog = false
                viewModel.openContactChat(name, phone, useEmbedded = useEmbeddedContactChat)
            },
            onInviteSms = { name, phone ->
                showNewChatDialog = false
                viewModel.promptSimSms(name, phone)
            },
            onCreateNewGroup = {
                showNewChatDialog = false
                viewModel.selectTab(MainTab.GROUPS)
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatItemRow(
    chat: Conversation,
    lastOutgoingStatus: MessageStatus? = null,
    profileBio: String = "",
    onClick: () -> Unit,
    onArchive: () -> Unit = {},
    onTogglePin: () -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    onToggleMute: () -> Unit = {},
    onToggleRead: () -> Unit = {},
    onSimCall: () -> Unit = {},
    onDirectSms: () -> Unit = {},
    onDeleteChat: () -> Unit = {}
) {
    var showContextMenu by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_row_${chat.id}")
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { showContextMenu = true }
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .clickable { showProfile = true }
                        .background(
                            if (chat.isAiBot) RabtaGold
                            else if (chat.type == ConversationType.GROUP) RabtaGreenPrimary
                            else RabtaGreenSecondary
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (chat.avatarUrl.isNotBlank()) {
                        AsyncImage(model = chat.avatarUrl, contentDescription = chat.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else if (chat.isAiBot) {
                        Icon(Icons.Default.SmartToy, contentDescription = null, tint = Color.Black, modifier = Modifier.size(28.dp))
                    } else if (chat.type == ConversationType.GROUP) {
                        Icon(Icons.Default.Groups, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                    } else {
                        Text(
                            text = chat.title.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                if (chat.isOnline) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(RabtaStatusUnseen)
                            .align(Alignment.BottomEnd)
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Text(
                            text = chat.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (chat.isAiBot) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.Default.Verified, contentDescription = "Verified AI", tint = RabtaGold, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        text = chat.lastMessageTime,
                        fontSize = 12.sp,
                        color = if (chat.unreadCount > 0) RabtaGreenSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (chat.unreadCount > 0) FontWeight.Bold else FontWeight.Normal
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (chat.draftText.isNotBlank()) {
                            Text(
                                text = "Draft: ${chat.draftText}",
                                fontSize = 14.sp,
                                color = RabtaGreenPrimary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            if (lastOutgoingStatus != null) {
                                Icon(
                                    imageVector = when (lastOutgoingStatus) {
                                        MessageStatus.SENDING -> Icons.Default.Schedule
                                        MessageStatus.SENT -> Icons.Default.Done
                                        MessageStatus.DELIVERED, MessageStatus.READ -> Icons.Default.DoneAll
                                    },
                                    contentDescription = lastOutgoingStatus.name,
                                    tint = if (lastOutgoingStatus == MessageStatus.READ) {
                                        Color(0xFF53BDEB)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = chat.lastMessage,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (chat.isFavorite) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = "Favorite",
                                tint = RabtaCallRed,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        if (chat.isMuted) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsOff,
                                contentDescription = "Muted",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        if (chat.isPinned) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = "Pinned",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        if (chat.unreadCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(RabtaGreenSecondary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${chat.unreadCount}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = { showContextMenu = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Chat actions",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (showProfile) {
            AlertDialog(
                onDismissRequest = { showProfile = false },
                title = { Text(chat.title) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.size(120.dp).clip(CircleShape).background(RabtaGreenSecondary), contentAlignment = Alignment.Center) {
                            if (chat.avatarUrl.isNotBlank()) AsyncImage(model = chat.avatarUrl, contentDescription = chat.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Text(chat.title.take(1), color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                        }
                        if (chat.recipientPhone.isNotBlank()) { Spacer(Modifier.height(10.dp)); Text(chat.recipientPhone) }
                        if (profileBio.isNotBlank()) { Spacer(Modifier.height(4.dp)); Text(profileBio, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(if (chat.isOnline) "Online" else "Rabta profile", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton(onClick = { showProfile = false; onClick() }) { Text("Message") } },
                dismissButton = { TextButton(onClick = { showProfile = false }) { Text("Close") } }
            )
        }

        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false }
        ) {
            DropdownMenuItem(
                text = { Text(if (chat.isPinned) "Unpin Chat" else "Pin Chat") },
                leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                onClick = {
                    showContextMenu = false
                    onTogglePin()
                }
            )
            DropdownMenuItem(
                text = { Text(if (chat.isFavorite) "Remove Favorite" else "Add to Favorites") },
                leadingIcon = {
                    Icon(
                        if (chat.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = null,
                        tint = RabtaCallRed
                    )
                },
                onClick = {
                    showContextMenu = false
                    onToggleFavorite()
                }
            )
            DropdownMenuItem(
                text = { Text(if (chat.isMuted) "Unmute Notifications" else "Mute Notifications") },
                leadingIcon = {
                    Icon(
                        if (chat.isMuted) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                        contentDescription = null
                    )
                },
                onClick = {
                    showContextMenu = false
                    onToggleMute()
                }
            )
            DropdownMenuItem(
                text = { Text(if (chat.unreadCount > 0) "Mark as Read" else "Mark as Unread") },
                leadingIcon = {
                    Icon(
                        if (chat.unreadCount > 0) Icons.Outlined.MarkChatRead else Icons.Outlined.MarkChatUnread,
                        contentDescription = null
                    )
                },
                onClick = {
                    showContextMenu = false
                    onToggleRead()
                }
            )
            DropdownMenuItem(
                text = { Text("Archive Chat") },
                leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                onClick = {
                    showContextMenu = false
                    onArchive()
                }
            )
            if (chat.type == ConversationType.DIRECT && !chat.isAiBot) {
                DropdownMenuItem(
                    text = { Text("SIM Call") },
                    leadingIcon = { Icon(Icons.Default.PhoneInTalk, contentDescription = null, tint = RabtaSimBlue) },
                    onClick = {
                        showContextMenu = false
                        onSimCall()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Direct SMS") },
                    leadingIcon = { Icon(Icons.Default.Sms, contentDescription = null, tint = RabtaSimAmber) },
                    onClick = {
                        showContextMenu = false
                        onDirectSms()
                    }
                )
            }
            if (!chat.isAiBot) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Delete Chat", color = RabtaCallRed) },
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = RabtaCallRed) },
                    onClick = {
                        showContextMenu = false
                        onDeleteChat()
                    }
                )
            }
        }
    }
}

@Composable
fun NewChatDialog(
    contacts: List<ContactItem>,
    isSyncingContacts: Boolean = false,
    syncSummary: String = "Sync contacts to find friends on Rabta",
    onSyncContacts: () -> Unit = {},
    onDismiss: () -> Unit,
    onSelectContact: (name: String, phone: String) -> Unit,
    onInviteSms: (name: String, phone: String) -> Unit = { _, _ -> },
    onCreateNewGroup: () -> Unit = {}
) {
    val context = LocalContext.current
    var filterQuery by remember { mutableStateOf("") }
    val customPhoneState = rememberTextFieldState("")
    var onlyRabtaUsers by remember { mutableStateOf(false) }
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionDeniedNote = false
            onSyncContacts()
            Toast.makeText(context, "Syncing phone contacts with Rabta...", Toast.LENGTH_SHORT).show()
        } else {
            permissionDeniedNote = true
        }
    }

    // Show all phone contacts immediately: auto-sync if permission granted, else ask once.
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        if (granted) onSyncContacts() else contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
    }
    val matchingContacts = remember(contacts, filterQuery, onlyRabtaUsers) {
        contacts.filter { ct ->
            val matchesQuery = filterQuery.isBlank() ||
                ct.name.contains(filterQuery, ignoreCase = true) ||
                ct.phoneNumber.contains(filterQuery, ignoreCase = true)
            val matchesRabta = !onlyRabtaUsers || ct.isRegisteredOnRabta
            matchesQuery && matchesRabta
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start New Chat", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Background WorkManager + Room Phone Contact Sync Card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = RabtaGreenPrimary.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Phone Contacts Sync",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RabtaGreenPrimary
                            )
                            Text(
                                text = if (permissionDeniedNote) {
                                    "Contacts permission denied — grant permission to sync address book."
                                } else {
                                    syncSummary
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            enabled = !isSyncingContacts,
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.READ_CONTACTS
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    onSyncContacts()
                                } else {
                                    contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                                }
                            },
                            modifier = Modifier.testTag("btn_sync_phone_contacts"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            if (isSyncingContacts) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Sync, contentDescription = "Sync Contacts", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Sync", fontSize = 12.sp)
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onCreateNewGroup,
                    modifier = Modifier.fillMaxWidth().testTag("btn_new_chat_group")
                ) {
                    Icon(Icons.Default.GroupAdd, contentDescription = null, tint = RabtaGreenPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("New Encrypted Group", color = RabtaGreenPrimary)
                }

                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Search contacts or phone...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !onlyRabtaUsers,
                        onClick = { onlyRabtaUsers = false },
                        label = { Text("All (${contacts.size})", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = onlyRabtaUsers,
                        onClick = { onlyRabtaUsers = true },
                        label = { Text("On Rabta (${contacts.count { it.isRegisteredOnRabta }})", fontSize = 11.sp) },
                        modifier = Modifier.testTag("chip_filter_on_rabta")
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val customPhoneClean = customPhoneState.text.toString().trim()
                    RabtaOutlinedNumberField(
                        state = customPhoneState,
                        allowSpaceAndDash = true,
                        allowPlus = true,
                        maxLength = 20,
                        placeholder = { Text("Chat any number (+92...)", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f).testTag("custom_chat_phone_input")
                    )
                    FilledTonalButton(
                        onClick = {
                            if (customPhoneClean.length >= 5) {
                                onSelectContact(customPhoneClean, customPhoneClean)
                            }
                        },
                        enabled = customPhoneClean.length >= 5
                    ) {
                        Text("Chat", fontSize = 12.sp)
                    }
                }

                LazyColumn(modifier = Modifier.heightIn(min = 200.dp, max = 420.dp)) {
                    if (matchingContacts.isEmpty()) {
                        item {
                            Text(
                                text = if (isSyncingContacts) "Loading your phone contacts..." else "No contacts found. Allow Contacts permission, then tap Sync.",
                                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                    items(matchingContacts, key = { it.id }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (contact.isRegisteredOnRabta) {
                                        onSelectContact(contact.name, contact.phoneNumber)
                                    } else {
                                        onInviteSms(contact.name, contact.phoneNumber)
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(RabtaGreenPrimary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(contact.countryFlag, fontSize = 17.sp)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = contact.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(text = contact.phoneNumber, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (contact.isRegisteredOnRabta) {
                                    RabtaGreenPrimary.copy(alpha = 0.14f)
                                } else {
                                    RabtaSimAmber.copy(alpha = 0.16f)
                                }
                            ) {
                                Text(
                                    text = if (contact.isRegisteredOnRabta) "On Rabta" else "SMS Invite",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (contact.isRegisteredOnRabta) RabtaGreenPrimary else Color(0xFFB45309),
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
