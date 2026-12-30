package com.example.firebase

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Fetches this device's FCM registration token and saves it to
 * Firestore users/{uid}.fcmToken (see UserProfileRepository.saveFcmToken).
 *
 * Receiving pushes only needs this client code. Actually SENDING a push to
 * another user needs a trusted server (e.g. Cloud Functions) holding the
 * FCM server credentials - that must never be done from the app itself.
 * The token value is never logged.
 */
object FcmTokenRegistrar {

    /** Call after login and after onboarding/profile creation. Best-effort. */
    suspend fun registerCurrentToken(context: Context) {
        try {
            val token = FirebaseMessaging.getInstance().token.await()
            if (token.isNotBlank()) {
                UserProfileRepository(context.applicationContext).saveFcmToken(token)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No Play services / offline / profile not created yet: the token
            // is retried on the next login, app start, or token refresh.
        }
    }

    /** Call from FirebaseMessagingService.onNewToken. Best-effort. */
    suspend fun saveToken(context: Context, token: String) {
        try {
            if (token.isNotBlank()) {
                UserProfileRepository(context.applicationContext).saveFcmToken(token)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Retried on next login / app start via registerCurrentToken.
        }
    }
}
