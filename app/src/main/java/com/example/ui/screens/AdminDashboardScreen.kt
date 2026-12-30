package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AccountStatus
import com.example.model.RabtaUser
import com.example.model.TicketStatus
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(viewModel: RabtaViewModel) {
    BackHandler { viewModel.navigateTo(Screen.MAIN) }

    val adminSession by viewModel.repository.adminSession.collectAsState()
    val allUsers by viewModel.repository.allUsersForAdmin.collectAsState()
    val allTickets by viewModel.repository.supportTickets.collectAsState()
    val auditLogs by viewModel.repository.auditLogs.collectAsState()

    var selectedAdminTab by remember { mutableStateOf(0) } // 0: Users, 1: Tickets, 2: Audit Logs
    var userFilter by remember { mutableStateOf<AccountStatus?>(null) }
    var selectedUserForDetail by remember { mutableStateOf<RabtaUser?>(null) }

    val isSessionActive = adminSession.isAuthenticated && viewModel.repository.checkAdminSessionValid()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("RABTA Admin Console", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(shape = RoundedCornerShape(4.dp), color = RabtaGold) {
                                Text(
                                    text = adminSession.role,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (isSessionActive) "Signed in: ${adminSession.adminEmail}" else "Verified admin account required",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.MAIN) },
                        modifier = Modifier.testTag("btn_admin_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (isSessionActive) {
                        IconButton(
                            onClick = { viewModel.repository.logoutAdmin() },
                            modifier = Modifier.testTag("btn_admin_logout")
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = "Sign Out Admin", tint = RabtaGold)
                        }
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
        if (!isSessionActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                AdminAuthGate(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    authError = adminSession.lastAuthError,
                    onCheckAdminAccess = { viewModel.openAdminConsoleIfVerified() }
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.TopCenter
            ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxHeight()
                    .navigationBarsPadding()
            ) {
                TabRow(
                    selectedTabIndex = selectedAdminTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = RabtaGreenPrimary
                ) {
                    Tab(
                        selected = selectedAdminTab == 0,
                        onClick = { selectedAdminTab = 0 },
                        text = { Text("Users (${allUsers.size})", fontSize = 12.sp) }
                    )
                    Tab(
                        selected = selectedAdminTab == 1,
                        onClick = { selectedAdminTab = 1 },
                        text = { Text("Tickets (${allTickets.size})", fontSize = 12.sp) }
                    )
                    Tab(
                        selected = selectedAdminTab == 2,
                        onClick = { selectedAdminTab = 2 },
                        text = { Text("Audit (${auditLogs.size})", fontSize = 12.sp) }
                    )
                }

                when (selectedAdminTab) {
                    0 -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = RabtaGold.copy(alpha = 0.12f)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Security, contentDescription = null, tint = Color(0xFFB45309))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "Admins can approve/suspend accounts and handle tickets. Admin tools do not show chat content.",
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MetricCard("Pending", "${allUsers.count { it.accountStatus == AccountStatus.APPROVAL_PENDING }}", RabtaGoldBright, Modifier.weight(1f))
                                MetricCard("Approved", "${allUsers.count { it.accountStatus == AccountStatus.APPROVED }}", RabtaGreenSecondary, Modifier.weight(1f))
                                MetricCard("Suspended", "${allUsers.count { it.accountStatus == AccountStatus.SUSPENDED }}", RabtaCallRed, Modifier.weight(1f))
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(selected = userFilter == null, onClick = { userFilter = null }, label = { Text("All") })
                                FilterChip(selected = userFilter == AccountStatus.APPROVAL_PENDING, onClick = { userFilter = AccountStatus.APPROVAL_PENDING }, label = { Text("Pending") })
                                FilterChip(selected = userFilter == AccountStatus.APPROVED, onClick = { userFilter = AccountStatus.APPROVED }, label = { Text("Approved") })
                                FilterChip(selected = userFilter == AccountStatus.SUSPENDED, onClick = { userFilter = AccountStatus.SUSPENDED }, label = { Text("Suspended") })
                            }
                        }

                        val filteredList = if (userFilter == null) allUsers else allUsers.filter { it.accountStatus == userFilter }
                        items(filteredList, key = { it.id }) { user ->
                            AdminUserCard(
                                user = user,
                                onApprove = { viewModel.repository.adminApproveUser(user.id) },
                                onReject = { viewModel.repository.adminRejectUser(user.id) },
                                onSuspend = { viewModel.repository.adminSuspendUser(user.id) },
                                onReactivate = { viewModel.repository.adminReactivateUser(user.id) },
                                onViewDetails = { selectedUserForDetail = user }
                            )
                        }
                    }

                    1 -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(allTickets, key = { it.id }) { ticket ->
                            var customReply by remember(ticket.id) { mutableStateOf("") }
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                elevation = CardDefaults.cardElevation(2.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(ticket.id, fontWeight = FontWeight.Bold, color = RabtaGreenPrimary, fontSize = 14.sp)
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (ticket.status == TicketStatus.RESOLVED) RabtaGreenSecondary.copy(alpha = 0.16f) else RabtaGold.copy(alpha = 0.2f)
                                        ) {
                                            Text(
                                                text = ticket.status.name.replace("_", " "),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(ticket.subject, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Text("${ticket.fullName} (${ticket.phone}) • ${ticket.createdAt}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(ticket.description, fontSize = 13.sp)

                                    ticket.adminResponse?.let { resp ->
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                            Text("Admin Reply: $resp", modifier = Modifier.padding(10.dp), fontSize = 12.sp)
                                        }
                                    }

                                    if (ticket.status != TicketStatus.RESOLVED) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        OutlinedTextField(
                                            value = customReply,
                                            onValueChange = { customReply = it },
                                            label = { Text("Official Response") },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Button(
                                            onClick = {
                                                viewModel.repository.adminReplyTicket(
                                                    ticket.id,
                                                    customReply.ifBlank { "Your support ticket has been reviewed and resolved by Rabta Trust & Safety." },
                                                    TicketStatus.RESOLVED
                                                )
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Send Reply & Resolve")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(auditLogs, key = { it.id }) { log ->
                            Card(shape = RoundedCornerShape(12.dp)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(log.action, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RabtaGreenPrimary)
                                        Text(log.timestamp, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("${log.adminEmail} -> ${log.targetId}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Text(log.details, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    selectedUserForDetail?.let { user ->
        AlertDialog(
            onDismissRequest = { selectedUserForDetail = null },
            title = { Text("User Verification Metadata", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("User ID: ${user.id}", fontSize = 13.sp)
                    Text("Name: ${user.name}", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Phone: ${user.phoneNumber}", fontSize = 14.sp)
                    Text("Country: ${user.country.name} (${user.country.flag})", fontSize = 14.sp)
                    Text("Email: ${user.email.ifBlank { "Not provided" }}", fontSize = 13.sp)
                    Text("Registered: ${user.registrationDate}", fontSize = 13.sp)
                    Text("Status: ${user.accountStatus.name}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedUserForDetail = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun AdminAuthGate(
    modifier: Modifier,
    authError: String?,
    onCheckAdminAccess: () -> Unit
) {
    // No admin email/password form: admin rights live on the server
    // (admins/{uid} in Firestore) and are checked against the signed-in
    // phone account. Admins never get access to user messages.
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = RabtaGreenPrimary, modifier = Modifier.size(56.dp))
        Spacer(modifier = Modifier.height(10.dp))
        Text("Rabta Admin Console", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "Admin access is given from the server only. If this account is a verified admin, tap below to check and enter. There is no admin password.",
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        authError?.let { err ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(err, color = RabtaCallRed, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }

        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = onCheckAdminAccess,
            colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("btn_check_admin_access")
        ) {
            Text("Check Admin Access", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun MetricCard(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = label, fontSize = 11.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun AdminUserCard(
    user: RabtaUser,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onSuspend: () -> Unit,
    onReactivate: () -> Unit,
    onViewDetails: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = user.country.flag, fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(text = user.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(text = user.phoneNumber, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when (user.accountStatus) {
                        AccountStatus.APPROVED -> RabtaGreenSecondary.copy(alpha = 0.16f)
                        AccountStatus.APPROVAL_PENDING -> RabtaGold.copy(alpha = 0.22f)
                        else -> RabtaCallRed.copy(alpha = 0.14f)
                    }
                ) {
                    Text(
                        text = user.accountStatus.name.replace("_", " "),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (user.accountStatus) {
                    AccountStatus.APPROVAL_PENDING -> {
                        Button(
                            onClick = onApprove,
                            colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                            modifier = Modifier.weight(1f)
                        ) { Text("Approve") }
                        OutlinedButton(
                            onClick = onReject,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = RabtaCallRed),
                            modifier = Modifier.weight(1f)
                        ) { Text("Reject") }
                    }
                    AccountStatus.APPROVED -> {
                        OutlinedButton(
                            onClick = onSuspend,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = RabtaCallRed),
                            modifier = Modifier.weight(1f)
                        ) { Text("Suspend") }
                        OutlinedButton(onClick = onViewDetails, modifier = Modifier.weight(1f)) { Text("Details") }
                    }
                    AccountStatus.SUSPENDED, AccountStatus.REJECTED -> {
                        Button(
                            onClick = onReactivate,
                            colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                            modifier = Modifier.weight(1f)
                        ) { Text("Approve / Activate") }
                        OutlinedButton(onClick = onViewDetails, modifier = Modifier.weight(1f)) { Text("Details") }
                    }
                    else -> {
                        OutlinedButton(onClick = onViewDetails, modifier = Modifier.weight(1f)) { Text("Details") }
                    }
                }
            }
        }
    }
}
