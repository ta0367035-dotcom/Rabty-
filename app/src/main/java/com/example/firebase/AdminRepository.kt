package com.example.firebase

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.UUID

data class AdminStatus(
    val uid: String,
    val role: String,
    val active: Boolean
)

/**
 * Real server-side admin access.
 *
 * A signed-in user is an admin only when an active `admins/{uid}` document
 * exists in Firestore. The app can only READ its own admin document;
 * firestore.rules allow creating/removing admins only to an existing admin,
 * so the very first admin document must be created directly in the Firebase
 * console. There is no admin password and no hardcoded admin email anywhere.
 *
 * Admins may list user profiles and change a user's accountStatus
 * (approve/suspend/reject). Admins have NO access to anyone's chats or
 * messages - the rules simply do not grant it.
 */
class AdminRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = Firebase.auth
    )

    /**
     * Checks admins/{ownUid} in Firestore. Returns the admin status when the
     * signed-in user is an active admin, null otherwise (not signed in, no
     * admin document, or deactivated). Never throws for a plain "not admin".
     */
    suspend fun checkOwnAdminStatus(): AdminStatus? {
        val uid = auth.currentUser?.uid ?: return null
        return try {
            val snap = db.collection(COLLECTION_ADMINS).document(uid).get().await()
            if (!snap.exists()) return null
            val active = snap.getBoolean("active") == true
            if (!active) return null
            AdminStatus(
                uid = uid,
                role = snap.getString("role")?.takeIf { it.isNotBlank() } ?: "ADMIN",
                active = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * The signed-in user's own accountStatus from users/{uid}
     * ("APPROVED" when the field/profile does not exist yet, null when not
     * signed in or the read fails). Client-side companion to the rules
     * enforcement: the app should check this after login and, when it is
     * SUSPENDED/REJECTED, stop cloud sync and tell the user plainly instead
     * of letting every Firestore call fail silently. The rules block the
     * actual reads/writes either way.
     */
    suspend fun checkOwnAccountStatus(): String? {
        val uid = auth.currentUser?.uid ?: return null
        return try {
            val snap = db.collection(COLLECTION_USERS).document(uid).get().await()
            if (!snap.exists()) "APPROVED"
            else snap.getString("accountStatus")?.takeIf { it.isNotBlank() } ?: "APPROVED"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** True only when the server says this account is suspended/rejected. */
    suspend fun isOwnAccountSuspended(): Boolean =
        (checkOwnAccountStatus() ?: "") in setOf("SUSPENDED", "REJECTED")

    /** All registered user profiles. Rules allow this only for admins. */
    suspend fun listUsersForAdmin(limit: Long = 200): Result<List<UserProfile>> {
        if (auth.currentUser == null) {
            return Result.failure(IllegalStateException("Sign in first."))
        }
        return try {
            val snap = db.collection(COLLECTION_USERS).limit(limit).get().await()
            Result.success(
                snap.documents.mapNotNull { doc ->
                    doc.toObject(UserProfile::class.java)?.copy(id = doc.id)
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, COLLECTION_USERS, auth)
            Result.failure(e)
        }
    }

    /**
     * Approve / suspend / reject a user. Rules let an admin change only
     * accountStatus (+ updatedAt) on another user's profile.
     */
    suspend fun setUserAccountStatus(userUid: String, accountStatus: String): Result<Unit> {
        val ownUid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val cleanStatus = accountStatus.trim().uppercase()
        if (cleanStatus !in setOf("APPROVED", "SUSPENDED", "REJECTED")) {
            return Result.failure(IllegalArgumentException("Unknown account status: $accountStatus"))
        }
        if (userUid.isBlank()) {
            return Result.failure(IllegalArgumentException("No user selected."))
        }
        // Verify admin rights on the server before writing, so a failure is
        // reported to the admin instead of looking like it worked. The rules
        // enforce the same thing; this only makes the error clear.
        if (checkOwnAdminStatus() == null) {
            return Result.failure(
                IllegalStateException("This account is not an active admin, so the change was not saved.")
            )
        }
        if (isOwnAccountSuspended()) {
            return Result.failure(
                IllegalStateException("Your own account is suspended, so the change was not saved.")
            )
        }
        if (cleanStatus != "APPROVED" && userUid == ownUid) {
            return Result.failure(
                IllegalStateException("You cannot suspend or reject your own admin account.")
            )
        }
        val docRef = db.collection(COLLECTION_USERS).document(userUid)
        return try {
            // Never suspend/reject another admin from the app; removing an
            // admin is a deliberate admins/{uid} change, not a side effect.
            if (cleanStatus != "APPROVED") {
                val targetAdmin = db.collection(COLLECTION_ADMINS).document(userUid).get().await()
                if (targetAdmin.exists() && targetAdmin.getBoolean("active") == true) {
                    return Result.failure(
                        IllegalStateException("That user is an admin. Remove their admin access first.")
                    )
                }
            }
            docRef.update(
                mapOf(
                    "accountStatus" to cleanStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            // Read back and confirm, so the admin panel never shows a
            // suspend/approve that the server did not actually store.
            val saved = docRef.get().await().getString("accountStatus")
            if (saved != cleanStatus) {
                return Result.failure(
                    IllegalStateException("The server did not save the new status. Please try again.")
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    /** Append-only audit entry (admin_audit_logs). Best-effort. */
    suspend fun writeAuditLog(action: String, targetId: String, details: String): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val logId = "log_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        return try {
            db.collection(COLLECTION_AUDIT_LOGS).document(logId).set(
                mapOf(
                    "adminUid" to uid,
                    "action" to action.take(64),
                    "targetId" to targetId.take(128),
                    "details" to details.take(500),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION_ADMINS = "admins"
        const val COLLECTION_USERS = "users"
        const val COLLECTION_AUDIT_LOGS = "admin_audit_logs"
    }
}
