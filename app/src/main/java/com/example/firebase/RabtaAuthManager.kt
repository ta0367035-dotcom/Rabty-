package com.example.firebase

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

sealed interface ChangeNumberOutcome {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken
    ) : ChangeNumberOutcome

    /** Firebase auto-verified the new number; credential is ready to apply. */
    data class AutoCredential(val credential: PhoneAuthCredential) : ChangeNumberOutcome
    data class Failed(val message: String) : ChangeNumberOutcome
}

sealed interface PhoneOtpSendOutcome {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken
    ) : PhoneOtpSendOutcome

    data class AutoVerified(val user: FirebaseUser) : PhoneOtpSendOutcome
    data class Failed(val message: String, val isConfigurationIssue: Boolean = false) : PhoneOtpSendOutcome
}

object RabtaAuthManager {
    private const val TAG = "RabtaAuthManager"

    fun formatE164PhoneNumber(dialCode: String, rawLocalNumber: String): String? {
        val cleanDial = dialCode.trim().let { if (it.startsWith("+")) it else "+$it" }
            .filterIndexed { idx, ch -> (idx == 0 && ch == '+') || ch.isDigit() }
        if (cleanDial.length < 2) return null

        val trimmed = rawLocalNumber.trim()
        if (trimmed.isEmpty()) return null

        val dialDigits = cleanDial.drop(1)
        val combined = when {
            trimmed.startsWith("+") -> {
                "+" + trimmed.drop(1).filter { it.isDigit() }
            }
            trimmed.startsWith("00") -> {
                "+" + trimmed.drop(2).filter { it.isDigit() }
            }
            else -> {
                var localDigits = trimmed.filter { it.isDigit() }.trimStart('0')
                if (localDigits.isEmpty()) return null
                // Prevent doubling dial code if user entered "966501234567" or "923001234567"
                if (localDigits.startsWith(dialDigits) && localDigits.length >= dialDigits.length + 7) {
                    localDigits = localDigits.removePrefix(dialDigits).trimStart('0')
                }
                if (localDigits.isEmpty()) return null
                "$cleanDial$localDigits"
            }
        }

        val totalDigits = combined.drop(1).length
        if (totalDigits !in 7..15) return null

        // Strict country validation for primary Rabta corridors (Pakistan +92 & Saudi Arabia +966)
        return when {
            combined.startsWith("+92") -> {
                val national = combined.removePrefix("+92")
                if (national.length in 9..10 && (national.firstOrNull() ?: ' ') in '2'..'9') combined else null
            }
            combined.startsWith("+966") -> {
                val national = combined.removePrefix("+966")
                if (national.length == 9 && (national.firstOrNull() ?: ' ') in listOf('1', '2', '3', '4', '5', '6', '7', '8')) combined else null
            }
            else -> {
                val national = combined.drop(1 + dialDigits.length.coerceAtMost(combined.length - 1))
                if (national.length >= 6 || !combined.startsWith(cleanDial)) combined else null
            }
        }
    }

    fun buildPhoneAuthOptions(
        activity: Activity?,
        e164PhoneNumber: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        auth: FirebaseAuth = Firebase.auth,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ): PhoneAuthOptions {
        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(e164PhoneNumber)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setCallbacks(callbacks)
        if (activity != null) {
            builder.setActivity(activity)
        }
        if (resendToken != null) {
            builder.setForceResendingToken(resendToken)
        }
        return builder.build()
    }

