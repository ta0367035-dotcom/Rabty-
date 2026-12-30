package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Campaign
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
import com.example.localization.AppLanguage
import com.example.model.ContactItem
import com.example.model.ConversationType
import com.example.ui.RabtaViewModel
import com.example.ui.theme.RabtaGold
import com.example.ui.theme.RabtaGreenPrimary
import com.example.ui.theme.RabtaGreenSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupsScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage,
    onOpenChat: (String) -> Unit = { viewModel.openChat(it) }
) {
    val context = LocalContext.current
    val conversations by viewModel.repository.conversations.collectAsState()
    val contacts by viewModel.repository.contacts.collectAsState()
    val groupConversations = remember(conversations) {
        conversations.filter { it.type == ConversationType.GROUP }
    }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    val groupActionMessage by viewModel.groupActionMessage.collectAsState()
    LaunchedEffect(groupActionMessage) {
        groupActionMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            viewModel.clearGroupActionMessage()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "Your Groups (${groupConversations.size})",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            if (groupConversations.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.Groups,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No groups yet", fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Tap the button below to create a group with your contacts.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(groupConversations, key = { it.id }) { group ->
                var showGroupMenu by remember { mutableStateOf(false) }
                var showGroupInfo by remember { mutableStateOf(false) }
                var showAddMember by remember { mutableStateOf(false) }
                var showLeaveConfirm by remember { mutableStateOf(false) }
                var memberToRemove by remember { mutableStateOf<com.example.model.GroupMember?>(null) }
                val members by viewModel.groupMembers.collectAsState()
                val membersChatId by viewModel.groupMembersChatId.collectAsState()
                val groupBusy by viewModel.isGroupActionBusy.collectAsState()
                val groupMembers = if (membersChatId == group.id) members else emptyList()
                val iAmCreator = groupMembers.any { it.isMe && it.isCreator }
                Box {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_row_${group.id}")
                            .combinedClickable(
                                onClick = { onOpenChat(group.id) },
                                onLongClick = { showGroupMenu = true }
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(RabtaGreenPrimary)
                                    .clickable {
                                        showGroupInfo = true
                                        viewModel.loadGroupMembers(group.id)
                                    }
                                    .testTag("group_avatar_${group.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Groups, contentDescription = group.title, tint = Color.White)
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = group.title,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = group.lastMessageTime,
                                        fontSize = 12.sp,
                                        color = if (group.unreadCount > 0) RabtaGreenSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (group.unreadCount > 0) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${group.groupMembersCount} members • ${group.lastMessage}",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (group.unreadCount > 0) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(RabtaGreenSecondary),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "${group.unreadCount}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showGroupInfo) {
                        AlertDialog(
                            onDismissRequest = { showGroupInfo = false },
                            title = { Text(group.title) },
                            text = {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 420.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        "${group.groupMembersCount} members",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    if (groupMembers.isEmpty()) {
                                        Text(
                                            "Loading members...",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 13.sp
                                        )
                                    }
                                    groupMembers.forEach { member ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                Modifier.size(38.dp).clip(CircleShape)
                                                    .background(RabtaGreenPrimary),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    member.name.take(1).uppercase(),
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(member.name, fontWeight = FontWeight.SemiBold)
                                                if (member.isCreator) {
                                                    Text(
                                                        "Group creator",
                                                        fontSize = 12.sp,
                                                        color = RabtaGreenPrimary
                                                    )
                                                }
                                            }
                                            if (iAmCreator && !member.isMe) {
                                                IconButton(
                                                    enabled = !groupBusy,
                                                    onClick = { memberToRemove = member },
                                                    modifier = Modifier.testTag("btn_remove_member_${member.uid}")
                                                ) {
                                                    Icon(
                                                        Icons.Default.PersonRemove,
                                                        contentDescription = "Remove ${member.name}",
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (!iAmCreator && groupMembers.isNotEmpty()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "Only the group creator can add or remove members.",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    if (iAmCreator) {
                                        OutlinedButton(
                                            enabled = !groupBusy,
                                            onClick = { showAddMember = true },
                                            modifier = Modifier.fillMaxWidth()
                                                .testTag("btn_add_group_member")
                                        ) {
                                            Icon(Icons.Default.PersonAdd, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Add member")
                                        }
                                        Spacer(Modifier.height(8.dp))
                                    }
                                    OutlinedButton(
                                        enabled = !groupBusy,
                                        onClick = { showLeaveConfirm = true },
                                        modifier = Modifier.fillMaxWidth()
                                            .testTag("btn_leave_group")
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ExitToApp,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Leave group", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showGroupInfo = false; onOpenChat(group.id) }) { Text("Open Group") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showGroupInfo = false }) { Text("Close") }
                            }
                        )
                    }

                    if (showAddMember) {
                        AlertDialog(
                            onDismissRequest = { showAddMember = false },
                            title = { Text("Add member") },
                            text = {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 360.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    if (contacts.isEmpty()) {
                                        Text(
                                            "No contacts yet. Add contacts first, then add them to the group.",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    contacts.forEach { ct ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(enabled = !groupBusy) {
                                                    showAddMember = false
                                                    viewModel.addGroupMember(group.id, ct)
                                                }
                                                .padding(vertical = 10.dp)
                                                .testTag("add_member_${ct.id}"),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("${ct.countryFlag} ${ct.name}", fontSize = 15.sp)
                                        }
                                    }
                                    Text(
                                        "Only contacts who are on Rabta can be added.",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            confirmButton = {},
                            dismissButton = {
                                TextButton(onClick = { showAddMember = false }) { Text("Cancel") }
                            }
                        )
                    }

                    memberToRemove?.let { member ->
                        AlertDialog(
                            onDismissRequest = { memberToRemove = null },
                            title = { Text("Remove member?") },
                            text = { Text("Remove ${member.name} from ${group.title}? They will no longer receive group messages.") },
                            confirmButton = {
                                Button(
                                    enabled = !groupBusy,
                                    onClick = {
                                        memberToRemove = null
                                        viewModel.removeGroupMember(group.id, member)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error
                                    )
                                ) { Text("Remove") }
                            },
                            dismissButton = {
                                TextButton(onClick = { memberToRemove = null }) { Text("Cancel") }
                            }
                        )
                    }

                    if (showLeaveConfirm) {
                        AlertDialog(
                            onDismissRequest = { showLeaveConfirm = false },
                            title = { Text("Leave group?") },
                            text = { Text("Leave ${group.title}? You will stop receiving its messages.") },
                            confirmButton = {
                                Button(
                                    enabled = !groupBusy,
                                    onClick = {
                                        showLeaveConfirm = false
                                        showGroupInfo = false
                                        viewModel.leaveGroup(group.id)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier.testTag("btn_confirm_leave_group")
                                ) { Text("Leave") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showLeaveConfirm = false }) { Text("Cancel") }
                            }
                        )
                    }

                    DropdownMenu(expanded = showGroupMenu, onDismissRequest = { showGroupMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (group.isPinned) "Unpin Group" else "Pin Group") },
                            leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                            onClick = {
                                showGroupMenu = false
                                viewModel.repository.setConversationPinned(group.id, !group.isPinned)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Archive Group") },
                            leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                            onClick = {
                                showGroupMenu = false
                                viewModel.repository.setConversationArchived(group.id, true)
                                Toast.makeText(context, "Archived ${group.title}", Toast.LENGTH_SHORT).show()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Group info & members") },
                            leadingIcon = { Icon(Icons.Default.Groups, contentDescription = null) },
                            onClick = {
                                showGroupMenu = false
                                showGroupInfo = true
                                viewModel.loadGroupMembers(group.id)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Leave Group") },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.ExitToApp,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showGroupMenu = false
                                showLeaveConfirm = true
                            }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateGroupDialog = true },
            containerColor = RabtaGreenPrimary,
            contentColor = Color.White,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("fab_create_group")
        ) {
            Icon(Icons.Default.GroupAdd, contentDescription = "Create Group")
        }
    }

    if (showCreateGroupDialog) {
        var groupName by remember { mutableStateOf("") }
        var groupDesc by remember { mutableStateOf("") }
        val selectedContacts = remember { mutableStateListOf<ContactItem>() }

        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            title = { Text("Create New Group", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())
                ) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        label = { Text("Group Subject / Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_group_title_input")
                    )
                    OutlinedTextField(
                        value = groupDesc,
                        onValueChange = { groupDesc = it },
                        label = { Text("Group Description (Optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    Text(
                        text = "Add Participants (${selectedContacts.size} selected)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RabtaGreenPrimary
                    )
                    contacts.forEach { ct ->
                        val isChecked = selectedContacts.any { it.id == ct.id }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isChecked) {
                                        selectedContacts.removeAll { it.id == ct.id }
                                    } else {
                                        selectedContacts.add(ct)
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = isChecked, onCheckedChange = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("${ct.countryFlag} ${ct.name}", fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = groupName.isNotBlank(),
                    onClick = {
                        // Resolves contacts to real Rabta uids and adds them
                        // as group participants before opening the group.
                        viewModel.createGroupAndOpen(
                            title = groupName.trim(),
                            description = groupDesc.trim(),
                            memberContacts = selectedContacts.toList()
                        )
                        showCreateGroupDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    modifier = Modifier.testTag("btn_confirm_create_group")
                ) {
                    Text("Create Group")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroupDialog = false }) { Text("Cancel") }
            }
        )
    }
}
