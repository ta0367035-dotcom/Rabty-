package com.example.ui.screens

import android.widget.Toast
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

    val filteredCalls = remember(calls, showMissedOnly) {
        if (showMissedOnly) calls.filter { it.direction == CallDirection.MISSED } else calls
    }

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
                            Text("Clear", fontSize = 12.sp, color = RabtaCallRed)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showMissedOnly,
                        onClick = { showMissedOnly = false },
                        label = { Text("All (${calls.size})", fontSize = 12.sp) },
                        modifier = Modifier.testTag("chip_calls_all")
                    )
                    FilterChip(
                        selected = showMissedOnly,
                        onClick = { showMissedOnly = true },
                        label = { Text("Missed (${calls.count { it.direction == CallDirection.MISSED }})", fontSize = 12.sp) },
                        modifier = Modifier.testTag("chip_calls_missed")
                    )
                }
            }

            if (filteredCalls.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (showMissedOnly) "No missed calls" else "No recent calls yet",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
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
                TextButton(onClick = { showNewCallDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Call Log?", fontWeight = FontWeight.Bold) },
            text = { Text("Remove all recent voice, video, and SIM call history entries from this device?") },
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
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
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
                Text(
                    text = "${call.timestamp} • $simTag",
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
