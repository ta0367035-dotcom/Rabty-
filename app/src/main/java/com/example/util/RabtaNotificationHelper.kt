package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.contacts.PhoneNumberHelper
import com.example.data.local.RabtaDatabase
import com.example.data.preferences.RabtaPreferencesManager
import com.example.data.preferences.RabtaUserPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

object RabtaNotificationHelper {
    const val CHANNEL_MESSAGES = "rabta_messages"
    const val CHANNEL_GROUPS = "rabta_groups"
    const val CHANNEL_CALLS = "rabta_calls"
    const val CHANNEL_SECURITY = "rabta_security"

    /**
     * Intent extra carrying the chat a notification belongs to.
     * MainActivity must read this in onCreate/onNewIntent and open that
     * chat (viewModel.openChat(chatId)); without that wiring a tap only
     * opens the app. The extra + data URI are set here so each chat's
     * PendingIntent stays distinct.
     */
    const val EXTRA_CHAT_ID = "rabta_chat_id"
    const val EXTRA_CHAT_TYPE = "rabta_chat_type"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val channels = listOf(
            NotificationChannel(
                CHANNEL_MESSAGES,
                "Direct Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "New one-to-one message alerts on Rabta"
            },
            NotificationChannel(
                CHANNEL_GROUPS,
                "Group Conversations",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Group message & announcement alerts"
            },
            NotificationChannel(
                CHANNEL_CALLS,
                "Call Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Call notifications (internet calls are not available yet)"
            },
            NotificationChannel(
                CHANNEL_SECURITY,
                "Security Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "PIN, app lock and account security alerts on this phone"
            }
        )
        manager.createNotificationChannels(channels)
    }

    /**
     * Shows a push notification received through FCM (data payload, or a
     * notification payload delivered while the app is in the foreground).
     *
     * The user's notification toggles, per-chat mute and blocked contacts
     * are honoured here: a category switched off in Settings, a muted
     * chat, or a blocked sender produces NO notification. Call this from
     * a background thread (RabtaMessagingService does); the preference and
     * database checks are short blocking reads with timeouts, and any
     * check that cannot complete fails open (notification shown) rather
     * than silently swallowing a message alert.
     *
     * Note: this only governs notifications the app itself posts. The FCM
     * worker must keep sending data-only payloads; a notification payload
     * delivered in the background is displayed by FCM directly and would
     * bypass these checks.
     */
    fun showPushNotification(
        context: Context,
        title: String,
        body: String,
        channelId: String = CHANNEL_MESSAGES,
        notificationId: Int = 6001,
        chatId: String? = null,
        chatType: String? = null,
        senderId: String? = null,
        senderName: String? = null
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return
        if (!isCategoryEnabled(context, channelId)) return
        if (isMutedOrBlocked(context, chatId, senderId, senderName ?: title)) return

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (!chatId.isNullOrBlank()) {
                putExtra(EXTRA_CHAT_ID, chatId)
                if (!chatType.isNullOrBlank()) putExtra(EXTRA_CHAT_TYPE, chatType)
                // Distinct data URI per chat so PendingIntents for
                // different chats never overwrite each other's extras.
                data = Uri.parse("rabta://chat/${Uri.encode(chatId)}")
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (e: SecurityException) {
            // Permission revoked between the check and posting; nothing to do.
        }
    }

    /** Settings toggle for this notification category. Fails open. */
    private fun isCategoryEnabled(context: Context, channelId: String): Boolean {
        val prefs = readPreferences(context) ?: return true
        return when (channelId) {
            CHANNEL_GROUPS -> prefs.notifyGroups
            CHANNEL_CALLS -> prefs.notifyCalls
            CHANNEL_SECURITY -> prefs.notifySecurityAlerts && prefs.securityNotificationsEnabled
            else -> prefs.notifyMessages
        }
    }

    private fun readPreferences(context: Context): RabtaUserPreferences? =
        runCatching {
            runBlocking {
                withTimeoutOrNull(2_000) {
                    RabtaPreferencesManager(context).preferencesFlow.first()
                }
            }
        }.getOrNull()

    /**
     * True when this chat is muted or the sender is blocked. Matching, in
     * order of reliability: exact chatId for mute; blocked uid/phone sets
     * from preferences; blocked contacts by phone (against the chat's
     * recipient number) or exact name. Fails open on any error.
     */
    private fun isMutedOrBlocked(
        context: Context,
        chatId: String?,
        senderId: String?,
        senderName: String?
    ): Boolean {
        return runCatching {
            val prefs = readPreferences(context)
            if (prefs != null) {
                val blockedUids = prefs.blockedUidsCsv.split(",")
                    .map { it.trim() }.filter { it.isNotBlank() }.toSet()
                if (!senderId.isNullOrBlank() && senderId in blockedUids) return true
            }

            runBlocking {
                withTimeoutOrNull(2_000) {
                    val db = RabtaDatabase.getInstance(context)
                    val conversation = chatId?.takeIf { it.isNotBlank() }
                        ?.let { db.conversationDao().getById(it) }
                    if (conversation?.isMuted == true) return@withTimeoutOrNull true

                    val blockedContacts = db.contactDao().getAllContactsOnce()
                        .filter { it.isBlocked }
                    if (blockedContacts.isEmpty() && prefs == null) {
                        return@withTimeoutOrNull false
                    }

                    // Blocked by phone: compare the chat's recipient
                    // number with blocked numbers (preferences set +
                    // blocked contacts), all normalized to E.164.
                    val blockedPhones = mutableSetOf<String>()
                    prefs?.blockedPhonesCsv?.split(",")?.forEach { raw ->
                        PhoneNumberHelper.normalizeToE164(raw.trim())
                            ?.let { blockedPhones.add(it) }
                    }
                    blockedContacts.forEach { contact ->
                        val normalized = contact.normalizedPhone.ifBlank {
                            PhoneNumberHelper.normalizeToE164(contact.phoneNumber).orEmpty()
                        }
                        if (normalized.isNotBlank()) blockedPhones.add(normalized)
                    }
                    val recipientPhone = conversation?.recipientPhone
                        ?.takeIf { it.isNotBlank() }
                        ?.let { PhoneNumberHelper.normalizeToE164(it) }
                    if (recipientPhone != null && recipientPhone in blockedPhones) {
                        return@withTimeoutOrNull true
                    }

                    // Last resort, exact-name match against a blocked
                    // contact (names are not unique, so only an exact
                    // full-name match counts).
                    val name = senderName?.trim().orEmpty()
                    name.isNotBlank() && blockedContacts.any {
                        it.name.trim().equals(name, ignoreCase = true)
                    }
                } ?: false
            }
        }.getOrDefault(false)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    /**
     * Local security alert (PIN set/changed/disabled, app lock toggled).
     * The category check inside showPushNotification honours the user's
     * security-notification toggles.
     */
    fun showSecurityNotification(context: Context, title: String, body: String) {
        showPushNotification(
            context = context,
            title = title,
            body = body,
            channelId = CHANNEL_SECURITY,
            notificationId = SECURITY_NOTIFICATION_ID
        )
    }

    /** Cancels every Rabta notification (sign-out / account deletion). */
    fun cancelAllNotifications(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancelAll() }
    }

    /** Cancels the notification for one chat (e.g. after blocking it). */
    fun cancelChatNotification(context: Context, chatId: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(chatId.hashCode()) }
    }

    private const val SECURITY_NOTIFICATION_ID = 6002

    fun postTestNotification(
        context: Context,
        prefs: RabtaUserPreferences
    ): Result<String> {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) {
            return Result.failure(SecurityException("POST_NOTIFICATIONS permission not granted."))
        }
        val channelId = when {
            prefs.notifyMessages -> CHANNEL_MESSAGES
            prefs.notifyGroups -> CHANNEL_GROUPS
            prefs.notifyCalls -> CHANNEL_CALLS
            prefs.notifySecurityAlerts -> CHANNEL_SECURITY
            else -> return Result.failure(IllegalStateException("All notification categories are turned off."))
        }

        return try {
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("رابطہ | Rabta")
                .setContentText("Notifications are active and configured.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(5001, notification)
            Result.success("Notification channel verified ($channelId).")
        } catch (se: SecurityException) {
            Result.failure(se)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
