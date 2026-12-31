package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.communication.SimTelecomManager
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.model.CallDirection
import com.example.model.CallType
import com.example.model.SimSlotInfo
import com.example.model.SmsDeliveryState
import com.example.ui.RabtaViewModel
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedSimCallSmsBottomSheet(
    target: RabtaViewModel.SimSheetTarget,
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    val context = LocalContext.current
    val simDetection by viewModel.simDetection.collectAsState()
    val contacts by viewModel.repository.contacts.collectAsState()

    var mode by remember(target) { mutableStateOf(target.initialMode) }
    var editableName by remember(target) { mutableStateOf(target.contactName) }
    val phoneState = rememberTextFieldState(initialText = target.phoneNumber)
    LaunchedEffect(target) {
        if (phoneState.text.toString() != target.phoneNumber) {
            phoneState.setTextProgrammatically(target.phoneNumber)
        }
    }
    var smsText by remember(target) {
        mutableStateOf(target.initialSmsBody.ifBlank { "Assalam o Alaikum from Rabta!" })
    }
    var selectedSim by remember(simDetection.sims) {
        mutableStateOf(simDetection.sims.firstOrNull())
    }
    var deliveryState by remember { mutableStateOf(SmsDeliveryState.IDLE) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    var hasSmsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCallPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasSmsPermission = results[Manifest.permission.SEND_SMS] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        hasCallPermission = results[Manifest.permission.CALL_PHONE] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        viewModel.refreshSimDetection()
        statusBanner = if (hasSmsPermission || results[Manifest.permission.READ_PHONE_STATE] == true) {
            "SIM & telecom permissions updated."
        } else {
            "Permission declined — system dialer / SMS app fallback will be used."
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshSimDetection()
    }

    val accentColor = if (mode == RabtaViewModel.SimActionMode.CALL) RabtaSimBlue else RabtaSimAmber

    ModalBottomSheet(
        onDismissRequest = { viewModel.dismissUnifiedSimSheet() },
        modifier = Modifier.testTag("unified_sim_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sheet Title
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (mode == RabtaViewModel.SimActionMode.CALL) Icons.Default.PhoneInTalk else Icons.Default.Sms,
                        contentDescription = null,
                        tint = accentColor
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Dual-SIM Call & Direct SMS",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Choose Call or SMS and select SIM 1 or SIM 2",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { viewModel.dismissUnifiedSimSheet() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            target.fallbackReason?.let { reason ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = RabtaSimAmber.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sim_fallback_reason_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.WifiOff,
                            contentDescription = null,
                            tint = RabtaSimAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = reason,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // 1. Action Selector: SIM Call vs Direct SMS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = mode == RabtaViewModel.SimActionMode.CALL,
                    onClick = {
                        mode = RabtaViewModel.SimActionMode.CALL
                        statusBanner = null
                    },
                    leadingIcon = {
                        Icon(Icons.Default.PhoneInTalk, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    label = {
                        Text(RabtaStrings.get("sim_call", language), fontWeight = FontWeight.SemiBold)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_mode_sim_call")
                )
                FilterChip(
                    selected = mode == RabtaViewModel.SimActionMode.SMS,
                    onClick = {
                        mode = RabtaViewModel.SimActionMode.SMS
                        statusBanner = null
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    label = {
                        Text(RabtaStrings.get("direct_sms", language), fontWeight = FontWeight.SemiBold)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_mode_direct_sms")
                )
            }

            // 2. Quick Contact Picker
            if (contacts.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(contacts.size) { idx ->
                        val ct = contacts[idx]
                        FilterChip(
                            selected = phoneState.text.toString().replace(" ", "") == ct.phoneNumber.replace(" ", ""),
                            onClick = {
                                editableName = ct.name
                                phoneState.setTextProgrammatically(ct.phoneNumber)
                            },
                            label = { Text("${ct.countryFlag} ${ct.name}", fontSize = 11.sp) }
                        )
                    }
                }
            }

            // 3. Phone Number Input
            val recipientLabel = editableName.takeIf { it.isNotBlank() && it != "Select Contact or Number" }
            RabtaOutlinedNumberField(
                state = phoneState,
                allowSpaceAndDash = true,
                allowPlus = true,
                maxLength = 20,
                label = { Text(if (recipientLabel != null) "Phone ($recipientLabel)" else "Recipient Phone Number") },
                placeholder = { Text("+92 300 1234567") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("unified_sim_phone_input")
            )

            // 4. SMS Message Body + Quick Offline Urdu/English Templates (only when SMS mode selected)
            if (mode == RabtaViewModel.SimActionMode.SMS) {
                OutlinedTextField(
                    value = smsText,
                    onValueChange = { smsText = it },
                    label = { Text("Direct SMS Message (${smsText.length} chars)") },
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unified_sim_sms_input")
                )
                val quickTemplates = remember {
                    listOf(
                        "Internet off — reaching you via SMS",
                        "No data balance, please call back",
                        "السلام علیکم! نیٹ بند ہے، برائے مہربانی کال کریں",
                        "ضروری بات کرنی ہے، واپس رابطہ کریں"
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(quickTemplates.size) { idx ->
                        val tpl = quickTemplates[idx]
                        SuggestionChip(
                            onClick = { smsText = tpl },
                            label = { Text(tpl, fontSize = 11.sp, maxLines = 1) },
                            modifier = Modifier.testTag("quick_sms_template_$idx")
                        )
                    }
                }
            }

            // 5. SIM 1 / SIM 2 Selector
            Text(
                text = "Select SIM Card (SIM 1 / SIM 2)",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )

            if (!simDetection.hasPhoneStatePermission || (mode == RabtaViewModel.SimActionMode.SMS && !hasSmsPermission) || (mode == RabtaViewModel.SimActionMode.CALL && !hasCallPermission)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = when {
                                !simDetection.hasPhoneStatePermission ->
                                    "Allow Phone permission to detect active SIM 1 / SIM 2 carriers."
                                mode == RabtaViewModel.SimActionMode.CALL ->
                                    "Allow Call permission so Rabta places the SIM call directly, without opening the dialer."
                                else ->
                                    "Grant Direct SMS permission to send without leaving Rabta."
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_PHONE_STATE,
                                        Manifest.permission.CALL_PHONE,
                                        Manifest.permission.SEND_SMS
                                    )
                                )
                            },
                            modifier = Modifier.testTag("btn_grant_unified_sim_perm")
                        ) {
                            Text("Allow SIM & SMS Permissions", fontSize = 12.sp)
                        }
                    }
                }
            }

            if (simDetection.sims.isNotEmpty()) {
                simDetection.sims.forEach { sim ->
                    SimSlotSelectorCard(
                        sim = sim,
                        selected = selectedSim?.subscriptionId == sim.subscriptionId,
                        accentColor = accentColor,
                        onClick = { selectedSim = sim },
                        modifier = Modifier.testTag("sim_slot_${sim.slotIndex}")
                    )
                }
            } else {
                // Always display transparent SIM 1 / SIM 2 routing hint even when no physical SIM is detected (e.g. emulator)
                Text(
                    text = simDetection.statusNote + " System Telecom / SMS router will select active SIM.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            statusBanner?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = when (deliveryState) {
                        SmsDeliveryState.FAILED -> RabtaCallRed.copy(alpha = 0.12f)
                        SmsDeliveryState.SENT, SmsDeliveryState.DELIVERED -> RabtaGreenPrimary.copy(alpha = 0.12f)
                        else -> accentColor.copy(alpha = 0.10f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RabtaSimAmber.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = RabtaSimAmber, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = RabtaStrings.get("sim_carrier_notice", language),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            // 6. Primary Confirm Button
            val cleanPhone = phoneState.text.toString().trim()
            Button(
                onClick = {
                    if (cleanPhone.filter { it.isDigit() }.length < 5) {
                        statusBanner = "Please enter a valid recipient phone number."
                        return@Button
                    }
                    if (mode == RabtaViewModel.SimActionMode.CALL) {
                        val result = SimTelecomManager.initiateCellularCallDetailed(context, cleanPhone, selectedSim)
                        result.onSuccess { callResult ->
                            val msg = callResult.message
                            val resolvedCallName = editableName
                                .takeIf { it.isNotBlank() && it != "Select Contact or Number" }
                                ?: cleanPhone
                            if (callResult.startedDirectly) viewModel.repository.addCallRecord(
                                name = resolvedCallName,
                                phone = cleanPhone,
                                type = CallType.SIM_CALL,
                                direction = CallDirection.OUTGOING,
                                simSlotUsed = selectedSim?.slotIndex
                            )
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            viewModel.dismissUnifiedSimSheet()
                        }.onFailure { err ->
                            statusBanner = err.message ?: "Cellular call unavailable on this device."
                        }
                    } else {
                        if (smsText.isBlank()) {
                            deliveryState = SmsDeliveryState.FAILED
                            statusBanner = "Enter SMS message text before sending."
                        } else {
                            val resolvedSmsName = editableName
                                .takeIf { it.isNotBlank() && it != "Select Contact or Number" }
                                ?: cleanPhone
                            SimTelecomManager.sendDirectSms(
                                context = context,
                                phoneNumber = cleanPhone,
                                messageBody = smsText,
                                selectedSim = selectedSim
                            ) { state, message ->
                                deliveryState = state
                                statusBanner = "${state.name}: $message"
                                if (state == SmsDeliveryState.SENT ||
                                    state == SmsDeliveryState.FALLBACK_COMPOSER
                                ) {
                                    viewModel.repository.logDirectCarrierSms(
                                        contactName = resolvedSmsName,
                                        phone = cleanPhone,
                                        body = smsText,
                                        simSlot = selectedSim?.slotIndex
                                    )
                                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("btn_unified_sim_submit")
            ) {
                Icon(
                    imageVector = if (mode == RabtaViewModel.SimActionMode.CALL) Icons.Default.PhoneInTalk else Icons.Default.Sms,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                val simLabel = selectedSim?.let { "SIM ${it.slotIndex + 1}" } ?: "Active SIM"
                Text(
                    text = if (mode == RabtaViewModel.SimActionMode.CALL) {
                        "Place Call via $simLabel"
                    } else if (hasSmsPermission) {
                        "Send Direct SMS via $simLabel"
                    } else {
                        "Open SMS App ($simLabel)"
                    },
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun SimSlotSelectorCard(
    sim: SimSlotInfo,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accentColor.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accentColor else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.SimCard,
                contentDescription = sim.label,
                tint = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "SIM ${sim.slotIndex + 1} — ${sim.carrierName}",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                if (sim.numberHint.isNotBlank()) {
                    Text(
                        text = sim.numberHint,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            RadioButton(selected = selected, onClick = null)
        }
    }
}
