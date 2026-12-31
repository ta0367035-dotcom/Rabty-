package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.TicketCategory
import com.example.model.TicketStatus
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.theme.RabtaGold
import com.example.ui.theme.RabtaGreenPrimary
import com.example.ui.theme.RabtaGreenSecondary

private data class SupportServiceTopic(
    val title: String,
    val category: TicketCategory,
    val summary: String,
    val resolutionSteps: String
)

private val serviceTopics = listOf(
    SupportServiceTopic(
        title = "SMS OTP & Number Verification Service",
        category = TicketCategory.OTP,
        summary = "6-digit SMS code delays, country code formatting, or re-verification.",
        resolutionSteps = "Ensure your mobile number matches your selected country dial code without extra symbols. Tap 'Wrong number? Edit' to re-enter or wait 60s to tap 'Resend SMS Code'."
    ),
    SupportServiceTopic(
        title = "Dual-SIM Cellular Calling & Direct SMS",
        category = TicketCategory.SIM_CALL,
        summary = "SIM 1 / SIM 2 carrier selection and offline SmsManager delivery.",
        resolutionSteps = "Grant Phone State, Call Phone, and Send SMS permissions when prompted inside the Dual-SIM dialer or SMS modal. SIM carrier availability depends on active physical/eSIM subscriptions."
    ),
    SupportServiceTopic(
        title = "Chat Privacy & Message Protection",
        category = TicketCategory.SECURITY,
        summary = "Message text is encrypted on your phone before cloud storage (ciphertext only, not yet verified on two real phones). Metadata is visible to the server; chats on this phone are in a plain local database.",
        resolutionSteps = "Tap the lock banner inside a conversation to see how your messages are protected. Never share your SMS verification code with anyone."
    ),
    SupportServiceTopic(
        title = "Encrypted Vault Backup & Restore",
        category = TicketCategory.BACKUP,
        summary = "Exporting, sharing, or restoring .rabtabak encrypted backups.",
        resolutionSteps = "Open Settings > Backup & Restore to seal a PBKDF2 + AES-256-GCM .rabtabak file. Keep your passphrase safe—it cannot be recovered if lost."
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportScreen(viewModel: RabtaViewModel) {
    BackHandler {
        viewModel.navigateTo(Screen.MAIN)
    }

    val context = LocalContext.current
    val currentUser by viewModel.repository.currentUser.collectAsState()
    val prefs by viewModel.repository.userPreferences.collectAsState()
    val allTickets by viewModel.repository.supportTickets.collectAsState()

    var activeTab by remember { mutableStateOf(0) } // 0: Help Service & Request, 1: My Tickets

    var fullName by remember(currentUser.name) { mutableStateOf(currentUser.name) }
    var email by remember(prefs.backupEmail, currentUser.email) {
        mutableStateOf(prefs.backupEmail.ifBlank { currentUser.email })
    }
    var phone by remember(currentUser.phoneNumber) { mutableStateOf(currentUser.phoneNumber) }
    var subject by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(TicketCategory.ACCOUNT_APPROVAL) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var expandedFaqTitle by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rabta Help & Service Center") },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.MAIN) },
                        modifier = Modifier.testTag("btn_support_back")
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
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxHeight()
                .navigationBarsPadding()
        ) {
            TabRow(
                selectedTabIndex = activeTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = RabtaGreenPrimary
            ) {
                Tab(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    text = { Text("Service & Ticket") }
                )
                Tab(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    text = { Text("My Tickets (${allTickets.size})") }
                )
            }

            if (activeTab == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text(
                            text = "Quick Service & Self-Help Guides",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = RabtaGreenPrimary
                        )
                    }

                    items(serviceTopics, key = { it.title }) { topic ->
                        val isExpanded = expandedFaqTitle == topic.title
                        Card(
                            onClick = {
                                expandedFaqTitle = if (isExpanded) null else topic.title
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = topic.title,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null
                                    )
                                }
                                Text(
                                    text = topic.summary,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isExpanded) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(text = topic.resolutionSteps, fontSize = 12.sp)
                                    TextButton(
                                        onClick = {
                                            selectedCategory = topic.category
                                            subject = "Service Help: ${topic.title}"
                                        },
                                        contentPadding = PaddingValues(0.dp)
                                    ) {
                                        Text("Open Ticket for This Topic", fontSize = 12.sp, color = RabtaGreenPrimary)
                                    }
                                }
                            }
                        }
                    }

                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            text = "Submit a Support Inquiry",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Our support service team will review your inquiry and generate a tracking ticket.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = { fullName = it },
                            label = { Text("Full Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Contact / Backup Email (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Mobile Number") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        ExposedDropdownMenuBox(
                            expanded = categoryExpanded,
                            onExpandedChange = { categoryExpanded = !categoryExpanded },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = selectedCategory.name.replace("_", " "),
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Problem Category") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded)
                                },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("support_category_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = categoryExpanded,
                                onDismissRequest = { categoryExpanded = false }
                            ) {
                                TicketCategory.values().forEach { cat ->
                                    DropdownMenuItem(
                                        text = { Text(cat.name.replace("_", " ")) },
                                        onClick = {
                                            selectedCategory = cat
                                            categoryExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = subject,
                            onValueChange = { subject = it },
                            label = { Text("Subject") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("support_subject_input")
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Detailed Description of the Issue") },
                            modifier = Modifier.fillMaxWidth().testTag("support_desc_input"),
                            minLines = 4
                        )
                    }

                    item {
                        Button(
                            onClick = {
                                if (subject.isNotBlank() && description.isNotBlank()) {
                                    val ticketId = viewModel.repository.submitSupportTicket(
                                        fullName = fullName.ifBlank { currentUser.name },
                                        email = email,
                                        phone = phone.ifBlank { currentUser.phoneNumber },
                                        category = selectedCategory,
                                        subject = subject.trim(),
                                        description = description.trim()
                                    )
                                    Toast.makeText(context, "Ticket Generated: $ticketId", Toast.LENGTH_LONG).show()
                                    subject = ""
                                    description = ""
                                    activeTab = 1
                                } else {
                                    Toast.makeText(context, "Please fill in Subject and Description", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("btn_submit_support_ticket"),
                            colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Generate Ticket & Submit", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(allTickets, key = { it.id }) { ticket ->
                        var expanded by remember(ticket.id) { mutableStateOf(false) }
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(2.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expanded = !expanded }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = ticket.id,
                                        fontWeight = FontWeight.Bold,
                                        color = RabtaGreenPrimary,
                                        fontSize = 15.sp
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (ticket.status == TicketStatus.RESOLVED) RabtaGreenSecondary.copy(alpha = 0.2f) else RabtaGold.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = ticket.status.name.replace("_", " "),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (ticket.status == TicketStatus.RESOLVED) RabtaGreenPrimary else Color(0xFFB45309),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text(text = ticket.subject, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Category: ${ticket.category.name.replace("_", " ")} • ${ticket.createdAt}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(text = ticket.description, fontSize = 13.sp)

                                ticket.adminResponse?.let { resp ->
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = RabtaGreenPrimary.copy(alpha = 0.08f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = RabtaGreenPrimary, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Response from Rabta Team:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RabtaGreenPrimary)
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(text = resp, fontSize = 13.sp)
                                        }
                                    }
                                }

                                if (expanded) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Submitted by ${ticket.fullName} (${ticket.phone})",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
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
