package com.example.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.communication.SimDetectionResult
import com.example.communication.SimTelecomManager
import com.example.data.CountryList
import com.example.data.RabtaAiService
import com.example.data.RabtaRepository
import com.example.data.backup.BackupOperationResult
import com.example.firebase.ChangeNumberOutcome
import com.example.firebase.FcmTokenRegistrar
import com.example.firebase.PhoneOtpSendOutcome
import com.example.firebase.RabtaAuthManager
import com.example.firebase.UserProfileRepository
import com.example.firebase.authStateFlow
import com.example.localization.AppLanguage
import com.example.model.*
import com.example.util.BackupEmailVerification
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen {
    SPLASH,
    ONBOARDING,
    EMAIL_REGISTRATION,
    PHONE_REGISTRATION,
    OTP_VERIFICATION,
    PROFILE_SETUP,
    ONBOARDING_BACKUP,
    PENDING_APPROVAL,
    MAIN,
    CHAT_DETAIL,
    ADMIN_DASHBOARD,
    SUPPORT,
    BACKUP_RESTORE,
    LANGUAGE_SETTINGS,
    SEARCH,
    ARCHIVED_CHATS,
    STARRED_MESSAGES,
    ABOUT,
    TERMS_PRIVACY,
    ACCOUNT_SECURITY,
    PRIVACY_SETTINGS,
    STORAGE_SETTINGS,
    LINKED_DEVICES,
    NOTIFICATIONS_SETTINGS;

    val requiresFirebaseAuth: Boolean
        get() = when (this) {
            SPLASH, ONBOARDING, EMAIL_REGISTRATION, PHONE_REGISTRATION, OTP_VERIFICATION, LANGUAGE_SETTINGS, ABOUT, TERMS_PRIVACY -> false
            else -> true
        }

    val requiresOnboardingComplete: Boolean
        get() = when (this) {
            SPLASH, ONBOARDING, EMAIL_REGISTRATION, PHONE_REGISTRATION, OTP_VERIFICATION,
            PROFILE_SETUP, ONBOARDING_BACKUP, PENDING_APPROVAL,
            LANGUAGE_SETTINGS, ABOUT, TERMS_PRIVACY -> false
            else -> true
        }
}

enum class MainTab {
    CHATS,
    GROUPS,
    STATUS,
    CALLS,
    SETTINGS
}

/**
 * Shown when the user taps a call button for internet calling.
 * Internet calling is NOT implemented yet (no WebRTC/signalling), so the app
 * must say so plainly and offer a real SIM call instead of a fake call screen.
 */
data class InternetCallNotice(
    val contactName: String,
    val contactPhone: String,
    val type: CallType
)

class RabtaViewModel(application: Application) : AndroidViewModel(application) {

    val repository: RabtaRepository = RabtaRepository(application.applicationContext)

    private val firebaseAvailable: Boolean = runCatching {
        FirebaseApp.getApps(application.applicationContext).isNotEmpty() ||
            FirebaseApp.initializeApp(application.applicationContext) != null
    }.getOrDefault(false)

    private val auth: FirebaseAuth? = if (firebaseAvailable) runCatching { Firebase.auth }.getOrNull() else null
    private val userProfileRepo: UserProfileRepository? =
        if (firebaseAvailable) runCatching { UserProfileRepository(application.applicationContext) }.getOrNull() else null

    private val _currentFirebaseUser = MutableStateFlow(auth?.currentUser)
    val currentFirebaseUser: StateFlow<FirebaseUser?> = _currentFirebaseUser.asStateFlow()

    val onboardingCompleted: StateFlow<Boolean> = repository.onboardingCompleted

    private val _currentScreen = MutableStateFlow(Screen.SPLASH)
    val currentScreen: StateFlow<Screen> = _currentScreen.asStateFlow()

    private val _activeTab = MutableStateFlow(MainTab.CHATS)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _activeChatId = MutableStateFlow<String?>("chat_1")
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    private val _internetCallNotice = MutableStateFlow<InternetCallNotice?>(null)
    val internetCallNotice: StateFlow<InternetCallNotice?> = _internetCallNotice.asStateFlow()

    // Group member management (add / remove / leave) + admin access result.
    // The UI shows groupActionMessage as a toast, then clears it.
    private val _groupMembers = MutableStateFlow<List<GroupMember>>(emptyList())
    val groupMembers: StateFlow<List<GroupMember>> = _groupMembers.asStateFlow()
    private val _groupMembersChatId = MutableStateFlow<String?>(null)
    val groupMembersChatId: StateFlow<String?> = _groupMembersChatId.asStateFlow()
    private val _isGroupActionBusy = MutableStateFlow(false)
    val isGroupActionBusy: StateFlow<Boolean> = _isGroupActionBusy.asStateFlow()
    private val _groupActionMessage = MutableStateFlow<String?>(null)
    val groupActionMessage: StateFlow<String?> = _groupActionMessage.asStateFlow()
    private val _adminAccessMessage = MutableStateFlow<String?>(null)
    val adminAccessMessage: StateFlow<String?> = _adminAccessMessage.asStateFlow()

    // Unified Dual-SIM Call & Direct SMS Bottom Sheet State
    enum class SimActionMode { CALL, SMS }
    data class SimSheetTarget(
        val contactName: String,
        val phoneNumber: String,
        val initialMode: SimActionMode = SimActionMode.CALL,
        val initialSmsBody: String = "",
        val fallbackReason: String? = null
    )

    private val _simSheetTarget = MutableStateFlow<SimSheetTarget?>(null)
    val simSheetTarget: StateFlow<SimSheetTarget?> = _simSheetTarget.asStateFlow()

    val isNetworkOnline: StateFlow<Boolean> = repository.isNetworkOnline

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _simDetection = MutableStateFlow(
        SimDetectionResult(false, emptyList(), "Checking SIM slots...")
    )
    val simDetection: StateFlow<SimDetectionResult> = _simDetection.asStateFlow()

    // Status preview dialog
    private val _viewingStatus = MutableStateFlow<StatusUpdate?>(null)
    val viewingStatus: StateFlow<StatusUpdate?> = _viewingStatus.asStateFlow()

    // Global FTS4 Search State
    private val _globalSearchQuery = MutableStateFlow("")
    val globalSearchQuery: StateFlow<String> = _globalSearchQuery.asStateFlow()

    private val _globalSearchResults = MutableStateFlow(SearchResultsBundle())
    val globalSearchResults: StateFlow<SearchResultsBundle> = _globalSearchResults.asStateFlow()

    // In-Chat FTS4 Search State
    private val _inChatSearchQuery = MutableStateFlow("")
    val inChatSearchQuery: StateFlow<String> = _inChatSearchQuery.asStateFlow()

    private val _inChatSearchMatches = MutableStateFlow<List<ChatMessage>>(emptyList())
    val inChatSearchMatches: StateFlow<List<ChatMessage>> = _inChatSearchMatches.asStateFlow()

    // ChatScreen UI State & Translation Flows
    private val _isChatLoading = MutableStateFlow(false)
    private val _isLoadingMoreMessages = MutableStateFlow(false)
    private val _isSendingMessage = MutableStateFlow(false)
    private val _isTranslatingChat = MutableStateFlow(false)
    private val _targetTranslationLangByChat = MutableStateFlow<Map<String, AppLanguage>>(emptyMap())
    private val _translatedMessagesByChat = MutableStateFlow<Map<String, Map<String, String>>>(emptyMap())
    private val _chatErrorMessage = MutableStateFlow<String?>(null)

