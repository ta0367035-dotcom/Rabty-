package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import com.example.contacts.ContactSyncEngine
import com.example.contacts.ContactSyncReport
import com.example.contacts.ContactSyncScheduler
import com.example.contacts.PhoneNumberHelper
import com.example.data.backup.BackupOperationResult
import com.example.data.backup.EncryptedBackupManager
import com.example.data.local.*
import com.example.data.preferences.RabtaPreferencesManager
import com.example.data.preferences.RabtaUserPreferences
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.VisibilityScope
import com.example.firebase.AdminRepository
import com.example.firebase.FirestoreChatRepository
import com.example.firebase.FirestoreStatusRepository
import com.example.firebase.UserProfileRepository
import com.example.util.ProfilePhotoCodec
import com.example.localization.AppLanguage
import com.example.model.*
import com.example.security.DeviceKeyManager
import com.example.security.PinHasher
import com.example.util.RabtaNotificationHelper
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class RabtaRepository(private val context: Context? = null) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val db: RabtaDatabase? = context?.let { RabtaDatabase.getInstance(it) }
    private val prefsManager: RabtaPreferencesManager? = context?.let { RabtaPreferencesManager(it) }
    private val chatRemoteRepo: FirestoreChatRepository? = context?.let { ctx ->
        runCatching {
            if (FirebaseApp.getApps(ctx).isNotEmpty()) FirestoreChatRepository(ctx) else null
        }.getOrNull()
    }
    private val statusRemoteRepo: FirestoreStatusRepository? = context?.let { ctx ->
        runCatching {
            if (FirebaseApp.getApps(ctx).isNotEmpty()) FirestoreStatusRepository(ctx) else null
        }.getOrNull()
    }
    private val userProfileRepo: UserProfileRepository? = context?.let { ctx ->
        runCatching {
            if (FirebaseApp.getApps(ctx).isNotEmpty()) UserProfileRepository(ctx) else null
        }.getOrNull()
    }
    private val adminRepo: AdminRepository? = context?.let { ctx ->
        runCatching {
            if (FirebaseApp.getApps(ctx).isNotEmpty()) AdminRepository(ctx) else null
        }.getOrNull()
    }
    // This install's identity key pair. The public half is published to
    // Firestore so peers can encrypt to this device; the private half
    // never leaves the phone (see DeviceKeyManager / MessageCipher).
    val deviceKeyManager: DeviceKeyManager? = context?.let { DeviceKeyManager(it) }

    fun getDeviceKeyFingerprint(): String =
        runCatching { deviceKeyManager?.getMyIdentityFingerprint() }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "Unavailable"
    private val backupManager: EncryptedBackupManager? = context?.let { EncryptedBackupManager(it) }

    @Volatile
    private var activeCloudUid: String? = null
    @Volatile
    private var activeOpenChatId: String? = null
    private var cloudChatsObserverJob: Job? = null
    private var cloudStatusObserverJob: Job? = null
    private val cloudMessageObserverJobs = mutableMapOf<String, Job>()

    // User & Preferences
    private val _userPreferences = MutableStateFlow(RabtaUserPreferences())
    val userPreferences: StateFlow<RabtaUserPreferences> = _userPreferences.asStateFlow()

    private val _currentUser = MutableStateFlow(
        RabtaUser(
            id = "user_me",
            name = "Rabta User",
            phoneNumber = "",
            country = CountryList.defaultCountry,
            email = "",
            statusBio = "Connect Everyone, Everywhere 🇵🇰",
            accountStatus = AccountStatus.APPROVED,
            isAdmin = false
        )
    )
    val currentUser: StateFlow<RabtaUser> = _currentUser.asStateFlow()

    private val _onboardingCompleted = MutableStateFlow(false)
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    private val _currentLanguage = MutableStateFlow(AppLanguage.ENGLISH)
    val currentLanguage: StateFlow<AppLanguage> = _currentLanguage.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.LIGHT)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _isDarkTheme = MutableStateFlow<Boolean?>(false)
    val isDarkTheme: StateFlow<Boolean?> = _isDarkTheme.asStateFlow()

    // Conversations (Active vs Archived)
    private val _conversations = MutableStateFlow(
        RabtaSeedData.initialConversations().filter { !it.isArchived }.map { it.toModel() }
    )
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _archivedConversations = MutableStateFlow(
        RabtaSeedData.initialConversations().filter { it.isArchived }.map { it.toModel() }
    )
    val archivedConversations: StateFlow<List<Conversation>> = _archivedConversations.asStateFlow()

    private val _archivedCount = MutableStateFlow(_archivedConversations.value.size)
    val archivedCount: StateFlow<Int> = _archivedCount.asStateFlow()

    private val _messages = MutableStateFlow<Map<String, List<ChatMessage>>>(
        RabtaSeedData.initialMessages().map { it.toModel() }.groupBy { it.chatId }
    )
    val messages: StateFlow<Map<String, List<ChatMessage>>> = _messages.asStateFlow()

    private val _contacts = MutableStateFlow(RabtaSeedData.initialContacts().map { it.toModel() })
    val contacts: StateFlow<List<ContactItem>> = _contacts.asStateFlow()

    private val _calls = MutableStateFlow(RabtaSeedData.initialCalls().map { it.toModel() })
    val calls: StateFlow<List<CallRecord>> = _calls.asStateFlow()

    private val _statusUpdates = MutableStateFlow(RabtaSeedData.initialStatuses().map { it.toModel() })
    val statusUpdates: StateFlow<List<StatusUpdate>> = _statusUpdates.asStateFlow()

    private val _supportTickets = MutableStateFlow(RabtaSeedData.initialTickets().map { it.toModel() })
    val supportTickets: StateFlow<List<SupportTicket>> = _supportTickets.asStateFlow()

    private val _allUsersForAdmin = MutableStateFlow(RabtaSeedData.initialManagedUsers().map { it.toModel() })
    val allUsersForAdmin: StateFlow<List<RabtaUser>> = _allUsersForAdmin.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<AdminAuditLog>>(emptyList())
    val auditLogs: StateFlow<List<AdminAuditLog>> = _auditLogs.asStateFlow()

    // Admin Session & 2FA Challenge
    private val _adminSession = MutableStateFlow(AdminSessionState())
    val adminSession: StateFlow<AdminSessionState> = _adminSession.asStateFlow()

    private val _pendingAdminMfaChallenge = MutableStateFlow<String?>(null)
    val pendingAdminMfaChallenge: StateFlow<String?> = _pendingAdminMfaChallenge.asStateFlow()

    private val seedCompleted = CompletableDeferred<Unit>()

    // Backup State
    private val _backupStatus = MutableStateFlow("Encrypted Backup Ready • Protected by your own passphrase")
    val backupStatus: StateFlow<String> = _backupStatus.asStateFlow()

    private val _isBackingUp = MutableStateFlow(false)
    val isBackingUp: StateFlow<Boolean> = _isBackingUp.asStateFlow()

    // Reactive Network Connectivity State (triggers auto offline SIM/SMS fallback banners)
    private val _isNetworkOnline = MutableStateFlow(isNetworkAvailable())
    val isNetworkOnline: StateFlow<Boolean> = _isNetworkOnline.asStateFlow()

    private val _starredMessages = MutableStateFlow(
        _messages.value.values.flatten().filter { it.isStarred }.sortedByDescending { it.timestampEpoch }
    )
    val starredMessages: StateFlow<List<ChatMessage>> = _starredMessages.asStateFlow()

    private fun refreshStarredMessagesSnapshot() {
        _starredMessages.value = _messages.value.values
            .flatten()
            .filter { it.isStarred }
            .sortedByDescending { it.timestampEpoch }
    }

    init {
        scope.launch {
            _messages.collect { map ->
                _starredMessages.value = map.values
                    .flatten()
                    .filter { it.isStarred }
                    .sortedByDescending { it.timestampEpoch }
            }
        }
        registerConnectivityMonitor()
        if (db != null) {
            scope.launch {
                try {
                    purgeLegacyDemoData(db)
                    seedAiAssistantIfFreshInstall(db)
                    val now = System.currentTimeMillis()
                    db.messageDao().deleteExpiredMessages(now)
                    db.callAndStatusDao().deleteExpiredStatuses(now - STATUS_TTL_MILLIS)
                    val cachedMsgs = db.messageDao().getAllMessagesOnce()
                        .map { it.toModel() }
                        .groupBy { it.chatId }
                    if (cachedMsgs.isNotEmpty()) {
                        _messages.update { prev ->
                            val merged = prev.toMutableMap()
                            cachedMsgs.forEach { (cid, dbList) ->
                                val existing = merged[cid].orEmpty()
                                val combined = (dbList + existing.filter { m -> dbList.none { it.id == m.id } })
                                    .sortedBy { it.timestampEpoch }
                                merged[cid] = combined
                            }
                            merged
                        }
                    }
                    observeDatabaseFlows(db)
                } finally {
                    if (!seedCompleted.isCompleted) seedCompleted.complete(Unit)
                }
            }
        } else {
            seedCompleted.complete(Unit)
        }
        if (prefsManager != null) {
            scope.launch {
                prefsManager.preferencesFlow.collect { prefs ->
                    val currentPrefs = _userPreferences.value
                    _userPreferences.value = if (currentPrefs.twoStepEnabled && currentPrefs.twoStepPinHash.isNotBlank() && prefs.twoStepPinHash.isBlank()) {
                        prefs.copy(
                            twoStepEnabled = currentPrefs.twoStepEnabled,
                            twoStepPinHash = currentPrefs.twoStepPinHash,
                            twoStepPinSalt = currentPrefs.twoStepPinSalt,
                            pinFailedAttempts = currentPrefs.pinFailedAttempts,
                            pinLockoutUntilEpoch = currentPrefs.pinLockoutUntilEpoch,
                            appLockEnabled = currentPrefs.appLockEnabled
                        )
                    } else prefs
                    _currentLanguage.value = prefs.language
                    _themeMode.value = prefs.themeMode
                    _isDarkTheme.value = when (prefs.themeMode) {
                        ThemeMode.SYSTEM -> null
                        ThemeMode.LIGHT -> false
                        ThemeMode.DARK -> true
                    }
                    _backupStatus.value = prefs.lastBackupSummary
                    _onboardingCompleted.value = prefs.onboardingCompleted
                    val acctStatus = runCatching { AccountStatus.valueOf(prefs.currentUserAccountStatus) }
                        .getOrDefault(AccountStatus.APPROVED)
                    _currentUser.value = _currentUser.value.copy(
                        name = prefs.currentUserName,
                        phoneNumber = prefs.currentUserPhone.ifBlank { _currentUser.value.phoneNumber },
                        email = prefs.currentUserEmail,
                        statusBio = prefs.currentUserStatusBio,
                        avatarUrl = prefs.currentUserPhotoUri,
                        accountStatus = acctStatus
                    )
                }
            }
        }
    }

    suspend fun awaitInitialOnboardingFlag(): Boolean {
        val mgr = prefsManager ?: return _onboardingCompleted.value
        val prefs = mgr.preferencesFlow.first()
        _onboardingCompleted.value = prefs.onboardingCompleted
        return prefs.onboardingCompleted
    }

    /** Removes demo people/chats injected by older builds from existing installs. */
    private suspend fun purgeLegacyDemoData(database: RabtaDatabase) {
        RabtaSeedData.legacyDemoChatIds.forEach { chatId ->
            database.messageDao().clearChatMessages(chatId)
            database.conversationDao().deleteById(chatId)
        }
        database.contactDao().deleteByIds(RabtaSeedData.legacyDemoContactIds)
        database.adminDao().deleteUsersByIds(RabtaSeedData.legacyDemoUserIds)
        database.adminDao().deleteTicketsByIds(RabtaSeedData.legacyDemoTicketIds)
        database.callAndStatusDao().deleteCallsByIds(RabtaSeedData.legacyDemoCallIds)
        database.callAndStatusDao().deleteStatusesByIds(RabtaSeedData.legacyDemoStatusIds)
    }

    /** Fresh installs get only the Rabta AI Assistant chat; no demo data. */
    private suspend fun seedAiAssistantIfFreshInstall(database: RabtaDatabase) {
        if (database.conversationDao().count() == 0) {
            database.conversationDao().upsertAll(RabtaSeedData.initialConversations())
            if (database.messageDao().count() == 0) {
                database.messageDao().insertAll(RabtaSeedData.initialMessages())
            }
        }
    }

    private fun observeDatabaseFlows(database: RabtaDatabase) {
        scope.launch {
            database.messageDao().observeAllMessages().collect { list ->
                val fromDb = list.map { it.toModel() }.groupBy { it.chatId }
                _messages.update { prev ->
                    val merged = fromDb.toMutableMap()
                    // Keep in-memory-only rows (just sent, DB write in flight,
                    // voice transcription in progress) that DB has not caught up with.
                    prev.forEach { (chatId, localList) ->
                        val dbList = merged[chatId].orEmpty()
                        val dbIds = dbList.map { it.id }.toSet()
                        val extras = localList.filter { it.id !in dbIds }
                        val withLocalTranscription = dbList.map { dbMsg ->
                            val local = localList.find { it.id == dbMsg.id }
                            if (local != null && (local.isTranscribing || dbMsg.transcription.isNullOrBlank())) {
                                dbMsg.copy(
                                    transcription = local.transcription ?: dbMsg.transcription,
                                    isTranscribing = local.isTranscribing
                                )
                            } else dbMsg
                        }
                        merged[chatId] = (withLocalTranscription + extras)
                            .sortedBy { it.timestampEpoch }
                    }
                    merged
                }
            }
        }
        scope.launch {
            database.conversationDao().observeActiveConversations().collect { list ->
                _conversations.value = list.map { it.toModel() }
            }
        }
        scope.launch {
            database.conversationDao().observeArchivedConversations().collect { list ->
                _archivedConversations.value = list.map { it.toModel() }
            }
        }
        scope.launch {
            database.conversationDao().observeArchivedCount().collect { count ->
                _archivedCount.value = count
            }
        }
        scope.launch {
            database.contactDao().observeContacts().collect { list ->
                _contacts.value = list.map { it.toModel() }
            }
        }
        scope.launch {
            database.adminDao().observeUsers().collect { list ->
                _allUsersForAdmin.value = list.map { it.toModel() }
            }
        }
        scope.launch {
            database.adminDao().observeTickets().collect { list ->
                _supportTickets.value = list.map { it.toModel() }
            }
        }
        scope.launch {
            database.adminDao().observeAuditLogs().collect { list ->
                _auditLogs.value = list.map {
                    AdminAuditLog(it.id, it.adminEmail, it.action, it.targetId, it.timestamp, it.details)
                }
            }
        }
        scope.launch {
            database.callAndStatusDao().observeCalls().collect { list ->
                _calls.value = list.map { it.toModel() }
            }
        }
        scope.launch {
            database.callAndStatusDao().observeStatuses().collect { list ->
                val cutoff = System.currentTimeMillis() - STATUS_TTL_MILLIS
                _statusUpdates.value = list
                    .filter { it.createdAtEpoch > cutoff }
                    .map { it.toModel() }
            }
        }
    }

    fun observeChatMessages(chatId: String): Flow<List<ChatMessage>> {
        val database = db
        return database?.messageDao()?.observeMessagesForChat(chatId)?.map { list ->
            list.map { it.toModel() }
        } ?: _messages.map { it[chatId].orEmpty() }
    }

    fun observeStarredMessages(): Flow<List<ChatMessage>> {
        val database = db
        return database?.messageDao()?.observeStarredMessages()?.map { list ->
            list.map { it.toModel() }
        } ?: _messages.map { map -> map.values.flatten().filter { it.isStarred } }
    }

    fun observePinnedMessages(chatId: String): Flow<List<ChatMessage>> {
        val database = db
        return database?.messageDao()?.observePinnedMessagesForChat(chatId)?.map { list ->
            list.map { it.toModel() }
        } ?: _messages.map { map -> (map[chatId] ?: emptyList()).filter { it.isPinned } }
    }

    fun loadChatMessages(chatId: String) {
        if (db == null) return
        scope.launch {
            loadChatMessagesAsync(chatId)
        }
    }

    suspend fun loadChatMessagesAsync(chatId: String) {
        activeOpenChatId = chatId
        val uid = activeCloudUid
        if (uid != null && chatId != "chat_ai") {
            attachCloudMessageListener(chatId, uid)
        }
        val database = db ?: return
        seedCompleted.await()
        withContext(Dispatchers.IO) {
            database.messageDao().deleteExpiredMessages(System.currentTimeMillis())
            val msgs = database.messageDao().getMessagesPaged(chatId, limit = 40, offset = 0)
                .reversed()
                .map { it.toModel() }
            _messages.update { prev ->
                val merged = (msgs + (prev[chatId] ?: emptyList()).filter { inMem ->
                    msgs.none { it.id == inMem.id }
                }).sortedBy { it.timestampEpoch }
                prev + (chatId to merged)
            }
            database.conversationDao().clearUnread(chatId)
            if (uid != null && _userPreferences.value.readReceiptsEnabled && chatId != "chat_ai") {
                // Chat opened = read. Ack every incoming message not yet READ
                // (not only the first loaded page) so sender ticks turn blue.
                database.messageDao().getIncomingNotRead(chatId)
                    .filterNot { incoming -> isBlockedSender(incoming.senderId, chatId) }
                    .forEach { incoming ->
                        chatRemoteRepo?.updateMessageStatusInCloud(chatId, incoming.messageId, MessageStatus.READ)
                        database.messageDao().updateStatus(incoming.messageId, MessageStatus.READ.name)
                    }
            }
        }
    }

    /**
     * Chat closed: later incoming messages must only get DELIVERED (grey
     * double tick), not READ. Without clearing, a once-opened chat kept
     * sending blue-tick read receipts forever.
     */
    fun clearActiveOpenChat(chatId: String? = null) {
        if (chatId == null || activeOpenChatId == chatId) {
            activeOpenChatId = null
        }
    }

    // ---- Blocked senders -------------------------------------------------
    // A block is stored by Firebase uid AND by normalized phone number, so
    // incoming cloud messages can be dropped by senderId even when the
    // local conversation has no recipientPhone, and by phone when the uid
    // was never resolved. Name matching is never used for blocking.

    private fun blockedUidSet(): Set<String> =
        _userPreferences.value.blockedUidsCsv.split(",")
            .map { it.trim() }.filter { it.isNotBlank() }.toSet()

    private fun blockedPhoneSet(): Set<String> =
        _userPreferences.value.blockedPhonesCsv.split(",")
            .map { it.trim() }.filter { it.isNotBlank() }.toSet()

    private fun normalizePhoneForBlock(phone: String): String =
        PhoneNumberHelper.normalizeToE164(phone, _currentUser.value.country.dialCode)
            ?: phone.replace(" ", "").replace("-", "")

    /** True when [senderId] (or this direct chat's peer) is blocked. */
    fun isBlockedSender(senderId: String, chatId: String): Boolean {
        if (senderId.isBlank() || senderId == "system") return false
        if (senderId == activeCloudUid) return false
        if (senderId in blockedUidSet()) return true
        val conv = (_conversations.value + _archivedConversations.value)
            .find { it.id == chatId }
        if (conv != null && conv.type == ConversationType.DIRECT) {
            val peerUids = conv.participantUidsCsv.split(",")
                .map { it.trim() }.filter { it.isNotBlank() && it != activeCloudUid }
            if (peerUids.any { it in blockedUidSet() }) return true
            if (conv.recipientPhone.isNotBlank() &&
                normalizePhoneForBlock(conv.recipientPhone) in blockedPhoneSet()
            ) return true
        }
        return false
    }

    fun startCloudChatSync(uid: String) {
        val remote = chatRemoteRepo ?: return
        val cleanUid = uid.trim()
        if (cleanUid.isBlank()) return
        if (activeCloudUid == cleanUid && cloudChatsObserverJob?.isActive == true) return

        stopCloudChatSyncAsync()
        activeCloudUid = cleanUid
        // Own identity is the Firebase uid (status owner checks, sender id).
        _currentUser.value = _currentUser.value.copy(id = cleanUid)
        startCloudStatusSync(cleanUid)
        // Learn from Firestore (admins/{uid}) whether this user is an admin.
        scope.launch { refreshAdminStatus() }

        cloudChatsObserverJob = scope.launch {
            // Publish this device's public key first so peers can encrypt
            // to us (and so our own sends can include our self-wrap).
            runCatching { remote.publishOwnPublicKey() }
            runCatching { flushPendingOfflineMessages() }

            remote.observeUserChats(cleanUid)
                .catch { /* Handled & logged inside FirestoreChatRepository */ }
                .collect { remoteThreads ->
                    val database = db
                    val activeThreadIds = remoteThreads.map { it.id }.toSet()

                    // Cancel message listeners for removed threads
                    val toRemove = cloudMessageObserverJobs.keys.filter { it !in activeThreadIds && it != activeOpenChatId }
                    toRemove.forEach { staleId ->
                        cloudMessageObserverJobs.remove(staleId)?.cancel()
                    }

                    remoteThreads.forEach { thread ->
                        if (database != null) {
                            val existing = database.conversationDao().getById(thread.id)
                            val mergedEntity = if (existing == null) {
                                thread.toEntity()
                            } else {
                                existing.copy(
                                    title = thread.title.ifBlank { existing.title },
                                    type = thread.type.name,
                                    lastMessage = thread.lastMessage.ifBlank { existing.lastMessage },
                                    lastMessageTime = thread.lastMessageTime.ifBlank { existing.lastMessageTime },
                                    lastMessageEpoch = maxOf(existing.lastMessageEpoch, thread.remoteSyncedAtEpoch),
                                    // Membership changes (add/remove/leave) must
                                    // reach the local copy, count included.
                                    groupMembersCount = if (thread.type == ConversationType.GROUP) {
                                        thread.participantUidsCsv.split(",").count { it.isNotBlank() }
                                    } else existing.groupMembersCount,
                                    participantUidsCsv = thread.participantUidsCsv.ifBlank { existing.participantUidsCsv },
                                    remoteSyncedAtEpoch = maxOf(existing.remoteSyncedAtEpoch, thread.remoteSyncedAtEpoch)
                                )
                            }
                            database.conversationDao().upsert(mergedEntity)
                        } else {
                            _conversations.update { current ->
                                val idx = current.indexOfFirst { it.id == thread.id }
                                if (idx >= 0) {
                                    current.mapIndexed { i, item ->
                                        if (i == idx) item.copy(
                                            title = thread.title.ifBlank { item.title },
                                            type = thread.type,
                                            lastMessage = thread.lastMessage.ifBlank { item.lastMessage },
                                            lastMessageTime = thread.lastMessageTime.ifBlank { item.lastMessageTime },
                                            groupMembersCount = thread.groupMembersCount,
                                            participantUidsCsv = thread.participantUidsCsv,
                                            remoteSyncedAtEpoch = thread.remoteSyncedAtEpoch
                                        ) else item
                                    }
                                } else {
                                    listOf(thread) + current
                                }
                            }
                        }
                        attachCloudMessageListener(thread.id, cleanUid)
                    }

                    // If the creator removed me from a group, that thread no
                    // longer appears in my cloud list: drop the stale local
                    // copy too. Only on a non-empty snapshot, so an empty
                    // first cache snapshot can never wipe local groups.
                    if (remoteThreads.isNotEmpty()) {
                        val database = db
                        if (database != null) {
                            database.conversationDao().getConversationsOnce()
                                .filter {
                                    it.type == ConversationType.GROUP.name &&
                                        it.remoteSyncedAtEpoch > 0L &&
                                        it.id !in activeThreadIds &&
                                        it.id != activeOpenChatId
                                }
                                .forEach { stale ->
                                    database.conversationDao().deleteById(stale.id)
                                }
                        } else {
                            _conversations.update { current ->
                                current.filterNot {
                                    it.type == ConversationType.GROUP &&
                                        it.remoteSyncedAtEpoch > 0L &&
                                        it.id !in activeThreadIds &&
                                        it.id != activeOpenChatId
                                }
                            }
                        }
                    }
                }
        }
    }

    private fun startCloudStatusSync(uid: String) {
        val remote = statusRemoteRepo ?: return
        cloudStatusObserverJob?.cancel()
        cloudStatusObserverJob = scope.launch {
            remote.observeVisibleStatuses(uid)
                .catch { /* Handled & logged inside FirestoreStatusRepository */ }
                .collect { remoteStatuses ->
                    val cutoff = System.currentTimeMillis() - STATUS_TTL_MILLIS
                    val database = db
                    if (database != null) {
                        val localById = _statusUpdates.value.associateBy { it.id }
                        remoteStatuses.forEach { remoteStatus ->
                            val local = localById[remoteStatus.id]
                            // Keep local photo (content://) for own status and
                            // local seen state; cloud copy has viewers/count.
                            val merged = remoteStatus.copy(
                                mediaUrl = remoteStatus.mediaUrl ?: local?.mediaUrl,
                                isViewed = remoteStatus.isViewed || (local?.isViewed == true),
                                viewCount = maxOf(remoteStatus.viewCount, local?.viewCount ?: 0),
                                viewers = remoteStatus.viewers.ifEmpty { local?.viewers.orEmpty() }
                            )
                            database.callAndStatusDao().insertStatus(merged.toEntity())
                        }
                        database.callAndStatusDao().deleteExpiredStatuses(cutoff)
                        // Own expired cloud docs: delete so they do not linger.
                        remoteStatuses
                            .filter { it.userId == uid && it.createdAtEpoch <= cutoff }
                            .forEach { remote.deleteStatusInCloud(it.id) }
                    } else {
                        _statusUpdates.value = remoteStatuses
                            .filter { it.createdAtEpoch > cutoff }
                    }
                }
        }
    }

    private fun attachCloudMessageListener(chatId: String, uid: String) {
        val remote = chatRemoteRepo ?: return
        if (chatId == "chat_ai") return
        if (cloudMessageObserverJobs[chatId]?.isActive == true) return

        cloudMessageObserverJobs[chatId] = scope.launch {
            remote.observeChatMessages(chatId, uid)
                .catch { /* Handled & logged inside FirestoreChatRepository */ }
                .collect { allRemoteMessages ->
                    // Blocked senders: their messages are dropped here, at
                    // the repository level, before anything is stored,
                    // counted as unread, acked, or shown. They stay only
                    // in the cloud; unblocking does not resurrect messages
                    // that arrived while blocked on this phone.
                    val remoteMessages = allRemoteMessages.filterNot { msg ->
                        !msg.isFromMe && isBlockedSender(msg.senderId, chatId)
                    }
                    if (remoteMessages.isEmpty()) return@collect
                    val database = db
                    if (database != null) {
                        // New incoming messages (not seen in Room before) drive
                        // the unread badge; previously unread never increased.
                        val newIncoming = remoteMessages.filter { msg ->
                            !msg.isFromMe && msg.senderId != "system" &&
                                database.messageDao().getMessageById(msg.id) == null
                        }
                        database.messageDao().upsertSyncedMessages(remoteMessages.map { it.toEntity() })
                        val latest = remoteMessages.last()
                        val conv = database.conversationDao().getById(chatId)
                        if (conv != null) {
                            database.conversationDao().updateLastMessage(
                                chatId = chatId,
                                lastMsg = latest.content,
                                timeStr = latest.timestamp,
                                epoch = maxOf(conv.lastMessageEpoch, latest.timestampEpoch)
                            )
                            if (newIncoming.isNotEmpty() && activeOpenChatId != chatId) {
                                database.conversationDao().incrementUnread(chatId, newIncoming.size)
                                // WhatsApp brings an archived chat back on new message.
                                if (conv.isArchived) {
                                    database.conversationDao().setArchived(chatId, false)
                                }
                            }
                        }
                    } else {
                        _messages.update { prev ->
                            val existing = prev[chatId].orEmpty()
                            val pendingLocal = existing.filter { it.isPendingSync && remoteMessages.none { r -> r.id == it.id } }
                            val merged = (remoteMessages + pendingLocal).sortedBy { it.timestampEpoch }
                            prev + (chatId to merged)
                        }
                    }

                    // Receipt ack: received on this device = DELIVERED (grey
                    // double tick); chat open + read receipts on = READ (blue).
                    // Ack anything below the target rank, e.g. a message that
                    // was DELIVERED earlier and is read when the chat opens.
                    val ackStatus = when {
                        activeOpenChatId == chatId && _userPreferences.value.readReceiptsEnabled -> MessageStatus.READ
                        else -> MessageStatus.DELIVERED
                    }
                    remoteMessages
                        .filter { !it.isFromMe && it.senderId != "system" && it.status.ordinal < ackStatus.ordinal }
                        .forEach { incoming ->
                            remote.updateMessageStatusInCloud(chatId, incoming.id, ackStatus)
                            database?.messageDao()?.updateStatus(incoming.id, ackStatus.name)
                        }
                }
        }
    }

    fun stopCloudChatSyncAsync() {
        cloudChatsObserverJob?.cancel()
        cloudChatsObserverJob = null
        cloudStatusObserverJob?.cancel()
        cloudStatusObserverJob = null
        cloudMessageObserverJobs.values.forEach { it.cancel() }
        cloudMessageObserverJobs.clear()
        activeCloudUid = null
        activeOpenChatId = null
        // Admin rights belong to the signed-in account only.
        _adminSession.value = AdminSessionState()
        _currentUser.value = _currentUser.value.copy(isAdmin = false)
    }

    suspend fun stopCloudChatSync() {
        withContext(NonCancellable) {
            stopCloudChatSyncAsync()
        }
    }

    suspend fun loadMoreMessagesPaged(chatId: String, pageSize: Int = 25): Boolean {
        val database = db ?: return false
        seedCompleted.await()
        val current = _messages.value[chatId] ?: emptyList()
        val older = withContext(Dispatchers.IO) {
            database.messageDao().getMessagesPaged(chatId, limit = pageSize, offset = current.size)
                .reversed()
                .map { it.toModel() }
        }
        if (older.isEmpty()) return false
        _messages.update { prev ->
            val cur = prev[chatId] ?: emptyList()
            prev + (chatId to (older + cur).distinctBy { it.id })
        }
        return true
    }

    suspend fun searchGlobalFts(rawQuery: String): SearchResultsBundle = withContext(Dispatchers.IO) {
        val clean = rawQuery.trim()
        if (clean.isBlank()) return@withContext SearchResultsBundle()

        val database = db
        if (database != null) {
            val contactsMatched = database.contactDao().searchContacts(clean).map { it.toModel() }
            val convsMatched = database.conversationDao().searchConversations(clean).map { it.toModel() }
            val ftsQuery = RabtaDatabase.buildFtsQuery(clean)
            val ftsMessages = if (ftsQuery.isNotBlank()) {
                runCatching { database.messageDao().searchMessagesFts(ftsQuery, 60) }
                    .getOrElse { database.messageDao().searchMessagesLike(clean, 60) }
            } else {
                database.messageDao().searchMessagesLike(clean, 60)
            }
            val msgFallback = if (ftsMessages.isEmpty()) {
                database.messageDao().searchMessagesLike(clean, 60)
            } else ftsMessages

            SearchResultsBundle(
                query = clean,
                contacts = contactsMatched,
                directChats = convsMatched.filter { it.type == ConversationType.DIRECT },
                groupChats = convsMatched.filter { it.type == ConversationType.GROUP },
                matchingMessages = msgFallback.map { it.toModel() }
            )
        } else {
            val allConvs = _conversations.value + _archivedConversations.value
            val allMsgs = _messages.value.values.flatten()
            SearchResultsBundle(
                query = clean,
                contacts = _contacts.value.filter {
                    it.name.contains(clean, true) || it.phoneNumber.contains(clean, true)
                },
                directChats = allConvs.filter {
                    it.type == ConversationType.DIRECT && (it.title.contains(clean, true) || it.recipientPhone.contains(clean, true))
                },
                groupChats = allConvs.filter {
                    it.type == ConversationType.GROUP && it.title.contains(clean, true)
                },
                matchingMessages = allMsgs.filter { it.content.contains(clean, true) }
            )
        }
    }

    suspend fun searchInChatFts(chatId: String, rawQuery: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val clean = rawQuery.trim()
        if (clean.isBlank()) return@withContext emptyList()
        val database = db
        if (database != null) {
            val ftsQuery = RabtaDatabase.buildFtsQuery(clean)
            val ftsMatches = if (ftsQuery.isNotBlank()) {
                runCatching { database.messageDao().searchInChatFts(chatId, ftsQuery) }.getOrNull()
            } else null
            val resolved = if (ftsMatches.isNullOrEmpty()) {
                database.messageDao().searchInChatLike(chatId, clean)
            } else ftsMatches
            resolved.map { it.toModel() }
        } else {
            (_messages.value[chatId] ?: emptyList()).filter { it.content.contains(clean, true) }
        }
    }

    // Archive & Unarchive (persistent via Room)
    fun setConversationArchived(chatId: String, archived: Boolean) {
        val target = (_conversations.value + _archivedConversations.value).find { it.id == chatId }
        if (target != null) {
            if (archived) {
                _conversations.value = _conversations.value.filterNot { it.id == chatId }
                _archivedConversations.value = (_archivedConversations.value.filterNot { it.id == chatId } + target.copy(isArchived = true))
            } else {
                _archivedConversations.value = _archivedConversations.value.filterNot { it.id == chatId }
                _conversations.value = listOf(target.copy(isArchived = false)) + _conversations.value.filterNot { it.id == chatId }
            }
            _archivedCount.value = _archivedConversations.value.size
        }
        db?.let { database ->
            scope.launch { database.conversationDao().setArchived(chatId, archived) }
        }
    }

    fun setConversationPinned(chatId: String, pinned: Boolean) {
        _conversations.value = _conversations.value.map {
            if (it.id == chatId) it.copy(isPinned = pinned) else it
        }
        db?.let { database ->
            scope.launch { database.conversationDao().setPinned(chatId, pinned) }
        }
    }

    fun setConversationFavorite(chatId: String, favorite: Boolean) {
        _conversations.value = _conversations.value.map {
            if (it.id == chatId) it.copy(isFavorite = favorite) else it
        }
        _archivedConversations.value = _archivedConversations.value.map {
            if (it.id == chatId) it.copy(isFavorite = favorite) else it
        }
        db?.let { database ->
            scope.launch { database.conversationDao().setFavorite(chatId, favorite) }
        }
    }

    fun setConversationMuted(chatId: String, muted: Boolean) {
        _conversations.value = _conversations.value.map {
            if (it.id == chatId) it.copy(isMuted = muted) else it
        }
        db?.let { database ->
            scope.launch { database.conversationDao().setMuted(chatId, muted) }
        }
    }

    fun setConversationUnread(chatId: String, unreadCount: Int) {
        _conversations.value = _conversations.value.map {
            if (it.id == chatId) it.copy(unreadCount = unreadCount) else it
        }
        db?.let { database ->
            scope.launch { database.conversationDao().setUnreadCount(chatId, unreadCount) }
        }
    }

    fun deleteConversation(chatId: String) {
        _conversations.value = _conversations.value.filterNot { it.id == chatId }
        _archivedConversations.value = _archivedConversations.value.filterNot { it.id == chatId }
        _archivedCount.value = _archivedConversations.value.size
        _messages.update { it - chatId }
        db?.let { database ->
            scope.launch {
                database.messageDao().clearChatMessages(chatId)
                database.conversationDao().deleteById(chatId)
            }
        }
    }

    fun clearChatMessages(chatId: String) {
        _messages.update { it + (chatId to emptyList()) }
        db?.let { database ->
            scope.launch { database.messageDao().clearChatMessages(chatId) }
        }
    }

    fun setChatDisappearingTimer(chatId: String, seconds: Long) {
        _conversations.value = _conversations.value.map {
            if (it.id == chatId) it.copy(disappearingSeconds = seconds) else it
        }
        db?.let { database ->
            scope.launch { database.conversationDao().setDisappearingTimer(chatId, seconds) }
        }
    }

    fun getChatEncryptionInfo(chatId: String): ChatEncryptionInfo {
        // No user-visible encryption claim until the two-phone test passes.
        // safetyNumber stays empty: there is no verified peer-key comparison
        // UI yet, and inventing a number would be a fake. The fingerprint is
        // this device's real identity public key fingerprint.
        return ChatEncryptionInfo(
            chatId = chatId,
            protocolName = "Message text is encrypted on this phone before cloud storage (ciphertext only); not yet verified end-to-end on two real phones. Metadata (chat members, sender name, time) is visible to the server, and chats on this phone are in a plain local database.",
            safetyNumber = "",
            localIdentityFingerprint = getDeviceKeyFingerprint(),
            groupKeyId = null,
            zeroKnowledgeVerified = false
        )
    }

    // Preferences Setters
    fun setLanguage(language: AppLanguage) {
        _currentLanguage.value = language
        prefsManager?.let { scope.launch { it.setLanguage(language) } }
    }

    fun setThemeMode(dark: Boolean?) {
        val mode = when (dark) {
            null -> ThemeMode.SYSTEM
            false -> ThemeMode.LIGHT
            true -> ThemeMode.DARK
        }
        _themeMode.value = mode
        _isDarkTheme.value = dark
        prefsManager?.let { scope.launch { it.setThemeMode(mode) } }
    }

    fun setReadReceipts(enabled: Boolean) {
        _userPreferences.value = _userPreferences.value.copy(readReceiptsEnabled = enabled)
        prefsManager?.let { scope.launch { it.setReadReceipts(enabled) } }
    }

    fun setLastSeenVisibility(scopeVal: VisibilityScope) {
        _userPreferences.value = _userPreferences.value.copy(lastSeenVisibility = scopeVal)
        prefsManager?.let { scope.launch { it.setLastSeenVisibility(scopeVal) } }
        syncPrivacyVisibilityToCloud()
    }

    fun setProfilePhotoVisibility(scopeVal: VisibilityScope) {
        _userPreferences.value = _userPreferences.value.copy(profilePhotoVisibility = scopeVal)
        prefsManager?.let { scope.launch { it.setProfilePhotoVisibility(scopeVal) } }
        syncPrivacyVisibilityToCloud()
    }

    /** Visibility settings must reach Firestore, not stay local-only. */
    private fun syncPrivacyVisibilityToCloud() {
        val repo = userProfileRepo ?: return
        if (activeCloudUid == null) return
        val prefs = _userPreferences.value
        val user = _currentUser.value
        scope.launch {
            repo.updatePrivacyVisibility(
                phoneNumber = prefs.currentUserPhone.ifBlank { user.phoneNumber },
                displayName = user.name,
                photoUri = user.avatarUrl,
                statusBio = user.statusBio,
                profilePhotoVisibility = prefs.profilePhotoVisibility.name,
                lastSeenVisibility = prefs.lastSeenVisibility.name,
                statusPrivacyScope = prefs.statusPrivacyScope.name
            )
        }
    }

    fun setDisappearingDefault(seconds: Long) {
        _userPreferences.value = _userPreferences.value.copy(disappearingDefaultSeconds = seconds)
        prefsManager?.let { scope.launch { it.setDisappearingDefault(seconds) } }
    }

    fun setSecurityNotifications(enabled: Boolean) {
        _userPreferences.value = _userPreferences.value.copy(securityNotificationsEnabled = enabled)
        prefsManager?.let { scope.launch { it.setSecurityNotifications(enabled) } }
    }

    /**
     * On-device security alert for PIN/app-lock changes, only when the user
     * left security notifications on. This is what the Security
     * Notifications toggle actually controls.
     */
    private fun postSecurityNotification(title: String, body: String) {
        val ctx = context ?: return
        val prefs = _userPreferences.value
        if (!prefs.securityNotificationsEnabled || !prefs.notifySecurityAlerts) return
        // Helper does short blocking preference/DB reads; keep off UI thread.
        scope.launch { RabtaNotificationHelper.showSecurityNotification(ctx, title, body) }
    }

    /**
     * Sets/changes/disables the PIN. Callers (Settings UI) must verify the
     * current PIN first when one exists and require confirm-entry for a
     * new PIN; this function stores only a salted PBKDF2 hash and resets
     * the failed-attempt lockout.
     */
    fun setTwoStepPin(enabled: Boolean, pin: String, notify: Boolean = true) {
        val wasEnabled = _userPreferences.value.twoStepEnabled
        val salted = if (enabled && pin.isNotBlank()) PinHasher.hashNewPin(pin.trim()) else null
        _userPreferences.value = _userPreferences.value.copy(
            twoStepEnabled = enabled,
            twoStepPinHash = salted?.hashBase64 ?: "",
            twoStepPinSalt = salted?.saltBase64 ?: "",
            pinFailedAttempts = 0,
            pinLockoutUntilEpoch = 0L,
            appLockEnabled = if (enabled) _userPreferences.value.appLockEnabled else false
        )
        prefsManager?.let {
            scope.launch {
                it.setTwoStepPinHash(
                    enabled,
                    salted?.hashBase64 ?: "",
                    salted?.saltBase64 ?: ""
                )
                if (!enabled) it.setAppLockEnabled(false)
            }
        }
        if (notify) postSecurityNotification(
            title = "Rabta security",
            body = when {
                enabled && wasEnabled -> "Your Rabta PIN was changed on this phone."
                enabled -> "Rabta PIN protection was turned on on this phone."
                else -> "Rabta PIN protection was turned off on this phone."
            }
        )
    }

    fun setMediaVisibility(enabled: Boolean) {
        _userPreferences.value = _userPreferences.value.copy(mediaVisibilityEnabled = enabled)
        prefsManager?.let { scope.launch { it.setMediaVisibility(enabled) } }
    }

    fun updateNotificationSettings(messages: Boolean, groups: Boolean, calls: Boolean, security: Boolean) {
        _userPreferences.value = _userPreferences.value.copy(
            notifyMessages = messages,
            notifyGroups = groups,
            notifyCalls = calls,
            notifySecurityAlerts = security
        )
        prefsManager?.let { scope.launch { it.updateNotificationSettings(messages, groups, calls, security) } }
    }

    fun setAutoSimFallback(enabled: Boolean) {
        _userPreferences.value = _userPreferences.value.copy(autoSimFallbackEnabled = enabled)
        prefsManager?.let { scope.launch { it.setAutoSimFallback(enabled) } }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        val changed = _userPreferences.value.appLockEnabled != enabled
        _userPreferences.value = _userPreferences.value.copy(appLockEnabled = enabled)
        prefsManager?.let { scope.launch { it.setAppLockEnabled(enabled) } }
        if (changed) {
            postSecurityNotification(
                title = "Rabta security",
                body = if (enabled) {
                    "Rabta App Lock was turned on. Your PIN will be asked when you return to Rabta."
                } else {
                    "Rabta App Lock was turned off on this phone."
                }
            )
        }
    }

    fun setSilenceUnknownCallers(enabled: Boolean) {
        _userPreferences.value = _userPreferences.value.copy(silenceUnknownCallers = enabled)
        prefsManager?.let { scope.launch { it.setSilenceUnknownCallers(enabled) } }
    }

    fun setStatusPrivacyScope(scopeVal: VisibilityScope) {
        _userPreferences.value = _userPreferences.value.copy(statusPrivacyScope = scopeVal)
        prefsManager?.let { scope.launch { it.setStatusPrivacyScope(scopeVal) } }
        syncPrivacyVisibilityToCloud()
    }

    fun setEnterIsSend(enabled: Boolean) {
        _userPreferences.value = _userPreferences.value.copy(enterIsSend = enabled)
        prefsManager?.let { scope.launch { it.setEnterIsSend(enabled) } }
    }

    fun setChatFontScale(scale: String) {
        _userPreferences.value = _userPreferences.value.copy(chatFontScale = scale)
        prefsManager?.let { scope.launch { it.setChatFontScale(scale) } }
    }

    fun recordTermsAcceptance(version: String = TERMS_VERSION) {
        val now = System.currentTimeMillis()
        _userPreferences.value = _userPreferences.value.copy(
            termsAcceptedVersion = version,
            termsAcceptedEpoch = now
        )
        prefsManager?.let { scope.launch { it.recordTermsAcceptance(version, now) } }
    }

    sealed interface PinVerifyResult {
        data object Success : PinVerifyResult
        data class Wrong(val attemptsLeftBeforeLockout: Int) : PinVerifyResult
        data class LockedOut(val remainingSeconds: Long) : PinVerifyResult
        data object NotSet : PinVerifyResult
    }

    /**
     * Verifies a PIN with a persisted attempt limit: 5 wrong tries lock
     * PIN entry for 30 seconds, doubling on each further wrong try up to
     * 15 minutes. The lockout survives app restart (stored in DataStore),
     * so force-closing Rabta does not reset it. A correct PIN resets the
     * counter and migrates a legacy unsalted hash to the salted format.
     */
    fun verifyTwoStepPinDetailed(candidatePin: String): PinVerifyResult {
        val prefs = _userPreferences.value
        if (!prefs.twoStepEnabled || prefs.twoStepPinHash.isBlank()) {
            return PinVerifyResult.NotSet
        }
        val now = System.currentTimeMillis()
        if (prefs.pinLockoutUntilEpoch > now) {
            return PinVerifyResult.LockedOut(
                remainingSeconds = (prefs.pinLockoutUntilEpoch - now + 999L) / 1000L
            )
        }
        val ok = PinHasher.verify(
            candidatePin = candidatePin,
            storedSaltBase64 = prefs.twoStepPinSalt,
            storedHashBase64 = prefs.twoStepPinHash
        )
        if (ok) {
            if (prefs.pinFailedAttempts != 0 || prefs.pinLockoutUntilEpoch != 0L) {
                _userPreferences.value = prefs.copy(
                    pinFailedAttempts = 0,
                    pinLockoutUntilEpoch = 0L
                )
                prefsManager?.let { scope.launch { it.setPinAttemptState(0, 0L) } }
            }
            if (PinHasher.isLegacyHash(prefs.twoStepPinSalt)) {
                // One-time migration: same PIN, now salted PBKDF2.
                val salted = PinHasher.hashNewPin(candidatePin.trim())
                _userPreferences.value = _userPreferences.value.copy(
                    twoStepPinHash = salted.hashBase64,
                    twoStepPinSalt = salted.saltBase64,
                    pinFailedAttempts = 0,
                    pinLockoutUntilEpoch = 0L
                )
                prefsManager?.let {
                    scope.launch {
                        it.setTwoStepPinHash(true, salted.hashBase64, salted.saltBase64)
                    }
                }
            }
            return PinVerifyResult.Success
        }
        val attempts = prefs.pinFailedAttempts + 1
        val lockoutUntil = if (attempts >= PIN_MAX_ATTEMPTS) {
            val doublings = (attempts - PIN_MAX_ATTEMPTS).coerceAtMost(5)
            val lockSeconds = (30L shl doublings).coerceAtMost(15L * 60L)
            now + lockSeconds * 1000L
        } else {
            0L
        }
        _userPreferences.value = prefs.copy(
            pinFailedAttempts = attempts,
            pinLockoutUntilEpoch = lockoutUntil
        )
        prefsManager?.let { scope.launch { it.setPinAttemptState(attempts, lockoutUntil) } }
        return if (lockoutUntil > now) {
            PinVerifyResult.LockedOut(remainingSeconds = (lockoutUntil - now) / 1000L)
        } else {
            PinVerifyResult.Wrong(
                attemptsLeftBeforeLockout = (PIN_MAX_ATTEMPTS - attempts).coerceAtLeast(0)
            )
        }
    }

    fun verifyTwoStepPin(candidatePin: String): Boolean =
        verifyTwoStepPinDetailed(candidatePin) is PinVerifyResult.Success

    /**
     * Local mirror of a number change that Firebase has ALREADY verified
     * by SMS OTP and applied to the account (see
     * RabtaAuthManager.applyChangeNumberCredential). There is deliberately
     * no local-only number change: typing a number here without OTP must
     * never change the account's number.
     */
    fun applyVerifiedPhoneNumberLocally(newPhone: String): Boolean {
        val trimmed = newPhone.trim()
        val normalized = PhoneNumberHelper.normalizeToE164(trimmed, _currentUser.value.country.dialCode)
            ?: return false
        val updated = _currentUser.value.copy(phoneNumber = normalized)
        _currentUser.value = updated
        _userPreferences.value = _userPreferences.value.copy(currentUserPhone = normalized)
        prefsManager?.let {
            scope.launch {
                it.updateUserProfile(
                    updated.name,
                    normalized,
                    updated.email,
                    updated.statusBio,
                    updated.accountStatus.name,
                    updated.avatarUrl
                )
            }
        }
        return true
    }

    fun exportAccountInfoSummary(): String {
        val user = _currentUser.value
        val prefs = _userPreferences.value
        val totalMsgs = _messages.value.values.sumOf { it.size }
        val totalChats = _conversations.value.size + _archivedConversations.value.size
        val formattedTerms = if (prefs.termsAcceptedEpoch > 0L) {
            SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(Date(prefs.termsAcceptedEpoch))
        } else "Pending"
        return buildString {
            appendLine("=== RABTA ACCOUNT INFORMATION REPORT ===")
            appendLine("Display Name: ${user.name}")
            appendLine("Verified Phone: ${user.phoneNumber.ifBlank { "Not set" }}")
            appendLine("Account Status: ${user.accountStatus.name}")
            appendLine("Terms Version: ${prefs.termsAcceptedVersion.ifBlank { TERMS_VERSION }} ($formattedTerms)")
            appendLine("Device Identity Fingerprint: ${getDeviceKeyFingerprint()}")
            appendLine("Rabta PIN: ${if (prefs.twoStepEnabled) "Enabled" else "Off"} • App Lock: ${if (prefs.appLockEnabled) "Enabled" else "Off"}")
            appendLine("Privacy: Photo=${prefs.profilePhotoVisibility.label}, Status=${prefs.statusPrivacyScope.label}")
            appendLine("Auto Offline SIM/SMS Fallback: ${if (prefs.autoSimFallbackEnabled) "Enabled" else "Off"}")
            appendLine("Chats: $totalChats (${_conversations.value.count { it.isFavorite }} favorites) • Messages: $totalMsgs")
            appendLine("Contacts: ${_contacts.value.size} • Calls Logged: ${_calls.value.size} • Linked Devices: none (this phone only; linking is coming soon)")
        }
    }

    /**
     * Real block: besides the contact flag, the sender's uid (resolved
     * through the phone-hash directory) and normalized phone are stored
     * in the blocked sets that [isBlockedSender] checks for every
     * incoming cloud message and that the push service checks before
     * notifying. Existing notifications from that chat are cancelled.
     * Unblocking removes the same identifiers.
     */
    fun toggleBlockedContact(contactId: String, blocked: Boolean) {
        val contact = _contacts.value.find { it.id == contactId }
        _contacts.value = _contacts.value.map {
            if (it.id == contactId) it.copy(isBlocked = blocked) else it
        }
        db?.let { database -> scope.launch { database.contactDao().setBlocked(contactId, blocked) } }
        val phone = contact?.phoneNumber.orEmpty()
        if (phone.isBlank()) return
        val normalized = normalizePhoneForBlock(phone)
        val phones = blockedPhoneSet().toMutableSet()
        if (blocked) phones += normalized else phones -= normalized
        updateBlockedSets(uids = blockedUidSet(), phones = phones)
        if (blocked) {
            context?.let { ctx ->
                (_conversations.value + _archivedConversations.value)
                    .filter {
                        it.recipientPhone.isNotBlank() &&
                            normalizePhoneForBlock(it.recipientPhone) == normalized
                    }
                    .forEach { RabtaNotificationHelper.cancelChatNotification(ctx, it.id) }
            }
        }
        // Resolve the uid in the background so group messages from this
        // sender are dropped too, not only direct-chat messages.
        val remote = chatRemoteRepo
        if (remote != null && activeCloudUid != null) {
            scope.launch {
                val peerUid = remote.lookupPeerUidByPhone(
                    phone, _currentUser.value.country.dialCode
                )
                if (!peerUid.isNullOrBlank()) {
                    val uids = blockedUidSet().toMutableSet()
                    if (blocked) uids += peerUid else uids -= peerUid
                    updateBlockedSets(uids = uids, phones = blockedPhoneSet())
                    if (blocked) {
                        context?.let { ctx ->
                            (_conversations.value + _archivedConversations.value)
                                .filter { conv ->
                                    peerUid in conv.participantUidsCsv.split(",")
                                        .map { it.trim() }
                                }
                                .forEach {
                                    RabtaNotificationHelper.cancelChatNotification(ctx, it.id)
                                }
                        }
                    }
                }
            }
        }
    }

    private fun updateBlockedSets(uids: Set<String>, phones: Set<String>) {
        val uidsCsv = uids.filter { it.isNotBlank() }.distinct().joinToString(",")
        val phonesCsv = phones.filter { it.isNotBlank() }.distinct().joinToString(",")
        _userPreferences.value = _userPreferences.value.copy(
            blockedUidsCsv = uidsCsv,
            blockedPhonesCsv = phonesCsv
        )
        prefsManager?.let { scope.launch { it.setBlockedSets(uidsCsv, phonesCsv) } }
    }

    // Linked devices are NOT implemented: there is no QR pairing, session
    // or second-device sync, so the UI says "coming soon" and no fake
    // device list exists anywhere in the app.

    /**
     * Cloud part of account deletion, run while still signed in: own
     * sent messages, chat threads, public key and push jobs (via
     * FirestoreChatRepository), plus own cloud statuses. Returns a
     * human-readable summary; failures are reported, not hidden.
     */
    suspend fun deleteOwnCloudChatAndStatusData(uid: String): Result<String> {
        val failures = mutableListOf<String>()
        val summaries = mutableListOf<String>()
        val chatRemote = chatRemoteRepo
        if (chatRemote != null) {
            chatRemote.deleteOwnCloudData(uid).fold(
                onSuccess = { summaries += it },
                onFailure = { failures += (it.localizedMessage ?: "cloud chats") }
            )
        }
        val statusRemote = statusRemoteRepo
        if (statusRemote != null) {
            val ownStatuses = _statusUpdates.value.filter { it.userId == uid }
            var deletedStatuses = 0
            ownStatuses.forEach { status ->
                statusRemote.deleteStatusInCloud(status.id).fold(
                    onSuccess = { deletedStatuses++ },
                    onFailure = { failures += "one cloud status" }
                )
            }
            if (ownStatuses.isNotEmpty()) {
                summaries += "Deleted $deletedStatuses cloud statuses."
            }
        }
        return if (failures.isEmpty()) {
            Result.success(summaries.joinToString(" "))
        } else {
            Result.failure(
                IllegalStateException(
                    (summaries + failures.distinct()).joinToString(" ")
                )
            )
        }
    }

    /**
     * Wipes everything sensitive on this phone and waits until it is
     * actually done: Room tables (chats, messages, contacts, calls,
     * statuses), account preferences incl. PIN hash/salt and blocked
     * lists, the device identity keys (KeyStore + wrapped private key),
     * the local backup file, app cache, and all notifications.
     * Used by Delete Account and by Sign Out with "clear local data".
     */
    suspend fun wipeLocalSensitiveData() {
        stopCloudChatSyncAsync()
        _messages.value = emptyMap()
        _conversations.value = emptyList()
        _archivedConversations.value = emptyList()
        _archivedCount.value = 0
        _contacts.value = emptyList()
        _calls.value = emptyList()
        _statusUpdates.value = emptyList()
        _supportTickets.value = emptyList()
        _auditLogs.value = emptyList()
        _allUsersForAdmin.value = emptyList()
        _adminSession.value = AdminSessionState()
        _currentUser.value = RabtaUser(
            id = "user_me",
            name = "Rabta User",
            phoneNumber = "",
            country = CountryList.defaultCountry,
            email = "",
            statusBio = "Available on Rabta",
            avatarUrl = "",
            accountStatus = AccountStatus.REGISTRATION_PENDING,
            isAdmin = false
        )
        _onboardingCompleted.value = false
        _userPreferences.value = _userPreferences.value.copy(
            twoStepEnabled = false,
            twoStepPinHash = "",
            twoStepPinSalt = "",
            pinFailedAttempts = 0,
            pinLockoutUntilEpoch = 0L,
            appLockEnabled = false,
            blockedUidsCsv = "",
            blockedPhonesCsv = "",
            currentUserName = "Rabta User",
            currentUserPhone = "",
            currentUserEmail = "",
            currentUserPhotoUri = "",
            backupEmail = "",
            onboardingCompleted = false
        )
        backupManager?.defaultBackupFile?.let { file ->
            if (file.exists()) runCatching { file.delete() }
        }
        withContext(Dispatchers.IO) {
            runCatching { db?.clearAllTables() }
            runCatching { context?.cacheDir?.listFiles()?.forEach { it.deleteRecursively() } }
        }
        prefsManager?.clearAllAccountPreferences()
        deviceKeyManager?.wipeKeys()
        context?.let { RabtaNotificationHelper.cancelAllNotifications(it) }
    }

    /** Backwards-compatible name; prefer [wipeLocalSensitiveData]. */
    fun deleteAccountData() {
        scope.launch { wipeLocalSensitiveData() }
    }

    fun createGroup(
        title: String,
        description: String = "",
        memberNames: List<String> = emptyList(),
        membersCount: Int? = null
    ): String {
        return createGroupInternal(
            title = title,
            description = description,
            memberNames = memberNames,
            participantNames = emptyMap(),
            membersCountOverride = membersCount
        )
    }

    /**
     * Create a group whose selected contacts actually become participants.
     * Previously only member *names* were kept and the Firestore thread
     * contained just the creator, so the group never reached anyone else.
     * Contacts not registered on Rabta (no directory uid) cannot be added
     * yet; groupMembersCount reflects real participants only.
     */
    suspend fun createGroupSynced(
        title: String,
        description: String = "",
        memberContacts: List<ContactItem>
    ): String {
        val uid = activeCloudUid
        val remote = chatRemoteRepo
        val participantNames = mutableMapOf<String, String>()
        val addedNames = mutableListOf<String>()
        if (uid != null && remote != null) {
            memberContacts.distinctBy { it.phoneNumber.replace(" ", "") }.take(49).forEach { contact ->
                val peerUid = remote.lookupPeerUidByPhone(
                    contact.phoneNumber,
                    _currentUser.value.country.dialCode
                )
                if (peerUid != null && peerUid != uid) {
                    participantNames[peerUid] = contact.name
                    addedNames.add(contact.name)
                }
            }
        }
        return createGroupInternal(
            title = title,
            description = description,
            memberNames = addedNames,
            participantNames = participantNames,
            membersCountOverride = null
        )
    }

    /**
     * Members of a group as the cloud thread knows them (names + creator).
     * Falls back to the locally stored participant uids when offline.
     */
    suspend fun groupMembers(chatId: String): List<GroupMember> {
        val uid = activeCloudUid
        val thread = chatRemoteRepo?.getChatThread(chatId)
        if (thread != null && thread.participantUids.isNotEmpty()) {
            return thread.participantUids.map { memberUid ->
                GroupMember(
                    uid = memberUid,
                    name = when {
                        memberUid == uid -> "You"
                        else -> thread.participantNames[memberUid]?.ifBlank { null }
                            ?: "Rabta User"
                    },
                    isMe = memberUid == uid,
                    isCreator = memberUid == thread.createdBy
                )
            }
        }
        val conv = (_conversations.value + _archivedConversations.value)
            .find { it.id == chatId }
        return conv?.participantUidsCsv.orEmpty()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }
            .map { memberUid ->
                GroupMember(
                    uid = memberUid,
                    name = if (memberUid == uid) "You" else "Rabta User",
                    isMe = memberUid == uid
                )
            }
    }

    /** True when the signed-in user created this group (cloud thread check). */
    suspend fun isGroupCreator(chatId: String): Boolean {
        val uid = activeCloudUid ?: return false
        return chatRemoteRepo?.getChatThread(chatId)?.createdBy == uid
    }

    /**
     * Adds a contact to an existing group. The contact must be registered on
     * Rabta (found in the directory by phone hash) and only the group creator
     * can add members - firestore.rules enforces the same server-side.
     * Returns a user-facing result message.
     */
    suspend fun addGroupMember(chatId: String, contact: ContactItem): Result<String> {
        val uid = activeCloudUid
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val remote = chatRemoteRepo
            ?: return Result.failure(IllegalStateException("Cloud sync is not available."))
        val peerUid = remote.lookupPeerUidByPhone(
            contact.phoneNumber,
            _currentUser.value.country.dialCode
        ) ?: return Result.failure(
            IllegalStateException("${contact.name} is not on Rabta yet, so they cannot be added.")
        )
        if (peerUid == uid) {
            return Result.failure(IllegalStateException("You are already in this group."))
        }
        return remote.addGroupMember(chatId, peerUid, contact.name).map { participants ->
            applyGroupParticipantsLocally(chatId, participants)
            addGroupSystemMessage(chatId, "You added ${contact.name}.")
            "${contact.name} added to the group."
        }
    }

    /** Removes a member from a group (creator only, enforced in rules too). */
    suspend fun removeGroupMember(
        chatId: String,
        memberUid: String,
        memberName: String = ""
    ): Result<String> {
        val remote = chatRemoteRepo
            ?: return Result.failure(IllegalStateException("Cloud sync is not available."))
        if (activeCloudUid == null) {
            return Result.failure(IllegalStateException("Sign in first."))
        }
        return remote.removeGroupMember(chatId, memberUid).map { participants ->
            applyGroupParticipantsLocally(chatId, participants)
            val label = memberName.ifBlank { "A member" }
            addGroupSystemMessage(chatId, "You removed $label.")
            "$label removed from the group."
        }
    }

    /**
     * Leaves a group: removes only me from the cloud thread, then drops the
     * local copy. Remaining members keep the group; if I was the last
     * member the cloud thread is deleted.
     */
    suspend fun leaveGroup(chatId: String): Result<String> {
        val remote = chatRemoteRepo
            ?: return Result.failure(IllegalStateException("Cloud sync is not available."))
        if (activeCloudUid == null) {
            return Result.failure(IllegalStateException("Sign in first."))
        }
        return remote.leaveGroup(chatId).map {
            cloudMessageObserverJobs.remove(chatId)?.cancel()
            if (activeOpenChatId == chatId) activeOpenChatId = null
            _conversations.value = _conversations.value.filterNot { it.id == chatId }
            _archivedConversations.value =
                _archivedConversations.value.filterNot { it.id == chatId }
            db?.let { database ->
                scope.launch { database.conversationDao().deleteById(chatId) }
            }
            "You left the group."
        }
    }

    private fun applyGroupParticipantsLocally(chatId: String, participants: List<String>) {
        val csv = participants.joinToString(",")
        _conversations.value = _conversations.value.map {
            if (it.id == chatId) it.copy(
                participantUidsCsv = csv,
                groupMembersCount = participants.size
            ) else it
        }
        _archivedConversations.value = _archivedConversations.value.map {
            if (it.id == chatId) it.copy(
                participantUidsCsv = csv,
                groupMembersCount = participants.size
            ) else it
        }
        db?.let { database ->
            scope.launch {
                database.conversationDao().updateCloudParticipants(
                    chatId = chatId,
                    participantUidsCsv = csv,
                    syncedAtEpoch = System.currentTimeMillis()
                )
                val entity = database.conversationDao().getById(chatId)
                if (entity != null) {
                    database.conversationDao().upsert(
                        entity.copy(groupMembersCount = participants.size)
                    )
                }
            }
        }
    }

    private fun addGroupSystemMessage(chatId: String, text: String) {
        val now = System.currentTimeMillis()
        val msg = ChatMessage(
            id = "msg_grp_sys_$now",
            chatId = chatId,
            senderId = "system",
            senderName = "Rabta",
            content = text,
            timestamp = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now)),
            timestampEpoch = now,
            isFromMe = false,
            status = MessageStatus.SENT
        )
        _messages.update { it + (chatId to ((it[chatId] ?: emptyList()) + msg)) }
        db?.let { database ->
            scope.launch { database.messageDao().insert(msg.toEntity()) }
        }
    }

    private fun createGroupInternal(
        title: String,
        description: String,
        memberNames: List<String>,
        participantNames: Map<String, String>,
        membersCountOverride: Int?
    ): String {
        val id = "group_${System.currentTimeMillis()}"
        val uid = activeCloudUid
        val participantUids = (listOfNotNull(uid) + participantNames.keys).distinct()
        val count = membersCountOverride
            ?: if (participantUids.isNotEmpty()) participantUids.size
            else memberNames.size + 1
        val memberSummary = if (memberNames.isNotEmpty()) {
            "Members: ${(listOf("You") + memberNames).joinToString(", ")}"
        } else {
            "Group created"
        }
        val initialSnippet = description.trim().ifBlank { memberSummary }
        val conv = Conversation(
            id = id,
            title = title,
            type = ConversationType.GROUP,
            lastMessage = initialSnippet,
            lastMessageTime = "Just now",
            groupMembersCount = count,
            // Default disappearing timer applies to new chats.
            disappearingSeconds = _userPreferences.value.disappearingDefaultSeconds,
            participantUidsCsv = participantUids.joinToString(",")
        )
        _conversations.value = listOf(conv) + _conversations.value
        val now = System.currentTimeMillis()
        val timeLabel = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now))
        val welcomeMsg = ChatMessage(
            id = "msg_grp_$now",
            chatId = id,
            senderId = uid ?: _currentUser.value.id,
            senderName = _currentUser.value.name,
            content = buildString {
                append("Created group \"$title\".")
                if (description.isNotBlank()) append("\nDescription: ${description.trim()}")
                if (memberNames.isNotEmpty()) append("\nAdded: ${memberNames.joinToString(", ")}")
            },
            timestamp = timeLabel,
            timestampEpoch = now,
            isFromMe = true,
            status = if (uid != null && chatRemoteRepo != null) MessageStatus.SENDING else MessageStatus.SENT,
            isPendingSync = uid != null && chatRemoteRepo != null
        )
        _messages.update { it + (id to listOf(welcomeMsg)) }
        val namesForCloud = buildMap {
            if (uid != null) put(uid, _currentUser.value.name.ifBlank { "Me" })
            putAll(participantNames)
        }
        db?.let { database ->
            scope.launch {
                database.conversationDao().upsert(conv.toEntity())
                database.messageDao().insert(welcomeMsg.toEntity())
                if (uid != null && chatRemoteRepo != null && isNetworkAvailable()) {
                    chatRemoteRepo.sendMessageToCloud(
                        message = welcomeMsg,
                        conversationTitle = title,
                        conversationType = ConversationType.GROUP,
                        participantUids = participantUids,
                        participantNames = namesForCloud,
                        disappearingSeconds = conv.disappearingSeconds
                    ).onSuccess {
                        val syncedEpoch = System.currentTimeMillis()
                        database.messageDao().markSyncedToCloud(welcomeMsg.id, syncedEpoch, MessageStatus.SENT.name)
                        database.conversationDao().updateRemoteSyncedAt(id, syncedEpoch)
                        _messages.update { prev ->
                            val list = prev[id] ?: return@update prev
                            prev + (id to list.map {
                                if (it.id == welcomeMsg.id) it.copy(
                                    status = MessageStatus.SENT,
                                    isPendingSync = false,
                                    cloudSyncedAtEpoch = syncedEpoch
                                ) else it
                            })
                        }
                    }
                    attachCloudMessageListener(id, uid)
                }
            }
        }
        return id
    }

    suspend fun openOrCreateSyncedDirectChat(name: String, phone: String): String {
        val uid = activeCloudUid
        val remote = chatRemoteRepo
        val peerProfile = if (uid != null && remote != null && phone.isNotBlank()) {
            remote.lookupPeerProfileByPhone(phone, _currentUser.value.country.dialCode)
        } else null
        val peerUid = peerProfile?.uid
        // Honor the peer's profile-photo visibility: NOBODY never shows,
        // MY_CONTACTS only when the peer is in my contacts.
        val peerInMyContacts = _contacts.value.any {
            it.phoneNumber.replace(" ", "") == phone.replace(" ", "")
        }
        val publishedPeerPhoto = when {
            peerProfile == null -> ""
            peerProfile.profilePhotoVisibility == "NOBODY" -> ""
            peerProfile.profilePhotoVisibility == "MY_CONTACTS" && !peerInMyContacts -> ""
            else -> peerProfile.photoUri
        }
        // The published photo may be an inline JPEG thumbnail; decode it to a
        // local file the image loader can show in the chat list and header.
        val peerAvatarUrl = if (peerProfile != null && publishedPeerPhoto.isNotBlank()) {
            withContext(Dispatchers.IO) {
                ProfilePhotoCodec.materializePeerPhoto(context, peerProfile.uid, publishedPeerPhoto)
            }
        } else ""
        if (peerProfile != null && peerProfile.statusBio.isNotBlank()) {
            val matching = _contacts.value.find {
                it.phoneNumber.replace(" ", "") == phone.replace(" ", "")
            }
            if (matching != null && matching.statusBio != peerProfile.statusBio) {
                _contacts.value = _contacts.value.map {
                    if (it.id == matching.id) it.copy(statusBio = peerProfile.statusBio) else it
                }
                db?.let { database ->
                    scope.launch {
                        database.contactDao().updateStatusBio(matching.id, peerProfile.statusBio)
                    }
                }
            }
        }

        val cleanPhone = phone.replace(" ", "")
        val existing = (_conversations.value + _archivedConversations.value).find {
            (cleanPhone.isNotBlank() && it.recipientPhone.replace(" ", "") == cleanPhone) ||
                it.title.equals(name, true) ||
                (peerUid != null && uid != null && it.id == FirestoreChatRepository.deterministicDirectChatId(uid, peerUid))
        }
        val chatId = if (existing != null) {
            if (existing.isArchived) setConversationArchived(existing.id, false)
            // Also clears the avatar when the peer hid their photo (NOBODY /
            // MY_CONTACTS); a failed lookup (peerProfile == null) keeps it.
            if (peerProfile != null && existing.avatarUrl != peerAvatarUrl) {
                _conversations.value = _conversations.value.map {
                    if (it.id == existing.id) it.copy(avatarUrl = peerAvatarUrl) else it
                }
                _archivedConversations.value = _archivedConversations.value.map {
                    if (it.id == existing.id) it.copy(avatarUrl = peerAvatarUrl) else it
                }
                db?.let { database ->
                    scope.launch { database.conversationDao().updateAvatarUrl(existing.id, peerAvatarUrl) }
                }
            }
            existing.id
        } else if (uid != null && peerUid != null) {
            val deterministicId = FirestoreChatRepository.deterministicDirectChatId(uid, peerUid)
            val participantCsv = listOf(uid, peerUid).distinct().sorted().joinToString(",")
            val now = System.currentTimeMillis()
            val timeLabel = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now))
            val conv = Conversation(
                id = deterministicId,
                title = name,
                avatarUrl = peerAvatarUrl,
                recipientPhone = phone,
                lastMessage = "Chat started",
                lastMessageTime = timeLabel,
                disappearingSeconds = _userPreferences.value.disappearingDefaultSeconds,
                participantUidsCsv = participantCsv,
                remoteSyncedAtEpoch = now
            )
            _conversations.value = listOf(conv) + _conversations.value
            db?.let { database ->
                withContext(Dispatchers.IO) {
                    database.conversationDao().upsert(conv.toEntity())
                }
            }
            deterministicId
        } else {
            openOrCreateChatForContact(name, phone)
        }

        if (uid != null && remote != null) {
            val participants = listOfNotNull(uid, peerUid).distinct().sorted()
            val participantNames = buildMap {
                put(uid, _currentUser.value.name.ifBlank { "Me" })
                if (peerUid != null && name.isNotBlank()) put(peerUid, name)
            }
            remote.ensureChatThread(
                chatId = chatId,
                title = name.ifBlank { "Rabta Chat" },
                type = ConversationType.DIRECT,
                participantUids = participants,
                participantNames = participantNames,
                disappearingSeconds = _userPreferences.value.disappearingDefaultSeconds
            )
            db?.let { database ->
                withContext(Dispatchers.IO) {
                    database.conversationDao().updateCloudParticipants(
                        chatId = chatId,
                        participantUidsCsv = participants.joinToString(","),
                        syncedAtEpoch = System.currentTimeMillis()
                    )
                }
            }
            attachCloudMessageListener(chatId, uid)
        }
        return chatId
    }

    fun openOrCreateChatForContact(name: String, phone: String): String {
        val cleanPhone = phone.replace(" ", "")
        val existing = (_conversations.value + _archivedConversations.value).find {
            (cleanPhone.isNotBlank() && it.recipientPhone.replace(" ", "") == cleanPhone) ||
                it.title.equals(name, true)
        }
        if (existing != null) {
            if (existing.isArchived) setConversationArchived(existing.id, false)
            return existing.id
        }
        val id = "chat_${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val timeLabel = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now))
        val conv = Conversation(
            id = id,
            title = name,
            recipientPhone = phone,
            lastMessage = "Chat started",
            lastMessageTime = "Just now",
            disappearingSeconds = _userPreferences.value.disappearingDefaultSeconds,
            participantUidsCsv = activeCloudUid.orEmpty()
        )
        val systemMsg = ChatMessage(
            id = "msg_init_$now",
            chatId = id,
            senderId = "system",
            senderName = "Rabta",
            content = "Chat started. Never share your verification code with anyone.",
            timestamp = timeLabel,
            timestampEpoch = now,
            isFromMe = false
        )
        _conversations.value = listOf(conv) + _conversations.value
        _messages.update { it + (id to listOf(systemMsg)) }
        val contactAlreadyCached = _contacts.value.any {
            (cleanPhone.isNotBlank() && it.phoneNumber.replace(" ", "") == cleanPhone) ||
                it.name.equals(name, true)
        }
        val cachedContact = if (!contactAlreadyCached && name.isNotBlank()) {
            ContactItem(
                id = "contact_${now}",
                name = name,
                phoneNumber = phone,
                countryName = _currentUser.value.country.name,
                countryFlag = _currentUser.value.country.flag,
                statusBio = "Available on Rabta"
            ).also { item ->
                _contacts.value = listOf(item) + _contacts.value
            }
        } else null
        db?.let { database ->
            scope.launch {
                database.conversationDao().upsert(conv.toEntity())
                database.messageDao().insert(systemMsg.toEntity())
                cachedContact?.let { ct ->
                    val normalized = PhoneNumberHelper.normalizeToE164(
                        ct.phoneNumber,
                        _currentUser.value.country.dialCode
                    ).orEmpty()
                    database.contactDao().upsert(
                        ContactEntity(
                            id = ct.id,
                            name = ct.name,
                            phoneNumber = ct.phoneNumber,
                            countryName = ct.countryName,
                            countryFlag = ct.countryFlag,
                            statusBio = ct.statusBio,
                            isBlocked = ct.isBlocked,
                            isRegisteredOnRabta = ct.isRegisteredOnRabta,
                            normalizedPhone = normalized,
                            syncedAtEpoch = now,
                            source = "CUSTOM"
                        )
                    )
                }
            }
        }
        return id
    }

    fun saveConversationDraft(chatId: String, draftText: String) {
        val cleanEpoch = if (draftText.isBlank()) 0L else System.currentTimeMillis()
        _conversations.value = _conversations.value.map {
            if (it.id == chatId) it.copy(draftText = draftText, draftUpdatedAtEpoch = cleanEpoch) else it
        }
        _archivedConversations.value = _archivedConversations.value.map {
            if (it.id == chatId) it.copy(draftText = draftText, draftUpdatedAtEpoch = cleanEpoch) else it
        }
        db?.let { database ->
            scope.launch { database.conversationDao().updateDraft(chatId, draftText, cleanEpoch) }
        }
    }

    fun refreshNetworkStatus(): Boolean {
        val online = isNetworkAvailable()
        _isNetworkOnline.value = online
        return online
    }

    private fun registerConnectivityMonitor() {
        val ctx = context ?: return
        runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _isNetworkOnline.value = true
                    scope.launch { runCatching { flushPendingOfflineMessages() } }
                }

                override fun onLost(network: Network) {
                    _isNetworkOnline.value = isNetworkAvailable()
                }
            }
            cm.registerDefaultNetworkCallback(callback)
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val ctx = context ?: return true
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    fun sendMessage(
        chatId: String,
        content: String,
        type: MessageType = MessageType.TEXT,
        voiceDuration: Int = 0,
        mediaUrl: String? = null,
        replyToMessageId: String? = null,
        replyToSnippet: String? = null,
        mediaMimeType: String? = null,
        mediaSizeBytes: Long = 0L
    ) {
        val now = System.currentTimeMillis()
        val timeLabel = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now))
        val conv = (_conversations.value + _archivedConversations.value).find { it.id == chatId }
        if (conv != null && conv.type == ConversationType.DIRECT && chatId != "chat_ai") {
            val peerUid = conv.participantUidsCsv.split(",")
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() && it != activeCloudUid }
            val peerBlocked = (peerUid != null && isBlockedSender(peerUid, chatId)) ||
                (conv.recipientPhone.isNotBlank() &&
                    normalizePhoneForBlock(conv.recipientPhone) in blockedPhoneSet())
            if (peerBlocked) return
        }
        // The local copy stays readable on this device only. The real
        // ciphertext envelope (ciphertext + one wrapped content key per
        // recipient, sender included) is built in
        // FirestoreChatRepository.sendMessageToCloud via MessageCipher
        // before anything is uploaded, so no readable message text
        // leaves the phone. If a recipient has not published a device
        // key yet, the upload fails and the message stays pending
        // instead of falling back to readable text.
        val payloadJson = "" // ciphertext envelope added at upload time

        val uid = activeCloudUid
        val remote = chatRemoteRepo
        val knownParticipants = conv?.participantUidsCsv
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val peerId = knownParticipants.firstOrNull { it != uid && it.isNotBlank() }.orEmpty()

        val expiresAt = conv?.disappearingSeconds?.takeIf { it > 0L }?.let { now + it * 1000L }
        val isOnlineNow = isNetworkAvailable() || chatId == "chat_ai"
        // Clock (SENDING) until Firestore accepts the message; one tick
        // (SENT) only after that. Local-only chats have no server ack.
        val initialStatus = when {
            chatId == "chat_ai" -> MessageStatus.SENT
            !isOnlineNow -> MessageStatus.SENDING
            uid != null && remote != null -> MessageStatus.SENDING
            else -> MessageStatus.SENT
        }
        val pendingSync = !isOnlineNow || (uid != null && remote != null && chatId != "chat_ai")

        val newMessage = ChatMessage(
            id = "msg_${now}_${UUID.randomUUID().toString().take(8)}",
            chatId = chatId,
            senderId = uid ?: _currentUser.value.id,
            senderName = _currentUser.value.name,
            content = content,
            timestamp = timeLabel,
            timestampEpoch = now,
            type = type,
            isFromMe = true,
            status = initialStatus,
            mediaUrl = mediaUrl,
            voiceDurationSeconds = voiceDuration,
            replyToMessageId = replyToMessageId,
            replyToSnippet = replyToSnippet,
            encryptedPayloadJson = payloadJson,
            isPendingSync = pendingSync,
            expiresAtEpoch = expiresAt,
            mediaMimeType = mediaMimeType,
            mediaSizeBytes = mediaSizeBytes,
            receiverId = peerId
        )

        val snapshotBeforeReply = (_messages.value[chatId] ?: emptyList()) + newMessage
        _messages.update { prev ->
            prev + (chatId to ((prev[chatId] ?: emptyList()) + newMessage))
        }

        _conversations.value = _conversations.value.map { c ->
            if (c.id == chatId) c.copy(lastMessage = content, lastMessageTime = timeLabel, draftText = "", draftUpdatedAtEpoch = 0L) else c
        }

        db?.let { database ->
            scope.launch {
                database.messageDao().insert(newMessage.toEntity())
                database.conversationDao().updateLastMessage(chatId, content, timeLabel, now)
                database.conversationDao().updateDraft(chatId, "", 0L)
            }
        }

        if (isOnlineNow) {
            scope.launch {
                if (chatId != "chat_ai" && uid != null && remote != null) {
                    val resolvedParticipants = if (knownParticipants.isNotEmpty()) {
                        (knownParticipants + uid).distinct()
                    } else {
                        val discoveredPeer = conv?.recipientPhone?.takeIf { it.isNotBlank() }?.let { phone ->
                            remote.lookupPeerUidByPhone(phone, _currentUser.value.country.dialCode)
                        }
                        listOfNotNull(uid, discoveredPeer).distinct()
                    }
                    val namesMap = buildMap {
                        put(uid, _currentUser.value.name.ifBlank { "Me" })
                        resolvedParticipants.filter { it != uid }.forEach { otherUid ->
                            conv?.title?.takeIf { it.isNotBlank() }?.let { put(otherUid, it) }
                        }
                    }
                    val uploadRes = remote.sendMessageToCloud(
                        message = newMessage,
                        conversationTitle = conv?.title ?: "Rabta Chat",
                        conversationType = conv?.type ?: ConversationType.DIRECT,
                        participantUids = resolvedParticipants,
                        participantNames = namesMap,
                        disappearingSeconds = conv?.disappearingSeconds ?: 0L
                    )
                    if (uploadRes.isSuccess) {
                        val syncedEpoch = System.currentTimeMillis()
                        // One tick: on the server, not yet delivered to the
                        // peer device. Never fake DELIVERED/READ locally,
                        // even when the peer is not on Rabta yet.
                        val finalStatus = MessageStatus.SENT
                        _messages.update { prev ->
                            val list = prev[chatId] ?: emptyList()
                            prev + (chatId to list.map {
                                if (it.id == newMessage.id) {
                                    it.copy(
                                        status = finalStatus,
                                        isPendingSync = false,
                                        cloudSyncedAtEpoch = syncedEpoch
                                    )
                                } else it
                            })
                        }
                        db?.messageDao()?.markSyncedToCloud(newMessage.id, syncedEpoch, finalStatus.name)
                        if (resolvedParticipants.isNotEmpty()) {
                            db?.conversationDao()?.updateCloudParticipants(
                                chatId = chatId,
                                participantUidsCsv = resolvedParticipants.joinToString(","),
                                syncedAtEpoch = syncedEpoch
                            )
                        }
                    }
                } else {
                    // Local-only or Rabta AI conversation. Only the AI chat
                    // may show blue ticks (it replies); a local message to a
                    // person was not delivered/read by anyone.
                    delay(800)
                    val statusToSet = if (chatId == "chat_ai") MessageStatus.READ else MessageStatus.SENT
                    _messages.update { prev ->
                        val list = prev[chatId] ?: emptyList()
                        prev + (chatId to list.map { if (it.id == newMessage.id) it.copy(status = statusToSet, isPendingSync = false) else it })
                    }
                    db?.messageDao()?.updatePendingSyncAndStatus(newMessage.id, false, statusToSet.name)

                    if (chatId == "chat_ai") {
                        val replyMessage = RabtaAiService.generateAiChatResponse(content, snapshotBeforeReply)
                        _messages.update { prev ->
                            prev + (chatId to ((prev[chatId] ?: emptyList()) + replyMessage))
                        }
                        _conversations.value = _conversations.value.map { c ->
                            if (c.id == chatId) c.copy(lastMessage = replyMessage.content, lastMessageTime = "Just now") else c
                        }
                        db?.let { database ->
                            database.messageDao().insert(replyMessage.toEntity())
                            database.conversationDao().updateLastMessage(chatId, replyMessage.content, "Just now", System.currentTimeMillis())
                        }
                    }
                }
            }
        }
    }

    suspend fun flushPendingOfflineMessages(): Int = withContext(Dispatchers.IO) {
        val database = db ?: return@withContext 0
        if (!isNetworkAvailable()) return@withContext 0
        val pending = database.messageDao().getPendingSyncMessages()
        if (pending.isEmpty()) return@withContext 0
        val uid = activeCloudUid
        val remote = chatRemoteRepo
        var syncedCount = 0

        pending.forEach { entity ->
            val msgModel = entity.toModel()
            val conv = database.conversationDao().getById(entity.chatId)?.toModel()
            val uploaded = if (uid != null && remote != null && entity.chatId != "chat_ai") {
                val participants = conv?.participantUidsCsv
                    ?.split(",")
                    ?.map { it.trim() }
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                    .let { (it + uid).distinct() }
                remote.sendMessageToCloud(
                    message = msgModel.copy(senderId = uid),
                    conversationTitle = conv?.title ?: "Rabta Chat",
                    conversationType = conv?.type ?: ConversationType.DIRECT,
                    participantUids = participants,
                    disappearingSeconds = conv?.disappearingSeconds ?: 0L
                ).isSuccess
            } else {
                true
            }

            if (uploaded) {
                val nowEpoch = System.currentTimeMillis()
                val nextStatus = if (entity.chatId == "chat_ai") {
                    MessageStatus.READ
                } else {
                    MessageStatus.SENT
                }
                database.messageDao().markSyncedToCloud(entity.messageId, nowEpoch, nextStatus.name)
                _messages.update { prev ->
                    val list = prev[entity.chatId] ?: return@update prev
                    prev + (entity.chatId to list.map {
                        if (it.id == entity.messageId) {
                            it.copy(status = nextStatus, isPendingSync = false, cloudSyncedAtEpoch = nowEpoch)
                        } else it
                    })
                }
                syncedCount++
            }
        }
        syncedCount
    }

    suspend fun purgeExpiredMessages(): Int = withContext(Dispatchers.IO) {
        val database = db ?: return@withContext 0
        val now = System.currentTimeMillis()
        val removed = database.messageDao().deleteExpiredMessages(now)
        if (removed > 0) {
            _messages.update { prev ->
                prev.mapValues { (_, list) ->
                    list.filter { it.expiresAtEpoch == null || it.expiresAtEpoch > now }
                }
            }
        }
        removed
    }

    fun reactToMessage(chatId: String, messageId: String, emoji: String?) {
        _messages.update { prev ->
            val currentList = prev[chatId] ?: return@update prev
            prev + (chatId to currentList.map { if (it.id == messageId) it.copy(reaction = emoji) else it })
        }
        db?.let { scope.launch { it.messageDao().updateReaction(messageId, emoji) } }
        if (activeCloudUid != null && chatId != "chat_ai") {
            scope.launch {
                chatRemoteRepo?.updateMessageReactionInCloud(chatId, messageId, emoji)
            }
        }
    }

    fun toggleStarMessage(chatId: String, messageId: String) {
        var nextStarred = false
        _messages.update { prev ->
            val currentList = prev[chatId] ?: return@update prev
            prev + (chatId to currentList.map {
                if (it.id == messageId) {
                    nextStarred = !it.isStarred
                    it.copy(isStarred = nextStarred)
                } else it
            })
        }
        refreshStarredMessagesSnapshot()
        db?.let { scope.launch { it.messageDao().updateStarred(messageId, nextStarred) } }
    }

    fun togglePinMessage(chatId: String, messageId: String) {
        var nextPinned = false
        _messages.update { prev ->
            val currentList = prev[chatId] ?: return@update prev
            prev + (chatId to currentList.map {
                if (it.id == messageId) {
                    nextPinned = !it.isPinned
                    it.copy(isPinned = nextPinned)
                } else it
            })
        }
        db?.let { scope.launch { it.messageDao().updatePinned(messageId, nextPinned) } }
    }

    fun editMessage(chatId: String, messageId: String, newContent: String) {
        val clean = newContent.trim()
        if (clean.isBlank()) return
        val editedAt = System.currentTimeMillis()
        _messages.update { prev ->
            val currentList = prev[chatId] ?: return@update prev
            prev + (chatId to currentList.map {
                if (it.id == messageId) it.copy(content = clean, editedAtEpoch = editedAt) else it
            })
        }
        db?.let { scope.launch { it.messageDao().editMessageContent(messageId, clean, editedAt) } }
        if (activeCloudUid != null && chatId != "chat_ai") {
            scope.launch {
                chatRemoteRepo?.updateMessageContentInCloud(chatId, messageId, clean, editedAt)
            }
        }
    }

    fun forwardMessage(targetChatId: String, sourceMessage: ChatMessage) {
        val cleanContent = if (sourceMessage.type == MessageType.POLL) {
            "↪️ Forwarded Poll:\n${sourceMessage.content}"
        } else {
            "↪️ Forwarded:\n${sourceMessage.content}"
        }
        val forwardType = if (sourceMessage.type == MessageType.POLL) MessageType.TEXT else sourceMessage.type
        sendMessage(
            chatId = targetChatId,
            content = cleanContent,
            type = forwardType,
            voiceDuration = sourceMessage.voiceDurationSeconds,
            mediaUrl = sourceMessage.mediaUrl,
            mediaMimeType = sourceMessage.mediaMimeType,
            mediaSizeBytes = sourceMessage.mediaSizeBytes
        )
    }

    fun createPollMessage(chatId: String, question: String, options: List<String>) {
        val encoded = RabtaPollCodec.createNew(question, options)
        sendMessage(chatId = chatId, content = encoded, type = MessageType.POLL)
    }

    fun votePoll(chatId: String, messageId: String, optionIndex: Int) {
        val target = (_messages.value[chatId] ?: emptyList()).find { it.id == messageId } ?: return
        val updatedContent = RabtaPollCodec.toggleVote(target.content, optionIndex) ?: return
        editMessage(chatId, messageId, updatedContent)
    }

    fun logDirectCarrierSms(contactName: String, phone: String, body: String, simSlot: Int?) {
        val chatId = openOrCreateChatForContact(contactName.ifBlank { phone }, phone)
        val slotLabel = simSlot?.let { "SIM ${it + 1}" } ?: "Carrier SIM"
        val now = System.currentTimeMillis()
        val timeLabel = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now))
        val msg = ChatMessage(
            id = "sms_${now}_${UUID.randomUUID().toString().take(6)}",
            chatId = chatId,
            senderId = _currentUser.value.id,
            senderName = _currentUser.value.name,
            content = "📲 [Direct SMS via $slotLabel]\n${body.trim()}",
            timestamp = timeLabel,
            timestampEpoch = now,
            type = MessageType.TEXT,
            status = MessageStatus.SENT,
            isFromMe = true,
            isPendingSync = false
        )
        _messages.update { prev -> prev + (chatId to ((prev[chatId] ?: emptyList()) + msg)) }
        _conversations.value = _conversations.value.map { c ->
            if (c.id == chatId) c.copy(lastMessage = msg.content, lastMessageTime = timeLabel) else c
        }
        db?.let { database ->
            scope.launch {
                database.messageDao().insert(msg.toEntity())
                database.conversationDao().updateLastMessage(chatId, msg.content, timeLabel, now)
            }
        }
    }

    fun deleteMessageForMe(chatId: String, messageId: String) {
        _messages.update { prev ->
            val currentList = prev[chatId] ?: return@update prev
            prev + (chatId to currentList.filterNot { it.id == messageId })
        }
        val remaining = _messages.value[chatId] ?: emptyList()
        val lastText = remaining.lastOrNull()?.content ?: "Chat messages cleared"
        val lastTime = remaining.lastOrNull()?.timestamp ?: ""
        _conversations.value = _conversations.value.map { c ->
            if (c.id == chatId) c.copy(lastMessage = lastText, lastMessageTime = lastTime) else c
        }
        db?.let { database ->
            scope.launch {
                database.messageDao().deleteByMessageId(messageId)
                database.conversationDao().updateLastMessage(chatId, lastText, lastTime, System.currentTimeMillis())
            }
        }
    }

    fun transcribeMessage(chatId: String, messageId: String) {
        scope.launch {
            val targetMsg = (_messages.value[chatId] ?: emptyList()).find { it.id == messageId } ?: return@launch
            _messages.update { prev ->
                val list = prev[chatId] ?: return@update prev
                prev + (chatId to list.map { if (it.id == messageId) it.copy(isTranscribing = true) else it })
            }

            val result = RabtaAiService.transcribeVoiceNote(targetMsg)
            _messages.update { prev ->
                val list = prev[chatId] ?: return@update prev
                prev + (chatId to list.map { if (it.id == messageId) it.copy(isTranscribing = false, transcription = result) else it })
            }
            db?.messageDao()?.updateTranscription(messageId, result)
        }
    }

    fun addStatus(
        text: String,
        backgroundHex: Long = 0xFF085429,
        mediaUrl: String? = null,
        createdAtEpoch: Long = System.currentTimeMillis()
    ) {
        val cutoff = System.currentTimeMillis() - STATUS_TTL_MILLIS
        val newStatus = StatusUpdate(
            id = "status_${System.currentTimeMillis()}",
            // Real uid when signed in so cloud viewers/owner checks match.
            userId = activeCloudUid ?: _currentUser.value.id,
            userName = _currentUser.value.name,
            userAvatar = _currentUser.value.avatarUrl,
            textContent = text,
            mediaUrl = mediaUrl,
            timestamp = "Just now",
            createdAtEpoch = createdAtEpoch,
            // Own status is already seen by me; view count starts at 0 and
            // only real viewers (recorded in Firestore) increase it.
            isViewed = true,
            viewCount = 0,
            viewers = emptyList(),
            backgroundHex = backgroundHex
        )
        val filteredExisting = _statusUpdates.value.filter { it.createdAtEpoch > cutoff }
        _statusUpdates.value = if (newStatus.createdAtEpoch > cutoff) {
            listOf(newStatus) + filteredExisting
        } else {
            filteredExisting
        }
        db?.let { database ->
            scope.launch {
                database.callAndStatusDao().deleteExpiredStatuses(cutoff)
                database.callAndStatusDao().insertStatus(newStatus.toEntity())
            }
        }
        // Publish to Firestore with an audience from the privacy setting:
        // NOBODY = only me, MY_CONTACTS/EVERYONE = me + contacts on Rabta
        // (EVERYONE is also readable by any signed-in user via visibility).
        val uid = activeCloudUid
        val remote = statusRemoteRepo
        val chatRemote = chatRemoteRepo
        if (uid != null && remote != null && newStatus.createdAtEpoch > cutoff) {
            val visibility = _userPreferences.value.statusPrivacyScope
            scope.launch {
                val audience = mutableListOf(uid)
                if (visibility != VisibilityScope.NOBODY && chatRemote != null) {
                    _contacts.value
                        .distinctBy { it.phoneNumber.replace(" ", "") }
                        .take(100)
                        .forEach { contact ->
                            val peerUid = chatRemote.lookupPeerUidByPhone(
                                contact.phoneNumber,
                                _currentUser.value.country.dialCode
                            )
                            if (peerUid != null) audience.add(peerUid)
                        }
                }
                remote.postStatus(
                    status = newStatus,
                    visibility = visibility.name,
                    audienceUids = audience.distinct()
                )
            }
        }
    }

    suspend fun purgeExpiredStatuses(): Int = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - STATUS_TTL_MILLIS
        val removed = db?.callAndStatusDao()?.deleteExpiredStatuses(cutoff) ?: 0
        _statusUpdates.update { list -> list.filter { it.createdAtEpoch > cutoff } }
        removed
    }

    fun markStatusViewed(statusId: String) {
        val target = _statusUpdates.value.find { it.id == statusId } ?: return
        val uid = activeCloudUid
        val isOwn = target.userId == uid || target.userId == _currentUser.value.id
        if (!target.isViewed) {
            _statusUpdates.value = _statusUpdates.value.map {
                if (it.id == statusId) it.copy(isViewed = true) else it
            }
            db?.let { database -> scope.launch { database.callAndStatusDao().markStatusViewed(statusId) } }
        }
        // Record the view for the owner (real viewers list), unless this is
        // my own status or read receipts are off (WhatsApp behaviour).
        if (!isOwn && uid != null && _userPreferences.value.readReceiptsEnabled) {
            scope.launch {
                statusRemoteRepo?.markStatusViewedInCloud(statusId, _currentUser.value.name)
            }
        }
    }

    fun replyToStatus(status: StatusUpdate, replyText: String): String {
        val contactPhone = _contacts.value.find { it.name.equals(status.userName, true) }?.phoneNumber ?: ""
        val chatId = openOrCreateChatForContact(status.userName, contactPhone)
        sendMessage(
            chatId = chatId,
            content = replyText.trim(),
            type = MessageType.TEXT,
            replyToMessageId = status.id,
            replyToSnippet = "Status: ${status.textContent.take(60)}"
        )
        return chatId
    }

    fun deleteStatus(statusId: String) {
        _statusUpdates.update { list -> list.filterNot { it.id == statusId } }
        db?.let { database -> scope.launch { database.callAndStatusDao().deleteStatusById(statusId) } }
        if (activeCloudUid != null) {
            scope.launch { statusRemoteRepo?.deleteStatusInCloud(statusId) }
        }
    }

    fun reactToStatus(status: StatusUpdate, emoji: String): String {
        return replyToStatus(status, "Reacted $emoji to your status")
    }

    fun addCallRecord(
        name: String,
        phone: String,
        type: CallType,
        direction: CallDirection = CallDirection.OUTGOING,
        simSlotUsed: Int? = null
    ) {
        val newCall = CallRecord(
            id = "call_${System.currentTimeMillis()}",
            contactName = name,
            contactPhone = phone,
            type = type,
            direction = direction,
            timestamp = "Just now",
            durationSeconds = if (direction == CallDirection.MISSED) 0 else 45,
            simSlotUsed = simSlotUsed
        )
        _calls.value = listOf(newCall) + _calls.value
        db?.let { database -> scope.launch { database.callAndStatusDao().insertCall(newCall.toEntity()) } }
    }

    fun clearCallHistory() {
        _calls.value = emptyList()
        db?.let { database -> scope.launch { database.callAndStatusDao().clearCalls() } }
    }

    fun submitSupportTicket(
        fullName: String,
        email: String,
        phone: String,
        category: TicketCategory,
        subject: String,
        description: String
    ): String {
        val ticketId = "RABTA-${(10000..99999).random()}"
        val newTicket = SupportTicket(
            id = ticketId,
            fullName = fullName,
            email = email,
            phone = phone,
            category = category,
            subject = subject,
            description = description,
            status = TicketStatus.SUBMITTED,
            createdAt = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date())
        )
        _supportTickets.value = listOf(newTicket) + _supportTickets.value
        db?.let { database -> scope.launch { database.adminDao().upsertTicket(newTicket.toEntity()) } }
        return ticketId
    }

    // Server-side admin: a user is an admin only when an active
    // admins/{uid} document exists in Firestore (see AdminRepository and
    // firestore.rules). There is no admin password login at all.
    fun requestAdminMfaChallenge(): String = "" // disabled: fake local admin removed

    fun authenticateSuperAdmin(email: String, password: String, mfaCode: String): Boolean {
        // Disabled: previous admin login was local-only with a hardcoded password and
        // self-generated 2FA. Real admin is server-side (Firestore admins/{uid});
        // use refreshAdminStatus() after normal phone sign-in instead.
        _adminSession.value = AdminSessionState(isAuthenticated = false, lastAuthError = "Admin console is not available in this build.")
        return false
    }

    /**
     * Asks Firestore whether the signed-in user is an admin (admins/{uid}).
     * Sets the admin session + currentUser.isAdmin from the server answer
     * only. Returns true when this user is a verified active admin.
     */
    suspend fun refreshAdminStatus(): Boolean {
        val repo = adminRepo ?: return false
        if (activeCloudUid == null) return false
        val status = repo.checkOwnAdminStatus()
        return if (status != null) {
            _adminSession.value = AdminSessionState(
                isAuthenticated = true,
                adminEmail = _currentUser.value.email
                    .ifBlank { _currentUser.value.phoneNumber }
                    .ifBlank { status.uid },
                role = status.role,
                expiresAtEpoch = System.currentTimeMillis() + 30L * 60L * 1000L,
                lastAuthError = null
            )
            _currentUser.value = _currentUser.value.copy(isAdmin = true)
            true
        } else {
            if (_adminSession.value.isAuthenticated) {
                _adminSession.value = AdminSessionState(
                    lastAuthError = "This account is not an admin."
                )
            }
            _currentUser.value = _currentUser.value.copy(isAdmin = false)
            false
        }
    }

    /**
     * Loads the registered-user list for the admin panel from Firestore.
     * Rules allow listing users only for a verified admin; a non-admin
     * simply gets a failure and the local list stays untouched.
     */
    suspend fun loadAdminUsersFromCloud(): Result<Int> {
        val repo = adminRepo
            ?: return Result.failure(IllegalStateException("Cloud sync is not available."))
        if (!checkAdminSessionValid() && !refreshAdminStatus()) {
            return Result.failure(IllegalStateException("This account is not an admin."))
        }
        return repo.listUsersForAdmin().map { profiles ->
            _allUsersForAdmin.value = profiles.map { profile ->
                RabtaUser(
                    id = profile.uid.ifBlank { profile.id },
                    name = profile.displayName.ifBlank { "Rabta User" },
                    phoneNumber = profile.phoneNumber,
                    country = CountryList.allCountries
                        .find { it.code.equals(profile.countryCode, true) }
                        ?: CountryList.defaultCountry,
                    email = profile.email,
                    statusBio = profile.statusBio,
                    avatarUrl = "",
                    accountStatus = runCatching {
                        AccountStatus.valueOf(profile.accountStatus)
                    }.getOrDefault(AccountStatus.APPROVED),
                    isAdmin = false
                )
            }
            profiles.size
        }
    }

    /** Pushes an admin account-status change to Firestore + audit log. */
    private fun pushAdminAccountStatus(userId: String, status: AccountStatus, action: String) {
        val repo = adminRepo ?: return
        scope.launch {
            repo.setUserAccountStatus(userId, status.name)
            repo.writeAuditLog(action, userId, "Account status set to ${status.name}")
        }
    }

    fun checkAdminSessionValid(): Boolean {
        val sess = _adminSession.value
        if (!sess.isAuthenticated) return false
        if (System.currentTimeMillis() > sess.expiresAtEpoch) {
            _adminSession.value = AdminSessionState(lastAuthError = "Admin session expired after 30 minutes.")
            return false
        }
        return true
    }

    fun logoutAdmin() {
        val email = _adminSession.value.adminEmail.ifBlank { "super_admin" }
        recordAuditLog(email, "ADMIN_LOGOUT", email, "Signed out of Super Admin Console.")
        _adminSession.value = AdminSessionState()
    }

    private fun recordAuditLog(adminEmail: String, action: String, targetId: String, details: String) {
        val ts = SimpleDateFormat("MMM dd, h:mm a", Locale.getDefault()).format(Date())
        val entry = AdminAuditLog(System.currentTimeMillis(), adminEmail, action, targetId, ts, details)
        _auditLogs.value = listOf(entry) + _auditLogs.value.take(49)
        db?.let { database ->
            scope.launch {
                database.adminDao().insertAuditLog(
                    AdminAuditLogEntity(
                        adminEmail = adminEmail,
                        action = action,
                        targetId = targetId,
                        timestamp = ts,
                        details = details
                    )
                )
            }
        }
    }

    fun adminApproveUser(userId: String) {
        if (!checkAdminSessionValid()) return
        pushAdminAccountStatus(userId, AccountStatus.APPROVED, "APPROVE_USER")
        _allUsersForAdmin.value = _allUsersForAdmin.value.map {
            if (it.id == userId) it.copy(accountStatus = AccountStatus.APPROVED) else it
        }
        if (_currentUser.value.id == userId) {
            _currentUser.value = _currentUser.value.copy(accountStatus = AccountStatus.APPROVED)
            prefsManager?.let { scope.launch { it.updateUserAccountStatus(AccountStatus.APPROVED.name) } }
        }
        db?.let { scope.launch { it.adminDao().updateUserStatus(userId, AccountStatus.APPROVED.name) } }
        recordAuditLog(_adminSession.value.adminEmail.ifBlank { "admin" }, "APPROVE_USER", userId, "Approved account access")
    }

    fun adminRejectUser(userId: String) {
        if (!checkAdminSessionValid()) return
        pushAdminAccountStatus(userId, AccountStatus.REJECTED, "REJECT_USER")
        _allUsersForAdmin.value = _allUsersForAdmin.value.map {
            if (it.id == userId) it.copy(accountStatus = AccountStatus.REJECTED) else it
        }
        db?.let { scope.launch { it.adminDao().updateUserStatus(userId, AccountStatus.REJECTED.name) } }
        recordAuditLog(_adminSession.value.adminEmail.ifBlank { "admin" }, "REJECT_USER", userId, "Rejected account registration")
    }

    fun adminSuspendUser(userId: String) {
        if (!checkAdminSessionValid()) return
        pushAdminAccountStatus(userId, AccountStatus.SUSPENDED, "SUSPEND_USER")
        _allUsersForAdmin.value = _allUsersForAdmin.value.map {
            if (it.id == userId) it.copy(accountStatus = AccountStatus.SUSPENDED) else it
        }
        db?.let { scope.launch { it.adminDao().updateUserStatus(userId, AccountStatus.SUSPENDED.name) } }
        recordAuditLog(_adminSession.value.adminEmail.ifBlank { "admin" }, "SUSPEND_USER", userId, "Suspended user account")
    }

    fun adminReactivateUser(userId: String) {
        if (!checkAdminSessionValid()) return
        pushAdminAccountStatus(userId, AccountStatus.APPROVED, "REACTIVATE_USER")
        _allUsersForAdmin.value = _allUsersForAdmin.value.map {
            if (it.id == userId) it.copy(accountStatus = AccountStatus.APPROVED) else it
        }
        db?.let { scope.launch { it.adminDao().updateUserStatus(userId, AccountStatus.APPROVED.name) } }
        recordAuditLog(_adminSession.value.adminEmail.ifBlank { "admin" }, "REACTIVATE_USER", userId, "Reactivated user account")
    }

    fun adminReplyTicket(ticketId: String, reply: String, status: TicketStatus) {
        if (!checkAdminSessionValid()) return
        _supportTickets.value = _supportTickets.value.map {
            if (it.id == ticketId) it.copy(adminResponse = reply, status = status) else it
        }
        db?.let { scope.launch { it.adminDao().replyTicket(ticketId, reply, status.name) } }
        recordAuditLog(_adminSession.value.adminEmail.ifBlank { "admin" }, "REPLY_TICKET", ticketId, "Ticket updated to ${status.name}")
    }

    fun setBackupEmail(email: String) {
        val clean = email.trim()
        _userPreferences.value = _userPreferences.value.copy(backupEmail = clean)
        prefsManager?.let { scope.launch { it.setBackupEmail(clean) } }
    }

    // Encrypted Backup & Restore
    suspend fun createEncryptedBackup(
        passphrase: String,
        includeMediaMetadata: Boolean = true,
        backupEmail: String = _userPreferences.value.backupEmail
    ): BackupOperationResult {
        if (passphrase.trim().length < 6) {
            return BackupOperationResult.Failure("Enter your own backup passphrase (at least 6 characters). There is no default passphrase.")
        }
        val mgr = backupManager ?: return BackupOperationResult.Failure("Context unavailable for file backup.")
        _isBackingUp.value = true
        return withContext(Dispatchers.IO) {
            try {
                val cleanEmail = backupEmail.trim()
                if (cleanEmail.isNotBlank()) {
                    _userPreferences.value = _userPreferences.value.copy(backupEmail = cleanEmail)
                    prefsManager?.setBackupEmail(cleanEmail)
                }
                val convs = db?.conversationDao()?.observeAllConversations()?.first()
                    ?: (_conversations.value + _archivedConversations.value).map { it.toEntity() }
                val msgs = db?.messageDao()?.getAllMessagesOnce()
                    ?: _messages.value.values.flatten().map { it.toEntity() }
                val cts = _contacts.value.map {
                    ContactEntity(it.id, it.name, it.phoneNumber, it.countryName, it.countryFlag, it.statusBio, it.isBlocked, it.isRegisteredOnRabta)
                }
                val rawResult = mgr.exportEncryptedBackup(passphrase, convs, msgs, cts, includeMediaMetadata = includeMediaMetadata)
                val result = if (rawResult is BackupOperationResult.Success && cleanEmail.isNotBlank()) {
                    rawResult.copy(summary = "${rawResult.summary} • Backup Email: $cleanEmail")
                } else {
                    rawResult
                }
                if (result is BackupOperationResult.Success) {
                    _backupStatus.value = result.summary
                    prefsManager?.updateBackupSummary(result.summary)
                }
                result
            } finally {
                _isBackingUp.value = false
            }
        }
    }

    suspend fun restoreEncryptedBackup(passphrase: String, sourceFile: File? = null): BackupOperationResult {
        val mgr = backupManager ?: return BackupOperationResult.Failure("Context unavailable for restore.")
        _isBackingUp.value = true
        return withContext(Dispatchers.IO) {
            try {
                val file = sourceFile ?: mgr.defaultBackupFile
                val result = mgr.restoreEncryptedBackup(passphrase, file)
                if (result is BackupOperationResult.Restored) {
                    db?.let { database ->
                        database.conversationDao().upsertAll(result.payload.conversations)
                        database.messageDao().insertAll(result.payload.messages)
                        database.contactDao().upsertAll(result.payload.contacts)
                    }
                    _conversations.value = result.payload.conversations.filter { !it.isArchived }.map { it.toModel() }
                    _archivedConversations.value = result.payload.conversations.filter { it.isArchived }.map { it.toModel() }
                    _archivedCount.value = _archivedConversations.value.size
                    _messages.value = result.payload.messages.map { it.toModel() }.groupBy { it.chatId }
                    _backupStatus.value = result.summary
                    prefsManager?.updateBackupSummary(result.summary)
                }
                result
            } finally {
                _isBackingUp.value = false
            }
        }
    }

    fun getDefaultBackupFile(): File? = backupManager?.defaultBackupFile

    /**
     * Backup with the passphrase the user typed. There is no default or
     * built-in passphrase: a blank/short passphrase refuses to back up.
     */
    fun performBackup(userPassphrase: String) {
        if (userPassphrase.trim().length < 6) {
            _backupStatus.value = "Enter your own backup passphrase (at least 6 characters) first."
            return
        }
        scope.launch {
            createEncryptedBackup(userPassphrase)
        }
    }

    fun updateAuthenticatedUserProfile(
        uid: String,
        name: String,
        phone: String,
        country: Country,
        email: String,
        statusBio: String,
        photoUri: String
    ) {
        val cleanPhone = phone.ifBlank { "${country.dialCode} " }.trim()
        _currentUser.value = _currentUser.value.copy(
            id = uid.ifBlank { "user_me" },
            name = name.trim(),
            phoneNumber = cleanPhone,
            country = country,
            email = email.trim(),
            statusBio = statusBio.trim().ifBlank { "Connect Everyone, Everywhere 🇵🇰" },
            avatarUrl = photoUri,
            accountStatus = AccountStatus.APPROVED
        )
        _userPreferences.value = _userPreferences.value.copy(
            currentUserName = name.trim(),
            currentUserPhone = cleanPhone,
            currentUserEmail = email.trim(),
            currentUserStatusBio = _currentUser.value.statusBio,
            currentUserPhotoUri = photoUri,
            currentUserAccountStatus = AccountStatus.APPROVED.name
        )
        prefsManager?.let {
            scope.launch {
                it.updateUserProfile(
                    name = name.trim(),
                    phone = cleanPhone,
                    email = email.trim(),
                    bio = _currentUser.value.statusBio,
                    status = AccountStatus.APPROVED.name,
                    photoUri = photoUri
                )
            }
        }
    }

    fun setOnboardingCompleted(completed: Boolean) {
        _onboardingCompleted.value = completed
        _userPreferences.value = _userPreferences.value.copy(onboardingCompleted = completed)
        prefsManager?.let { scope.launch { it.setOnboardingCompleted(completed) } }
    }

    fun registerNewUser(name: String, phone: String, country: Country, email: String) {
        val fullPhone = "${country.dialCode} $phone"
        _currentUser.value = RabtaUser(
            id = "user_me",
            name = name,
            phoneNumber = fullPhone,
            country = country,
            email = email,
            accountStatus = AccountStatus.APPROVAL_PENDING,
            registrationDate = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date()),
            isAdmin = false
        )
        prefsManager?.let {
            scope.launch {
                it.updateUserProfile(name, fullPhone, email, _currentUser.value.statusBio, AccountStatus.APPROVAL_PENDING.name)
            }
        }
        db?.let { database ->
            scope.launch {
                database.adminDao().upsertUser(
                    ManagedUserEntity(
                        id = "user_me",
                        name = name,
                        phoneNumber = fullPhone,
                        countryName = country.name,
                        countryDialCode = country.dialCode,
                        countryFlag = country.flag,
                        countryCode = country.code,
                        email = email,
                        accountStatus = AccountStatus.APPROVAL_PENDING.name,
                        otpVerified = true
                    )
                )
            }
        }
    }

    fun approveCurrentUser() {
        _currentUser.value = _currentUser.value.copy(accountStatus = AccountStatus.APPROVED)
        prefsManager?.let { scope.launch { it.updateUserAccountStatus(AccountStatus.APPROVED.name) } }
    }

    fun resetToPendingApproval() {
        _currentUser.value = _currentUser.value.copy(accountStatus = AccountStatus.APPROVAL_PENDING)
        prefsManager?.let { scope.launch { it.updateUserAccountStatus(AccountStatus.APPROVAL_PENDING.name) } }
    }

    suspend fun syncDeviceContactsNow(): ContactSyncReport? {
        val ctx = context ?: return null
        val database = db ?: return null
        val hasPermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return null

        val report = ContactSyncEngine.syncContactsIntoRoom(
            context = ctx,
            database = database,
            defaultDialCode = _currentUser.value.country.dialCode
        )
        val summary = if (report.totalScanned == 0) {
            "No device contacts found • ${report.rabtaMatchedCount} on Rabta"
        } else {
            "Synced ${report.totalScanned} contacts • ${report.rabtaMatchedCount} on Rabta"
        }
        prefsManager?.updateContactSyncStatus(report.syncedAtEpoch, summary)
        return report
    }

    fun scheduleBackgroundContactSync() {
        val ctx = context ?: return
        val dialCode = _currentUser.value.country.dialCode
        ContactSyncScheduler.schedulePeriodicSync(ctx, dialCode)
        val hasPermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            ContactSyncScheduler.enqueueImmediateSync(ctx, dialCode)
        }
    }

    companion object {
        const val PIN_MAX_ATTEMPTS = 5
        const val STATUS_TTL_MILLIS = 24L * 60L * 60L * 1000L
        const val TERMS_VERSION = "v5.0.0-2026"
    }
}
