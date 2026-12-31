package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.localization.AppLanguage
import com.example.security.PinHasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.rabtaDataStore: DataStore<Preferences> by preferencesDataStore(name = "rabta_settings")

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

enum class VisibilityScope(val label: String) {
    EVERYONE("Everyone"),
    MY_CONTACTS("My Contacts"),
    NOBODY("Nobody")
}

data class RabtaUserPreferences(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val readReceiptsEnabled: Boolean = true,
    val lastSeenVisibility: VisibilityScope = VisibilityScope.EVERYONE,
    val profilePhotoVisibility: VisibilityScope = VisibilityScope.EVERYONE,
    val disappearingDefaultSeconds: Long = 0L,
    val securityNotificationsEnabled: Boolean = true,
    val twoStepEnabled: Boolean = false,
    val twoStepPinHash: String = "",
    // Salt for the PBKDF2 PIN hash; blank only for legacy unsalted hashes.
    val twoStepPinSalt: String = "",
    val pinFailedAttempts: Int = 0,
    val pinLockoutUntilEpoch: Long = 0L,
    // Blocked senders, by Firebase uid and by normalized phone number.
    // Incoming messages/notifications from these are dropped on this phone.
    val blockedUidsCsv: String = "",
    val blockedPhonesCsv: String = "",
    val mediaVisibilityEnabled: Boolean = true,
    val notifyMessages: Boolean = true,
    val notifyGroups: Boolean = true,
    val notifyCalls: Boolean = true,
    val notifySecurityAlerts: Boolean = true,
    val lastBackupSummary: String = "No backup created yet",
    val encryptedBackupEnabled: Boolean = true,
    val backupEmail: String = "",
    val backupEmailVerified: Boolean = false,
    val currentUserName: String = "Rabta User",
    val currentUserPhone: String = "",
    val currentUserEmail: String = "",
    val currentUserStatusBio: String = "Connect Everyone, Everywhere 🇵🇰",
    val currentUserPhotoUri: String = "",
    val currentUserAccountStatus: String = "APPROVED",
    val onboardingCompleted: Boolean = false,
    val lastContactSyncEpoch: Long = 0L,
    val lastContactSyncSummary: String = "Sync contacts to find friends on Rabta",
    val autoSimFallbackEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val silenceUnknownCallers: Boolean = false,
    val statusPrivacyScope: VisibilityScope = VisibilityScope.MY_CONTACTS,
    val enterIsSend: Boolean = false,
    val chatFontScale: String = "Medium",
    val termsAcceptedVersion: String = "",
    val termsAcceptedEpoch: Long = 0L,
    val chatWallpaper: String = "Default"
)