    private data class ChatCoreTuple(
        val chatId: String?,
        val activeConversations: List<Conversation>,
        val archivedConversations: List<Conversation>,
        val allMessages: Map<String, List<ChatMessage>>,
        val isLoading: Boolean
    )

    private data class ChatActionTuple(
        val isLoadingMore: Boolean,
        val isSending: Boolean,
        val isTranslating: Boolean,
        val targetLangMap: Map<String, AppLanguage>,
        val translatedMap: Map<String, Map<String, String>>
    )

    private data class ChatSearchTuple(
        val query: String,
        val matches: List<ChatMessage>,
        val errorMessage: String?
    )

    val chatScreenUiState: StateFlow<ChatScreenUiState> = combine(
        combine(
            _activeChatId,
            repository.conversations,
            repository.archivedConversations,
            repository.messages,
            _isChatLoading
        ) { chatId, activeConvs, archivedConvs, allMsgs, isLoading ->
            ChatCoreTuple(chatId, activeConvs, archivedConvs, allMsgs, isLoading)
        },
        combine(
            _isLoadingMoreMessages,
            _isSendingMessage,
            _isTranslatingChat,
            _targetTranslationLangByChat,
            _translatedMessagesByChat
        ) { isLoadingMore, isSending, isTranslating, targetLangMap, translatedMap ->
            ChatActionTuple(isLoadingMore, isSending, isTranslating, targetLangMap, translatedMap)
        },
        combine(
            _inChatSearchQuery,
            _inChatSearchMatches,
            _chatErrorMessage
        ) { query, matches, err ->
            ChatSearchTuple(query, matches, err)
        }
    ) { core, actions, search ->
        val cid = core.chatId.orEmpty()
        val conversation = (core.activeConversations + core.archivedConversations).find { it.id == cid }
        val msgs = core.allMessages[cid].orEmpty()
        ChatScreenUiState(
            chatId = cid,
            conversation = conversation,
            messages = msgs,
            isLoading = core.isLoading,
            isLoadingMore = actions.isLoadingMore,
            isSending = actions.isSending,
            isTranslating = actions.isTranslating,
            targetTranslationLanguage = actions.targetLangMap[cid],
            translatedMessages = actions.translatedMap[cid].orEmpty(),
            pinnedMessage = msgs.lastOrNull { it.isPinned },
            searchQuery = search.query,
            searchMatches = search.matches,
            draftText = conversation?.draftText.orEmpty(),
            errorMessage = search.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ChatScreenUiState()
    )

    // Backup UI Feedback
    private val _backupFeedback = MutableStateFlow<String?>(null)
    val backupFeedback: StateFlow<String?> = _backupFeedback.asStateFlow()

    // Background Contact Sync State
    private val _isSyncingContacts = MutableStateFlow(false)
    val isSyncingContacts: StateFlow<Boolean> = _isSyncingContacts.asStateFlow()

    // Authentication & Onboarding Flow State (never prefilled with dummy OTP)
    var regCountry = MutableStateFlow(CountryList.defaultCountry)
    var regPhoneNumber = MutableStateFlow("")
    var regOtp = MutableStateFlow("")
    var regFullName = MutableStateFlow("")
    var regEmail = MutableStateFlow("")

    // Backup-email verification: the code-check is wired (BackupEmailVerification),
    // but sending the code needs an email service that is not set up yet, so the
    // email stays NOT verified and the UI says so plainly. Never mark verified
    // without a code that was actually sent and entered correctly.
    private val _backupEmailVerified = MutableStateFlow(false)
    val backupEmailVerified: StateFlow<Boolean> = _backupEmailVerified.asStateFlow()
    private val _backupEmailVerificationNotice = MutableStateFlow<String?>(null)
    val backupEmailVerificationNotice: StateFlow<String?> = _backupEmailVerificationNotice.asStateFlow()
    private var backupEmailCodeHash: String = ""
    private var backupEmailCodeExpiresAt: Long = 0L
    var regPhotoUri = MutableStateFlow("")
    var regStatusBio = MutableStateFlow("Available on Rabta")

    private val _verificationId = MutableStateFlow<String?>(null)
    val verificationId: StateFlow<String?> = _verificationId.asStateFlow()
    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null
    private var otpFailedAttempts: Int = 0

    private val _isAuthBusy = MutableStateFlow(false)
    val isAuthBusy: StateFlow<Boolean> = _isAuthBusy.asStateFlow()

    private val _authErrorMessage = MutableStateFlow<String?>(null)
    val authErrorMessage: StateFlow<String?> = _authErrorMessage.asStateFlow()

    private val _authInfoMessage = MutableStateFlow<String?>(null)
    val authInfoMessage: StateFlow<String?> = _authInfoMessage.asStateFlow()

    private val _isSmsConfigIssue = MutableStateFlow(false)
    val isSmsConfigIssue: StateFlow<Boolean> = _isSmsConfigIssue.asStateFlow()

    private var returnScreenAfterLanguageOrAbout: Screen = Screen.ONBOARDING
    private var returnScreenAfterChat: Screen = Screen.MAIN
    private var returnScreenAfterBackup: Screen = Screen.MAIN

    init {
        refreshSimDetection()
        observeFirebaseAuthState()
        viewModelScope.launch {
            kotlinx.coroutines.delay(1400)
            resolveInitialDestination()
        }
    }

    private fun observeFirebaseAuthState() {
        val firebaseAuth = auth ?: return
        viewModelScope.launch {
            firebaseAuth.authStateFlow().collect { user ->
                _currentFirebaseUser.value = user
                if (user == null) {
                    repository.stopCloudChatSync()
                    if (_currentScreen.value.requiresFirebaseAuth) {
                        _currentScreen.value = Screen.ONBOARDING
                    }
                } else {
                    repository.startCloudChatSync(user.uid)
                    registerFcmToken()
                }
            }
        }
    }

    private suspend fun resolveInitialDestination() {
        val localCompleted = repository.awaitInitialOnboardingFlag()
        val firebaseUser = auth?.currentUser
        _currentFirebaseUser.value = firebaseUser

        if (firebaseUser == null || firebaseUser.phoneNumber.isNullOrBlank()) {
            // Number-only login: an old email/Google session must not open the app (fake-OTP bypass).
            if (firebaseUser != null) auth?.signOut()
            _currentFirebaseUser.value = null
            repository.setOnboardingCompleted(false)
            _currentScreen.value = Screen.ONBOARDING
            return
        }

        val cloudProfile = userProfileRepo?.getProfile(firebaseUser.uid)?.getOrNull()
        if (cloudProfile != null) {
            hydrateRegistrationFields(
                name = cloudProfile.displayName,
                email = cloudProfile.email,
                phone = cloudProfile.phoneNumber,
                photoUri = cloudProfile.photoUri,
                bio = cloudProfile.statusBio,
                countryCode = cloudProfile.countryCode
            )
            val resolvedCountry = CountryList.allCountries.find { it.code.equals(cloudProfile.countryCode, true) }
                ?: regCountry.value
            repository.updateAuthenticatedUserProfile(
                uid = firebaseUser.uid,
                name = cloudProfile.displayName,
                phone = cloudProfile.phoneNumber,
                country = resolvedCountry,
                email = cloudProfile.email,
                statusBio = cloudProfile.statusBio,
                photoUri = cloudProfile.photoUri
            )
            if (cloudProfile.onboardingCompleted || localCompleted) {
                repository.setOnboardingCompleted(true)
                repository.startCloudChatSync(firebaseUser.uid)
                repository.scheduleBackgroundContactSync()
                syncAppLockStateOnLaunch()
                _currentScreen.value = Screen.MAIN
            } else {
                _currentScreen.value = Screen.PROFILE_SETUP
            }
        } else if (localCompleted) {
            repository.startCloudChatSync(firebaseUser.uid)
            repository.scheduleBackgroundContactSync()
            syncAppLockStateOnLaunch()
            _currentScreen.value = Screen.MAIN
        } else {
            hydrateRegistrationFields(
                name = firebaseUser.displayName.orEmpty(),
                email = firebaseUser.email.orEmpty(),
                phone = firebaseUser.phoneNumber.orEmpty(),
                photoUri = firebaseUser.photoUrl?.toString().orEmpty(),
                bio = "Available on Rabta",
                countryCode = regCountry.value.code
            )
            _currentScreen.value = Screen.PROFILE_SETUP
        }
    }

    private fun syncAppLockStateOnLaunch() {
        val prefs = repository.userPreferences.value
        if (prefs.appLockEnabled && prefs.twoStepEnabled && prefs.twoStepPinHash.isNotBlank()) {
            _isAppLocked.value = true
        }
    }

    fun unlockAppWithPin(pin: String): Boolean {
        val valid = repository.verifyTwoStepPin(pin)
        if (valid) _isAppLocked.value = false
        return valid
    }

    /**
     * Unlock attempt for the app-lock overlay. Returns null on success, or
     * a user-facing error (wrong PIN with attempts left, or lockout time).
     */
    fun unlockAppWithPinDetailed(pin: String): String? {
        return when (val result = repository.verifyTwoStepPinDetailed(pin)) {
            is RabtaRepository.PinVerifyResult.Success -> {
                _isAppLocked.value = false
                null
            }
            is RabtaRepository.PinVerifyResult.Wrong ->
                "Incorrect PIN. ${result.attemptsLeftBeforeLockout} tries left before a wait."
            is RabtaRepository.PinVerifyResult.LockedOut ->
                "Too many wrong PINs. Wait ${result.remainingSeconds} seconds and try again."
            is RabtaRepository.PinVerifyResult.NotSet -> {
                _isAppLocked.value = false
                null
            }
        }
    }

    /**
     * Called from MainActivity.onStop: returning to Rabta from the
     * background asks for the PIN again, not only on a fresh launch.
     */
    fun onAppBackgrounded() {
        if (_currentFirebaseUser.value == null) return
        if (!repository.onboardingCompleted.value) return
        val prefs = repository.userPreferences.value
        if (prefs.appLockEnabled && prefs.twoStepEnabled && prefs.twoStepPinHash.isNotBlank()) {
            _isAppLocked.value = true
        }
    }

    fun acceptTermsAndContinue() {
        clearAuthError()
        _isAuthBusy.value = false
        repository.recordTermsAcceptance()
        _currentScreen.value = Screen.PHONE_REGISTRATION
    }

    private fun hydrateRegistrationFields(
        name: String,
        email: String,
        phone: String,
        photoUri: String,
        bio: String,
        countryCode: String
    ) {
        if (name.isNotBlank()) regFullName.value = name
        if (email.isNotBlank()) regEmail.value = email
        if (photoUri.isNotBlank()) regPhotoUri.value = photoUri
        if (bio.isNotBlank()) regStatusBio.value = bio
        CountryList.allCountries.find { it.code.equals(countryCode, true) }?.let {
            regCountry.value = it
        }
        if (phone.isNotBlank() && regPhoneNumber.value.isBlank()) {
            regPhoneNumber.value = phone
        }
    }

    fun isAuthenticated(): Boolean = !_currentFirebaseUser.value?.phoneNumber.isNullOrBlank() // number-only login: email/Google-only sessions are not accepted

    fun isReadyForDashboard(): Boolean = isAuthenticated() && repository.onboardingCompleted.value

    fun canAccessScreen(screen: Screen): Boolean {
        if (!screen.requiresFirebaseAuth) return true
        if (!isAuthenticated()) return false
        if (screen.requiresOnboardingComplete && !repository.onboardingCompleted.value) return false
        return true
    }

    fun resolveSafeScreen(requested: Screen): Screen {
        return when {
            canAccessScreen(requested) -> requested
            !isAuthenticated() -> Screen.ONBOARDING
            !repository.onboardingCompleted.value -> Screen.PROFILE_SETUP
            else -> Screen.MAIN
        }
    }

    fun navigateTo(screen: Screen) {
        if (screen == Screen.ADMIN_DASHBOARD) return // admin console disabled: was fake/local-only, hidden from all users
        if (screen == Screen.EMAIL_REGISTRATION) { _currentScreen.value = Screen.PHONE_REGISTRATION; return }
        if (screen == Screen.LANGUAGE_SETTINGS || screen == Screen.ABOUT || screen == Screen.TERMS_PRIVACY) {
            if (_currentScreen.value != Screen.LANGUAGE_SETTINGS &&
                _currentScreen.value != Screen.ABOUT &&
                _currentScreen.value != Screen.TERMS_PRIVACY
            ) {
                returnScreenAfterLanguageOrAbout = _currentScreen.value
            }
        }
        if (screen == Screen.BACKUP_RESTORE) {
            if (_currentScreen.value != Screen.BACKUP_RESTORE) {
                returnScreenAfterBackup = _currentScreen.value
            }
        }
        if (screen == Screen.ONBOARDING || screen == Screen.EMAIL_REGISTRATION || screen == Screen.PHONE_REGISTRATION) {
            _isAuthBusy.value = false
        }
        if (screen != Screen.CHAT_DETAIL) {
            // Leaving the chat: stop sending READ receipts for it.
            repository.clearActiveOpenChat()
        }
        _currentScreen.value = resolveSafeScreen(screen)
    }

    fun navigateBackFromChat() {
        val target = when (returnScreenAfterChat) {
            Screen.SEARCH, Screen.ARCHIVED_CHATS, Screen.STARRED_MESSAGES, Screen.MAIN -> returnScreenAfterChat
            else -> Screen.MAIN
        }
        returnScreenAfterChat = Screen.MAIN
        repository.clearActiveOpenChat()
        _currentScreen.value = resolveSafeScreen(target)
    }

    /** Chat screen disposed (back / tab switch): no more READ receipts. */
    fun onChatClosed(chatId: String) {
        repository.clearActiveOpenChat(chatId)
    }

    fun navigateBackFromBackup() {
        val target = when (returnScreenAfterBackup) {
            Screen.STORAGE_SETTINGS, Screen.MAIN -> returnScreenAfterBackup
            else -> Screen.MAIN
        }
        returnScreenAfterBackup = Screen.MAIN
        _currentScreen.value = resolveSafeScreen(target)
    }

    fun navigateBackFromPublicUtility() {
        val fallback = if (isReadyForDashboard()) Screen.MAIN else Screen.ONBOARDING
        val target = if (returnScreenAfterLanguageOrAbout.requiresFirebaseAuth && !canAccessScreen(returnScreenAfterLanguageOrAbout)) {
            fallback
        } else if (returnScreenAfterLanguageOrAbout == Screen.SPLASH) {
            fallback
        } else {
            returnScreenAfterLanguageOrAbout
        }
        _currentScreen.value = resolveSafeScreen(target)
    }

    fun selectTab(tab: MainTab) {
        _activeTab.value = tab
    }

    fun clearAuthError() {
        _authErrorMessage.value = null
        _authInfoMessage.value = null
        _isSmsConfigIssue.value = false
    }

    fun showAuthError(message: String) {
        _authInfoMessage.value = null
        _authErrorMessage.value = message
    }

    // Phone-number OTP is the only login. Email is backup-only (never a login),
    // so there is deliberately no email/Google sign-in code here.

    fun sendPhoneOtp(activity: Activity?, country: Country, rawPhoneNumber: String) {
        regCountry.value = country
        regPhoneNumber.value = rawPhoneNumber.trim()
        clearAuthError()

        val e164 = RabtaAuthManager.formatE164PhoneNumber(country.dialCode, rawPhoneNumber)
        if (e164 == null) {
            _authErrorMessage.value = "Enter a valid mobile number (${country.dialCode} + digits)."
            return
        }

        val firebaseAuth = auth
        if (firebaseAuth == null) {
            _authErrorMessage.value = "Firebase Authentication is not configured in this build."
            _isSmsConfigIssue.value = true
            return
        }

        _isAuthBusy.value = true
        RabtaAuthManager.sendPhoneOtp(
            activity = activity,
            e164PhoneNumber = e164,
            resendToken = null,
            auth = firebaseAuth,
            scope = viewModelScope
        ) { outcome ->
            _isAuthBusy.value = false
            when (outcome) {
                is PhoneOtpSendOutcome.CodeSent -> {
                    _verificationId.value = outcome.verificationId
                    resendToken = outcome.resendToken
                    otpFailedAttempts = 0
                    regOtp.value = ""
                    _currentScreen.value = Screen.OTP_VERIFICATION
                }
                is PhoneOtpSendOutcome.AutoVerified -> {
                    viewModelScope.launch {
                        handleAutoVerifiedUser(outcome.user)
                    }
                }
                is PhoneOtpSendOutcome.Failed -> {
                    _authErrorMessage.value = outcome.message
                    _isSmsConfigIssue.value = outcome.isConfigurationIssue
                }
            }
        }
    }

    fun resendPhoneOtp(activity: Activity?) {
        val e164 = RabtaAuthManager.formatE164PhoneNumber(regCountry.value.dialCode, regPhoneNumber.value)
        val firebaseAuth = auth
        if (e164 == null || firebaseAuth == null) {
            _authErrorMessage.value = "Cannot resend code without a valid phone number and Firebase Auth."
            return
        }
        clearAuthError()
        _isAuthBusy.value = true
        RabtaAuthManager.sendPhoneOtp(
            activity = activity,
            e164PhoneNumber = e164,
            resendToken = resendToken,
            auth = firebaseAuth,
            scope = viewModelScope
        ) { outcome ->
            _isAuthBusy.value = false
            when (outcome) {
                is PhoneOtpSendOutcome.CodeSent -> {
                    _verificationId.value = outcome.verificationId
                    resendToken = outcome.resendToken
                    otpFailedAttempts = 0
                }
                is PhoneOtpSendOutcome.AutoVerified -> {
                    viewModelScope.launch {
                        handleAutoVerifiedUser(outcome.user)
                    }
                }
                is PhoneOtpSendOutcome.Failed -> {
                    _authErrorMessage.value = outcome.message
                    _isSmsConfigIssue.value = outcome.isConfigurationIssue
                }
            }
        }
    }

    fun verifyOtpAndSignIn(smsCode: String) {
        clearAuthError()
        regOtp.value = smsCode
        val vid = _verificationId.value.orEmpty()
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            _authErrorMessage.value = "Firebase Authentication is unavailable."
            return
        }
        _isAuthBusy.value = true
        viewModelScope.launch {
            val result = RabtaAuthManager.verifyPhoneOtpCode(vid, smsCode, firebaseAuth)
            _isAuthBusy.value = false
            result.onSuccess { user ->
                val expectedPhone = RabtaAuthManager.formatE164PhoneNumber(
                    regCountry.value.dialCode, regPhoneNumber.value
                )
                if (user.phoneNumber.isNullOrBlank() ||
                    (expectedPhone != null && user.phoneNumber != expectedPhone)
                ) {
                    // Session does not belong to the number that was entered:
                    // never open the app on it.
                    firebaseAuth.signOut(); _currentFirebaseUser.value = null
                    _authErrorMessage.value =
                        "Phone verification did not complete for this number. Please request a new SMS code."
                } else {
                    otpFailedAttempts = 0
                    handleFirebaseAuthSuccess(user)
                }
            }.onFailure { err ->
                otpFailedAttempts++
                _authErrorMessage.value = if (otpFailedAttempts >= 5) {
                    _verificationId.value = null
                    "Too many wrong codes. Please tap Resend SMS Code and enter the new code from SMS."
                } else {
                    err.localizedMessage ?: "Invalid or expired verification code."
                }
            }
        }
    }

