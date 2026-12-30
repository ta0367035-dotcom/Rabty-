package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.preferences.RabtaUserPreferences

object RabtaNotificationHelper {
    const val CHANNEL_MESSAGES = "rabta_messages"
    const val CHANNEL_GROUPS = "rabta_groups"
    const val CHANNEL_CALLS = "rabta_calls"
    const val CHANNEL_SECURITY = "rabta_security"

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
                description = "Two-step verification and account security alerts"
            }
        )
        manager.createNotificationChannels(channels)
    }

    /**
     * Shows a push notification received through FCM (data payload, or a
     * notification payload delivered while the app is in the foreground).
     * Silently does nothing if the user has not granted POST_NOTIFICATIONS.
     */
    fun showPushNotification(
        context: Context,
        title: String,
        body: String,
        channelId: String = CHANNEL_MESSAGES,
        notificationId: Int = 6001
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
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
                .setContentText("Encrypted notifications are active and configured.")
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
