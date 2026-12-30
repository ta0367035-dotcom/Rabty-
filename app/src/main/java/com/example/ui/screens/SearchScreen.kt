package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }

    val query by viewModel.globalSearchQuery.collectAsState()
    val results by viewModel.globalSearchResults.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.MAIN) },
                        modifier = Modifier.testTag("btn_search_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { viewModel.updateGlobalSearch(it) },
                        placeholder = {
                            Text(RabtaStrings.get("search_hint", language), fontSize = 14.sp)
                        },
                        singleLine = true,
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateGlobalSearch("") }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear")
                                }
                            }
                        },
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = RabtaGreenPrimary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp)
                            .testTag("global_search_input")
                    )
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxHeight()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (query.isBlank()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = RabtaGreenPrimary.copy(alpha = 0.08f))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.ManageSearch, contentDescription = null, tint = RabtaGreenPrimary, modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("SQLite FTS4 Instant Search", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    "Search contacts, phone numbers, direct chats, groups, and full message histories offline.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else if (results.isEmpty) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.SearchOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No matches found for \"$query\"", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                if (results.contacts.isNotEmpty()) {
                    item { SearchSectionTitle("Contacts (${results.contacts.size})") }
                    items(results.contacts, key = { "c_${it.id}" }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { viewModel.openContactChat(contact.name, contact.phoneNumber) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(RabtaGreenPrimary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(contact.countryFlag, fontSize = 20.sp)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(highlightKeyword(contact.name, query), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text(highlightKeyword(contact.phoneNumber, query), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { viewModel.promptSimCall(contact.name, contact.phoneNumber) }) {
                                Icon(Icons.Default.PhoneInTalk, contentDescription = "SIM Call", tint = RabtaSimBlue)
                            }
                            IconButton(onClick = { viewModel.promptSimSms(contact.name, contact.phoneNumber) }) {
                                Icon(Icons.Default.Sms, contentDescription = "Direct SMS", tint = RabtaSimAmber)
                            }
                        }
                    }
                }

                if (results.directChats.isNotEmpty()) {
                    item { SearchSectionTitle("Chats (${results.directChats.size})") }
                    items(results.directChats, key = { "dc_${it.id}" }) { conv ->
                        ListItem(
                            headlineContent = { Text(highlightKeyword(conv.title, query), fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text(highlightKeyword(conv.lastMessage, query), maxLines = 1) },
                            trailingContent = {
                                if (conv.isArchived) {
                                    AssistChip(onClick = { viewModel.openChat(conv.id) }, label = { Text("Archived", fontSize = 10.sp) })
                                }
                            },
                            modifier = Modifier.clickable { viewModel.openChat(conv.id) }
                        )
                    }
                }

                if (results.groupChats.isNotEmpty()) {
                    item { SearchSectionTitle("Groups (${results.groupChats.size})") }
                    items(results.groupChats, key = { "gc_${it.id}" }) { group ->
                        ListItem(
                            leadingContent = {
                                Icon(Icons.Default.Groups, contentDescription = null, tint = RabtaGreenPrimary)
                            },
                            headlineContent = { Text(highlightKeyword(group.title, query), fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text("${group.groupMembersCount} members • ${group.lastMessage}", maxLines = 1) },
                            modifier = Modifier.clickable { viewModel.openChat(group.id) }
                        )
                    }
                }

                if (results.matchingMessages.isNotEmpty()) {
                    item { SearchSectionTitle("Messages (${results.matchingMessages.size})") }
                    items(results.matchingMessages, key = { "msg_${it.id}" }) { msg ->
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.openChat(msg.chatId)
                                    // Highlight the matched message inside the chat.
                                    viewModel.updateInChatSearch(msg.chatId, query)
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(msg.senderName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RabtaGreenPrimary)
                                    Text(msg.timestamp, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(highlightKeyword(msg.content, query), fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun SearchSectionTitle(title: String) {
    Text(
        text = title,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = RabtaGreenPrimary,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

fun highlightKeyword(text: String, keyword: String) = buildAnnotatedString {
    if (keyword.isBlank()) {
        append(text)
        return@buildAnnotatedString
    }
    val lowerText = text.lowercase()
    val lowerKeyword = keyword.trim().lowercase()
    var start = 0
    while (start < text.length) {
        val index = lowerText.indexOf(lowerKeyword, start)
        if (index < 0) {
            append(text.substring(start))
            break
        }
        if (index > start) append(text.substring(start, index))
        withStyle(
            SpanStyle(
                background = Color(0xFFFDE047).copy(alpha = 0.65f),
                fontWeight = FontWeight.Bold,
                color = Color(0xFF111B21)
            )
        ) {
            append(text.substring(index, index + lowerKeyword.length))
        }
        start = index + lowerKeyword.length
    }
}