    /**
     * Auto-verified sign-in must belong to the number that was entered,
     * exactly like the manual OTP path; otherwise the session is dropped
     * and the app never opens on it.
     */
    private suspend fun handleAutoVerifiedUser(user: FirebaseUser) {
        val expectedPhone = RabtaAuthManager.formatE164PhoneNumber(
            regCountry.value.dialCode, regPhoneNumber.value
        )
        if (user.phoneNumber.isNullOrBlank() ||
            (expectedPhone != null && user.phoneNumber != expectedPhone)
        ) {
            auth?.signOut()
            _currentFirebaseUser.value = null
            _authErrorMessage.value =
                "Phone verification did not complete for this number. Please request a new SMS code."
            return
        }
        otpFailedAttempts = 0
        handleFirebaseAuthSuccess(user)
    }

    private suspend fun handleFirebaseAuthSuccess(user: FirebaseUser) {
        _currentFirebaseUser.value = user
        clearAuthError()

        val cloudProfile = userProfileRepo?.getProfile(user.uid)?.getOrNull()
        val formattedPhone = RabtaAuthManager.formatE164PhoneNumber(
            regCountry.value.dialCode,
            regPhoneNumber.value
        ) ?: user.phoneNumber.orEmpty()

        if (cloudProfile != null && cloudProfile.onboardingCompleted) {
            val resolvedCountry = CountryList.allCountries.find { it.code.equals(cloudProfile.countryCode, true) }
                ?: regCountry.value
            hydrateRegistrationFields(
                name = cloudProfile.displayName,
                email = cloudProfile.email,
                phone = cloudProfile.phoneNumber,
                photoUri = cloudProfile.photoUri,
                bio = cloudProfile.statusBio,
                countryCode = cloudProfile.countryCode
            )
            repository.updateAuthenticatedUserProfile(
                uid = user.uid,
                name = cloudProfile.displayName,
                phone = cloudProfile.phoneNumber.ifBlank { formattedPhone },
                country = resolvedCountry,
                email = cloudProfile.email,
                statusBio = cloudProfile.statusBio,
                photoUri = cloudProfile.photoUri
            )
            repository.setOnboardingCompleted(true)
            repository.startCloudChatSync(user.uid)
            syncAppLockStateOnLaunch()
            _currentScreen.value = Screen.MAIN
        } else {
            hydrateRegistrationFields(
                name = cloudProfile?.displayName ?: user.displayName.orEmpty(),
                email = cloudProfile?.email ?: user.email.orEmpty(),
                phone = cloudProfile?.phoneNumber ?: formattedPhone,
                photoUri = cloudProfile?.photoUri ?: user.photoUrl?.toString().orEmpty(),
                bio = cloudProfile?.statusBio ?: "Available on Rabta",
                countryCode = cloudProfile?.countryCode ?: regCountry.value.code
            )
            _currentScreen.value = Screen.PROFILE_SETUP
        }
    }

