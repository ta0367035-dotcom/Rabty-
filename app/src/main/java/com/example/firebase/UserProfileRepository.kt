package com.example.firebase

import android.content.Context
import com.example.R
import com.example.contacts.PhoneNumberHelper
import com.example.util.ProfilePhotoCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val phoneNumber: String = "",
    val countryCode: String = "PK",
    val email: String = "",
    val photoUri: String = "",
    val statusBio: String = "",
    val profilePhotoVisibility: String = "EVERYONE",
    val lastSeenVisibility: String = "EVERYONE",
    val statusPrivacyScope: String = "MY_CONTACTS",
    val onboardingCompleted: Boolean = false,
    val backupConfigured: Boolean = false,
    // Written only by a verified admin (admins/{uid}); empty = normal user.
    val accountStatus: String = "",
    val fcmToken: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

class UserProfileRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = Firebase.auth,
        appContext = context.applicationContext
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Rabta Firestore profile.")
    }

    fun observeOwnProfile(): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        val docRef = db.collection(COLLECTION_USERS).document(uid)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path, auth)
                    }
                    throw error
                }
        )
    }

    suspend fun getProfile(userId: String = requireUserId()): Result<UserProfile?> {
        val docRef = db.collection(COLLECTION_USERS).document(userId)
        return try {
            val snap = docRef.get().await()
            val profile = if (snap.exists()) {
                snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun saveUserProfile(
        displayName: String,
        phoneNumber: String,
        countryCode: String,
        email: String = "",
        photoUri: String = "",
        statusBio: String = "",
        onboardingCompleted: Boolean,
        backupConfigured: Boolean
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cleanName = displayName.trim().ifBlank { "Rabta User" }.take(80)
        val cleanCountry = countryCode.trim().uppercase().take(8).ifBlank { "PK" }
        val docRef = db.collection(COLLECTION_USERS).document(uid)
        return try {
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val createPayload = mapOf<String, Any?>(
                    "uid" to uid,
                    "displayName" to cleanName,
                    "phoneNumber" to phoneNumber.trim().take(32),
                    "countryCode" to cleanCountry,
                    "email" to email.trim().take(120),
                    "photoUri" to photoUri.trim().take(500),
                    "statusBio" to statusBio.trim().take(200),
                    "onboardingCompleted" to onboardingCompleted,
                    "backupConfigured" to backupConfigured,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }.mapValues { it.value!! }
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mapOf<String, Any?>(
                    "displayName" to cleanName,
                    "phoneNumber" to phoneNumber.trim().take(32),
                    "countryCode" to cleanCountry,
                    "email" to email.trim().take(120),
                    "photoUri" to photoUri.trim().take(500),
                    "statusBio" to statusBio.trim().take(200),
                    "onboardingCompleted" to onboardingCompleted,
                    "backupConfigured" to backupConfigured,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }.mapValues { it.value!! }
                docRef.update(updatePayload).await()
            }
            val normalizedE164 = PhoneNumberHelper.normalizeToE164(phoneNumber)
            if (normalizedE164 != null) {
                val phoneHash = PhoneNumberHelper.sha256Hex(normalizedE164)
                // Respect the visibility the user already chose: saving the
                // profile must never re-publish a photo set to NOBODY.
                val visibility = existing.getString("profilePhotoVisibility")
                    ?.takeIf { it in setOf("EVERYONE", "MY_CONTACTS", "NOBODY") }
                    ?: "EVERYONE"
                val directoryPhoto = withContext(Dispatchers.IO) {
                    ProfilePhotoCodec.publishablePhotoUri(appContext, photoUri, visibility)
                }
                runCatching {
                    // Merge so privacy fields written by updatePrivacyVisibility
                    // are not wiped. A local picked photo is published as a
                    // small JPEG thumbnail so other users can actually see it.
                    db.collection(COLLECTION_DIRECTORY).document(phoneHash).set(
                        mapOf(
                            "uid" to uid,
                            "phoneHash" to phoneHash,
                            "displayName" to cleanName,
                            "photoUri" to directoryPhoto,
                            "statusBio" to statusBio.trim().take(200),
                            "profilePhotoVisibility" to visibility,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val op = if (auth.currentUser != null) OperationType.WRITE else OperationType.CREATE
            handleFirestoreError(e, op, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun markOnboardingCompleted(backupConfigured: Boolean): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val docRef = db.collection(COLLECTION_USERS).document(uid)
        return try {
            val user = auth.currentUser
            val existing = docRef.get().await()
            val resolvedPhone = if (existing.exists()) {
                existing.getString("phoneNumber").orEmpty().ifBlank { user?.phoneNumber.orEmpty() }
            } else {
                user?.phoneNumber.orEmpty()
            }
            val resolvedName = if (existing.exists()) {
                existing.getString("displayName").orEmpty().ifBlank { "Rabta User" }
            } else {
                user?.displayName?.ifBlank { null } ?: "Rabta User"
            }
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "onboardingCompleted" to true,
                        "backupConfigured" to backupConfigured,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val createPayload = mapOf(
                    "uid" to uid,
                    "displayName" to resolvedName,
                    "phoneNumber" to resolvedPhone,
                    "countryCode" to "PK",
                    "email" to (user?.email ?: ""),
                    "photoUri" to (user?.photoUrl?.toString() ?: ""),
                    "statusBio" to "Connect Everyone, Everywhere",
                    "onboardingCompleted" to true,
                    "backupConfigured" to backupConfigured,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            }
            val normalizedE164 = PhoneNumberHelper.normalizeToE164(resolvedPhone)
            if (normalizedE164 != null) {
                val phoneHash = PhoneNumberHelper.sha256Hex(normalizedE164)
                runCatching {
                    db.collection(COLLECTION_DIRECTORY).document(phoneHash).set(
                        mapOf(
                            "uid" to uid,
                            "phoneHash" to phoneHash,
                            "displayName" to resolvedName.take(80),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    /**
     * Saves this device's FCM registration token to users/{uid}.fcmToken so a
     * future server sender can push to this user. Returns false (without
     * error) when nobody is signed in or the profile document does not exist
     * yet (mid-onboarding); the token is registered again after login /
     * onboarding completes. The token itself is never logged.
     */
    suspend fun saveFcmToken(token: String): Result<Boolean> {
        val uid = auth.currentUser?.uid ?: return Result.success(false)
        val cleanToken = token.trim()
        if (cleanToken.isBlank() || cleanToken.length > 1024) return Result.success(false)
        val docRef = db.collection(COLLECTION_USERS).document(uid)
        return try {
            val existing = docRef.get().await()
            if (!existing.exists()) {
                Result.success(false)
            } else if (existing.getString("fcmToken") == cleanToken) {
                Result.success(true)
            } else {
                docRef.update(
                    mapOf(
                        "fcmToken" to cleanToken,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort only: a failed token save must never break login/chat.
            Result.failure(e)
        }
    }

    /**
     * Clears this account's FCM token in Firestore so the push worker stops
     * sending to this phone after sign-out. Must be called while still
     * signed in (the rules only let the owner write users/{uid}).
     */
    suspend fun clearFcmToken(): Result<Boolean> {
        val uid = auth.currentUser?.uid ?: return Result.success(false)
        val docRef = db.collection(COLLECTION_USERS).document(uid)
        return try {
            val existing = docRef.get().await()
            if (!existing.exists() || existing.getString("fcmToken").isNullOrBlank()) {
                Result.success(true)
            } else {
                docRef.update(
                    mapOf(
                        "fcmToken" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Removes the phone-hash directory entry for [phoneNumber], if any. */
    suspend fun deleteDirectoryEntry(phoneNumber: String): Result<Boolean> {
        if (auth.currentUser == null) return Result.success(false)
        val normalizedE164 = PhoneNumberHelper.normalizeToE164(phoneNumber)
            ?: return Result.success(false)
        val phoneHash = PhoneNumberHelper.sha256Hex(normalizedE164)
        return try {
            db.collection(COLLECTION_DIRECTORY).document(phoneHash).delete().await()
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    data class DirectoryLookupResult(
        val uid: String,
        val displayName: String,
        val photoUri: String = "",
        val statusBio: String = "",
        val profilePhotoVisibility: String = "EVERYONE"
    )

    suspend fun lookupDirectoryProfilesByHashes(hashes: Collection<String>): Map<String, DirectoryLookupResult> {
        if (auth.currentUser == null || hashes.isEmpty()) return emptyMap()
        val matched = mutableMapOf<String, DirectoryLookupResult>()
        for (hash in hashes.distinct().take(150)) {
            val snap = runCatching {
                db.collection(COLLECTION_DIRECTORY).document(hash).get().await()
            }.getOrNull() ?: continue
            if (snap.exists()) {
                val peerUid = snap.getString("uid").orEmpty()
                val name = snap.getString("displayName").orEmpty()
                val visibility = snap.getString("profilePhotoVisibility") ?: "EVERYONE"
                if (peerUid.isNotBlank()) {
                    matched[hash] = DirectoryLookupResult(
                        uid = peerUid,
                        displayName = name,
                        // Never surface a photo the owner set to NOBODY,
                        // even if an old entry still carries one.
                        photoUri = if (visibility == "NOBODY") "" else snap.getString("photoUri").orEmpty(),
                        statusBio = snap.getString("statusBio").orEmpty(),
                        profilePhotoVisibility = visibility
                    )
                }
            }
        }
        return matched
    }

    suspend fun lookupDirectoryByHashes(hashes: Collection<String>): Map<String, String> {
        return lookupDirectoryProfilesByHashes(hashes).mapValues { (_, v) -> v.displayName }
    }

    /**
     * Persist profile-photo / last-seen / status visibility to the cloud so
     * the setting is real, not local-only. The directory entry is what peers
     * read: with NOBODY the photo URL is removed from the directory entirely,
     * so no other phone can fetch it. MY_CONTACTS is enforced by the viewing
     * app (photo shown only when the owner is in the viewer's contacts);
     * the owner's contact list is never uploaded.
     */
    suspend fun updatePrivacyVisibility(
        phoneNumber: String,
        displayName: String,
        photoUri: String,
        statusBio: String,
        profilePhotoVisibility: String,
        lastSeenVisibility: String,
        statusPrivacyScope: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        return try {
            val userRef = db.collection(COLLECTION_USERS).document(uid)
            if (userRef.get().await().exists()) {
                userRef.update(
                    mapOf(
                        "profilePhotoVisibility" to profilePhotoVisibility,
                        "lastSeenVisibility" to lastSeenVisibility,
                        "statusPrivacyScope" to statusPrivacyScope,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val normalizedE164 = PhoneNumberHelper.normalizeToE164(phoneNumber)
            if (normalizedE164 != null) {
                val phoneHash = PhoneNumberHelper.sha256Hex(normalizedE164)
                // NOBODY publishes nothing; otherwise the picked local photo
                // goes out as a small thumbnail other users can see.
                val directoryPhoto = withContext(Dispatchers.IO) {
                    ProfilePhotoCodec.publishablePhotoUri(
                        appContext, photoUri, profilePhotoVisibility
                    )
                }
                db.collection(COLLECTION_DIRECTORY).document(phoneHash).set(
                    mapOf(
                        "uid" to uid,
                        "phoneHash" to phoneHash,
                        "displayName" to displayName.trim().ifBlank { "Rabta User" }.take(80),
                        "photoUri" to directoryPhoto,
                        "statusBio" to statusBio.trim().take(200),
                        "profilePhotoVisibility" to profilePhotoVisibility,
                        "lastSeenVisibility" to lastSeenVisibility,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "$COLLECTION_USERS/$uid", auth)
            Result.failure(e)
        }
    }

    /**
     * Deletes the directory entry, the users/{uid} profile (which also
     * removes the stored FCM token) and finally the Firebase Auth user.
     * Every step's failure is reported, never swallowed: if the profile
     * could not be deleted the Auth user is kept so the user can sign in
     * again and retry, instead of orphaning a profile nobody can remove.
     */
    suspend fun deleteCloudAccount(phoneNumber: String): Result<Unit> {
        val currentUser = auth.currentUser ?: return Result.success(Unit)
        val uid = currentUser.uid
        val failures = mutableListOf<String>()
        val normalizedE164 = PhoneNumberHelper.normalizeToE164(phoneNumber)
            ?: PhoneNumberHelper.normalizeToE164(currentUser.phoneNumber.orEmpty())
        if (normalizedE164 != null) {
            val phoneHash = PhoneNumberHelper.sha256Hex(normalizedE164)
            try {
                db.collection(COLLECTION_DIRECTORY).document(phoneHash).delete().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += "directory entry (${e.localizedMessage ?: "delete failed"})"
            }
        }
        var profileDeleted = false
        try {
            db.collection(COLLECTION_USERS).document(uid).delete().await()
            profileDeleted = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += "cloud profile (${e.localizedMessage ?: "delete failed"})"
        }
        if (profileDeleted) {
            try {
                currentUser.delete().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Usually ERROR_REQUIRES_RECENT_LOGIN: profile/directory are
                // gone, but the Auth user remains until a fresh OTP sign-in.
                failures += "login account (${e.localizedMessage ?: "sign in again and retry delete"})"
            }
        }
        return if (failures.isEmpty()) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException(
                    "Could not delete: " + failures.joinToString("; ") +
                        ". Sign in again and retry Delete Account."
                )
            )
        }
    }

    private companion object {
        const val COLLECTION_USERS = "users"
        const val COLLECTION_DIRECTORY = "rabta_directory"
    }
}
