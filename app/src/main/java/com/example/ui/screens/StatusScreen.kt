package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.RabtaViewModel
import com.example.ui.theme.RabtaGold
import com.example.ui.theme.RabtaGreenPrimary
import com.example.ui.theme.RabtaGreenSecondary
import com.example.ui.theme.RabtaStatusUnseen

@Composable
fun StatusScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    val context = LocalContext.current
    val currentUser by viewModel.repository.currentUser.collectAsState()
    val statusUpdates by viewModel.repository.statusUpdates.collectAsState()
    val prefs by viewModel.repository.userPreferences.collectAsState()
    val viewingStatus by viewModel.viewingStatus.collectAsState()
    var showViewersFor by remember { mutableStateOf<com.example.model.StatusUpdate?>(null) }
    var showAddStatusDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    // Re-check expiry every minute so a status disappears at 24h even
    // while this screen stays open.
    var nowEpoch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowEpoch = System.currentTimeMillis()
            viewModel.repository.purgeExpiredStatuses()
        }
    }
    val visibleStatuses = remember(statusUpdates, nowEpoch) {
        statusUpdates.filter { it.createdAtEpoch + 86_400_000L > nowEpoch }
    }
    val ownStatuses = visibleStatuses.filter {
        it.userId == currentUser.id || it.userId == "user_me"
    }
    // Own statuses belong under "My Status", not in Recent updates.
    val otherStatuses = visibleStatuses.filter { it !in ownStatuses }
    val unseenStatuses = otherStatuses.filter { !it.isViewed }
    val viewedStatuses = otherStatuses.filter { it.isViewed }
    val latestOwnStatus = ownStatuses.maxByOrNull { it.createdAtEpoch }

    val userInitials = remember(currentUser.name) {
        currentUser.name.split(" ")
            .mapNotNull { it.firstOrNull()?.uppercaseChar()?.toString() }
            .take(2)
            .joinToString("")
            .ifBlank { "ME" }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // My Status Card
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            // WhatsApp: tap views own status (with viewers);
                            // the + badge / FAB adds a new one.
                            val own = latestOwnStatus
                            if (own != null) viewModel.viewStatusStory(own)
                            else showAddStatusDialog = true
                        }
                        .padding(vertical = 4.dp)
                        .testTag("card_my_status"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .then(
                                    if (latestOwnStatus != null) {
                                        Modifier.border(2.5.dp, Color.Gray.copy(alpha = 0.5f), CircleShape).padding(3.dp)
                                    } else Modifier
                                )
                                .clip(CircleShape)
                                .background(RabtaGreenPrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            if (currentUser.avatarUrl.isNotBlank()) {
                                AsyncImage(
                                    model = currentUser.avatarUrl,
                                    contentDescription = currentUser.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(userInitials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(RabtaGreenSecondary)
                                .align(Alignment.BottomEnd)
                                .clickable { showAddStatusDialog = true }
                                .testTag("btn_add_my_status"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add status", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = RabtaStrings.get("my_status", language),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (latestOwnStatus != null) {
                                "Tap to view • ${latestOwnStatus.viewCount} views"
                            } else {
                                RabtaStrings.get("tap_to_add_status", language)
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AssistChip(
                        onClick = { showPrivacyDialog = true },
                        leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(15.dp)) },
                        label = { Text(prefs.statusPrivacyScope.label, fontSize = 11.sp) },
                        modifier = Modifier.testTag("btn_status_privacy")
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.padding(top = 14.dp)
                )
            }

            if (unseenStatuses.isNotEmpty()) {
                item {
                    Text(
                        text = RabtaStrings.get("recent_updates", language),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(unseenStatuses, key = { it.id }) { update ->
                    StatusRow(
                        update = update,
                        nowEpoch = nowEpoch,
                        onClick = { viewModel.viewStatusStory(update) }
                    )
                }
            }

            if (viewedStatuses.isNotEmpty()) {
                item {
                    Text(
                        text = "Viewed updates",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(viewedStatuses, key = { it.id }) { update ->
                    StatusRow(
                        update = update,
                        nowEpoch = nowEpoch,
                        onClick = { viewModel.viewStatusStory(update) }
                    )
                }
            }

            if (otherStatuses.isEmpty()) {
                item {
                    Text(
                        text = "No status updates from your contacts yet. Statuses disappear after 24 hours.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }
        }

        // Add Status Button
        FloatingActionButton(
            onClick = { showAddStatusDialog = true },
            containerColor = RabtaGreenPrimary,
            contentColor = Color.White,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("fab_add_status")
        ) {
            Icon(Icons.Default.CameraAlt, contentDescription = "Add Status")
        }
    }

    // Add Status Dialog (Text + Optional Photo)
    if (showAddStatusDialog) {
        var statusText by remember { mutableStateOf("") }
        var selectedColor by remember { mutableStateOf(0xFF085429) }
        var statusPhotoUri by remember { mutableStateOf<String?>(null) }

        val statusPhotoPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                statusPhotoUri = uri.toString()
            }
        }

        AlertDialog(
            onDismissRequest = { showAddStatusDialog = false },
            title = { Text("Update Rabta Status", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Status updates disappear automatically after 24 hours.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!statusPhotoUri.isNullOrBlank()) {
                        AsyncImage(
                            model = statusPhotoUri,
                            contentDescription = "Selected status photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            statusPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (statusPhotoUri == null) "Attach Photo (Optional)" else "Change Photo")
                    }
                    OutlinedTextField(
                        value = statusText,
                        onValueChange = { statusText = it },
                        label = { Text("What's on your mind?") },
                        modifier = Modifier.fillMaxWidth().testTag("status_text_input"),
                        maxLines = 3
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        listOf(0xFF085429, 0xFF107C41, 0xFF1E3A8A, 0xFF7C2D12, 0xFF581C87).forEach { colorHex ->
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorHex))
                                    .clickable { selectedColor = colorHex }
                                    .then(
                                        if (selectedColor == colorHex) Modifier.border(2.dp, RabtaGold, CircleShape)
                                        else Modifier
                                    )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = statusText.isNotBlank() || !statusPhotoUri.isNullOrBlank(),
                    onClick = {
                        viewModel.repository.addStatus(
                            text = statusText.ifBlank { "📷 Photo Status" },
                            backgroundHex = selectedColor,
                            mediaUrl = statusPhotoUri
                        )
                        showAddStatusDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    modifier = Modifier.testTag("btn_post_status")
                ) {
                    Text("Post Status")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddStatusDialog = false }) { Text("Cancel") }
            }
        )
    }


    showViewersFor?.let { st ->
        AlertDialog(onDismissRequest = { showViewersFor = null },
            title = { Text("Seen by (${st.viewCount})") },
            text = { Column { if (st.viewers.isEmpty()) Text("Viewer names will appear here when people view your status.") else st.viewers.forEach { Text(it) } } },
            confirmButton = { TextButton(onClick = { showViewersFor = null }) { Text("Close") } })
    }
    // Story Preview Modal with Direct Chat Reply
    viewingStatus?.let { status ->
        var storyReply by remember(status.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { viewModel.dismissStatusStory() },
            containerColor = Color(status.backgroundHex),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(status.userName, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
                        Text("${status.timestamp} • ${status.viewCount} views", fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f))
                    }
                    IconButton(onClick = { viewModel.dismissStatusStory() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!status.mediaUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = status.mediaUrl,
                            contentDescription = "Status photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = status.textContent,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            lineHeight = 27.sp
                        )
                    }
                    if (status.userId != currentUser.id) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            listOf("❤️", "😂", "👏", "🔥", "🎉", "🤲").forEach { emoji ->
                                Text(
                                    text = emoji,
                                    fontSize = 22.sp,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { viewModel.reactToStatusStory(status, emoji) }
                                        .padding(4.dp)
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = storyReply,
                                onValueChange = { storyReply = it },
                                placeholder = { Text("Reply privately...", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = RabtaGold,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                enabled = storyReply.isNotBlank(),
                                onClick = { viewModel.replyToStatusStory(status, storyReply) },
                                modifier = Modifier.clip(CircleShape).background(RabtaGold)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Reply", tint = Color.Black)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row {
                    if (status.userId == currentUser.id || status.userId == "user_me") {
                        TextButton(onClick = { showViewersFor = status }) {
                            Icon(Icons.Outlined.Visibility, contentDescription = null, tint = RabtaGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("${status.viewCount}", color = RabtaGold, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (status.userId == currentUser.id || status.userId == "user_me") {
                        TextButton(onClick = {
                            viewModel.repository.deleteStatus(status.id)
                            viewModel.dismissStatusStory()
                        }) {
                            Text("Delete", color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { viewModel.dismissStatusStory() }) {
                        Text("Close", color = RabtaGold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Status Privacy", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Choose who can see your 24-hour status updates:",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    com.example.data.preferences.VisibilityScope.values().forEach { scope ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.repository.setStatusPrivacyScope(scope)
                                    showPrivacyDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = prefs.statusPrivacyScope == scope, onClick = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(scope.label, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Done") }
            }
        )
    }
}


@Composable
private fun StatusRow(
    update: com.example.model.StatusUpdate,
    nowEpoch: Long,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp)
            .testTag("status_item_${update.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Seen ring: green while unseen, grey after viewing (WhatsApp).
        Box(
            modifier = Modifier
                .size(56.dp)
                .border(
                    width = 2.5.dp,
                    color = if (update.isViewed) Color.Gray.copy(alpha = 0.5f) else RabtaStatusUnseen,
                    shape = CircleShape
                )
                .padding(3.dp)
                .clip(CircleShape)
                .background(Color(update.backgroundHex)),
            contentAlignment = Alignment.Center
        ) {
            val avatar = update.userAvatar.takeIf { it.isNotBlank() }
            when {
                !update.mediaUrl.isNullOrBlank() -> AsyncImage(
                    model = update.mediaUrl,
                    contentDescription = update.userName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                avatar != null -> AsyncImage(
                    model = avatar,
                    contentDescription = update.userName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                else -> Text(
                    text = update.userName.take(2).uppercase(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = update.userName,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            val millisLeft = (update.createdAtEpoch + 86_400_000L - nowEpoch).coerceAtLeast(0L)
            val leftLabel = if (millisLeft >= 3_600_000L) {
                "${millisLeft / 3_600_000L}h left"
            } else {
                "${maxOf(1L, millisLeft / 60_000L)} min left"
            }
            Text(
                text = "${update.timestamp} • $leftLabel",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
