package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.firebase.configureAppCheck
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.components.UnifiedSimCallSmsBottomSheet
import com.example.ui.screens.*
import com.example.ui.theme.RabtaTheme
import com.example.util.RabtaNotificationHelper

class MainActivity : ComponentActivity() {

    private var rabtaViewModelRef: RabtaViewModel? = null
    private val pendingNotificationChatId = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(RabtaNotificationHelper.EXTRA_CHAT_ID)
            ?.takeIf { it.isNotBlank() }
            ?.let { pendingNotificationChatId.value = it }
    }

    override fun onStop() {
        super.onStop()
        // App Lock: going to the background locks Rabta again, so coming
        // back asks for the PIN (not only on a fresh launch). onStop is
        // used instead of onPause so dialogs/pickers do not lock mid-use.
        if (!isChangingConfigurations) {
            rabtaViewModelRef?.onAppBackgrounded()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingNotificationChatId.value =
            intent?.getStringExtra(RabtaNotificationHelper.EXTRA_CHAT_ID)
                ?.takeIf { it.isNotBlank() }
        configureAppCheck(this, intent)
        RabtaNotificationHelper.ensureChannels(this)
        enableEdgeToEdge()
        setContent {
            val rabtaViewModel: RabtaViewModel = viewModel()
            rabtaViewModelRef = rabtaViewModel
            val currentScreen by rabtaViewModel.currentScreen.collectAsState()
            val currentFirebaseUser by rabtaViewModel.currentFirebaseUser.collectAsState()
            val onboardingCompleted by rabtaViewModel.onboardingCompleted.collectAsState()
            val currentLanguage by rabtaViewModel.repository.currentLanguage.collectAsState()
            val isDarkThemePref by rabtaViewModel.repository.isDarkTheme.collectAsState()
            val activeChatId by rabtaViewModel.activeChatId.collectAsState()
            val simSheetTarget by rabtaViewModel.simSheetTarget.collectAsState()
            val internetCallNotice by rabtaViewModel.internetCallNotice.collectAsState()
            val isAppLocked by rabtaViewModel.isAppLocked.collectAsState()
            val notificationChatId by pendingNotificationChatId
            // Notification tap opens that chat once signed in, onboarded
            // and unlocked; until then the request stays pending.
            LaunchedEffect(notificationChatId, currentFirebaseUser?.uid, onboardingCompleted, isAppLocked) {
                val chatId = notificationChatId
                if (!chatId.isNullOrBlank() && currentFirebaseUser != null &&
                    onboardingCompleted && !isAppLocked
                ) {
                    pendingNotificationChatId.value = null
                    rabtaViewModel.openChat(chatId)
                }
            }

            // Auth Gate: never compose private/feature screens if Firebase Auth session is null
            val gatedScreen = remember(currentScreen, currentFirebaseUser, onboardingCompleted) {
                when {
                    currentScreen == Screen.SPLASH -> Screen.SPLASH
                    currentScreen == Screen.LANGUAGE_SETTINGS -> Screen.LANGUAGE_SETTINGS
                    currentScreen == Screen.ABOUT -> Screen.ABOUT
                    currentScreen == Screen.TERMS_PRIVACY -> Screen.TERMS_PRIVACY
                    currentFirebaseUser == null && currentScreen.requiresFirebaseAuth -> Screen.ONBOARDING
                    currentFirebaseUser != null && !onboardingCompleted && currentScreen.requiresOnboardingComplete ->
                        Screen.PROFILE_SETUP
                    else -> currentScreen
                }
            }

            val effectiveDarkTheme = isDarkThemePref ?: isSystemInDarkTheme()
            val layoutDirection = if (currentLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                RabtaTheme(darkTheme = effectiveDarkTheme) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        key(currentFirebaseUser?.uid ?: "logged_out") {
                            when (gatedScreen) {
                                Screen.SPLASH -> SplashScreen(rabtaViewModel)
                                Screen.ONBOARDING -> OnboardingScreen(rabtaViewModel, currentLanguage)
                                Screen.EMAIL_REGISTRATION -> PhoneRegistrationScreen(rabtaViewModel, currentLanguage) // email login removed: number only
                                Screen.PHONE_REGISTRATION -> PhoneRegistrationScreen(rabtaViewModel, currentLanguage)
                                Screen.OTP_VERIFICATION -> OtpVerificationScreen(rabtaViewModel, currentLanguage)
                                Screen.PROFILE_SETUP -> ProfileSetupScreen(rabtaViewModel, currentLanguage)
                                Screen.ONBOARDING_BACKUP -> OnboardingBackupScreen(rabtaViewModel, currentLanguage)
                                Screen.PENDING_APPROVAL -> PendingApprovalScreen(rabtaViewModel, currentLanguage)
                                Screen.LANGUAGE_SETTINGS -> LanguagePickerScreen(rabtaViewModel)
                                Screen.ABOUT -> AboutScreen(rabtaViewModel, currentLanguage)
                                Screen.TERMS_PRIVACY -> TermsAndPrivacyScreen(rabtaViewModel, currentLanguage)
                                Screen.MAIN -> MainScreen(rabtaViewModel, currentLanguage)
                                Screen.CHAT_DETAIL -> ChatDetailScreen(
                                    viewModel = rabtaViewModel,
                                    chatId = activeChatId ?: "chat_1",
                                    language = currentLanguage
                                )
                                Screen.ADMIN_DASHBOARD -> AdminDashboardScreen(rabtaViewModel)
                                Screen.SUPPORT -> SupportScreen(rabtaViewModel)
                                Screen.BACKUP_RESTORE -> BackupScreen(rabtaViewModel)
                                Screen.SEARCH -> SearchScreen(rabtaViewModel, currentLanguage)
                                Screen.ARCHIVED_CHATS -> ArchivedChatsScreen(rabtaViewModel, currentLanguage)
                                Screen.STARRED_MESSAGES -> StarredMessagesScreen(rabtaViewModel)
                                Screen.ACCOUNT_SECURITY -> AccountSecurityScreen(rabtaViewModel)
                                Screen.PRIVACY_SETTINGS -> PrivacySettingsScreen(rabtaViewModel)
                                Screen.STORAGE_SETTINGS -> StorageSettingsScreen(rabtaViewModel)
                                Screen.LINKED_DEVICES -> LinkedDevicesScreen(rabtaViewModel)
                                Screen.NOTIFICATIONS_SETTINGS -> NotificationSettingsScreen(rabtaViewModel)
                            }

                            if (currentFirebaseUser != null && onboardingCompleted) {
                                // Unified Dual-SIM Call & Direct SMS Bottom Sheet accessible only when authenticated
                                simSheetTarget?.let { target ->
                                    UnifiedSimCallSmsBottomSheet(
                                        target = target,
                                        viewModel = rabtaViewModel,
                                        language = currentLanguage
                                    )
                                }
                                // Internet calls are not built yet: say so plainly,
                                // offer a real SIM call instead of a fake call screen.
                                internetCallNotice?.let { notice ->
                                    AlertDialog(
                                        onDismissRequest = { rabtaViewModel.dismissInternetCallNotice() },
                                        title = { Text("انٹرنیٹ کال جلد آ رہی ہے") },
                                        text = {
                                            Text(
                                                "Internet voice/video call is coming soon — it is not available yet. " +
                                                    "You can call ${notice.contactName} now with a SIM call.\n\n" +
                                                    "ابھی انٹرنیٹ کال دستیاب نہیں ہے۔ آپ ابھی سم کال کر سکتے ہیں۔"
                                            )
                                        },
                                        confirmButton = {
                                            TextButton(onClick = { rabtaViewModel.simCallFromInternetNotice() }) {
                                                Text("SIM Call / سم کال")
                                            }
                                        },
                                        dismissButton = {
                                            TextButton(onClick = { rabtaViewModel.dismissInternetCallNotice() }) {
                                                Text("Close / بند کریں")
                                            }
                                        }
                                    )
                                }
                                if (isAppLocked) {
                                    AppLockOverlay(rabtaViewModel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
