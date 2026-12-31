package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.RabtaRepository
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.components.RabtaLogoEmblem
import com.example.ui.components.RabtaOutlinedNumberField
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TermsAndPrivacyScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    BackHandler { viewModel.navigateBackFromPublicUtility() }
    val prefs by viewModel.repository.userPreferences.collectAsStateWithLifecycle()
    val isReady = viewModel.isReadyForDashboard()

    var selectedTab by remember { mutableStateOf(0) } // 0 = Terms, 1 = Privacy, 2 = Permissions

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "${RabtaStrings.get("terms_conditions", language)} & Privacy",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateBackFromPublicUtility() },
                        modifier = Modifier.testTag("btn_terms_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RabtaGreenPrimary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        bottomBar = {
            if (!isReady) {
                Surface(tonalElevation = 6.dp, shadowElevation = 4.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = { viewModel.acceptTermsAndContinue() },
                            colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("btn_accept_terms_footer")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = RabtaStrings.get("agree_continue", language),
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Terms", fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.testTag("tab_legal_terms")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Privacy Policy", fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.testTag("tab_legal_privacy")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Permissions", fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.testTag("tab_legal_permissions")
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = RabtaGreenPrimary.copy(alpha = 0.08f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "رابطہ | Rabta Legal & Security Center (${RabtaRepository.TERMS_VERSION})",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = RabtaGreenPrimary
                            )
                            val acceptedLabel = if (prefs.termsAcceptedEpoch > 0L) {
                                val dateStr = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
                                    .format(Date(prefs.termsAcceptedEpoch))
                                "Accepted ${prefs.termsAcceptedVersion.ifBlank { RabtaRepository.TERMS_VERSION }} on $dateStr"
                            } else {
                                "Review complete terms below before registering your phone number."
                            }
                            Text(
                                text = acceptedLabel,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "خلاصہ: پیغام کا متن آپ کے فون پر خفیہ (encrypted) ہو کر کلاؤڈ میں جاتا ہے، اس لیے وہاں پڑھا نہیں جا سکتا؛ لیکن یہ ابھی دو اصل فونوں پر آزمایا نہیں گیا۔ چیٹ کے ارکان، بھیجنے والے کا نام اور وقت سرور کو نظر آتا ہے۔ اس فون پر چیٹس سادہ (غیر خفیہ) مقامی ڈیٹا بیس میں ہیں۔ انٹرنیٹ کال ابھی دستیاب نہیں؛ سم کال اور Direct SMS موبائل نیٹ ورک سے کام کرتے ہیں۔",
                                fontSize = 12.sp,
                                color = RabtaGoldDark,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                when (selectedTab) {
                    0 -> {
                        val clauses = listOf(
                            "1. Eligibility & Authentic Mobile Number" to "You must register with an authentic mobile number verified by 6-digit SMS OTP. Automated spam, impersonation, or bulk unsolicited messaging is prohibited.",
                            "2. Message Protection" to "Message text is encrypted on your phone (AES-256-GCM, with the message key wrapped for each participant's device key) before it is stored in Cloud Firestore, so the stored message is ciphertext, not readable text. This has not yet been verified end-to-end on two real phones. Metadata - who is in a chat, sender name, message time and type - is visible to the server. Chats stored on this phone are in a plain (unencrypted) local database, protected by Android app storage and your phone lock/PIN. Backup files are encrypted with your own passphrase (PBKDF2 + AES-256-GCM). If you reinstall Rabta or change phone, old messages may not open because the device key changes. Do not share your SMS verification code with anyone.",
                            "3. Simple SIM Call & Direct Carrier SMS" to "When mobile data or internet balance is unavailable, Rabta offers one-tap fallback to your device's cellular SIM 1 / SIM 2 calling and Direct SMS. Standard telecom operator tariffs and roaming charges apply directly via your carrier.",
                            "4. Acceptable Community Conduct" to "Users must not transmit unlawful content, malware, fraud links, or abusive material. Verified Super Admins may suspend reported accounts from directory discovery while preserving your right to appeal or wipe your data.",
                            "5. Encrypted Backups & User Responsibility" to "Encrypted backup archives (.rabtabak) protect chat history with PBKDF2 + AES-256-GCM. You are solely responsible for remembering your backup passphrase.",
                            "6. Disappearing Messages & 24h Status" to "Messages sent in chats with a disappearing timer automatically purge locally after expiry. Status updates automatically expire after 24 hours.",
                            "7. Account Deletion & Termination" to "You may permanently delete your account in Settings > Account & Security. This deletes your cloud profile, directory entry, sent cloud messages and chat threads, cloud statuses, published key, pending notifications and login account, plus local chats, PIN, keys and backup on this phone. Messages other people sent you may remain in their chats."
                        )
                        items(clauses) { (title, body) ->
                            LegalClauseCard(title = title, body = body)
                        }
                    }
                    1 -> {
                        val privacyItems = listOf(
                            "1. Message Privacy" to "Message text is encrypted on your phone (AES-256-GCM, with the message key wrapped for each participant's device key) before it is stored in Cloud Firestore, so the stored message is ciphertext, not readable text. This has not yet been verified end-to-end on two real phones. Metadata - who is in a chat, sender name, message time and type - is visible to the server. Chats stored on this phone are in a plain (unencrypted) local database, protected by Android app storage and your phone lock/PIN. Backup files are encrypted with your own passphrase (PBKDF2 + AES-256-GCM). If you reinstall Rabta or change phone, old messages may not open because the device key changes. Only chat participants can open a chat in the app.",
                            "2. Phone Number Discovery Hashing" to "Your mobile number is normalized (E.164) and hashed with SHA-256 for contact matching so unencrypted address books are never published.",
                            "3. Dual-SIM & Carrier SMS Isolation" to "Direct SMS messages and SIM call logs are processed locally on your device using Android TelecomManager and SmsManager. Carrier SMS content is never uploaded to advertising networks.",
                            "4. AI Features Disclosure" to "Optional AI translation, voice note transcription, Rabta AI Assistant, and AI Sticker prompts only transmit the specific message you choose to translate or prompt.",
                            "5. Data Retention & Local Deletion" to "Local chats remain in a plain (unencrypted) database in app storage on your device until deleted, expired via disappearing timers, cleared at sign-out, or wiped via Account Deletion.",
                            "6. Zero Ad-Tracking Promise" to "Rabta does not sell personal phone numbers, contacts, call metadata, or chat activity to third-party data brokers."
                        )
                        items(privacyItems) { (title, body) ->
                            LegalClauseCard(title = title, body = body)
                        }
                    }
                    else -> {
                        val permissions = listOf(
                            "Photo & Document Pickers (Zero Broad Storage Permission)" to "Rabta uses Android PickVisualMedia and OpenDocument system pickers so we never request broad gallery/storage permissions.",
                            "Phone State & Call Phone (Optional)" to "Requested only when you use Dual-SIM Call or Auto Offline SIM Fallback to display SIM 1 / SIM 2 carriers and initiate cellular calls.",
                            "Send SMS (Optional)" to "Requested only when you choose Direct Carrier SMS without leaving Rabta. If declined, Rabta safely opens your default SMS app instead.",
                            "Microphone & Camera (Optional)" to "Requested only during voice note recording and when you choose to share a photo/video. Internet audio/video calls are not available yet.",
                            "Contacts (Optional)" to "Requested only when you tap Sync Contacts to discover which friends already use Rabta.",
                            "Post Notifications (Android 13+)" to "Used for incoming message alerts, group updates, and security notifications."
                        )
                        items(permissions) { (title, body) ->
                            LegalClauseCard(title = title, body = body)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegalClauseCard(title: String, body: String) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = RabtaGreenPrimary)
            Text(body, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarredMessagesScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }
    val context = LocalContext.current
    val starred by viewModel.repository.starredMessages.collectAsStateWithLifecycle()
    val conversations by viewModel.repository.conversations.collectAsStateWithLifecycle()
    val archived by viewModel.repository.archivedConversations.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }

    val convTitles = remember(conversations, archived) {
        (conversations + archived).associate { it.id to it.title }
    }

    val filtered = remember(starred, query) {
        val clean = query.trim()
        if (clean.isBlank()) starred
        else starred.filter {
            it.content.contains(clean, ignoreCase = true) ||
                it.senderName.contains(clean, ignoreCase = true) ||
                convTitles[it.chatId].orEmpty().contains(clean, ignoreCase = true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Starred Messages (${starred.size})") },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.MAIN) },
                        modifier = Modifier.testTag("btn_starred_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RabtaGreenPrimary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search starred messages...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("starred_search_input")
            )

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            Icons.Default.StarOutline,
                            contentDescription = null,
                            tint = RabtaGoldDark,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = if (starred.isEmpty()) "No starred messages yet" else "No starred messages match your search",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "Tap any message inside a chat and select Star to bookmark important info here.",
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.id }) { msg ->
                        val chatTitle = convTitles[msg.chatId] ?: "Rabta Chat"
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.openChat(msg.chatId) }
                                .testTag("starred_item_${msg.id}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${msg.senderName} • $chatTitle",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RabtaGreenPrimary,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = msg.timestamp,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = msg.content,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(
                                        onClick = {
                                            viewModel.repository.toggleStarMessage(msg.chatId, msg.id)
                                            Toast.makeText(context, "Removed star", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.Star, contentDescription = "Unstar", tint = RabtaGoldDark, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Unstar", fontSize = 12.sp, color = RabtaGoldDark)
                                    }
                                    TextButton(onClick = { viewModel.openChat(msg.chatId) }) {
                                        Text("Open Chat", fontSize = 12.sp, color = RabtaGreenPrimary, fontWeight = FontWeight.SemiBold)
                                    }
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
fun AppLockOverlay(viewModel: RabtaViewModel) {
    val pinState = rememberTextFieldState("")
    val pin = pinState.text.toString()
    var errorText by remember { mutableStateOf<String?>(null) }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("app_lock_overlay")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(RabtaGreenPrimary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    RabtaLogoEmblem(size = 56.dp)
                }
                Text("Rabta App Lock", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RabtaGreenPrimary)
                Text(
                    text = "Enter your 6-digit PIN to unlock Rabta on this phone.",
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                RabtaOutlinedNumberField(
                    state = pinState,
                    allowSpaceAndDash = false,
                    allowPlus = false,
                    maxLength = 6,
                    maskDigits = true,
                    label = { Text("6-digit PIN") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_lock_pin_input")
                )

                errorText?.let { err ->
                    Text(err, color = RabtaCallRed, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = {
                        errorText = viewModel.unlockAppWithPinDetailed(pin)
                    },
                    enabled = pin.length == 6,
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_unlock_app")
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unlock Rabta", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