class RabtaPreferencesManager(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val READ_RECEIPTS = booleanPreferencesKey("read_receipts")
        val LAST_SEEN = stringPreferencesKey("last_seen_visibility")
        val PROFILE_PHOTO = stringPreferencesKey("profile_photo_visibility")
        val DISAPPEARING_SECONDS = longPreferencesKey("disappearing_seconds")
        val SECURITY_NOTIFICATIONS = booleanPreferencesKey("security_notifications")
        val TWO_STEP_ENABLED = booleanPreferencesKey("two_step_enabled")
        val TWO_STEP_PIN_HASH = stringPreferencesKey("two_step_pin_hash")
        val TWO_STEP_PIN_SALT = stringPreferencesKey("two_step_pin_salt")
        val PIN_FAILED_ATTEMPTS = intPreferencesKey("pin_failed_attempts")
        val PIN_LOCKOUT_UNTIL = longPreferencesKey("pin_lockout_until_epoch")
        val BLOCKED_UIDS = stringPreferencesKey("blocked_uids_csv")
        val BLOCKED_PHONES = stringPreferencesKey("blocked_phones_csv")
        val MEDIA_VISIBILITY = booleanPreferencesKey("media_visibility")
        val NOTIFY_MESSAGES = booleanPreferencesKey("notify_messages")
        val NOTIFY_GROUPS = booleanPreferencesKey("notify_groups")
        val NOTIFY_CALLS = booleanPreferencesKey("notify_calls")
        val NOTIFY_SECURITY = booleanPreferencesKey("notify_security")
        val LAST_BACKUP = stringPreferencesKey("last_backup_summary")
        val ENCRYPTED_BACKUP = booleanPreferencesKey("encrypted_backup")
        val BACKUP_EMAIL = stringPreferencesKey("backup_email")
        val BACKUP_EMAIL_VERIFIED = booleanPreferencesKey("backup_email_verified")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_PHONE = stringPreferencesKey("user_phone")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_BIO = stringPreferencesKey("user_bio")
        val USER_PHOTO_URI = stringPreferencesKey("user_photo_uri")
        val USER_ACCOUNT_STATUS = stringPreferencesKey("user_account_status")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val LAST_CONTACT_SYNC_EPOCH = longPreferencesKey("last_contact_sync_epoch")
        val LAST_CONTACT_SYNC_SUMMARY = stringPreferencesKey("last_contact_sync_summary")
        val AUTO_SIM_FALLBACK = booleanPreferencesKey("auto_sim_fallback")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val SILENCE_UNKNOWN_CALLERS = booleanPreferencesKey("silence_unknown_callers")
        val STATUS_PRIVACY = stringPreferencesKey("status_privacy_scope")
        val ENTER_IS_SEND = booleanPreferencesKey("enter_is_send")
        val CHAT_FONT_SCALE = stringPreferencesKey("chat_font_scale")
        val TERMS_VERSION = stringPreferencesKey("terms_accepted_version")
        val TERMS_EPOCH = longPreferencesKey("terms_accepted_epoch")
        val CHAT_WALLPAPER = stringPreferencesKey("chat_wallpaper")
    }

    val preferencesFlow: Flow<RabtaUserPreferences> = context.rabtaDataStore.data.map { prefs ->
        val langCode = prefs[Keys.LANGUAGE] ?: AppLanguage.ENGLISH.code
        val lang = AppLanguage.values().find { it.code == langCode } ?: AppLanguage.ENGLISH
        val theme = runCatching {
            ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.LIGHT.name)
        }.getOrDefault(ThemeMode.LIGHT)

        val lastSeen = runCatching {
            VisibilityScope.valueOf(prefs[Keys.LAST_SEEN] ?: VisibilityScope.EVERYONE.name)
        }.getOrDefault(VisibilityScope.EVERYONE)

        val profilePhoto = runCatching {
            VisibilityScope.valueOf(prefs[Keys.PROFILE_PHOTO] ?: VisibilityScope.EVERYONE.name)
        }.getOrDefault(VisibilityScope.EVERYONE)

        val statusPrivacy = runCatching {
            VisibilityScope.valueOf(prefs[Keys.STATUS_PRIVACY] ?: VisibilityScope.MY_CONTACTS.name)
        }.getOrDefault(VisibilityScope.MY_CONTACTS)

        RabtaUserPreferences(
            language = lang,
            themeMode = theme,
            readReceiptsEnabled = prefs[Keys.READ_RECEIPTS] ?: true,
            lastSeenVisibility = lastSeen,
            profilePhotoVisibility = profilePhoto,
            disappearingDefaultSeconds = prefs[Keys.DISAPPEARING_SECONDS] ?: 0L,
            securityNotificationsEnabled = prefs[Keys.SECURITY_NOTIFICATIONS] ?: true,
            twoStepEnabled = prefs[Keys.TWO_STEP_ENABLED] ?: false,
            twoStepPinHash = prefs[Keys.TWO_STEP_PIN_HASH] ?: "",
            twoStepPinSalt = prefs[Keys.TWO_STEP_PIN_SALT] ?: "",
            pinFailedAttempts = prefs[Keys.PIN_FAILED_ATTEMPTS] ?: 0,
            pinLockoutUntilEpoch = prefs[Keys.PIN_LOCKOUT_UNTIL] ?: 0L,
            blockedUidsCsv = prefs[Keys.BLOCKED_UIDS] ?: "",
            blockedPhonesCsv = prefs[Keys.BLOCKED_PHONES] ?: "",
            mediaVisibilityEnabled = prefs[Keys.MEDIA_VISIBILITY] ?: true,
            notifyMessages = prefs[Keys.NOTIFY_MESSAGES] ?: true,
            notifyGroups = prefs[Keys.NOTIFY_GROUPS] ?: true,
            notifyCalls = prefs[Keys.NOTIFY_CALLS] ?: true,
            notifySecurityAlerts = prefs[Keys.NOTIFY_SECURITY] ?: true,
            lastBackupSummary = prefs[Keys.LAST_BACKUP] ?: "Ready for encrypted backup",
            encryptedBackupEnabled = prefs[Keys.ENCRYPTED_BACKUP] ?: true,
            backupEmail = prefs[Keys.BACKUP_EMAIL] ?: "",
            backupEmailVerified = prefs[Keys.BACKUP_EMAIL_VERIFIED] ?: false,
            currentUserName = prefs[Keys.USER_NAME] ?: "Rabta User",
            currentUserPhone = prefs[Keys.USER_PHONE] ?: "",
            currentUserEmail = prefs[Keys.USER_EMAIL] ?: "",
            currentUserStatusBio = prefs[Keys.USER_BIO] ?: "Connect Everyone, Everywhere 🇵🇰",
            currentUserPhotoUri = prefs[Keys.USER_PHOTO_URI] ?: "",
            currentUserAccountStatus = prefs[Keys.USER_ACCOUNT_STATUS] ?: "APPROVED",
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            lastContactSyncEpoch = prefs[Keys.LAST_CONTACT_SYNC_EPOCH] ?: 0L,
            lastContactSyncSummary = prefs[Keys.LAST_CONTACT_SYNC_SUMMARY] ?: "Sync contacts to find friends on Rabta",
            autoSimFallbackEnabled = prefs[Keys.AUTO_SIM_FALLBACK] ?: true,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            silenceUnknownCallers = prefs[Keys.SILENCE_UNKNOWN_CALLERS] ?: false,
            statusPrivacyScope = statusPrivacy,
            enterIsSend = prefs[Keys.ENTER_IS_SEND] ?: false,
            chatFontScale = prefs[Keys.CHAT_FONT_SCALE] ?: "Medium",
            termsAcceptedVersion = prefs[Keys.TERMS_VERSION] ?: "",
            termsAcceptedEpoch = prefs[Keys.TERMS_EPOCH] ?: 0L,
            chatWallpaper = prefs[Keys.CHAT_WALLPAPER] ?: "Default"
        )
    }

    suspend fun setChatWallpaper(name: String) { context.rabtaDataStore.edit { it[Keys.CHAT_WALLPAPER] = name } }
    suspend fun setLanguage(language: AppLanguage) {
        context.rabtaDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.rabtaDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setReadReceipts(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.READ_RECEIPTS] = enabled }
    }

    suspend fun setLastSeenVisibility(scope: VisibilityScope) {
        context.rabtaDataStore.edit { it[Keys.LAST_SEEN] = scope.name }
    }

    suspend fun setProfilePhotoVisibility(scope: VisibilityScope) {
        context.rabtaDataStore.edit { it[Keys.PROFILE_PHOTO] = scope.name }
    }

    suspend fun setDisappearingDefault(seconds: Long) {
        context.rabtaDataStore.edit { it[Keys.DISAPPEARING_SECONDS] = seconds }
    }

    suspend fun setSecurityNotifications(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.SECURITY_NOTIFICATIONS] = enabled }
    }

    suspend fun setTwoStepPin(enabled: Boolean, pin: String) {
        val salted = if (enabled && pin.isNotBlank()) PinHasher.hashNewPin(pin.trim()) else null
        context.rabtaDataStore.edit {
            it[Keys.TWO_STEP_ENABLED] = enabled
            it[Keys.TWO_STEP_PIN_HASH] = salted?.hashBase64 ?: ""
            it[Keys.TWO_STEP_PIN_SALT] = salted?.saltBase64 ?: ""
            it[Keys.PIN_FAILED_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL] = 0L
        }
    }

    /** Stores an already-computed salted PIN hash (single source of truth). */
    suspend fun setTwoStepPinHash(enabled: Boolean, hashBase64: String, saltBase64: String) {
        context.rabtaDataStore.edit {
            it[Keys.TWO_STEP_ENABLED] = enabled
            it[Keys.TWO_STEP_PIN_HASH] = hashBase64
            it[Keys.TWO_STEP_PIN_SALT] = saltBase64
            it[Keys.PIN_FAILED_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL] = 0L
        }
    }

    /** Persists PIN attempt/lockout state so restarting the app cannot reset it. */
    suspend fun setPinAttemptState(failedAttempts: Int, lockoutUntilEpoch: Long) {
        context.rabtaDataStore.edit {
            it[Keys.PIN_FAILED_ATTEMPTS] = failedAttempts
            it[Keys.PIN_LOCKOUT_UNTIL] = lockoutUntilEpoch
        }
    }

    suspend fun setBlockedSets(uidsCsv: String, phonesCsv: String) {
        context.rabtaDataStore.edit {
            it[Keys.BLOCKED_UIDS] = uidsCsv
            it[Keys.BLOCKED_PHONES] = phonesCsv
        }
    }

    suspend fun setMediaVisibility(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.MEDIA_VISIBILITY] = enabled }
    }

    suspend fun updateNotificationSettings(messages: Boolean, groups: Boolean, calls: Boolean, security: Boolean) {
        context.rabtaDataStore.edit {
            it[Keys.NOTIFY_MESSAGES] = messages
            it[Keys.NOTIFY_GROUPS] = groups
            it[Keys.NOTIFY_CALLS] = calls
            it[Keys.NOTIFY_SECURITY] = security
        }
    }

    suspend fun updateBackupSummary(summary: String) {
        context.rabtaDataStore.edit { it[Keys.LAST_BACKUP] = summary }
    }

    suspend fun setEncryptedBackupEnabled(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.ENCRYPTED_BACKUP] = enabled }
    }

    suspend fun setBackupEmail(email: String) {
        context.rabtaDataStore.edit { it[Keys.BACKUP_EMAIL] = email.trim(); it[Keys.BACKUP_EMAIL_VERIFIED] = false }
    }

    suspend fun updateUserProfile(
        name: String,
        phone: String,
        email: String,
        bio: String,
        status: String,
        photoUri: String = ""
    ) {
        context.rabtaDataStore.edit {
            it[Keys.USER_NAME] = name
            it[Keys.USER_PHONE] = phone
            it[Keys.USER_EMAIL] = email
            it[Keys.USER_BIO] = bio
            it[Keys.USER_PHOTO_URI] = photoUri
            it[Keys.USER_ACCOUNT_STATUS] = status
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.rabtaDataStore.edit {
            it[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun updateUserAccountStatus(status: String) {
        context.rabtaDataStore.edit { it[Keys.USER_ACCOUNT_STATUS] = status }
    }

    suspend fun updateContactSyncStatus(epoch: Long, summary: String) {
        context.rabtaDataStore.edit {
            it[Keys.LAST_CONTACT_SYNC_EPOCH] = epoch
            it[Keys.LAST_CONTACT_SYNC_SUMMARY] = summary
        }
    }

    suspend fun setAutoSimFallback(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.AUTO_SIM_FALLBACK] = enabled }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setSilenceUnknownCallers(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.SILENCE_UNKNOWN_CALLERS] = enabled }
    }

    suspend fun setStatusPrivacyScope(scope: VisibilityScope) {
        context.rabtaDataStore.edit { it[Keys.STATUS_PRIVACY] = scope.name }
    }

    suspend fun setEnterIsSend(enabled: Boolean) {
        context.rabtaDataStore.edit { it[Keys.ENTER_IS_SEND] = enabled }
    }

    suspend fun setChatFontScale(scale: String) {
        context.rabtaDataStore.edit { it[Keys.CHAT_FONT_SCALE] = scale }
    }

    suspend fun recordTermsAcceptance(version: String, epoch: Long) {
        context.rabtaDataStore.edit {
            it[Keys.TERMS_VERSION] = version
            it[Keys.TERMS_EPOCH] = epoch
        }
    }

    /**
     * Removes every account-bound value: profile, backup email, PIN hash and
     * salt, attempt/lockout state, blocked lists and contact-sync state.
     * Only device preferences (language, theme, notification toggles) stay.
     */
    suspend fun clearAllAccountPreferences() {
        context.rabtaDataStore.edit { prefs ->
            prefs.remove(Keys.USER_NAME)
            prefs.remove(Keys.USER_PHONE)
            prefs.remove(Keys.USER_EMAIL)
            prefs.remove(Keys.USER_BIO)
            prefs.remove(Keys.USER_PHOTO_URI)
            prefs.remove(Keys.BACKUP_EMAIL)
            prefs.remove(Keys.BACKUP_EMAIL_VERIFIED)
            prefs.remove(Keys.LAST_BACKUP)
            prefs.remove(Keys.TWO_STEP_PIN_HASH)
            prefs.remove(Keys.TWO_STEP_PIN_SALT)
            prefs.remove(Keys.PIN_FAILED_ATTEMPTS)
            prefs.remove(Keys.PIN_LOCKOUT_UNTIL)
            prefs.remove(Keys.BLOCKED_UIDS)
            prefs.remove(Keys.BLOCKED_PHONES)
            prefs.remove(Keys.LAST_CONTACT_SYNC_EPOCH)
            prefs.remove(Keys.LAST_CONTACT_SYNC_SUMMARY)
            prefs.remove(Keys.TERMS_VERSION)
            prefs.remove(Keys.TERMS_EPOCH)
            prefs[Keys.TWO_STEP_ENABLED] = false
            prefs[Keys.APP_LOCK_ENABLED] = false
            prefs[Keys.ONBOARDING_COMPLETED] = false
            prefs[Keys.USER_ACCOUNT_STATUS] = "REGISTRATION_PENDING"
        }
    }
}
