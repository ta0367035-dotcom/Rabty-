package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.theme.RabtaGold
import com.example.ui.theme.RabtaGoldDark
import com.example.ui.theme.RabtaGreenPrimary
import com.example.ui.theme.RabtaSimAmber
import com.example.ui.theme.RabtaSimBlue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RabtaTopAppBar(
    viewModel: RabtaViewModel,
    language: AppLanguage,
    onSearchClick: () -> Unit = { viewModel.navigateTo(Screen.SEARCH) }
) {
    var showMenu by remember { mutableStateOf(false) }

    Column {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurface
            ),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    RabtaLogoEmblem(size = 42.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = RabtaStrings.get("app_header_title", language),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = RabtaStrings.get("tagline_urdu", language),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = RabtaGreenPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            actions = {
                // Unified Dual-SIM Call & Direct SMS button (opens bottom sheet with Call/SMS + SIM 1/SIM 2)
                FilledTonalButton(
                    onClick = { viewModel.promptUnifiedSimSheet("Select Contact or Number", "") },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = RabtaSimBlue.copy(alpha = 0.12f),
                        contentColor = RabtaSimBlue
                    ),
                    modifier = Modifier
                        .height(36.dp)
                        .padding(end = 4.dp)
                        .testTag("action_sim_call_sms")
                ) {
                    Icon(
                        imageVector = Icons.Default.SimCard,
                        contentDescription = RabtaStrings.get("sim_call_sms", language),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = RabtaStrings.get("sim_call_sms", language),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                // Global SQLite FTS4 Search
                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier.testTag("action_search")
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = RabtaStrings.get("search_all", language),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                // 3-dot Menu
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.testTag("action_menu")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Menu",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(RabtaStrings.get("starred_messages", language)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.StarOutline, contentDescription = null, tint = RabtaGoldDark)
                            },
                            onClick = {
                                showMenu = false
                                viewModel.navigateTo(Screen.STARRED_MESSAGES)
                            },
                            modifier = Modifier.testTag("menu_starred_messages")
                        )
                        DropdownMenuItem(
                            text = { Text(RabtaStrings.get("archived", language)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Archive, contentDescription = null, tint = RabtaGreenPrimary)
                            },
                            onClick = {
                                showMenu = false
                                viewModel.navigateTo(Screen.ARCHIVED_CHATS)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(RabtaStrings.get("backup_restore", language)) },
                            leadingIcon = {
                                Icon(Icons.Default.CloudSync, contentDescription = null, tint = RabtaGreenPrimary)
                            },
                            onClick = {
                                showMenu = false
                                viewModel.navigateTo(Screen.BACKUP_RESTORE)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(RabtaStrings.get("support", language)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = RabtaGreenPrimary)
                            },
                            onClick = {
                                showMenu = false
                                viewModel.navigateTo(Screen.SUPPORT)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(RabtaStrings.get("language", language)) },
                            leadingIcon = {
                                Icon(Icons.Default.Language, contentDescription = null, tint = RabtaGreenPrimary)
                            },
                            onClick = {
                                showMenu = false
                                viewModel.navigateTo(Screen.LANGUAGE_SETTINGS)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(RabtaStrings.get("terms_conditions", language)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Policy, contentDescription = null, tint = RabtaGreenPrimary)
                            },
                            onClick = {
                                showMenu = false
                                viewModel.navigateTo(Screen.TERMS_PRIVACY)
                            },
                            modifier = Modifier.testTag("menu_terms_privacy")
                        )
                        DropdownMenuItem(
                            text = { Text(RabtaStrings.get("about_rabta", language)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Info, contentDescription = null, tint = RabtaGold)
                            },
                            onClick = {
                                showMenu = false
                                viewModel.navigateTo(Screen.ABOUT)
                            }
                        )
                    }
                }
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