    fun saveProfileAndContinueToBackup(
        fullName: String,
        statusBio: String,
        photoUri: String
    ) {
        val user = _currentFirebaseUser.value ?: auth?.currentUser
        if (user == null) {
            _authErrorMessage.value = "Authentication session expired. Please sign in again."
            _currentScreen.value = Screen.ONBOARDING
            return
        }
        val cleanName = fullName.trim()
        if (cleanName.isBlank()) {
            _authErrorMessage.value = "Please enter your name to continue."
            return
        }

        clearAuthError()
        regFullName.value = cleanName
        regStatusBio.value = statusBio.trim().ifBlank { "Available on Rabta" }
        regPhotoUri.value = photoUri

        val e164OrFormattedPhone = RabtaAuthManager.formatE164PhoneNumber(
            regCountry.value.dialCode,
            regPhoneNumber.value
        ) ?: user.phoneNumber.orEmpty()

        val existingBackupEmail = repository.userPreferences.value.backupEmail.ifBlank { regEmail.value.ifBlank { user.email.orEmpty() } }

        repository.updateAuthenticatedUserProfile(
            uid = user.uid,
            name = cleanName,
            phone = e164OrFormattedPhone,
            country = regCountry.value,
            email = existingBackupEmail,
            statusBio = regStatusBio.value,
            photoUri = photoUri
        )

        _isAuthBusy.value = true
        viewModelScope.launch {
            userProfileRepo?.saveUserProfile(
                displayName = cleanName,
                phoneNumber = e164OrFormattedPhone,
                countryCode = regCountry.value.code,
                email = existingBackupEmail,
                photoUri = photoUri,
                statusBio = regStatusBio.value,
                onboardingCompleted = true,
                backupConfigured = existingBackupEmail.isNotBlank()
            )
            repository.setOnboardingCompleted(true)
            repository.startCloudChatSync(user.uid)
            repository.scheduleBackgroundContactSync()
            registerFcmToken()
            _isAuthBusy.value = false
            _currentScreen.value = Screen.MAIN
        }
    }

