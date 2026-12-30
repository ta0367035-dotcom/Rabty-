package com.example.util

import java.security.MessageDigest
import java.security.SecureRandom

/** Backup-email verification: 6-digit code, stored only as SHA-256 hash with expiry.
 *  Sending the code needs Firebase/email service access; never mark verified without the code. */
object BackupEmailVerification {
    const val CODE_TTL_MS = 15 * 60 * 1000L
    fun isValidEmail(email: String): Boolean =
        Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$").matches(email.trim())
    fun generateCode(random: SecureRandom = SecureRandom()): String =
        (100000 + random.nextInt(900000)).toString()
    fun hashCode(email: String, code: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest((email.trim().lowercase() + ":" + code.trim()).toByteArray())
            .joinToString("") { "%02x".format(it) }
    fun verify(email: String, code: String, storedHash: String, expiresAtEpoch: Long, now: Long = System.currentTimeMillis()): Boolean =
        storedHash.isNotBlank() && now <= expiresAtEpoch && hashCode(email, code) == storedHash
}
