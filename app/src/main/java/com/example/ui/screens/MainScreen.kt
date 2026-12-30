package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.MainTab
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.components.RabtaBottomNav
import com.example.ui.components.RabtaTopAppBar
import com.example.ui.theme.RabtaGreenPrimary
import com.example.ui.theme.RabtaGreenSecondary

@Composable
fun MainScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    val activeTab by viewModel.activeTab.collectAsState()
    val conversations by viewModel.repository.conversations.collectAsState()
    val activeChatId by viewModel.activeChatId.collectAsState()
    val unreadTotal = remember(conversations) { conversations.sumOf { it.unreadCount } }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isMediumOrExpanded = maxWidth >= 600.dp
        val isExpandedSplit = maxWidth >= 840.dp

        Scaffold(
            topBar = {
                RabtaTopAppBar(
                    viewModel = viewModel,
                    language = language,
                    onSearchClick = { viewModel.navigateTo(Screen.SEARCH) }
                )
            },
            bottomBar = {
                if (!isMediumOrExpanded) {
                    RabtaBottomNav(
                        viewModel = viewModel,
                        activeTab = activeTab,
                        language = language,
                        unreadChatsCount = unreadTotal
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isMediumOrExpanded) {
                    RabtaNavigationRail(
                        viewModel = viewModel,
                        activeTab = activeTab,
                        language = language,
                        unreadChatsCount = unreadTotal
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                if (isExpandedSplit && (activeTab == MainTab.CHATS || activeTab == MainTab.GROUPS)) {
                    val splitChatId = activeChatId?.takeIf { id -> conversations.any { it.id == id } }
                        ?: conversations.firstOrNull()?.id
                        ?: "chat_1"

                    Box(
                        modifier = Modifier
                            .weight(0.38f)
                            .widthIn(min = 300.dp, max = 420.dp)
                            .fillMaxHeight()
                    ) {
                        if (activeTab == MainTab.CHATS) {
                            ChatsScreen(
                                viewModel = viewModel,
                                language = language,
                                onOpenChat = { viewModel.selectEmbeddedChat(it) },
                                useEmbeddedContactChat = true
                            )
                        } else {
                            GroupsScreen(
                                viewModel = viewModel,
                                language = language,
                                onOpenChat = { viewModel.selectEmbeddedChat(it) }
                            )
                        }
                    }

                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Box(
                        modifier = Modifier
                            .weight(0.62f)
                            .fillMaxHeight()
                            .testTag("split_detail_chat_pane")
                    ) {
                        ChatDetailScreen(
                            viewModel = viewModel,
                            chatId = splitChatId,
                            language = language,
                            isEmbeddedPane = true
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val contentModifier = if (isMediumOrExpanded) {
                            Modifier
                                .widthIn(max = 760.dp)
                                .fillMaxHeight()
                        } else {
                            Modifier.fillMaxSize()
                        }
                        Box(modifier = contentModifier) {
                            when (activeTab) {
                                MainTab.CHATS -> ChatsScreen(viewModel, language)
                                MainTab.GROUPS -> GroupsScreen(viewModel, language)
                                MainTab.STATUS -> StatusScreen(viewModel, language)
                                MainTab.CALLS -> CallsScreen(viewModel, language)
                                MainTab.SETTINGS -> SettingsScreen(viewModel, language)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RabtaNavigationRail(
    viewModel: RabtaViewModel,
    activeTab: MainTab,
    language: AppLanguage,
    unreadChatsCount: Int
) {
    val itemColors = NavigationRailItemDefaults.colors(
        indicatorColor = RabtaGreenPrimary.copy(alpha = 0.15f),
        selectedIconColor = RabtaGreenPrimary,
        selectedTextColor = RabtaGreenPrimary
    )

    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets.navigationBars,
        modifier = Modifier.testTag("nav_rail")
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        NavigationRailItem(
            selected = activeTab == MainTab.CHATS,
            onClick = { viewModel.selectTab(MainTab.CHATS) },
            icon = {
                BadgedBox(
                    badge = {
                        if (unreadChatsCount > 0) {
                            Badge(containerColor = RabtaGreenSecondary, contentColor = Color.White) {
                                Text("$unreadChatsCount")
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (activeTab == MainTab.CHATS) Icons.Filled.Chat else Icons.Outlined.Chat,
                        contentDescription = RabtaStrings.get("chats", language)
                    )
                }
            },
            label = { Text(RabtaStrings.get("chats", language)) },
            colors = itemColors,
            modifier = Modifier.testTag("nav_chats")
        )

        NavigationRailItem(
            selected = activeTab == MainTab.GROUPS,
            onClick = { viewModel.selectTab(MainTab.GROUPS) },
            icon = {
                Icon(
                    imageVector = if (activeTab == MainTab.GROUPS) Icons.Filled.Groups else Icons.Outlined.Groups,
                    contentDescription = RabtaStrings.get("groups", language)
                )
            },
            label = { Text(RabtaStrings.get("groups", language)) },
            colors = itemColors,
            modifier = Modifier.testTag("nav_groups")
        )

        NavigationRailItem(
            selected = activeTab == MainTab.STATUS,
            onClick = { viewModel.selectTab(MainTab.STATUS) },
            icon = {
                Icon(
                    imageVector = if (activeTab == MainTab.STATUS) Icons.Filled.DonutLarge else Icons.Outlined.DonutLarge,
                    contentDescription = RabtaStrings.get("status", language)
                )
            },
            label = { Text(RabtaStrings.get("status", language)) },
            colors = itemColors,
            modifier = Modifier.testTag("nav_status")
        )

        NavigationRailItem(
            selected = activeTab == MainTab.CALLS,
            onClick = { viewModel.selectTab(MainTab.CALLS) },
            icon = {
                Icon(
                    imageVector = if (activeTab == MainTab.CALLS) Icons.Filled.Call else Icons.Outlined.Call,
                    contentDescription = RabtaStrings.get("calls", language)
                )
            },
            label = { Text(RabtaStrings.get("calls", language)) },
            colors = itemColors,
            modifier = Modifier.testTag("nav_calls")
        )

        NavigationRailItem(
            selected = activeTab == MainTab.SETTINGS,
            onClick = { viewModel.selectTab(MainTab.SETTINGS) },
            icon = {
                Icon(
                    imageVector = if (activeTab == MainTab.SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                    contentDescription = RabtaStrings.get("settings", language)
                )
            },
            label = { Text(RabtaStrings.get("settings", language)) },
            colors = itemColors,
            modifier = Modifier.testTag("nav_settings")
        )
    }
}