    fun saveBackupEmail(email: String) {
        val clean = email.trim()
        if (clean.isNotBlank() && !BackupEmailVerification.isValidEmail(clean)) {
            _backupEmailVerificationNotice.value = "Enter a valid backup email address."
            return
        }
        regEmail.value = clean
        repository.setBackupEmail(clean)
        // A changed email is unverified until a sent code is checked below.
        _backupEmailVerified.value = false
        backupEmailCodeHash = ""
        backupEmailCodeExpiresAt = 0L
        _backupEmailVerificationNotice.value = if (clean.isBlank()) null else
            "Backup email saved, but not verified yet. Email verification is coming soon; this email is not used for login."
    }

    /** Checks a backup-email code once code-sending is available. Until then no
     *  code hash exists, so this always refuses and the email stays unverified. */
    fun verifyBackupEmailCode(code: String): Boolean {
        val email = repository.userPreferences.value.backupEmail.ifBlank { regEmail.value }
        val ok = BackupEmailVerification.verify(email, code, backupEmailCodeHash, backupEmailCodeExpiresAt)
        _backupEmailVerified.value = ok
        _backupEmailVerificationNotice.value = if (ok) {
            "Backup email verified."
        } else {
            "Email verification is coming soon. Your backup email is saved but not verified yet."
        }
        return ok
    }

    fun completeOnboardingBackupStep(backupConfigured: Boolean, backupEmail: String = "") {
        val user = _currentFirebaseUser.value ?: auth?.currentUser
        if (user == null) {
            _currentScreen.value = Screen.ONBOARDING
            return
        }
        val cleanEmail = backupEmail.trim()
        if (cleanEmail.isNotBlank()) {
            saveBackupEmail(cleanEmail)
        }
        _isAuthBusy.value = true
        viewModelScope.launch {
            if (cleanEmail.isNotBlank()) {
                val cur = repository.currentUser.value
                userProfileRepo?.saveUserProfile(
                    displayName = cur.name.ifBlank { regFullName.value },
                    phoneNumber = cur.phoneNumber,
                    countryCode = cur.country.code,
                    email = cleanEmail,
                    photoUri = cur.avatarUrl,
                    statusBio = cur.statusBio,
                    onboardingCompleted = true,
                    backupConfigured = backupConfigured
                )
            } else {
                userProfileRepo?.markOnboardingCompleted(backupConfigured)
            }
            repository.setOnboardingCompleted(true)
            repository.startCloudChatSync(user.uid)
            repository.scheduleBackgroundContactSync()
            registerFcmToken()
            _isAuthBusy.value = false
            _currentScreen.value = Screen.MAIN
        }
    }

    fun syncPhoneContactsNow() {
        repository.scheduleBackgroundContactSync()
        if (_isSyncingContacts.value) return
        viewModelScope.launch {
            _isSyncingContacts.value = true
            try {
                repository.syncDeviceContactsNow()
            } finally {
                _isSyncingContacts.value = false
            }
        }
    }

    /**
     * Sign out for real:
     * 1. remove this phone's FCM token from the cloud profile (while still
     *    signed in) so pushes stop coming here,
     * 2. stop cloud sync and sign out of Firebase Auth,
     * 3. invalidate the device FCM token itself,
     * 4. cancel shown notifications.
     * With [clearLocalData] the local chats/contacts/PIN/keys/backup on
     * this phone are also wiped (the sign-out dialog offers this and
     * warns that old messages may then not open again).
     */
    fun signOutUser(
        credentialManager: CredentialManager,
        clearLocalData: Boolean = false
    ) {
        viewModelScope.launch {
            repository.stopCloudChatSync()
            FcmTokenRegistrar.clearCloudToken(getApplication())
            if (clearLocalData) {
                repository.wipeLocalSensitiveData()
            }
            RabtaAuthManager.signOut(credentialManager, viewModelScope) {
                viewModelScope.launch { FcmTokenRegistrar.deleteDeviceToken() }
                com.example.util.RabtaNotificationHelper
                    .cancelAllNotifications(getApplication())
                repository.setOnboardingCompleted(false)
                _currentFirebaseUser.value = null
                _isAppLocked.value = false
                _verificationId.value = null
                resendToken = null
                regOtp.value = ""
                clearAuthError()
                _currentScreen.value = Screen.ONBOARDING
            }
        }
    }