    fun sendPhoneOtp(
        activity: Activity?,
        e164PhoneNumber: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        auth: FirebaseAuth = Firebase.auth,
        scope: CoroutineScope,
        onOutcome: (PhoneOtpSendOutcome) -> Unit
    ) {
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                scope.launch {
                    try {
                        val result = auth.signInWithCredential(credential).await()
                        val user = result.user
                        if (user != null) {
                            onOutcome(PhoneOtpSendOutcome.AutoVerified(user))
                        } else {
                            onOutcome(PhoneOtpSendOutcome.Failed("Phone verification succeeded but user session was null."))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Auto phone sign-in failed", e)
                        onOutcome(PhoneOtpSendOutcome.Failed(e.localizedMessage ?: "Failed to complete phone sign-in."))
                    }
                }
            }

            override fun onVerificationFailed(e: FirebaseException) {
                Log.e(TAG, "Phone verification failed: ${e.message}", e)
                val code = (e as? com.google.firebase.auth.FirebaseAuthException)?.errorCode.orEmpty()
                val rawMsg = e.localizedMessage ?: "Unable to send SMS verification code."
                val isMissingActivity = e is com.google.firebase.auth.FirebaseAuthMissingActivityForRecaptchaException

                val isConfigIssue = isMissingActivity || code in setOf(
                    "ERROR_OPERATION_NOT_ALLOWED",
                    "ERROR_MISSING_CLIENT_IDENTIFIER",
                    "ERROR_CAPTCHA_CHECK_FAILED",
                    "ERROR_APP_NOT_AUTHORIZED",
                    "ERROR_BILLING_NOT_ENABLED"
                ) || rawMsg.contains("CONFIGURATION", ignoreCase = true) ||
                    rawMsg.contains("BILLING", ignoreCase = true) ||
                    rawMsg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                    rawMsg.contains("region enabled", ignoreCase = true) ||
                    rawMsg.contains("SHA", ignoreCase = true) ||
                    rawMsg.contains("Play Integrity", ignoreCase = true) ||
                    rawMsg.contains("reCAPTCHA", ignoreCase = true) ||
                    rawMsg.contains("app-not-authorized", ignoreCase = true)

                val friendlyMsg = when {
                    code == "ERROR_INVALID_PHONE_NUMBER" ->
                        "Please check your country code and mobile number format."
                    code == "ERROR_TOO_MANY_REQUESTS" ->
                        "Too many OTP requests. Please wait a moment and try again."
                    code == "ERROR_BILLING_NOT_ENABLED" || rawMsg.contains("BILLING_NOT_ENABLED", ignoreCase = true) ->
                        "SMS code sending is not switched on yet (paid SMS service not enabled). Your number is correct; please try again later."
                    code == "ERROR_OPERATION_NOT_ALLOWED" || rawMsg.contains("region enabled", ignoreCase = true) ->
                        "SMS code login is not switched on yet for this country. Please try again later."
                    isMissingActivity ->
                        "Unable to start app verification because the active screen context was unavailable. Please try again from the phone verification screen."
                    code == "ERROR_APP_NOT_AUTHORIZED" || code == "ERROR_MISSING_CLIENT_IDENTIFIER" ->
                        "This app signature is not authorized for SMS OTP on Firebase yet. Please verify SHA-1/SHA-256 and Play Integrity settings in Firebase Console."
                    code == "ERROR_CAPTCHA_CHECK_FAILED" || rawMsg.contains("reCAPTCHA", ignoreCase = true) ->
                        "App verification (Play Integrity / reCAPTCHA) was cancelled or failed. If Chrome showed a Welcome screen, tap 'Use without an account' so verification can load, then retry."
                    else -> rawMsg
                }
                onOutcome(PhoneOtpSendOutcome.Failed(friendlyMsg, isConfigIssue))
            }

            override fun onCodeSent(
                verificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                onOutcome(PhoneOtpSendOutcome.CodeSent(verificationId, token))
            }
        }

        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onOutcome(
                PhoneOtpSendOutcome.Failed(
                    message = "Unable to start SMS verification because the screen is not active. Please stay on this screen and try again.",
                    isConfigurationIssue = false
                )
            )
            return
        }

        val options = buildPhoneAuthOptions(
            activity = activity,
            e164PhoneNumber = e164PhoneNumber,
            resendToken = resendToken,
            auth = auth,
            callbacks = callbacks
        )
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    suspend fun verifyPhoneOtpCode(
        verificationId: String,
        smsCode: String,
        auth: FirebaseAuth = Firebase.auth
    ): Result<FirebaseUser> {
        val cleanCode = smsCode.filter { it.isDigit() }
        if (verificationId.isBlank()) {
            return Result.failure(IllegalStateException("Missing verification session. Please request a new SMS code."))
        }
        if (cleanCode.length != 6) {
            return Result.failure(IllegalArgumentException("Please enter the 6-digit SMS verification code."))
        }
        // Weak / well-known test codes must never open an account. If a real
        // SMS ever contains one of these, tapping Resend issues a new code.
        val digits = cleanCode.map { it.digitToInt() }
        val isWeakCode = digits.distinct().size == 1 ||
            digits.zipWithNext().all { (a, b) -> b == a + 1 } ||
            digits.zipWithNext().all { (a, b) -> b == a - 1 }
        if (isWeakCode) {
            return Result.failure(
                IllegalArgumentException(
                    "Wrong code. Please enter the code that arrived by SMS on your number. " +
                        "If no SMS arrived, tap Resend SMS Code."
                )
            )
        }
        return try {
            val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
            val result = auth.signInWithCredential(credential).await()
            val user = result.user
                ?: return Result.failure(IllegalStateException("Verification succeeded without a valid Firebase user."))
            Result.success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "OTP verification failed", e)
            val errCode = (e as? com.google.firebase.auth.FirebaseAuthException)?.errorCode.orEmpty()
            val friendly = when (errCode) {
                "ERROR_INVALID_VERIFICATION_CODE" -> "Invalid 6-digit SMS code. Please check the code and try again."
                "ERROR_SESSION_EXPIRED" -> "Verification code expired. Please tap Resend SMS Code."
                "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a moment before retrying."
                else -> e.localizedMessage ?: "OTP verification failed. Please retry."
            }
            Result.failure(IllegalStateException(friendly, e))
        }
    }

    /**
     * Change-number step 1: sends an SMS OTP to the NEW number. Unlike
     * login, auto-verification must NOT sign in as the new number; the
     * credential is applied to the current account with
     * [applyChangeNumberCredential], so the account (and its chats) stays
     * the same and only its verified number changes.
     */
    fun sendChangeNumberOtp(
        activity: Activity?,
        newE164PhoneNumber: String,
        auth: FirebaseAuth = Firebase.auth,
        onOutcome: (ChangeNumberOutcome) -> Unit
    ) {
        if (auth.currentUser == null) {
            onOutcome(ChangeNumberOutcome.Failed("Sign in first, then change your number."))
            return
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onOutcome(
                ChangeNumberOutcome.Failed(
                    "Unable to start SMS verification because the screen is not active. Please stay on this screen and try again."
                )
            )
            return
        }
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                onOutcome(ChangeNumberOutcome.AutoCredential(credential))
            }

            override fun onVerificationFailed(e: FirebaseException) {
                Log.e(TAG, "Change-number verification failed: ${e.message}", e)
                val code = (e as? com.google.firebase.auth.FirebaseAuthException)?.errorCode.orEmpty()
                val rawMsg = e.localizedMessage ?: "Unable to send SMS verification code."
                val friendly = when {
                    code == "ERROR_INVALID_PHONE_NUMBER" ->
                        "Please check the new number's country code and format."
                    code == "ERROR_TOO_MANY_REQUESTS" ->
                        "Too many OTP requests. Please wait a moment and try again."
                    code == "ERROR_BILLING_NOT_ENABLED" || rawMsg.contains("BILLING", ignoreCase = true) ->
                        "SMS code sending is not switched on yet (paid SMS service not enabled), so the number cannot be changed right now. Your current number is unchanged."
                    code == "ERROR_OPERATION_NOT_ALLOWED" || rawMsg.contains("region enabled", ignoreCase = true) ->
                        "SMS code login is not switched on yet for this country, so the number cannot be changed right now."
                    else -> rawMsg
                }
                onOutcome(ChangeNumberOutcome.Failed(friendly))
            }

            override fun onCodeSent(
                verificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                onOutcome(ChangeNumberOutcome.CodeSent(verificationId, token))
            }
        }
        val options = buildPhoneAuthOptions(
            activity = activity,
            e164PhoneNumber = newE164PhoneNumber,
            auth = auth,
            callbacks = callbacks
        )
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    /**
     * Change-number step 2 (manual code): builds the credential from the
     * SMS code and applies it to the signed-in account. Weak/well-known
     * codes are refused exactly like login OTP.
     */
    suspend fun verifyChangeNumberOtp(
        verificationId: String,
        smsCode: String,
        auth: FirebaseAuth = Firebase.auth
    ): Result<String> {
        val cleanCode = smsCode.filter { it.isDigit() }
        if (verificationId.isBlank()) {
            return Result.failure(IllegalStateException("Missing verification session. Please request a new SMS code."))
        }
        if (cleanCode.length != 6) {
            return Result.failure(IllegalArgumentException("Please enter the 6-digit SMS verification code."))
        }
        val digits = cleanCode.map { it.digitToInt() }
        val isWeakCode = digits.distinct().size == 1 ||
            digits.zipWithNext().all { (a, b) -> b == a + 1 } ||
            digits.zipWithNext().all { (a, b) -> b == a - 1 }
        if (isWeakCode) {
            return Result.failure(
                IllegalArgumentException(
                    "Wrong code. Please enter the code that arrived by SMS on the new number."
                )
            )
        }
        val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
        return applyChangeNumberCredential(credential, auth)
    }

    /** Applies a verified new-number credential to the current account. */
    suspend fun applyChangeNumberCredential(
        credential: PhoneAuthCredential,
        auth: FirebaseAuth = Firebase.auth
    ): Result<String> {
        val user = auth.currentUser
            ?: return Result.failure(IllegalStateException("Sign in first, then change your number."))
        return try {
            user.updatePhoneNumber(credential).await()
            val newNumber = auth.currentUser?.phoneNumber.orEmpty()
            if (newNumber.isBlank()) {
                Result.failure(IllegalStateException("Number change did not complete. Please try again."))
            } else {
                Result.success(newNumber)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Change-number update failed", e)
            val errCode = (e as? com.google.firebase.auth.FirebaseAuthException)?.errorCode.orEmpty()
            val friendly = when (errCode) {
                "ERROR_CREDENTIAL_ALREADY_IN_USE" ->
                    "This number is already used by another Rabta account, so it cannot be moved here."
                "ERROR_INVALID_VERIFICATION_CODE" ->
                    "Invalid 6-digit SMS code. Please check the code and try again."
                "ERROR_SESSION_EXPIRED" ->
                    "Verification code expired. Please request a new SMS code."
                "ERROR_REQUIRES_RECENT_LOGIN" ->
                    "For safety, sign out, sign in again with your current number, then change the number."
                "ERROR_TOO_MANY_REQUESTS" ->
                    "Too many attempts. Please wait a moment before retrying."
                else -> e.localizedMessage ?: "Number change failed. Your current number is unchanged."
            }
            Result.failure(IllegalStateException(friendly, e))
        }
    }

    fun signOut(
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onSignOutComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to clear credential state: ${e.message}")
                } finally {
                    Firebase.auth.signOut()
                    onSignOutComplete()
                }
            }
        }
    }
}
