package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.firebase.FirestoreChatRepository
import com.example.firebase.FirestoreStatusRepository
import com.example.model.ConversationType
import com.example.model.MessageType
import com.example.model.StatusUpdate
import com.example.util.RabtaMediaDescriptor
import com.example.util.RabtaMediaLimits
import com.example.util.RabtaMediaTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val conversations by viewModel.repository.conversations.collectAsState()
    var showViewersFor by remember { mutableStateOf<com.example.model.StatusUpdate?>(null) }
    var showAddStatusDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var statusBusyLabel by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var failedPost by remember { mutableStateOf<FailedStatusPost?>(null) }
    var mediaCacheVersion by remember { mutableIntStateOf(0) }
    val statusScope = rememberCoroutineScope()
    val statusRemote = remember {
        runCatching { FirestoreStatusRepository(context.applicationContext) }.getOrNull()
    }
    val chatRemote = remember {
        runCatching { FirestoreChatRepository(context.applicationContext) }.getOrNull()
    }

    /** Audience uids for my status privacy scope (owner + contacts on Rabta). */
    suspend fun resolveStatusAudience(): List<String> {
        val myUid = statusRemote?.currentUid() ?: return emptyList()
        val audience = mutableListOf(myUid)
        if (prefs.statusPrivacyScope.name != "NOBODY" && chatRemote != null) {
            viewModel.repository.contacts.value
                .distinctBy { it.phoneNumber.replace(" ", "") }
                .take(100)
                .forEach { contact ->
                    val peerUid = chatRemote.lookupPeerUidByPhone(
                        contact.phoneNumber,
                        currentUser.country.dialCode
                    )
                    if (peerUid != null) audience.add(peerUid)
                }
        }
        return audience.distinct()
    }

    /**
     * After posting, verify the status document really reached the server.
     * Repository posting is fire-and-forget, so without this check a failed
     * post looked exactly like a successful one.
     */
    fun verifyStatusPosted(statusId: String, audience: List<String>) {
        val remote = statusRemote ?: return
        statusScope.launch {
            delay(6_000L)
            if (!remote.statusExistsInCloud(statusId)) {
                val local = viewModel.repository.statusUpdates.value
                    .find { it.id == statusId }
                if (local != null) {
                    failedPost = FailedStatusPost(
                        status = local,
                        visibility = prefs.statusPrivacyScope.name,
                        audienceUids = audience
                    )
                    statusError = "Your status may not have posted. Check internet and tap Retry."
                }
            }
        }
    }

    fun retryFailedPost() {
        val failed = failedPost ?: return
        val remote = statusRemote ?: return
        statusScope.launch {
            statusBusyLabel = "Posting status again…"
            if (remote.statusExistsInCloud(failed.status.id)) {
                statusBusyLabel = null
                failedPost = null
                statusError = null
                Toast.makeText(context, "Status is posted.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            remote.postStatus(failed.status, failed.visibility, failed.audienceUids)
                .onSuccess {
                    failedPost = null
                    statusError = null
                    Toast.makeText(context, "Status posted.", Toast.LENGTH_SHORT).show()
                }
                .onFailure { error ->
                    statusError = "Status post failed: " +
                        (error.localizedMessage ?: "check internet and tap Retry.")
                }
            statusBusyLabel = null
        }
    }

    /**
     * Replies/reactions go to the direct chat whose participants contain
     * the status owner's uid — never a name match, which could land in a
     * group or a different person with the same name.
     */
    fun replyToStatusOwner(status: StatusUpdate, text: String) {
        val directChat = conversations.find { conv ->
            conv.type == ConversationType.DIRECT &&
                status.userId in conv.participantUidsCsv
                    .split(",").map { it.trim() }.filter { it.isNotBlank() }
        }
        if (directChat == null) {
            Toast.makeText(
                context,
                "Open your chat with ${status.userName} from Contacts first, " +
                    "then reply to their status.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        viewModel.repository.sendMessage(
            chatId = directChat.id,
            content = text.trim(),
            type = MessageType.TEXT,
            replyToMessageId = status.id,
            replyToSnippet = "Status: ${status.textContent.take(60)}"
        )
        viewModel.dismissStatusStory()
        viewModel.openChat(directChat.id)
    }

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
                        mediaCacheVersion = mediaCacheVersion,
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
                        mediaCacheVersion = mediaCacheVersion,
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

        // Posting progress + honest post-failure error with Retry.
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            statusBusyLabel?.let { label ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(label, fontSize = 12.sp)
                    }
                }
            }
            statusError?.let { errorText ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFDC2626).copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = errorText,
                            fontSize = 12.sp,
                            color = Color(0xFFDC2626),
                            modifier = Modifier.weight(1f)
                        )
                        if (failedPost != null) {
                            TextButton(
                                onClick = { retryFailedPost() },
                                modifier = Modifier.testTag("btn_retry_status_post")
                            ) { Text("Retry", fontWeight = FontWeight.Bold) }
                        }
                        TextButton(onClick = {
                            statusError = null
                            failedPost = null
                        }) { Text("Dismiss") }
                    }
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

    // Add Status Dialog (Text, Photo or Video up to 60 seconds)
    if (showAddStatusDialog) {
        var statusText by remember { mutableStateOf("") }
        var selectedColor by remember { mutableStateOf(0xFF085429) }
        var statusMediaUri by remember { mutableStateOf<Uri?>(null) }
        var statusMediaKind by remember { mutableStateOf<String?>(null) }

        val statusPhotoPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                statusMediaUri = uri
                statusMediaKind = "IMAGE"
            }
        }
        val statusVideoPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                statusMediaUri = uri
                statusMediaKind = "VIDEO"
            }
        }

        AlertDialog(
            onDismissRequest = { showAddStatusDialog = false },
            title = { Text("Update Rabta Status", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "Status updates disappear automatically after 24 hours. " +
                            "Video status can be up to 60 seconds and " +
                            "${RabtaMediaLimits.formatBytes(RabtaMediaLimits.MAX_VIDEO_BYTES)}; " +
                            "photos are shrunk before posting.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val pickedUri = statusMediaUri
                    if (pickedUri != null && statusMediaKind == "IMAGE") {
                        AsyncImage(
                            model = pickedUri,
                            contentDescription = "Selected status photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    } else if (pickedUri != null && statusMediaKind == "VIDEO") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Videocam,
                                contentDescription = null,
                                tint = RabtaGreenPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Video selected (max 60 seconds). It will upload when you post.",
                                fontSize = 13.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                statusPhotoPicker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("btn_status_attach_photo")
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (statusMediaKind == "IMAGE") "Change Photo" else "Photo")
                        }
                        OutlinedButton(
                            onClick = {
                                statusVideoPicker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.VideoOnly
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("btn_status_attach_video")
                        ) {
                            Icon(Icons.Default.Videocam, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (statusMediaKind == "VIDEO") "Change Video" else "Video")
                        }
                    }
                    if (statusMediaUri != null) {
                        TextButton(onClick = {
                            statusMediaUri = null
                            statusMediaKind = null
                        }) { Text("Remove attachment") }
                    }
                    OutlinedTextField(
                        value = statusText,
                        onValueChange = { statusText = it },
                        label = { Text("What's on your mind? / Caption") },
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
                    enabled = statusBusyLabel == null &&
                        (statusText.isNotBlank() || statusMediaUri != null),
                    onClick = {
                        val pickedUri = statusMediaUri
                        val pickedKind = statusMediaKind
                        val caption = statusText
                        val background = selectedColor
                        showAddStatusDialog = false
                        statusScope.launch {
                            statusError = null
                            failedPost = null
                            val audience = resolveStatusAudience()
                            var descriptor: String? = null
                            if (pickedUri != null && pickedKind != null) {
                                val remote = statusRemote
                                if (remote == null || audience.isEmpty()) {
                                    statusError = "Sign in first to post a photo/video status."
                                    return@launch
                                }
                                statusBusyLabel = "Preparing status ${pickedKind.lowercase()}…"
                                val prepared = try {
                                    withContext(Dispatchers.IO) {
                                        if (pickedKind == "IMAGE") {
                                            RabtaMediaTransfer.preparePhoto(
                                                context.applicationContext, pickedUri
                                            )
                                        } else {
                                            RabtaMediaTransfer.preparePickedFile(
                                                context = context.applicationContext,
                                                uri = pickedUri,
                                                kind = "VIDEO",
                                                displayName = "status-video.mp4",
                                                maxDurationSeconds =
                                                    RabtaMediaLimits.MAX_STATUS_VIDEO_SECONDS
                                            )
                                        }
                                    }
                                } catch (e: Exception) {
                                    statusBusyLabel = null
                                    statusError = e.localizedMessage
                                        ?: "Could not prepare that status media."
                                    return@launch
                                }
                                statusBusyLabel = "Uploading status ${pickedKind.lowercase()}…"
                                val uploadResult = remote.uploadStatusMedia(
                                    prepared = prepared,
                                    visibility = prefs.statusPrivacyScope.name,
                                    audienceUids = audience,
                                    expiresAtEpoch = System.currentTimeMillis() +
                                        24L * 60L * 60L * 1000L
                                ) { sent, total ->
                                    statusBusyLabel =
                                        "Uploading status ${pickedKind.lowercase()}… $sent/$total"
                                }
                                statusBusyLabel = null
                                descriptor = uploadResult.getOrElse { error ->
                                    statusError = error.localizedMessage
                                        ?: "Status media upload failed. Nothing was posted."
                                    return@launch
                                }
                                mediaCacheVersion++
                            }
                            val postedAt = System.currentTimeMillis()
                            viewModel.repository.addStatus(
                                text = caption.ifBlank {
                                    if (pickedKind == "VIDEO") "🎥 Video Status" else "📷 Photo Status"
                                },
                                backgroundHex = background,
                                mediaUrl = descriptor,
                                createdAtEpoch = postedAt
                            )
                            Toast.makeText(context, "Posting status…", Toast.LENGTH_SHORT).show()
                            val newStatusId = viewModel.repository.statusUpdates.value
                                .filter { it.createdAtEpoch == postedAt }
                                .maxByOrNull { it.createdAtEpoch }?.id
                            if (newStatusId != null) {
                                verifyStatusPosted(newStatusId, audience)
                            }
                        }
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
            title = { Text("${RabtaStrings.get("seen_by", language)} (${st.viewCount})") },
            text = { Column { if (st.viewers.isEmpty()) Text("Viewer names will appear here when people view your status.") else st.viewers.forEach { Text(it) } } },
            confirmButton = { TextButton(onClick = { showViewersFor = null }) { Text(RabtaStrings.get("close", language)) } })
    }
    // Story Preview Modal with Direct Chat Reply
    viewingStatus?.let { status ->
        var storyReply by remember(status.id) { mutableStateOf("") }
        val isOwnStatus = status.userId == currentUser.id ||
            status.userId == "user_me" ||
            status.userId == statusRemote?.currentUid()
        val statusDescriptor = remember(status.mediaUrl) {
            RabtaMediaDescriptor.parse(status.mediaUrl)
        }
        val cachedStatusMedia = remember(status.mediaUrl, mediaCacheVersion) {
            statusDescriptor?.let {
                RabtaMediaTransfer.cachedFile(context.applicationContext, it)
            }
        }
        var statusMediaDownloading by remember(status.id) { mutableStateOf(false) }
        var statusMediaError by remember(status.id) { mutableStateOf<String?>(null) }
        // Photo/video status media downloads (decrypts) on open so it
        // really shows on this phone, not just on the poster's.
        LaunchedEffect(status.id, status.mediaUrl) {
            val descriptor = statusDescriptor
            if (descriptor != null && cachedStatusMedia == null) {
                val remote = statusRemote
                if (remote == null) {
                    statusMediaError = "Status media download is not available."
                } else {
                    statusMediaDownloading = true
                    remote.downloadStatusMedia(
                        context.applicationContext, status.mediaUrl.orEmpty()
                    ).onSuccess {
                        mediaCacheVersion++
                    }.onFailure { error ->
                        statusMediaError = error.localizedMessage
                            ?: "Status media could not be downloaded."
                    }
                    statusMediaDownloading = false
                }
            }
        }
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
                        Text("${status.timestamp} • ${status.viewCount} ${RabtaStrings.get("views", language)}", fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f))
                    }
                    IconButton(onClick = { viewModel.dismissStatusStory() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!status.mediaUrl.isNullOrBlank()) {
                        when {
                            statusDescriptor?.kind == "VIDEO" && cachedStatusMedia != null -> {
                                AndroidView(
                                    factory = { ctx ->
                                        VideoView(ctx).apply {
                                            setVideoURI(Uri.fromFile(cachedStatusMedia!!))
                                            setMediaController(
                                                MediaController(ctx).also { it.setAnchorView(this) }
                                            )
                                            setOnPreparedListener { player ->
                                                player.isLooping = true
                                                start()
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            }
                            cachedStatusMedia != null -> {
                                AsyncImage(
                                    model = cachedStatusMedia,
                                    contentDescription = "Status photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            }
                            statusMediaDownloading -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)
                                ) {
                                    CircularProgressIndicator(color = Color.White)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        "Downloading status ${statusDescriptor?.kind?.lowercase() ?: "media"}…",
                                        color = Color.White,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            statusDescriptor != null -> {
                                Text(
                                    text = statusMediaError
                                        ?: "Status media could not be loaded.",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            status.mediaUrl?.startsWith("http") == true -> {
                                AsyncImage(
                                    model = status.mediaUrl,
                                    contentDescription = "Status photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            }
                            else -> {
                                Text(
                                    text = "This status media was posted by an old app version " +
                                        "and cannot be shown here.",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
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
                    if (!isOwnStatus) {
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
                                        .clickable { replyToStatusOwner(status, "Reacted $emoji to your status") }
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
                                onClick = { replyToStatusOwner(status, storyReply) },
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
                    if (isOwnStatus) {
                        TextButton(onClick = { showViewersFor = status }) {
                            Icon(Icons.Outlined.Visibility, contentDescription = null, tint = RabtaGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("${status.viewCount}", color = RabtaGold, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (isOwnStatus) {
                        TextButton(onClick = {
                            val deletedId = status.id
                            viewModel.repository.deleteStatus(deletedId)
                            viewModel.dismissStatusStory()
                            Toast.makeText(
                                context, "Deleting status for everyone…", Toast.LENGTH_SHORT
                            ).show()
                            // Confirm the cloud doc (and its media chunks)
                            // really went, so it does not live on for others.
                            statusScope.launch {
                                delay(4_000L)
                                val remote = statusRemote
                                if (remote != null && remote.statusExistsInCloud(deletedId)) {
                                    remote.deleteStatusInCloud(deletedId)
                                        .onSuccess {
                                            Toast.makeText(
                                                context,
                                                "Status deleted for everyone.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        .onFailure {
                                            statusError = "Status delete may not have reached " +
                                                "the server. It will still disappear after 24 hours."
                                        }
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Status deleted for everyone.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }) {
                            Text(RabtaStrings.get("delete", language), color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { viewModel.dismissStatusStory() }) {
                        Text(RabtaStrings.get("close", language), color = RabtaGold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text(RabtaStrings.get("status_privacy", language), fontWeight = FontWeight.Bold) },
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
                TextButton(onClick = { showPrivacyDialog = false }) { Text(RabtaStrings.get("done", language)) }
            }
        )
    }
}


@Composable
private fun StatusRow(
    update: com.example.model.StatusUpdate,
    nowEpoch: Long,
    mediaCacheVersion: Int = 0,
    onClick: () -> Unit
) {
    val rowContext = LocalContext.current
    val cachedThumb = remember(update.mediaUrl, mediaCacheVersion) {
        RabtaMediaDescriptor.parse(update.mediaUrl)?.let { descriptor ->
            RabtaMediaTransfer.cachedFile(rowContext.applicationContext, descriptor)
        }
    }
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
                cachedThumb != null -> AsyncImage(
                    model = cachedThumb,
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

/** A status whose server post could not be verified; kept for Retry. */
private data class FailedStatusPost(
    val status: StatusUpdate,
    val visibility: String,
    val audienceUids: List<String>
)