    /**
     * Delete account for real, while still signed in:
     * cloud chats/status/public key/push jobs, directory entry, cloud
     * profile (incl. FCM token) and the Firebase Auth user are deleted,
     * then everything local (database, PIN, keys, backup, cache) is
     * wiped and the device FCM token invalidated. Any step that fails
     * is named in the result message instead of a fake success.
     */
    fun deleteUserAccount(
        credentialManager: CredentialManager,
        onResult: (String) -> Unit = {}
    ) {
        val user = _currentFirebaseUser.value ?: auth?.currentUser
        val uid = user?.uid.orEmpty()
        val phoneNumber = repository.currentUser.value.phoneNumber
            .ifBlank { user?.phoneNumber.orEmpty() }
        viewModelScope.launch {
            repository.stopCloudChatSync()
            val problems = mutableListOf<String>()
            if (uid.isNotBlank()) {
                repository.deleteOwnCloudChatAndStatusData(uid).onFailure { err ->
                    problems += err.localizedMessage ?: "cloud chats/status"
                }
            }
            val cloudResult = userProfileRepo?.deleteCloudAccount(phoneNumber)
                ?: Result.success(Unit)
            cloudResult.onFailure { err ->
                problems += err.localizedMessage ?: "cloud profile"
            }
            repository.wipeLocalSensitiveData()
            RabtaAuthManager.signOut(credentialManager, viewModelScope) {
                viewModelScope.launch { FcmTokenRegistrar.deleteDeviceToken() }
                _currentFirebaseUser.value = null
                _isAppLocked.value = false
                _verificationId.value = null
                resendToken = null
                regPhoneNumber.value = ""
                regOtp.value = ""
                regFullName.value = ""
                regEmail.value = ""
                regPhotoUri.value = ""
                clearAuthError()
                _currentScreen.value = Screen.ONBOARDING
            }
            val msg = if (problems.isEmpty()) {
                "Account deleted: cloud profile, chats, statuses, keys and local data wiped."
            } else {
                "Local data and keys wiped. Some cloud parts could not be deleted: " +
                    problems.distinct().joinToString("; ") +
                    ". Sign in again and retry Delete Account to finish."
            }
            onResult(msg)
        }
    }

    // ---- Change phone number (OTP on the NEW number, server-applied) ----
    private var changeNumberVerificationId: String? = null
    private var changeNumberNewE164: String = ""
    private var changeNumberFailedAttempts: Int = 0

    /**
     * Step 1: validate the new number and send it an SMS OTP. Nothing
     * changes yet. [onResult] receives (codeSent, message).
     */
    fun startChangePhoneNumber(
        activity: Activity?,
        rawNewNumber: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val firebaseAuth = auth
        val currentNumber = firebaseAuth?.currentUser?.phoneNumber.orEmpty()
        if (firebaseAuth?.currentUser == null) {
            onResult(false, "Sign in first, then change your number.")
            return
        }
        val e164 = RabtaAuthManager.formatE164PhoneNumber(
            repository.currentUser.value.country.dialCode, rawNewNumber
        )
        if (e164 == null) {
            onResult(false, "Enter a valid new mobile number with country code.")
            return
        }
        if (e164 == currentNumber) {
            onResult(false, "This is already your Rabta number.")
            return
        }
        changeNumberNewE164 = e164
        changeNumberVerificationId = null
        changeNumberFailedAttempts = 0
        RabtaAuthManager.sendChangeNumberOtp(
            activity = activity,
            newE164PhoneNumber = e164,
            auth = firebaseAuth
        ) { outcome ->
            when (outcome) {
                is ChangeNumberOutcome.CodeSent -> {
                    changeNumberVerificationId = outcome.verificationId
                    onResult(true, "SMS code sent to $e164. Enter it to finish.")
                }
                is ChangeNumberOutcome.AutoCredential -> {
                    viewModelScope.launch {
                        val result = RabtaAuthManager.applyChangeNumberCredential(
                            outcome.credential, firebaseAuth
                        )
                        finishChangePhoneNumber(result, onResult)
                    }
                }
                is ChangeNumberOutcome.Failed -> onResult(false, outcome.message)
            }
        }
    }

    /** Step 2: check the SMS code and apply the new number on the server. */
    fun verifyChangePhoneNumberOtp(
        smsCode: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val firebaseAuth = auth
        val vid = changeNumberVerificationId.orEmpty()
        if (firebaseAuth?.currentUser == null || vid.isBlank()) {
            onResult(false, "Request a new SMS code first.")
            return
        }
        viewModelScope.launch {
            val result = RabtaAuthManager.verifyChangeNumberOtp(vid, smsCode, firebaseAuth)
            if (result.isFailure) {
                changeNumberFailedAttempts++
                if (changeNumberFailedAttempts >= 5) {
                    changeNumberVerificationId = null
                    onResult(
                        false,
                        "Too many wrong codes. Request a new SMS code and try again."
                    )
                    return@launch
                }
            }
            finishChangePhoneNumber(result, onResult)
        }
    }

    private suspend fun finishChangePhoneNumber(
        result: Result<String>,
        onResult: (Boolean, String) -> Unit
    ) {
        result.fold(
            onSuccess = { newNumber ->
                val oldNumber = repository.currentUser.value.phoneNumber
                val cur = repository.currentUser.value
                repository.applyVerifiedPhoneNumberLocally(newNumber)
                // Move the cloud profile + directory entry to the new
                // number and remove the old directory entry, so contacts
                // find this account by the new number only.
                userProfileRepo?.saveUserProfile(
                    displayName = cur.name,
                    phoneNumber = newNumber,
                    countryCode = cur.country.code,
                    email = cur.email,
                    photoUri = cur.avatarUrl,
                    statusBio = cur.statusBio,
                    onboardingCompleted = true,
                    backupConfigured = true
                )
                if (oldNumber.isNotBlank() && oldNumber != newNumber) {
                    userProfileRepo?.deleteDirectoryEntry(oldNumber)
                }
                changeNumberVerificationId = null
                changeNumberNewE164 = ""
                onResult(true, "Your Rabta number is now $newNumber.")
            },
            onFailure = { err ->
                onResult(false, err.localizedMessage ?: "Number change failed.")
            }
        )
    }

