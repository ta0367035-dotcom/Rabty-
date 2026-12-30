package com.example.firebase

import com.example.util.RabtaNotificationHelper
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives FCM push messages.
 *
 * - Data payloads (and notification payloads while the app is in the
 *   foreground) arrive in onMessageReceived and are shown on the existing
 *   Rabta notification channels. Expected data keys: "title", "body",
 *   optional "type" ("group" for the groups channel) and "chatId".
 * - Notification payloads while the app is in the background are displayed
 *   by FCM itself using the default channel/icon set in AndroidManifest.
 * - onNewToken saves the refreshed token to users/{uid}.fcmToken.
 *
 * Message contents and tokens are never logged.
 */
class RabtaMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // The system may stop this service soon after the callback, so this
        // save is best-effort; login/app-start registration is the backstop.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            FcmTokenRegistrar.saveToken(applicationContext, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.data["title"] ?: message.notification?.title ?: "Rabta"
        val body = message.data["body"] ?: message.notification?.body ?: return
        if (body.isBlank()) return
        val channelId = if (message.data["type"] == "group") {
            RabtaNotificationHelper.CHANNEL_GROUPS
        } else {
            RabtaNotificationHelper.CHANNEL_MESSAGES
        }
        // One notification per chat: a newer message replaces the older one.
        val notificationId = (message.data["chatId"] ?: title).hashCode()
        RabtaNotificationHelper.showPushNotification(
            context = applicationContext,
            title = title,
            body = body,
            channelId = channelId,
            notificationId = notificationId
        )
    }
}
