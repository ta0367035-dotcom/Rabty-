package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.components.RabtaLogoEmblem
import com.example.ui.theme.RabtaGoldDark
import com.example.ui.theme.RabtaGreenPrimary
import com.example.util.AppUpdateManager
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    val context = LocalContext.current
    BackHandler { viewModel.navigateBackFromPublicUtility() }

    var showTermsDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(RabtaStrings.get("about_rabta", language)) },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateBackFromPublicUtility() },
                        modifier = Modifier.testTag("btn_about_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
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
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                RabtaLogoEmblem(size = 132.dp)
                Spacer(modifier = Modifier.height(14.dp))
                Text("رابطہ | Rabta", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "ہر وقت، ہر جگہ، آپ کے ساتھ",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RabtaGreenPrimary
                )
                Text(
                    text = "Mission: Connect Everyone, Everywhere",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = RabtaGoldDark
                )
                Spacer(modifier = Modifier.height(8.dp))
                AssistChip(
                    onClick = {
                        Toast.makeText(
                            context,
                            "Rabta v${BuildConfig.VERSION_NAME}",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    label = {
                        Text("Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                    }
                )
            }

            item {
                // In-app Update section (testing phase). Remove before Play Store.
                val scope = rememberCoroutineScope()
                var updateStatus by remember {
                    mutableStateOf("Update check karne ke liye button dabayein")
                }
                var available by remember { mutableStateOf<AppUpdateManager.UpdateInfo?>(null) }
                var busy by remember { mutableStateOf(false) }
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("card_app_update"),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.SystemUpdate, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "App Update",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(updateStatus, fontSize = 13.sp, lineHeight = 18.sp)
                        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        val info = available
                        if (info != null && info.isNewer) {
                            Button(
                                onClick = {
                                    if (!AppUpdateManager.canInstallPackages(context)) {
                                        updateStatus =
                                            "Pehle is app ko install ki ijazat dein, phir wapas aakar Update dabayein"
                                        context.startActivity(
                                            AppUpdateManager.unknownSourcesSettingsIntent(context)
                                        )
                                    } else {
                                        busy = true
                                        scope.launch {
                                            val apk = AppUpdateManager.downloadApk(
                                                context, info.apkUrl
                                            ) { pct ->
                                                updateStatus = "Download ho raha hai: $pct%"
                                            }
                                            busy = false
                                            if (apk != null) {
                                                updateStatus =
                                                    "Download mukammal, install shuru ho raha hai. Purani app mat hatayein."
                                                AppUpdateManager.installApk(context, apk)
                                            } else {
                                                updateStatus =
                                                    "Download nahi hua, internet check karke dobara koshish karein"
                                            }
                                        }
                                    }
                                },
                                enabled = !busy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RabtaGreenPrimary
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("btn_app_update_install")
                            ) {
                                Text("Update karein v${info.versionName}")
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    busy = true
                                    updateStatus = "Check ho raha hai..."
                                    scope.launch {
                                        when (val result = AppUpdateManager.checkForUpdate()) {
                                            is AppUpdateManager.CheckResult.Found -> {
                                                available = result.info
                                                updateStatus = if (result.info.isNewer) {
                                                    "Naya version v${result.info.versionName} aa gaya hai. ${result.info.notes}"
                                                } else {
                                                    "Aap ke paas sab se naya version hai v${BuildConfig.VERSION_NAME}"
                                                }
                                            }
                                            is AppUpdateManager.CheckResult.Failed -> {
                                                updateStatus =
                                                    "Check nahi hua: ${result.message}"
                                            }
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().testTag("btn_app_update_check")
                            ) {
                                Text("Check Now")
                            }
                        }
                    }
                }
            }

            item {
                AboutInfoCard(
                    icon = Icons.Outlined.Lock,
                    title = "Message Privacy",
                    body = "Message text is encrypted on your phone (AES-256-GCM, with the message key wrapped for each participant's device key) before it is stored in Cloud Firestore, so the stored message is ciphertext, not readable text. This has not yet been verified end-to-end on two real phones. Metadata - who is in a chat, sender name, message time and type - is visible to the server. Chats stored on this phone are in a plain (unencrypted) local database, protected by Android app storage and your phone lock/PIN. Backup files are encrypted with your own passphrase (PBKDF2 + AES-256-GCM). If you reinstall Rabta or change phone, old messages may not open because the device key changes."
                )
            }

            item {
                AboutInfoCard(
                    icon = Icons.Outlined.SimCard,
                    title = "Dual-SIM Calling & Direct SMS Disclosures",
                    body = "Cellular calling and offline Direct SMS depend on active SIM 1 / SIM 2 subscription availability, mobile carrier network coverage, telecom tariff charges, and user-granted Android READ_PHONE_STATE, CALL_PHONE, and SEND_SMS permissions."
                )
            }

            item {
                AboutInfoCard(
                    icon = Icons.Outlined.Gavel,
                    title = "Legal & Platform Independence",
                    body = "RABTA (رابطہ) is an independently developed communication platform built with modern Android Jetpack Compose and fast offline search. Standard carrier & data charges may apply."
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showTermsDialog = true },
                        modifier = Modifier.weight(1f).testTag("btn_about_terms")
                    ) {
                        Text("Terms of Service", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { showPrivacyDialog = true },
                        modifier = Modifier.weight(1f).testTag("btn_about_privacy")
                    ) {
                        Text("Privacy Policy", fontSize = 12.sp)
                    }
                }
                if (viewModel.isReadyForDashboard()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.navigateTo(Screen.SUPPORT) },
                        colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                        modifier = Modifier.fillMaxWidth().testTag("btn_about_support")
                    ) {
                        Icon(Icons.Outlined.HelpOutline, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open Help & Service Center")
                    }
                }
            }
        }
        }
    }

    if (showTermsDialog) {
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            title = { Text("Rabta Terms of Service", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Rabta is a communication app. You are responsible for safeguarding your device, SIM credentials, and encrypted backup passphrase. Standard telecom charges apply when placing cellular calls or sending offline carrier SMS.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showTermsDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Rabta Privacy Policy", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "1. Message text is encrypted on your phone (AES-256-GCM, with the message key wrapped for each participant's device key) before it is stored in Cloud Firestore, so the stored message is ciphertext, not readable text. This has not yet been verified end-to-end on two real phones. Metadata - who is in a chat, sender name, message time and type - is visible to the server. Chats stored on this phone are in a plain (unencrypted) local database, protected by Android app storage and your phone lock/PIN. Backup files are encrypted with your own passphrase (PBKDF2 + AES-256-GCM). If you reinstall Rabta or change phone, old messages may not open because the device key changes.
2. Backups are encrypted on your device with your own passphrase.
3. Rabta never sells personal contacts, phone numbers, or metadata.
4. Media selection uses the zero-permission Android Photo Picker.
5. You may delete your account and data anytime from Account & Security.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun AboutInfoCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = RabtaGreenPrimary)
                Spacer(modifier = Modifier.width(10.dp))
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = body,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Start,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
