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

    /**
     * Sign-out step 1 (while still signed in): remove the token from
     * users/{uid} so the push worker stops targeting this phone.
     * Returns true when the cloud token is gone (or was never set).
     */
    suspend fun clearCloudToken(context: Context): Boolean {
        return try {
            UserProfileRepository(context.applicationContext)
                .clearFcmToken().getOrDefault(false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Sign-out step 2 (after Firebase Auth sign-out): invalidate this
     * device's FCM token itself, so even a stale copy of the old token
     * can no longer deliver pushes here. A fresh token is registered on
     * the next sign-in. Must run after sign-out, otherwise onNewToken
     * would immediately re-save a token for the outgoing account.
     */
    suspend fun deleteDeviceToken() {
        try {
            FirebaseMessaging.getInstance().deleteToken().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No Play services / offline: the cloud token is already
            // cleared, and onNewToken will not re-save while signed out.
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