    fun updateUserProfileDetails(name: String, statusBio: String, photoUri: String) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        val cur = repository.currentUser.value
        val uid = (_currentFirebaseUser.value ?: auth?.currentUser)?.uid ?: cur.id
        repository.updateAuthenticatedUserProfile(
            uid = uid,
            name = cleanName,
            phone = cur.phoneNumber,
            country = cur.country,
            email = cur.email,
            statusBio = statusBio,
            photoUri = photoUri
        )
        regFullName.value = cleanName
        regStatusBio.value = statusBio
        regPhotoUri.value = photoUri
        viewModelScope.launch {
            userProfileRepo?.saveUserProfile(
                displayName = cleanName,
                phoneNumber = cur.phoneNumber,
                countryCode = cur.country.code,
                email = cur.email,
                photoUri = photoUri,
                statusBio = statusBio.trim().ifBlank { "Connect Everyone, Everywhere 🇵🇰" },
                onboardingCompleted = true,
                backupConfigured = true
            )
        }
    }

    fun openChat(chatId: String) {
        if (!canAccessScreen(Screen.CHAT_DETAIL)) {
            _currentScreen.value = resolveSafeScreen(Screen.CHAT_DETAIL)
            return
        }
        if (_currentScreen.value == Screen.SEARCH ||
            _currentScreen.value == Screen.ARCHIVED_CHATS ||
            _currentScreen.value == Screen.STARRED_MESSAGES
        ) {
            returnScreenAfterChat = _currentScreen.value
        } else if (_currentScreen.value != Screen.CHAT_DETAIL) {
            returnScreenAfterChat = Screen.MAIN
        }
        _activeChatId.value = chatId
        _inChatSearchQuery.value = ""
        _inChatSearchMatches.value = emptyList()
        _chatErrorMessage.value = null
        _currentScreen.value = Screen.CHAT_DETAIL
        viewModelScope.launch {
            _isChatLoading.value = true
            try {
                repository.loadChatMessagesAsync(chatId)
            } finally {
                _isChatLoading.value = false
            }
        }
    }

    fun selectEmbeddedChat(chatId: String) {
        if (!canAccessScreen(Screen.CHAT_DETAIL)) {
            _currentScreen.value = resolveSafeScreen(Screen.CHAT_DETAIL)
            return
        }
        _activeChatId.value = chatId
        _inChatSearchQuery.value = ""
        _inChatSearchMatches.value = emptyList()
        _chatErrorMessage.value = null
        viewModelScope.launch {
            _isChatLoading.value = true
            try {
                repository.loadChatMessagesAsync(chatId)
            } finally {
                _isChatLoading.value = false
            }
        }
    }

    fun openContactChat(name: String, phone: String, useEmbedded: Boolean = false) {
        if (!canAccessScreen(Screen.CHAT_DETAIL)) {
            _currentScreen.value = resolveSafeScreen(Screen.CHAT_DETAIL)
            return
        }
        viewModelScope.launch {
            val id = repository.openOrCreateSyncedDirectChat(name, phone)
            if (useEmbedded) selectEmbeddedChat(id) else openChat(id)
        }
    }

    fun refreshSimDetection() {
        _simDetection.value = SimTelecomManager.detectActiveSims(getApplication())
    }

    /**
     * Internet voice/video calling is not available yet: there is no WebRTC
     * or call signalling in the app. Tapping a call button therefore shows
     * an honest "coming soon" notice with a real SIM-call option, and never
     * opens a fake call screen or writes a fake call-history record.
     * SIM calls go straight to the existing dual-SIM sheet.
     */
    fun startCall(name: String, phone: String, type: CallType) {
        if (type == CallType.SIM_CALL) {
            promptSimCall(name, phone)
        } else {
            _internetCallNotice.value = InternetCallNotice(
                contactName = name,
                contactPhone = phone,
                type = type
            )
        }
    }

    fun dismissInternetCallNotice() {
        _internetCallNotice.value = null
    }

    fun simCallFromInternetNotice() {
        val notice = _internetCallNotice.value
        _internetCallNotice.value = null
        if (notice != null) {
            promptSimCall(notice.contactName, notice.contactPhone)
        }
    }

    /** Best-effort: save this device's FCM token to users/{uid}.fcmToken. */
    private fun registerFcmToken() {
        if (!firebaseAvailable) return
        viewModelScope.launch {
            FcmTokenRegistrar.registerCurrentToken(getApplication())
        }
    }

    fun promptUnifiedSimSheet(
        name: String = "Select Contact or Number",
        phone: String = "",
        mode: SimActionMode = SimActionMode.CALL,
        initialSmsBody: String = "",
        fallbackReason: String? = null
    ) {
        refreshSimDetection()
        _simSheetTarget.value = SimSheetTarget(
            contactName = name,
            phoneNumber = phone,
            initialMode = mode,
            initialSmsBody = initialSmsBody,
            fallbackReason = fallbackReason
        )
    }

    fun promptSimCall(name: String, phone: String, fallbackReason: String? = null) {
        promptUnifiedSimSheet(name, phone, SimActionMode.CALL, fallbackReason = fallbackReason)
    }

    fun promptSimSms(
        name: String,
        phone: String,
        initialSmsBody: String = "",
        fallbackReason: String? = null
    ) {
        promptUnifiedSimSheet(
            name = name,
            phone = phone,
            mode = SimActionMode.SMS,
            initialSmsBody = initialSmsBody,
            fallbackReason = fallbackReason
        )
    }

    fun dismissUnifiedSimSheet() {
        _simSheetTarget.value = null
    }

    fun viewStatusStory(status: StatusUpdate) {
        repository.markStatusViewed(status.id)
        _viewingStatus.value = status.copy(isViewed = true)
    }

    fun replyToStatusStory(status: StatusUpdate, replyText: String) {
        if (replyText.isBlank()) return
        val chatId = repository.replyToStatus(status, replyText)
        _viewingStatus.value = null
        openChat(chatId)
    }

    fun reactToStatusStory(status: StatusUpdate, emoji: String) {
        val chatId = repository.reactToStatus(status, emoji)
        _viewingStatus.value = null
        openChat(chatId)
    }

    fun dismissStatusStory() {
        _viewingStatus.value = null
    }

    private var globalSearchJob: Job? = null
    private var inChatSearchJob: Job? = null

    fun updateGlobalSearch(query: String) {
        _globalSearchQuery.value = query
        globalSearchJob?.cancel()
        globalSearchJob = viewModelScope.launch {
            val results = repository.searchGlobalFts(query)
            // A slower earlier query must not overwrite newer results.
            if (_globalSearchQuery.value == query) {
                _globalSearchResults.value = results
            }
        }
    }

    fun updateInChatSearch(chatId: String, query: String) {
        _inChatSearchQuery.value = query
        inChatSearchJob?.cancel()
        inChatSearchJob = viewModelScope.launch {
            val matches = repository.searchInChatFts(chatId, query)
            if (_inChatSearchQuery.value == query && _activeChatId.value == chatId) {
                _inChatSearchMatches.value = matches
            }
        }
    }

    /** Create a group with real participants, then open it. */
    fun createGroupAndOpen(
        title: String,
        description: String,
        memberContacts: List<ContactItem>,
        useEmbedded: Boolean = false
    ) {
        viewModelScope.launch {
            val id = repository.createGroupSynced(title, description, memberContacts)
            if (useEmbedded) selectEmbeddedChat(id) else openChat(id)
        }
    }

    /** Loads the member list shown in the group-info dialog. */
    fun loadGroupMembers(chatId: String) {
        _groupMembersChatId.value = chatId
        viewModelScope.launch {
            _groupMembers.value = repository.groupMembers(chatId)
        }
    }

    fun addGroupMember(chatId: String, contact: ContactItem) {
        if (_isGroupActionBusy.value) return
        _isGroupActionBusy.value = true
        viewModelScope.launch {
            try {
                val result = repository.addGroupMember(chatId, contact)
                _groupActionMessage.value = result.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Could not add member." }
                )
                if (result.isSuccess) _groupMembers.value = repository.groupMembers(chatId)
            } finally {
                _isGroupActionBusy.value = false
            }
        }
    }

    fun removeGroupMember(chatId: String, member: GroupMember) {
        if (_isGroupActionBusy.value) return
        _isGroupActionBusy.value = true
        viewModelScope.launch {
            try {
                val result = repository.removeGroupMember(chatId, member.uid, member.name)
                _groupActionMessage.value = result.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Could not remove member." }
                )
                if (result.isSuccess) _groupMembers.value = repository.groupMembers(chatId)
            } finally {
                _isGroupActionBusy.value = false
            }
        }
    }

    fun leaveGroup(chatId: String) {
        if (_isGroupActionBusy.value) return
        _isGroupActionBusy.value = true
        viewModelScope.launch {
            try {
                val result = repository.leaveGroup(chatId)
                _groupActionMessage.value = result.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Could not leave the group." }
                )
                if (result.isSuccess && _activeChatId.value == chatId) {
                    navigateBackFromChat()
                }
            } finally {
                _isGroupActionBusy.value = false
            }
        }
    }

    fun clearGroupActionMessage() {
        _groupActionMessage.value = null
    }

    fun clearAdminAccessMessage() {
        _adminAccessMessage.value = null
    }

    /**
     * Opens the admin console only after Firestore confirms this account is
     * an admin (admins/{uid}). Normal navigation to ADMIN_DASHBOARD stays
     * blocked in navigateTo(); this is the single verified entry point and
     * there is no admin password to type anywhere.
     */
    fun openAdminConsoleIfVerified() {
        viewModelScope.launch {
            val isAdmin = repository.refreshAdminStatus()
            if (isAdmin) {
                repository.loadAdminUsersFromCloud()
                _currentScreen.value = Screen.ADMIN_DASHBOARD
            } else {
                _adminAccessMessage.value =
                    "This account is not an admin. Admin access is given from the server only."
            }
        }
    }

    fun loadEarlierMessages(chatId: String) {
        if (_isLoadingMoreMessages.value) return
        viewModelScope.launch {
            _isLoadingMoreMessages.value = true
            try {
                repository.loadMoreMessagesPaged(chatId)
            } finally {
                _isLoadingMoreMessages.value = false
            }
        }
    }

    fun sendChatMessage(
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
        viewModelScope.launch {
            _isSendingMessage.value = true
            try {
                repository.sendMessage(
                    chatId = chatId,
                    content = content,
                    type = type,
                    voiceDuration = voiceDuration,
                    mediaUrl = mediaUrl,
                    replyToMessageId = replyToMessageId,
                    replyToSnippet = replyToSnippet,
                    mediaMimeType = mediaMimeType,
                    mediaSizeBytes = mediaSizeBytes
                )
            } finally {
                _isSendingMessage.value = false
            }
        }
    }

    fun forwardChatMessage(targetChatId: String, sourceMessage: ChatMessage) {
        repository.forwardMessage(targetChatId, sourceMessage)
    }

    fun sendPollMessage(chatId: String, question: String, options: List<String>) {
        repository.createPollMessage(chatId, question, options)
    }

    fun votePollOption(chatId: String, messageId: String, optionIndex: Int) {
        repository.votePoll(chatId, messageId, optionIndex)
    }

    fun editChatMessage(chatId: String, messageId: String, newContent: String) {
        repository.editMessage(chatId, messageId, newContent)
    }

    fun translateMessageInChat(
        chatId: String,
        message: ChatMessage,
        targetLanguage: AppLanguage
    ) {
        if (message.content.isBlank()) return
        viewModelScope.launch {
            _isTranslatingChat.value = true
            _chatErrorMessage.value = null
            try {
                RabtaAiService.translateMessage(message.content, targetLanguage)
                    .onSuccess { translatedText ->
                        _translatedMessagesByChat.update { prev ->
                            val existing = prev[chatId].orEmpty()
                            prev + (chatId to (existing + (message.id to translatedText)))
                        }
                        _targetTranslationLangByChat.update { prev ->
                            prev + (chatId to targetLanguage)
                        }
                    }
                    .onFailure { err ->
                        _chatErrorMessage.value = err.localizedMessage ?: "Failed to translate message."
                    }
            } finally {
                _isTranslatingChat.value = false
            }
        }
    }

    fun translateChatConversation(
        chatId: String,
        targetLanguage: AppLanguage
    ) {
        val msgs = repository.messages.value[chatId].orEmpty()
        if (msgs.isEmpty()) {
            _targetTranslationLangByChat.update { it + (chatId to targetLanguage) }
            return
        }
        viewModelScope.launch {
            _isTranslatingChat.value = true
            _chatErrorMessage.value = null
            try {
                RabtaAiService.translateMessages(msgs, targetLanguage)
                    .onSuccess { translatedMap ->
                        _translatedMessagesByChat.update { prev ->
                            val existing = prev[chatId].orEmpty()
                            prev + (chatId to (existing + translatedMap))
                        }
                        _targetTranslationLangByChat.update { prev ->
                            prev + (chatId to targetLanguage)
                        }
                    }
                    .onFailure { err ->
                        _chatErrorMessage.value = err.localizedMessage ?: "Failed to translate conversation."
                    }
            } finally {
                _isTranslatingChat.value = false
            }
        }
    }

    fun clearChatTranslation(chatId: String) {
        _targetTranslationLangByChat.update { it - chatId }
        _translatedMessagesByChat.update { it - chatId }
    }

    fun clearChatError() {
        _chatErrorMessage.value = null
    }

    internal fun setActiveChatForState(chatId: String) {
        _activeChatId.value = chatId
    }

    fun createEncryptedBackup(
        passphrase: String,
        backupEmail: String = repository.userPreferences.value.backupEmail,
        includeMediaMetadata: Boolean = true
    ) {
        viewModelScope.launch {
            when (val res = repository.createEncryptedBackup(passphrase, includeMediaMetadata, backupEmail)) {
                is BackupOperationResult.Success -> {
                    val emailSuffix = if (backupEmail.isNotBlank()) " • Backup Email: ${backupEmail.trim()}" else ""
                    _backupFeedback.value = "Encrypted backup saved (${res.conversationsCount} chats, ${res.messagesCount} messages)$emailSuffix."
                }
                is BackupOperationResult.Failure -> {
                    _backupFeedback.value = res.reason
                }
                else -> Unit
            }
        }
    }

    fun restoreEncryptedBackup(passphrase: String) {
        viewModelScope.launch {
            when (val res = repository.restoreEncryptedBackup(passphrase)) {
                is BackupOperationResult.Restored -> {
                    _backupFeedback.value = res.summary
                }
                is BackupOperationResult.Failure -> {
                    _backupFeedback.value = res.reason
                }
                else -> Unit
            }
        }
    }

    fun restoreEncryptedBackupFromUri(context: Context, uri: Uri, passphrase: String) {
        viewModelScope.launch {
            val tempFile = java.io.File(context.cacheDir, "imported_restore_${System.currentTimeMillis()}.rabtabak")
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                if (inputStream == null) {
                    _backupFeedback.value = "Could not open the selected .rabtabak backup file."
                    return@launch
                }
                inputStream.use { input ->
                    tempFile.outputStream().use { out ->
                        input.copyTo(out)
                    }
                }
                when (val res = repository.restoreEncryptedBackup(passphrase, sourceFile = tempFile)) {
                    is BackupOperationResult.Restored -> {
                        _backupFeedback.value = "Imported & restored vault: ${res.summary}"
                    }
                    is BackupOperationResult.Failure -> {
                        _backupFeedback.value = res.reason
                    }
                    else -> Unit
                }
            } catch (e: Exception) {
                _backupFeedback.value = "Import failed: ${e.localizedMessage ?: "Invalid backup file"}"
            } finally {
                if (tempFile.exists()) runCatching { tempFile.delete() }
            }
        }
    }

    fun clearBackupFeedback() {
        _backupFeedback.value = null
    }

    fun onRegisterSubmitted() {
        repository.registerNewUser(
            name = regFullName.value,
            phone = regPhoneNumber.value,
            country = regCountry.value,
            email = regEmail.value
        )
        _currentScreen.value = resolveSafeScreen(Screen.ONBOARDING_BACKUP)
    }

    fun sendAiGeneratedSticker(chatId: String, prompt: String) {
        viewModelScope.launch {
            val cleanPrompt = prompt.trim().ifBlank { "Emerald crescent & gold calligraphy sticker" }
            val stickerContent = RabtaAiService.generateAiStickerConcept(cleanPrompt)
            repository.sendMessage(chatId, stickerContent, MessageType.TEXT)
        }
    }
}
