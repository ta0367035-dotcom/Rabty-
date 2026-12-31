package com.example.ui.screens

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.CallType
import com.example.ui.RabtaViewModel
import com.example.ui.components.RabtaOutlinedNumberField
import com.example.ui.components.setTextProgrammatically
import com.example.util.DeviceCallEntry
import com.example.util.DeviceCallLog
import com.example.ui.theme.*

@Composable
fun CallsScreen(
    viewModel: RabtaViewModel,
    language: AppLanguage
) {
    val context = LocalContext.current
    val calls by viewModel.repository.calls.collectAsState()
    val contacts by viewModel.repository.contacts.collectAsState()
    val isOnline by viewModel.isNetworkOnline.collectAsState()
    var showNewCallDialog by remember { mutableStateOf(false) }
    var showMissedOnly by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    // Real incoming/missed calls and real talk duration only exist in the
    // phone's own call log. Without READ_CALL_LOG we say so plainly
    // instead of inventing entries.
    var callLogPermission by remember {
        mutableStateOf(DeviceCallLog.hasPermission(context))
    }
    var deviceCalls by remember { mutableStateOf<List<DeviceCallEntry>>(emptyList()) }
    fun reloadDeviceCalls() {
        callLogPermission = DeviceCallLog.hasPermission(context)
        deviceCalls = if (callLogPermission) DeviceCallLog.readRecent(context) else emptyList()
    }
    LaunchedEffect(Unit) { reloadDeviceCalls() }
    val callLogPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            reloadDeviceCalls()
        } else {
            Toast.makeText(
                context,
                "Call-log permission is needed to show incoming/missed calls and real duration",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val filteredCalls = remember(calls, showMissedOnly) {
        if (showMissedOnly) calls.filter { it.direction == CallDirection.MISSED } else calls
    }
    val filteredDeviceCalls = remember(deviceCalls, showMissedOnly) {
        if (showMissedOnly) {
            deviceCalls.filter { it.direction == CallDirection.MISSED }
        } else deviceCalls
    }
    val missedCount = deviceCalls.count { it.direction == CallDirection.MISSED } +
        calls.count { it.direction == CallDirection.MISSED }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Internet calls are not built yet: say so plainly, no fake call link.
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = RabtaGreenPrimary.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth().testTag("card_internet_call_coming_soon")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(CircleShape).background(RabtaGreenPrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, tint = Color.White)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Internet Call — Coming Soon", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RabtaGreenPrimary)
                            Text(
                                "انٹرنیٹ کال جلد آ رہی ہے۔ ابھی سم کال اور Direct SMS استعمال کریں۔ Internet voice/video calls are not available yet — please use SIM Call or Direct SMS below.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Dual-SIM Calling & Direct SMS Action Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = RabtaSimBlue.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(RabtaSimBlue),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.SimCard, contentDescription = null, tint = Color.White)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Dual-SIM Calling & Direct SMS", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = RabtaSimBlue)
                                Text(
                                    text = if (!isOnline) {
                                        "Offline mode active — use SIM 1 / SIM 2 Call or Direct SMS without internet."
                                    } else {
                                        "Choose SIM 1 or SIM 2 for cellular calls and offline carrier SMS."
                                    },
                                    fontSize = 12.sp,
                                    color = if (!isOnline) RabtaSimAmber else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { viewModel.promptSimCall("Select Contact or Number", "") },
                                colors = ButtonDefaults.buttonColors(containerColor = RabtaSimBlue),
                                modifier = Modifier.weight(1f).testTag("btn_calls_sim_call")
                            ) {
                                Icon(Icons.Default.PhoneInTalk, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(RabtaStrings.get("sim_call", language), fontSize = 13.sp)
                            }
                            Button(
                                onClick = { viewModel.promptSimSms("Select Contact or Number", "") },
                                colors = ButtonDefaults.buttonColors(containerColor = RabtaSimAmber),
                                modifier = Modifier.weight(1f).testTag("btn_calls_direct_sms")
                            ) {
                                Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(RabtaStrings.get("direct_sms", language), fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = RabtaStrings.get("call_history", language),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (calls.isNotEmpty()) {
                        TextButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag("btn_clear_call_log")
                        ) {
                            Text(RabtaStrings.get("clear", language), fontSize = 12.sp, color = RabtaCallRed)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showMissedOnly,
                        onClick = { showMissedOnly = false },
                        label = { Text("${RabtaStrings.get("all", language)} (${calls.size + deviceCalls.size})", fontSize = 12.sp) },
                        modifier = Modifier.testTag("chip_calls_all")
                    )
                    FilterChip(
                        selected = showMissedOnly,
                        onClick = { showMissedOnly = true },
                        label = { Text("${RabtaStrings.get("missed", language)} ($missedCount)", fontSize = 12.sp) },
                        modifier = Modifier.testTag("chip_calls_missed")
                    )
                }
            }

            if (!callLogPermission) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = RabtaSimAmber.copy(alpha = 0.10f)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("card_call_log_permission")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "Incoming & missed calls need permission",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                "Rabta can only show real incoming/missed SIM calls and " +
                                    "real call duration from your phone's call log. " +
                                    "Allow call-log permission to see them here.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    callLogPermLauncher.launch(Manifest.permission.READ_CALL_LOG)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                                modifier = Modifier.testTag("btn_allow_call_log")
                            ) { Text("Allow Call Log") }
                        }
                    }
                }
            }

            if (filteredDeviceCalls.isNotEmpty()) {
                item {
                    Text(
                        text = "Phone call log (SIM)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(filteredDeviceCalls, key = { "device_${it.id}" }) { entry ->
                    DeviceCallRow(
                        entry = entry,
                        onSimCall = { viewModel.promptSimCall(entry.name, entry.number) },
                        onDirectSms = { viewModel.promptSimSms(entry.name, entry.number) },
                        onInternetCall = {
                            viewModel.startCall(entry.name, entry.number, CallType.AUDIO)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }

            if (filteredCalls.isNotEmpty()) {
                item {
                    Text(
                        text = "SIM calls started from Rabta",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(filteredCalls, key = { it.id }) { call ->
                    CallRecordRow(
                        call = call,
                        onAudioCall = { viewModel.startCall(call.contactName, call.contactPhone, CallType.AUDIO) },
                        onVideoCall = { viewModel.startCall(call.contactName, call.contactPhone, CallType.VIDEO) },
                        onSimCall = { viewModel.promptSimCall(call.contactName, call.contactPhone) },
                        onDirectSms = { viewModel.promptSimSms(call.contactName, call.contactPhone) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }

            if (filteredCalls.isEmpty() && filteredDeviceCalls.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                showMissedOnly && callLogPermission -> "No missed calls"
                                showMissedOnly ->
                                    "Allow call-log permission above to see missed calls"
                                else -> "No recent calls yet"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showNewCallDialog = true },
            containerColor = RabtaGreenPrimary,
            contentColor = Color.White,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("fab_new_call")
        ) {
            Icon(Icons.Default.Call, contentDescription = "New Call")
        }
    }

    if (showNewCallDialog) {
        val dialPhoneState = rememberTextFieldState("")
        val dialPhone = dialPhoneState.text.toString()
        var contactName by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showNewCallDialog = false },
            title = { Text("Start a Call or SMS", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (contacts.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(contacts.size) { idx ->
                                val ct = contacts[idx]
                                FilterChip(
                                    selected = dialPhone.replace(" ", "") == ct.phoneNumber.replace(" ", ""),
                                    onClick = {
                                        contactName = ct.name
                                        dialPhoneState.setTextProgrammatically(ct.phoneNumber)
                                    },
                                    label = { Text("${ct.countryFlag} ${ct.name}", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = contactName,
                        onValueChange = { contactName = it },
                        label = { Text("Contact Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    RabtaOutlinedNumberField(
                        state = dialPhoneState,
                        allowSpaceAndDash = true,
                        allowPlus = true,
                        maxLength = 20,
                        label = { Text("Phone Number (+92 ...)") },
                        modifier = Modifier.fillMaxWidth().testTag("new_call_phone_input")
                    )
                }
            },
            confirmButton = {
                val hasValidNumber = dialPhone.filter { it.isDigit() }.length >= 5
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            if (!hasValidNumber) {
                                Toast.makeText(context, "Enter a valid phone number or select a contact", Toast.LENGTH_SHORT).show()
                            } else {
                                showNewCallDialog = false
                                viewModel.startCall(contactName.ifBlank { dialPhone }, dialPhone.trim(), CallType.AUDIO)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary)
                    ) { Text("Internet") }
                    Button(
                        onClick = {
                            if (!hasValidNumber) {
                                Toast.makeText(context, "Enter a valid phone number or select a contact", Toast.LENGTH_SHORT).show()
                            } else {
                                showNewCallDialog = false
                                viewModel.promptSimCall(contactName.ifBlank { dialPhone }, dialPhone.trim())
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RabtaSimBlue)
                    ) { Text("SIM") }
                    Button(
                        onClick = {
                            if (!hasValidNumber) {
                                Toast.makeText(context, "Enter a valid phone number or select a contact", Toast.LENGTH_SHORT).show()
                            } else {
                                showNewCallDialog = false
                                viewModel.promptSimSms(contactName.ifBlank { dialPhone }, dialPhone.trim())
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RabtaSimAmber)
                    ) { Text("SMS") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewCallDialog = false }) { Text(RabtaStrings.get("cancel", language)) }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Call Log?", fontWeight = FontWeight.Bold) },
            text = { Text("Remove the SIM calls started from Rabta from this list? Your phone call log is not deleted.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.repository.clearCallHistory()
                        showClearConfirm = false
                        Toast.makeText(context, "Call log cleared", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaCallRed)
                ) { Text("Clear All") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text(RabtaStrings.get("cancel", language)) }
            }
        )
    }
}

@Composable
fun CallRecordRow(
    call: CallRecord,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onSimCall: () -> Unit,
    onDirectSms: () -> Unit = {}
) {
    val primaryAction = when (call.type) {
        CallType.VIDEO -> onVideoCall
        CallType.SIM_CALL -> onSimCall
        else -> onAudioCall
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = primaryAction)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(if (call.type == CallType.SIM_CALL) RabtaSimBlue else RabtaGreenSecondary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when (call.type) {
                    CallType.VIDEO -> Icons.Default.Videocam
                    CallType.SIM_CALL -> Icons.Default.PhoneInTalk
                    else -> Icons.Default.Call
                },
                contentDescription = null,
                tint = Color.White
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(text = call.contactName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (call.contactPhone.isNotBlank()) {
                Text(text = call.contactPhone, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (call.direction) {
                        CallDirection.INCOMING -> Icons.Default.CallReceived
                        CallDirection.OUTGOING -> Icons.Default.CallMade
                        CallDirection.MISSED -> Icons.Default.CallMissed
                    },
                    contentDescription = null,
                    tint = if (call.direction == CallDirection.MISSED) RabtaCallRed else RabtaGreenSecondary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                val simTag = call.simSlotUsed?.let { "SIM ${it + 1}" } ?: if (call.type == CallType.SIM_CALL) "SIM" else "Internet call"
                // Real start time is encoded in the record id
                // (call_<epochMillis>); the stored label used to stay
                // "Just now" forever and duration was always a fake 45s,
                // so neither is shown. Talk duration for a SIM call is
                // only in the phone call log above.
                val startedEpoch = call.id.removePrefix("call_").toLongOrNull() ?: 0L
                val timeLabel = if (startedEpoch > 0L) {
                    DeviceCallLog.formatCallTime(startedEpoch)
                } else {
                    call.timestamp
                }
                Text(
                    text = "$timeLabel • $simTag • duration in phone call log",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDirectSms) {
                Icon(Icons.Default.Sms, contentDescription = "Direct SMS", tint = RabtaSimAmber)
            }
            if (call.type == CallType.SIM_CALL) {
                IconButton(onClick = onSimCall) {
                    Icon(Icons.Default.PhoneInTalk, contentDescription = "SIM Dial", tint = RabtaSimBlue)
                }
            } else if (call.type == CallType.VIDEO) {
                IconButton(onClick = onVideoCall) {
                    Icon(Icons.Default.Videocam, contentDescription = "Internet video call (coming soon)", tint = RabtaGreenPrimary)
                }
            } else {
                IconButton(onClick = onAudioCall) {
                    Icon(Icons.Default.Call, contentDescription = "Internet voice call (coming soon)", tint = RabtaGreenPrimary)
                }
            }
        }
    }
}

@Composable
fun DeviceCallRow(
    entry: DeviceCallEntry,
    onSimCall: () -> Unit,
    onDirectSms: () -> Unit,
    onInternetCall: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSimCall)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(
                    if (entry.direction == CallDirection.MISSED) {
                        RabtaCallRed.copy(alpha = 0.85f)
                    } else RabtaSimBlue
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when (entry.direction) {
                    CallDirection.INCOMING -> Icons.Default.CallReceived
                    CallDirection.OUTGOING -> Icons.Default.CallMade
                    CallDirection.MISSED -> Icons.Default.CallMissed
                },
                contentDescription = entry.typeLabel,
                tint = Color.White
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(text = entry.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (entry.number.isNotBlank() && entry.number != entry.name) {
                Text(
                    text = entry.number,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${entry.typeLabel} • ${DeviceCallLog.formatCallTime(entry.dateEpoch)} • " +
                    DeviceCallLog.formatDuration(entry.durationSeconds, entry.direction),
                fontSize = 12.sp,
                color = if (entry.direction == CallDirection.MISSED) {
                    RabtaCallRed
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDirectSms) {
                Icon(Icons.Default.Sms, contentDescription = "Direct SMS", tint = RabtaSimAmber)
            }
            IconButton(onClick = onInternetCall) {
                Icon(
                    Icons.Default.Call,
                    contentDescription = "Internet voice call (coming soon)",
                    tint = RabtaGreenPrimary
                )
            }
            IconButton(onClick = onSimCall) {
                Icon(Icons.Default.PhoneInTalk, contentDescription = "SIM Dial", tint = RabtaSimBlue)
            }
        }
    }
}
