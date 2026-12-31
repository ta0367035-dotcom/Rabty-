package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import com.example.data.preferences.VisibilityScope
import com.example.firebase.findActivity
import com.example.security.PinHasher
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.components.RabtaOutlinedNumberField
import com.example.ui.theme.*
import com.example.util.RabtaNotificationHelper
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSecurityScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val prefs by viewModel.repository.userPreferences.collectAsState()
    val currentUser by viewModel.repository.currentUser.collectAsState()

    var showPinDialog by remember { mutableStateOf(false) }
    // "set" = set/change PIN, "disablePin", "disableAppLock" (current PIN required)
    var pinDialogMode by remember { mutableStateOf("set") }
    var enableAppLockAfterPin by remember { mutableStateOf(false) }
    var showChangePhoneDialog by remember { mutableStateOf(false) }
    var showAccountInfoDialog by remember { mutableStateOf(false) }
    var accountInfoSummary by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val fingerprint = remember { viewModel.repository.getDeviceKeyFingerprint() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Account & Security") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateTo(Screen.MAIN) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Rabta Identity Key", fingerprint))
                        Toast.makeText(context, "Fingerprint copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = RabtaGreenPrimary.copy(alpha = 0.08f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Identity Key Fingerprint (Tap to Copy)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = RabtaGreenPrimary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(fingerprint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Security Notifications", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text("On this phone, when your PIN or App Lock changes", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = prefs.securityNotificationsEnabled,
                                onCheckedChange = { viewModel.repository.setSecurityNotifications(it) },
                                modifier = Modifier.testTag("switch_security_notifications")
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                enableAppLockAfterPin = false
                                pinDialogMode = "set"
                                showPinDialog = true
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Rabta PIN", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text(
                                    if (prefs.twoStepEnabled) {
                                        "Enabled - locks this app on this phone (login is still by SMS code)"
                                    } else {
                                        "Disabled - tap to set a 6-digit PIN for App Lock"
                                    },
                                    fontSize = 12.sp,
                                    color = if (prefs.twoStepEnabled) RabtaGreenPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("App Lock (Require PIN)", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text(
                                    if (prefs.appLockEnabled && prefs.twoStepEnabled) {
                                        "Active - PIN required when you return to Rabta"
                                    } else {
                                        "Ask for your PIN when you return to Rabta"
                                    },
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = prefs.appLockEnabled && prefs.twoStepEnabled,
                                onCheckedChange = { enabled ->
                                    when {
                                        enabled && !prefs.twoStepEnabled -> {
                                            enableAppLockAfterPin = true
                                            pinDialogMode = "set"
                                            showPinDialog = true
                                            Toast.makeText(context, "Set your 6-digit PIN first", Toast.LENGTH_SHORT).show()
                                        }
                                        !enabled && prefs.twoStepEnabled -> {
                                            // Turning App Lock off needs the current PIN.
                                            pinDialogMode = "disableAppLock"
                                            showPinDialog = true
                                        }
                                        else -> viewModel.repository.setAppLockEnabled(enabled)
                                    }
                                },
                                modifier = Modifier.testTag("switch_app_lock")
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { showChangePhoneDialog = true }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Change Phone Number", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text("Current: ${currentUser.phoneNumber} - new number is verified by SMS code", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    accountInfoSummary = viewModel.repository.exportAccountInfoSummary()
                                    showAccountInfoDialog = true
                                }
                                .padding(vertical = 6.dp)
                                .testTag("btn_request_account_info"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Request Account Info", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text("View & copy verified profile, terms & security report", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Outlined.Description, contentDescription = null, tint = RabtaGreenPrimary)
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RabtaCallRed),
                    modifier = Modifier.fillMaxWidth().testTag("btn_delete_account_trigger")
                ) {
                    Icon(Icons.Outlined.DeleteForever, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete My Account & Wipe Keys")
                }
            }
        }
        }
    }

    if (showPinDialog) {
        val currentPinState = rememberTextFieldState("")
        val newPinState = rememberTextFieldState("")
        val confirmPinState = rememberTextFieldState("")
        var pinError by remember { mutableStateOf<String?>(null) }
        val isSetMode = pinDialogMode == "set"
        fun closePinDialog() {
            enableAppLockAfterPin = false
            pinDialogMode = "set"
            showPinDialog = false
        }
        fun verifyCurrentPin(): Boolean {
            return when (val result =
                viewModel.repository.verifyTwoStepPinDetailed(currentPinState.text.toString())) {
                is com.example.data.RabtaRepository.PinVerifyResult.Success -> true
                is com.example.data.RabtaRepository.PinVerifyResult.Wrong -> {
                    pinError = "Current PIN is wrong. " +
                        "${result.attemptsLeftBeforeLockout} tries left before a wait."
                    false
                }
                is com.example.data.RabtaRepository.PinVerifyResult.LockedOut -> {
                    pinError = "Too many wrong PINs. Wait ${result.remainingSeconds} seconds."
                    false
                }
                is com.example.data.RabtaRepository.PinVerifyResult.NotSet -> true
            }
        }
        AlertDialog(
            onDismissRequest = { closePinDialog() },
            title = {
                Text(
                    when (pinDialogMode) {
                        "disablePin" -> "Turn Off PIN"
                        "disableAppLock" -> "Turn Off App Lock"
                        else -> if (prefs.twoStepEnabled) "Change PIN" else "Set PIN"
                    },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when (pinDialogMode) {
                            "disablePin" -> "Enter your current PIN to turn PIN protection off."
                            "disableAppLock" -> "Enter your current PIN to turn App Lock off."
                            else -> "This PIN locks Rabta on this phone. Login is still by SMS code. " +
                                "If you forget the PIN, it cannot be recovered - you would need to " +
                                "clear the app data and sign in again."
                        },
                        fontSize = 13.sp
                    )
                    if (prefs.twoStepEnabled) {
                        RabtaOutlinedNumberField(
                            state = currentPinState,
                            allowSpaceAndDash = false,
                            allowPlus = false,
                            maxLength = 6,
                            maskDigits = true,
                            label = { Text("Current PIN") },
                            modifier = Modifier.fillMaxWidth().testTag("current_pin_input")
                        )
                    }
                    if (isSetMode) {
                        RabtaOutlinedNumberField(
                            state = newPinState,
                            allowSpaceAndDash = false,
                            allowPlus = false,
                            maxLength = 6,
                            maskDigits = true,
                            label = { Text("New 6-digit PIN") },
                            modifier = Modifier.fillMaxWidth().testTag("two_step_pin_input")
                        )
                        RabtaOutlinedNumberField(
                            state = confirmPinState,
                            allowSpaceAndDash = false,
                            allowPlus = false,
                            maxLength = 6,
                            maskDigits = true,
                            label = { Text("Enter new PIN again") },
                            modifier = Modifier.fillMaxWidth().testTag("confirm_pin_input")
                        )
                    }
                    pinError?.let {
                        Text(it, fontSize = 12.sp, color = RabtaCallRed)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (pinDialogMode) {
                            "disablePin" -> {
                                if (verifyCurrentPin()) {
                                    viewModel.repository.setTwoStepPin(false, "")
                                    Toast.makeText(context, "PIN turned off", Toast.LENGTH_SHORT).show()
                                    closePinDialog()
                                }
                            }
                            "disableAppLock" -> {
                                if (verifyCurrentPin()) {
                                    viewModel.repository.setAppLockEnabled(false)
                                    Toast.makeText(context, "App Lock turned off", Toast.LENGTH_SHORT).show()
                                    closePinDialog()
                                }
                            }
                            else -> {
                                val newPin = newPinState.text.toString()
                                val confirmPin = confirmPinState.text.toString()
                                when {
                                    prefs.twoStepEnabled && !verifyCurrentPin() -> Unit
                                    newPin.length != 6 ->
                                        pinError = "PIN must be exactly 6 digits."
                                    PinHasher.isWeakPin(newPin) ->
                                        pinError = "This PIN is too easy to guess. Choose a different PIN."
                                    newPin != confirmPin ->
                                        pinError = "The two new PINs do not match. Enter them again."
                                    prefs.twoStepEnabled &&
                                        newPin == currentPinState.text.toString() ->
                                        pinError = "New PIN must be different from the current PIN."
                                    else -> {
                                        viewModel.repository.setTwoStepPin(true, newPin)
                                        if (enableAppLockAfterPin) {
                                            viewModel.repository.setAppLockEnabled(true)
                                        }
                                        Toast.makeText(
                                            context,
                                            if (prefs.twoStepEnabled) "PIN changed" else "PIN turned on",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        closePinDialog()
                                    }
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary)
                ) {
                    Text(
                        when (pinDialogMode) {
                            "disablePin" -> "Turn Off PIN"
                            "disableAppLock" -> "Turn Off App Lock"
                            else -> if (prefs.twoStepEnabled) "Change PIN" else "Turn On PIN"
                        }
                    )
                }
            },
            dismissButton = {
                Row {
                    if (prefs.twoStepEnabled && isSetMode) {
                        TextButton(onClick = {
                            pinError = null
                            pinDialogMode = "disablePin"
                        }) { Text("Turn Off PIN", color = RabtaCallRed) }
                    }
                    TextButton(onClick = { closePinDialog() }) { Text("Cancel") }
                }
            }
        )
    }

    if (showChangePhoneDialog) {
        val newPhoneState = rememberTextFieldState("")
        val otpState = rememberTextFieldState("")
        var codeSent by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var phoneError by remember { mutableStateOf<String?>(null) }
        var phoneInfo by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!busy) showChangePhoneDialog = false },
            title = { Text("Change Phone Number", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Your account and chats stay the same. The new number must " +
                            "receive an SMS code - typing a number alone changes nothing.",
                        fontSize = 13.sp
                    )
                    Text(
                        "Current: ${currentUser.phoneNumber}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    RabtaOutlinedNumberField(
                        state = newPhoneState,
                        allowSpaceAndDash = true,
                        allowPlus = true,
                        maxLength = 20,
                        label = { Text("New number with country code") },
                        modifier = Modifier.fillMaxWidth().testTag("change_phone_input")
                    )
                    if (codeSent) {
                        RabtaOutlinedNumberField(
                            state = otpState,
                            allowSpaceAndDash = false,
                            allowPlus = false,
                            maxLength = 6,
                            maskDigits = true,
                            label = { Text("6-digit SMS code") },
                            modifier = Modifier.fillMaxWidth().testTag("change_phone_otp_input")
                        )
                    }
                    phoneInfo?.let {
                        Text(it, fontSize = 12.sp, color = RabtaGreenPrimary)
                    }
                    phoneError?.let { err ->
                        Text(err, fontSize = 12.sp, color = RabtaCallRed)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        phoneError = null
                        if (!codeSent) {
                            viewModel.startChangePhoneNumber(
                                activity = context.findActivity(),
                                rawNewNumber = newPhoneState.text.toString()
                            ) { ok, message ->
                                busy = false
                                if (ok) {
                                    codeSent = true
                                    phoneInfo = message
                                } else {
                                    phoneError = message
                                }
                            }
                        } else {
                            viewModel.verifyChangePhoneNumberOtp(
                                smsCode = otpState.text.toString()
                            ) { ok, message ->
                                busy = false
                                if (ok) {
                                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                    showChangePhoneDialog = false
                                } else {
                                    phoneError = message
                                    if (message.contains("Request a new SMS code")) {
                                        codeSent = false
                                    }
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary)
                ) { Text(if (codeSent) "Verify & Change" else "Send SMS Code") }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { showChangePhoneDialog = false }
                ) { Text("Cancel") }
            }
        )
    }

    if (showAccountInfoDialog) {
        AlertDialog(
            onDismissRequest = { showAccountInfoDialog = false },
            title = { Text("Rabta Account Report", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(accountInfoSummary, fontSize = 12.sp, lineHeight = 18.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Rabta Account Info", accountInfoSummary))
                        Toast.makeText(context, "Account report copied to clipboard", Toast.LENGTH_SHORT).show()
                        showAccountInfoDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    modifier = Modifier.testTag("btn_copy_account_info")
                ) { Text("Copy Report") }
            },
            dismissButton = {
                TextButton(onClick = { showAccountInfoDialog = false }) { Text("Close") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Account?", fontWeight = FontWeight.Bold, color = RabtaCallRed) },
            text = {
                Text(
                    "This permanently deletes your cloud profile and directory entry, your sent cloud messages and chat threads, your cloud statuses, your published key, pending notifications and your login account, plus everything on this phone: chats, contacts, PIN, keys and local backup. Messages other people sent you may remain in their chats. This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteUserAccount(credentialManager) { feedback ->
                            Toast.makeText(context, feedback, Toast.LENGTH_LONG).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaCallRed),
                    modifier = Modifier.testTag("btn_confirm_delete_account")
                ) { Text("Confirm Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PrivacySettingsScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }
    val prefs by viewModel.repository.userPreferences.collectAsState()
    val contacts by viewModel.repository.contacts.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy & Disappearing Messages") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateTo(Screen.MAIN) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Read Receipts", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text("Show blue checkmarks when messages are read", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = prefs.readReceiptsEnabled,
                                onCheckedChange = { viewModel.repository.setReadReceipts(it) },
                                modifier = Modifier.testTag("switch_read_receipts")
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Text("Profile Photo Visibility: ${prefs.profilePhotoVisibility.label}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            VisibilityScope.values().forEach { scope ->
                                FilterChip(
                                    selected = prefs.profilePhotoVisibility == scope,
                                    onClick = { viewModel.repository.setProfilePhotoVisibility(scope) },
                                    label = { Text(scope.label, fontSize = 11.sp) }
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Text("Disappearing Messages for New Chats", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "Applies to chats and groups you start from now. Existing chats keep their own timer.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val timers = listOf(0L to "Off", 86400L to "24 Hours", 604800L to "7 Days")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            timers.forEach { (sec, label) ->
                                FilterChip(
                                    selected = prefs.disappearingDefaultSeconds == sec,
                                    onClick = { viewModel.repository.setDisappearingDefault(sec) },
                                    label = { Text(label, fontSize = 11.sp) }
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Text("Status Updates Privacy: ${prefs.statusPrivacyScope.label}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            VisibilityScope.values().forEach { scope ->
                                FilterChip(
                                    selected = prefs.statusPrivacyScope == scope,
                                    onClick = { viewModel.repository.setStatusPrivacyScope(scope) },
                                    label = { Text(scope.label, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column {
                    Text("Blocked Contacts", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = RabtaGreenPrimary)
                    Text(
                        "Blocked people cannot message you here: their messages and notifications are stopped on this phone. They are not told.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(contacts, key = { it.id }) { contact ->
                Card(shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(contact.countryFlag, fontSize = 20.sp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(contact.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(contact.phoneNumber, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(
                            onClick = { viewModel.repository.toggleBlockedContact(contact.id, !contact.isBlocked) },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (contact.isBlocked) RabtaGreenPrimary else RabtaCallRed
                            )
                        ) {
                            Text(if (contact.isBlocked) "Unblock" else "Block", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StorageSettingsScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }
    val context = LocalContext.current
    val prefs by viewModel.repository.userPreferences.collectAsState()
    val contacts by viewModel.repository.contacts.collectAsState()
    val isSyncingContacts by viewModel.isSyncingContacts.collectAsState()
    var cacheBytes by remember {
        mutableStateOf(calculateFolderSize(context.cacheDir))
    }
    val dbBytes = remember {
        val base = context.getDatabasePath("rabta_secure_db")
        listOf(base, File(base.path + "-wal"), File(base.path + "-shm")).sumOf {
            if (it.exists()) it.length() else 0L
        }
    }
    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.syncPhoneContactsNow()
            Toast.makeText(context, "Contact sync scheduled & running", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Contacts permission is needed to find Rabta friends", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chats & Storage") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateTo(Screen.MAIN) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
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
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxHeight()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto Offline SIM / SMS Fallback", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Automatically switch to Simple SIM Call or Direct SMS when offline", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = prefs.autoSimFallbackEnabled,
                            onCheckedChange = { viewModel.repository.setAutoSimFallback(it) },
                            modifier = Modifier.testTag("switch_auto_sim_fallback")
                        )
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enter Key Sends Message", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Press keyboard Send/Enter action to deliver chat messages", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = prefs.enterIsSend,
                            onCheckedChange = { viewModel.repository.setEnterIsSend(it) },
                            modifier = Modifier.testTag("switch_enter_is_send")
                        )
                    }
                    HorizontalDivider()
                    Text("Chat Font Size: ${prefs.chatFontScale}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Small", "Medium", "Large").forEach { sizeLabel ->
                            FilterChip(
                                selected = prefs.chatFontScale == sizeLabel,
                                onClick = { viewModel.repository.setChatFontScale(sizeLabel) },
                                label = { Text(sizeLabel, fontSize = 12.sp) },
                                modifier = Modifier.testTag("chip_font_$sizeLabel")
                            )
                        }
                    }
                    HorizontalDivider()
                    Text("Local Database Size: ${maxOf(1L, dbBytes / 1024L)} KB", fontSize = 14.sp)
                    Text(
                        "Chats on this phone are in a plain local database (not encrypted), protected by Android app storage and your phone lock/PIN.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Temporary App & PDF Cache: ${cacheBytes / 1024L} KB", fontSize = 14.sp)
                    Button(
                        onClick = {
                            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            cacheBytes = calculateFolderSize(context.cacheDir)
                            Toast.makeText(context, "Temporary cache cleared", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Cache Storage")
                    }
                }
            }

            Card(shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Background Contacts Sync (WorkManager)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RabtaGreenPrimary)
                    Text(prefs.lastContactSyncSummary, fontSize = 13.sp)
                    Text(
                        text = "Room Cached Contacts: ${contacts.size} total • ${contacts.count { it.isRegisteredOnRabta }} on Rabta • Auto-sync every 6h",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        enabled = !isSyncingContacts,
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.READ_CONTACTS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                viewModel.syncPhoneContactsNow()
                                Toast.makeText(context, "Syncing phone contacts...", Toast.LENGTH_SHORT).show()
                            } else {
                                contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                        modifier = Modifier.fillMaxWidth().testTag("btn_settings_sync_contacts")
                    ) {
                        if (isSyncingContacts) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Syncing Contacts...")
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sync Phone Contacts Now")
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = { viewModel.navigateTo(Screen.BACKUP_RESTORE) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.CloudUpload, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Encrypted Chat Backup")
            }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkedDevicesScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Linked Devices") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateTo(Screen.MAIN) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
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
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxHeight()
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.PhoneAndroid,
                                contentDescription = null,
                                tint = RabtaGreenPrimary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                "This phone only",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                        Text(
                            "Linking other devices (computer, tablet or a second phone) " +
                                "is coming soon - it is not available yet, and no device " +
                                "is linked to your account right now. Your chats work " +
                                "only on this phone.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }
    val context = LocalContext.current
    val prefs by viewModel.repository.userPreferences.collectAsState()
    var hasNotifPerm by remember {
        mutableStateOf(RabtaNotificationHelper.hasNotificationPermission(context))
    }

    LaunchedEffect(Unit) {
        RabtaNotificationHelper.ensureChannels(context)
        hasNotifPerm = RabtaNotificationHelper.hasNotificationPermission(context)
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted || RabtaNotificationHelper.hasNotificationPermission(context)
        val statusText = if (hasNotifPerm) {
            "Notification permission granted & Android channels registered."
        } else {
            "Notifications permission denied. Enable in Android System Settings."
        }
        Toast.makeText(context, statusText, Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notifications") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateTo(Screen.MAIN) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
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
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxHeight()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (hasNotifPerm) RabtaGreenPrimary.copy(alpha = 0.08f) else RabtaGold.copy(alpha = 0.14f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (hasNotifPerm) "Android Notification Channels Active" else "Notification Permission Required",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = if (hasNotifPerm) RabtaGreenPrimary else Color(0xFFB45309)
                    )
                    Text(
                        text = "Registered channels: Direct Messages, Group Chats, Calls & Security Alerts.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Button(
                                onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                                modifier = Modifier.testTag("btn_grant_notif_permission")
                            ) {
                                Text("Allow Notifications", fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val res = RabtaNotificationHelper.postTestNotification(context, prefs)
                                res.onSuccess { msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    if (err is SecurityException && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        Toast.makeText(context, err.message ?: "Notification error", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.testTag("btn_test_notification")
                        ) {
                            Text("Send Test Notification", fontSize = 12.sp)
                        }
                    }
                }
            }

            Card(shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    NotificationToggleRow("Direct Messages", prefs.notifyMessages) {
                        viewModel.repository.updateNotificationSettings(it, prefs.notifyGroups, prefs.notifyCalls, prefs.notifySecurityAlerts)
                    }
                    HorizontalDivider()
                    NotificationToggleRow("Group Conversations", prefs.notifyGroups) {
                        viewModel.repository.updateNotificationSettings(prefs.notifyMessages, it, prefs.notifyCalls, prefs.notifySecurityAlerts)
                    }
                    HorizontalDivider()
                    NotificationToggleRow("Call Alerts", prefs.notifyCalls) {
                        viewModel.repository.updateNotificationSettings(prefs.notifyMessages, prefs.notifyGroups, it, prefs.notifySecurityAlerts)
                    }
                    HorizontalDivider()
                    NotificationToggleRow("Security Alerts", prefs.notifySecurityAlerts) {
                        viewModel.repository.updateNotificationSettings(prefs.notifyMessages, prefs.notifyGroups, prefs.notifyCalls, it)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun NotificationToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun calculateFolderSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.listFiles()?.forEach { f ->
        total += if (f.isDirectory) calculateFolderSize(f) else f.length()
    }
    return total
}
