package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.backup.EncryptedBackupManager
import com.example.ui.RabtaViewModel
import com.example.ui.theme.RabtaGold
import com.example.ui.theme.RabtaGreenPrimary
import com.example.ui.theme.RabtaGreenSecondary
import com.example.util.PdfExportUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateBackFromBackup() }

    val context = LocalContext.current
    val backupStatus by viewModel.repository.backupStatus.collectAsState()
    val isBackingUp by viewModel.repository.isBackingUp.collectAsState()
    val feedback by viewModel.backupFeedback.collectAsState()
    val currentUser by viewModel.repository.currentUser.collectAsState()
    val prefs by viewModel.repository.userPreferences.collectAsState()
    val backupEmailNotice by viewModel.backupEmailVerificationNotice.collectAsState()

    var backupEmail by remember(prefs.backupEmail) {
        mutableStateOf(prefs.backupEmail.ifBlank { currentUser.email })
    }
    var encryptionKey by remember { mutableStateOf("") }
    var confirmEncryptionKey by remember { mutableStateOf("") }
    // One honest switch: Rabta has no media-file storage yet, so a backup
    // can only include media *details* (type/duration/size/reference),
    // never the actual photo/video/voice/document file.
    var includeMediaDetails by remember { mutableStateOf(true) }
    val vaultFile = remember(backupStatus, isBackingUp) {
        viewModel.repository.getDefaultBackupFile()?.takeIf { it.exists() }
    }
    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (encryptionKey.trim().length < 6) {
                Toast.makeText(context, "Enter your backup passphrase first, then pick .rabtabak", Toast.LENGTH_LONG).show()
            } else {
                viewModel.restoreEncryptedBackupFromUri(context, uri, encryptionKey)
            }
        }
    }

    LaunchedEffect(feedback) {
        feedback?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearBackupFeedback()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Encrypted Backup & Restore") },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateBackFromBackup() },
                        modifier = Modifier.testTag("btn_backup_back")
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxHeight()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.CloudDone, contentDescription = null, tint = RabtaGreenPrimary, modifier = Modifier.size(34.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("AES-256-GCM Backup Vault", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(
                                    text = "Account: ${currentUser.phoneNumber.ifBlank { currentUser.name }}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text(text = backupStatus, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = RabtaGreenSecondary)
                        if (vaultFile != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Local Vault: ${vaultFile.name} (${maxOf(1L, vaultFile.length() / 1024L)} KB)",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = backupEmail,
                            onValueChange = { backupEmail = it },
                            label = { Text("Backup Email ID (Optional • No email password)") },
                            placeholder = { Text("name@example.com") },
                            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            trailingIcon = {
                                if (backupEmail.isNotBlank()) {
                                    TextButton(
                                        onClick = {
                                            val clean = backupEmail.trim()
                                            if (android.util.Patterns.EMAIL_ADDRESS.matcher(clean).matches()) {
                                                viewModel.saveBackupEmail(clean)
                                                Toast.makeText(context, "Backup email saved", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Enter a valid email ID", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    ) {
                                        Text("Save", fontSize = 12.sp, color = RabtaGreenPrimary, fontWeight = FontWeight.Bold)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("backup_email_input")
                        )

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            // Email verification is not implemented (no code
                            // is ever sent), so never claim "verified" here
                            // even if a stale flag says so.
                            text = backupEmailNotice
                                ?: "This email is only saved on this phone. It is not verified, no code is sent to it, and it is never used for login or recovery.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = encryptionKey,
                            onValueChange = { encryptionKey = it },
                            label = { Text("Backup Passphrase (min 10 chars, letters + number/symbol)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_input")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = confirmEncryptionKey,
                            onValueChange = { confirmEncryptionKey = it },
                            label = { Text("Confirm Passphrase (only for creating a backup)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            isError = confirmEncryptionKey.isNotEmpty() &&
                                confirmEncryptionKey != encryptionKey,
                            supportingText = {
                                if (confirmEncryptionKey.isNotEmpty() &&
                                    confirmEncryptionKey != encryptionKey
                                ) {
                                    Text("Passphrases do not match")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_confirm_input")
                        )
                        Text(
                            text = "Write this passphrase down somewhere safe. Without it the backup cannot be opened — Rabta cannot recover it for you.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (isBackingUp) {
                            Spacer(modifier = Modifier.height(12.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = RabtaGreenPrimary)
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    val cleanEmail = backupEmail.trim()
                                    if (cleanEmail.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                                        Toast.makeText(context, "Enter a valid Backup Email ID or leave blank", Toast.LENGTH_SHORT).show()
                                    } else if (EncryptedBackupManager.passphraseProblem(encryptionKey) != null) {
                                        Toast.makeText(
                                            context,
                                            EncryptedBackupManager.passphraseProblem(encryptionKey),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } else if (confirmEncryptionKey != encryptionKey) {
                                        Toast.makeText(context, "Confirm passphrase does not match. Type the same passphrase again.", Toast.LENGTH_LONG).show()
                                    } else {
                                        viewModel.createEncryptedBackup(
                                            passphrase = encryptionKey,
                                            backupEmail = cleanEmail,
                                            includeMediaMetadata = includeMediaDetails
                                        )
                                    }
                                },
                                enabled = !isBackingUp,
                                colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                                modifier = Modifier.weight(1f).testTag("btn_backup_now")
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Back Up")
                            }

                            OutlinedButton(
                                onClick = {
                                    if (encryptionKey.trim().length < 6) {
                                        Toast.makeText(context, "Enter your backup passphrase", Toast.LENGTH_SHORT).show()
                                    } else {
                                        viewModel.restoreEncryptedBackup(encryptionKey)
                                    }
                                },
                                enabled = !isBackingUp,
                                modifier = Modifier.weight(1f).testTag("btn_restore_now")
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restore")
                            }
                        }

                        if (vaultFile != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            FilledTonalButton(
                                onClick = {
                                    PdfExportUtil.shareFileViaFileProvider(
                                        context = context,
                                        file = vaultFile,
                                        mimeType = "application/octet-stream",
                                        chooserTitle = "Export Encrypted .rabtabak Vault",
                                        subject = "Rabta Encrypted Chat Backup (.rabtabak)",
                                        text = "Encrypted with PBKDF2 + AES-256-GCM. Passphrase required to restore."
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().testTag("btn_export_backup_file")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Export / Save .rabtabak to Drive or Files")
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                if (encryptionKey.trim().length < 6) {
                                    Toast.makeText(context, "Enter your backup passphrase first", Toast.LENGTH_SHORT).show()
                                } else {
                                    importVaultLauncher.launch(arrayOf("*/*"))
                                }
                            },
                            enabled = !isBackingUp,
                            modifier = Modifier.fillMaxWidth().testTag("btn_import_backup_file")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Import .rabtabak from Drive or Files")
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = RabtaGold.copy(alpha = 0.1f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = Color(0xFFB45309), modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("Passphrase-Protected Backup", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFFB45309))
                            Text(
                                "Your .rabtabak vault is sealed locally with PBKDF2-HMAC-SHA256 (310k rounds) + AES-256-GCM + SHA-256 integrity tag. Only your passphrase can restore it. Chats, contacts, group members, disappearing-message timers, settings and profile are included.",
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Include Media Details", fontSize = 14.sp)
                                Text(
                                    "Photo/video/voice/document type, duration and size. The actual media files are not in the backup yet, so they will not come back on a new phone.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = includeMediaDetails,
                                onCheckedChange = { includeMediaDetails = it },
                                modifier = Modifier.testTag("backup_include_media_details")
                            )
                        }
                    }
                }
            }
        }
        }
    }
}
