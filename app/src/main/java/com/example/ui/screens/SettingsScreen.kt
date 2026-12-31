package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.theme.*

@Composable
fun SettingsScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val currentUser by viewModel.repository.currentUser.collectAsState()
    val prefs by viewModel.repository.userPreferences.collectAsState()
    var showThemeDialog by remember { mutableStateOf(false) }
    var showIdentityDialog by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    val adminAccessMessage by viewModel.adminAccessMessage.collectAsState()
    LaunchedEffect(adminAccessMessage) {
        adminAccessMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            viewModel.clearAdminAccessMessage()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 80.dp)
    ) {
        // Clickable User Profile Header
        item {
            Card(
                onClick = { showEditProfileDialog = true },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .testTag("settings_profile_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(RabtaGreenPrimary),
                        contentAlignment = Alignment.Center
                    ) {
                        if (currentUser.avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = currentUser.avatarUrl,
                                contentDescription = "User profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = currentUser.name.take(2).uppercase(),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentUser.name,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = currentUser.phoneNumber.ifBlank { "Phone Verified • Tap to edit profile" },
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = currentUser.statusBio,
                            fontSize = 13.sp,
                            color = RabtaGoldDark
                        )
                    }

                    IconButton(
                        onClick = { showEditProfileDialog = true },
                        modifier = Modifier.testTag("btn_edit_profile")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Profile", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    // No QR code exists yet; this shows the real device
                    // identity fingerprint as text, honestly labelled.
                    IconButton(
                        onClick = { showIdentityDialog = true },
                        modifier = Modifier.testTag("btn_identity_fingerprint")
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = "Show Rabta identity fingerprint", tint = RabtaGreenPrimary)
                    }
                }
            }
        }

        // Account & Privacy
        item {
            SettingsCategoryHeader(title = "Account & Privacy")
            SettingsItemRow(
                icon = Icons.Outlined.Key,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("account", language),
                subtitle = "PIN (${if (prefs.twoStepEnabled) "On" else "Off"}), app lock, change number by SMS code",
                testTag = "settings_account_security",
                onClick = { viewModel.navigateTo(Screen.ACCOUNT_SECURITY) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.Lock,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("privacy", language),
                subtitle = "Read receipts, profile photo, blocked contacts, disappearing chats",
                testTag = "settings_privacy",
                onClick = { viewModel.navigateTo(Screen.PRIVACY_SETTINGS) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.Devices,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("linked_devices", language),
                subtitle = "This phone only for now — linking other devices is coming soon",
                testTag = "settings_linked_devices",
                onClick = { viewModel.navigateTo(Screen.LINKED_DEVICES) }
            )
        }

        // Chats & Storage
        item {
            SettingsCategoryHeader(title = "Chats & Storage")
            SettingsItemRow(
                icon = Icons.Outlined.StarOutline,
                iconColor = RabtaGoldDark,
                title = RabtaStrings.get("starred_messages", language),
                subtitle = "Bookmarked important messages across all chats",
                testTag = "settings_starred",
                onClick = { viewModel.navigateTo(Screen.STARRED_MESSAGES) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.Archive,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("archived", language),
                subtitle = "View and restore archived conversations",
                testTag = "settings_archived",
                onClick = { viewModel.navigateTo(Screen.ARCHIVED_CHATS) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.CloudUpload,
                iconColor = Color(0xFF2563EB),
                title = RabtaStrings.get("backup_restore", language),
                subtitle = "AES-256-GCM encrypted backup & restore",
                testTag = "settings_backup",
                onClick = { viewModel.navigateTo(Screen.BACKUP_RESTORE) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.Storage,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("storage_data", language),
                subtitle = "Local database (not encrypted) & cache cleanup",
                testTag = "settings_storage",
                onClick = { viewModel.navigateTo(Screen.STORAGE_SETTINGS) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.Notifications,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("notifications", language),
                subtitle = "Message, group, call & security alerts",
                testTag = "settings_notifications",
                onClick = { viewModel.navigateTo(Screen.NOTIFICATIONS_SETTINGS) }
            )
        }

        // Preferences
        item {
            SettingsCategoryHeader(title = RabtaStrings.get("preferences", language))
            SettingsItemRow(
                icon = Icons.Outlined.Language,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("language", language),
                subtitle = "${language.displayName} (${language.nativeName})",
                testTag = "settings_language",
                onClick = { viewModel.navigateTo(Screen.LANGUAGE_SETTINGS) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.DarkMode,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("theme_mode", language),
                subtitle = "System Default, Light Mode, or Dark Mode",
                testTag = "settings_theme",
                onClick = { showThemeDialog = true }
            )
        }

        // Support & About
        item {
            SettingsCategoryHeader(title = "Support & Legal")
            SettingsItemRow(
                icon = Icons.Outlined.HelpOutline,
                iconColor = RabtaSimAmber,
                title = RabtaStrings.get("support", language),
                subtitle = "Submit and track customer support tickets",
                testTag = "settings_support",
                onClick = { viewModel.navigateTo(Screen.SUPPORT) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.Policy,
                iconColor = RabtaGreenPrimary,
                title = "${RabtaStrings.get("terms_conditions", language)} & Privacy",
                subtitle = "Accepted ${prefs.termsAcceptedVersion.ifBlank { com.example.data.RabtaRepository.TERMS_VERSION }} • Permissions & encryption",
                testTag = "settings_terms_privacy",
                onClick = { viewModel.navigateTo(Screen.TERMS_PRIVACY) }
            )
            SettingsItemRow(
                icon = Icons.Outlined.Info,
                iconColor = RabtaGreenPrimary,
                title = RabtaStrings.get("about_rabta", language),
                subtitle = "v${BuildConfig.VERSION_NAME} • Connect Everyone, Everywhere",
                testTag = "settings_about",
                onClick = { viewModel.navigateTo(Screen.ABOUT) }
            )
            // Admin access is decided by the server (admins/{uid} in
            // Firestore). Tapping checks with the server; a non-admin
            // account simply gets told so. No admin password exists.
            SettingsItemRow(
                icon = Icons.Outlined.AdminPanelSettings,
                iconColor = RabtaGreenPrimary,
                title = "Admin Console",
                subtitle = if (currentUser.isAdmin) {
                    "Verified admin account"
                } else {
                    "Only for verified admin accounts"
                },
                testTag = "settings_admin_console",
                onClick = { viewModel.openAdminConsoleIfVerified() }
            )
            SettingsItemRow(
                icon = Icons.AutoMirrored.Outlined.Logout,
                iconColor = RabtaCallRed,
                title = RabtaStrings.get("sign_out", language),
                subtitle = "Sign out and return to Rabta login screen",
                testTag = "settings_sign_out",
                onClick = { showSignOutDialog = true }
            )
        }
    }

    if (showSignOutDialog) {
        var clearLocalData by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text("Sign Out of Rabta?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Push notifications for this account will stop on this phone. " +
                            "Chats on this phone are stored in a plain local database " +
                            "(protected by Android app storage, not encrypted). " +
                            "You will need an SMS code to sign in again."
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = clearLocalData,
                            onCheckedChange = { clearLocalData = it },
                            modifier = Modifier.testTag("checkbox_clear_local_data")
                        )
                        Text(
                            "Also clear local chats, contacts, PIN, keys and backup " +
                                "from this phone. Old messages may not open again after this.",
                            fontSize = 13.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutDialog = false
                        viewModel.signOutUser(credentialManager, clearLocalData)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaCallRed)
                ) { Text("Sign Out") }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) { Text(RabtaStrings.get("cancel", language)) }
            }
        )
    }

    if (showThemeDialog) {
        val currentDark by viewModel.repository.isDarkTheme.collectAsState()
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(RabtaStrings.get("theme_mode", language), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeOptionRow("System Default", currentDark == null) {
                        viewModel.repository.setThemeMode(null)
                        showThemeDialog = false
                    }
                    ThemeOptionRow("Light Mode (Clean White)", currentDark == false) {
                        viewModel.repository.setThemeMode(false)
                        showThemeDialog = false
                    }
                    ThemeOptionRow("Dark Mode", currentDark == true) {
                        viewModel.repository.setThemeMode(true)
                        showThemeDialog = false
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text(RabtaStrings.get("close", language)) }
            }
        )
    }

    if (showEditProfileDialog) {
        var editedName by remember(currentUser.name) { mutableStateOf(currentUser.name) }
        var editedBio by remember(currentUser.statusBio) { mutableStateOf(currentUser.statusBio) }
        var editedPhoto by remember(currentUser.avatarUrl) { mutableStateOf(currentUser.avatarUrl) }

        val profilePhotoPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                editedPhoto = uri.toString()
            }
        }

        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = { Text(RabtaStrings.get("edit_profile", language), fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(CircleShape)
                            .background(RabtaGreenPrimary.copy(alpha = 0.14f))
                            .border(2.dp, RabtaGold, CircleShape)
                            .clickable {
                                profilePhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (editedPhoto.isNotBlank()) {
                            AsyncImage(
                                model = editedPhoto,
                                contentDescription = "Profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Pick photo", tint = RabtaGreenPrimary, modifier = Modifier.size(30.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            profilePhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }) {
                            Text(if (editedPhoto.isBlank()) "Add Photo" else "Change Photo", fontSize = 12.sp)
                        }
                        if (editedPhoto.isNotBlank()) {
                            TextButton(onClick = { editedPhoto = "" }) {
                                Text(RabtaStrings.get("remove", language), fontSize = 12.sp, color = RabtaCallRed)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = editedName,
                        onValueChange = { editedName = it },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("edit_profile_name_input")
                    )
                    OutlinedTextField(
                        value = editedBio,
                        onValueChange = { editedBio = it },
                        label = { Text("About / Status Bio") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("edit_profile_bio_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = editedName.isNotBlank(),
                    onClick = {
                        viewModel.updateUserProfileDetails(editedName, editedBio, editedPhoto)
                        showEditProfileDialog = false
                        Toast.makeText(context, "Profile updated", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    modifier = Modifier.testTag("btn_save_edited_profile")
                ) { Text(RabtaStrings.get("save", language)) }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) { Text(RabtaStrings.get("cancel", language)) }
            }
        )
    }

    if (showIdentityDialog) {
        val fingerprint = remember { viewModel.repository.getDeviceKeyFingerprint() }
        AlertDialog(
            onDismissRequest = { showIdentityDialog = false },
            title = { Text("Rabta Device Identity", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${currentUser.name} (${currentUser.phoneNumber})", fontWeight = FontWeight.SemiBold)
                    Text("Public Identity Fingerprint:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(fingerprint, modifier = Modifier.padding(10.dp), fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showIdentityDialog = false }) { Text(RabtaStrings.get("done", language)) }
            }
        )
    }
}

@Composable
private fun ThemeOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(10.dp))
        Text(label)
    }
}

@Composable
fun SettingsCategoryHeader(title: String) {
    Text(
        text = title,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = RabtaGreenPrimary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
fun SettingsItemRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    testTag: String = "",
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(iconColor.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(22.dp))
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
