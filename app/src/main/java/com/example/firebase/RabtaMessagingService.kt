package com.example.firebase

import com.example.contacts.PhoneNumberHelper
import com.example.data.local.RabtaDatabase
import com.example.data.preferences.RabtaPreferencesManager
import com.example.util.RabtaNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Receives FCM push messages.
 *
 * Before anything is shown, the phone checks:
 * - somebody is actually signed in (no pushes after sign-out),
 * - the user's notification toggles for direct/group messages,
 * - the sender is not blocked (by uid from the payload, or by the local
 *   conversation's peer uid / phone number for older payloads),
 * - the chat is not muted.
 * Only then is the notification posted on the Rabta channels. Expected
 * data keys: "title", "body", optional "type" ("group" for the groups
 * channel), "chatId" and "senderId".
 *
 * onNewToken saves the refreshed token to users/{uid}.fcmToken (only
 * while signed in). Message contents and tokens are never logged.
 */
class RabtaMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // The system may stop this service soon after the callback, so this
        // save is best-effort; login/app-start registration is the backstop.
        // While signed out nothing is saved (saveFcmToken requires a user).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            FcmTokenRegistrar.saveToken(applicationContext, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.data["title"] ?: message.notification?.title ?: "Rabta"
        val body = message.data["body"] ?: message.notification?.body ?: return
        if (body.isBlank()) return
        val isGroup = message.data["type"] == "group"
        val chatId = message.data["chatId"].orEmpty()
        val senderId = message.data["senderId"].orEmpty()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (shouldShow(isGroup, chatId, senderId)) {
                    val channelId = if (isGroup) {
                        RabtaNotificationHelper.CHANNEL_GROUPS
                    } else {
                        RabtaNotificationHelper.CHANNEL_MESSAGES
                    }
                    // One notification per chat: a newer message replaces the older one.
                    val notificationId = chatId.ifBlank { title }.hashCode()
                    RabtaNotificationHelper.showPushNotification(
                        context = applicationContext,
                        title = title,
                        body = body,
                        channelId = channelId,
                        notificationId = notificationId,
                        chatId = chatId.ifBlank { null },
                        chatType = if (isGroup) "GROUP" else "DIRECT",
                        senderId = senderId.ifBlank { null },
                        senderName = title
                    )
                }
            } catch (e: Exception) {
                // A failed check must not crash the service; the message
                // itself still syncs into the chat when Rabta opens.
            }
        }
    }

    private suspend fun shouldShow(
        isGroup: Boolean,
        chatId: String,
        senderId: String
    ): Boolean {
        val currentUid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
            ?: return false
        if (senderId.isNotBlank() && senderId == currentUid) return false

        val prefs = runCatching {
            RabtaPreferencesManager(applicationContext).preferencesFlow.first()
        }.getOrNull()
        if (prefs != null) {
            if (isGroup && !prefs.notifyGroups) return false
            if (!isGroup && !prefs.notifyMessages) return false
            val blockedUids = prefs.blockedUidsCsv.split(",")
                .map { it.trim() }.filter { it.isNotBlank() }.toSet()
            if (senderId.isNotBlank() && senderId in blockedUids) return false

            if (chatId.isNotBlank()) {
                val conv = runCatching {
                    RabtaDatabase.getInstance(applicationContext)
                        .conversationDao().getById(chatId)
                }.getOrNull()
                if (conv != null) {
                    if (conv.isMuted) return false
                    val peerUids = conv.participantUidsCsv.split(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() && it != currentUid }
                    if (peerUids.any { it in blockedUids }) return false
                    if (conv.recipientPhone.isNotBlank()) {
                        val blockedPhones = prefs.blockedPhonesCsv.split(",")
                            .map { it.trim() }.filter { it.isNotBlank() }.toSet()
                        val normalized = PhoneNumberHelper.normalizeToE164(conv.recipientPhone)
                            ?: conv.recipientPhone.replace(" ", "").replace("-", "")
                        if (normalized in blockedPhones) return false
                    }
                }
            }
        }
        return true
    }
}
