package com.example.security

import android.util.Base64
import java.security.MessageDigest

/**
 * App-lock / two-step PIN hashing.
 *
 * New PINs are stored as PBKDF2-HMAC-SHA256 (100k iterations) with a random
 * per-PIN salt, so the stored value cannot be rainbow-tabled and two phones
 * with the same PIN store different hashes. The old unsalted
 * SHA-256("RABTA_2SV:<pin>") format is still *verified* once so existing
 * users are not locked out; on a successful verify the caller rehashes the
 * PIN into the salted format (see RabtaRepository.verifyTwoStepPinDetailed).
 */
object PinHasher {

    private const val SALT_BYTES = 16
    private const val ITERATIONS = 100_000

    data class SaltedHash(val saltBase64: String, val hashBase64: String)

    fun hashNewPin(pin: String): SaltedHash {
        val salt = CryptoPrimitives.randomBytes(SALT_BYTES)
        val hash = CryptoPrimitives.pbkdf2Sha256(pin.toCharArray(), salt, ITERATIONS)
        return SaltedHash(
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            hashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP)
        )
    }

    /** True when [storedHash] is in the old unsalted format (no salt stored). */
    fun isLegacyHash(storedSaltBase64: String): Boolean = storedSaltBase64.isBlank()

    fun verify(
        candidatePin: String,
        storedSaltBase64: String,
        storedHashBase64: String
    ): Boolean {
        if (storedHashBase64.isBlank()) return false
        val candidate = candidatePin.trim()
        return if (storedSaltBase64.isNotBlank()) {
            val salt = runCatching {
                Base64.decode(storedSaltBase64, Base64.NO_WRAP)
            }.getOrNull() ?: return false
            val expected = runCatching {
                Base64.decode(storedHashBase64, Base64.NO_WRAP)
            }.getOrNull() ?: return false
            val actual = CryptoPrimitives.pbkdf2Sha256(
                candidate.toCharArray(), salt, ITERATIONS
            )
            MessageDigest.isEqual(expected, actual)
        } else {
            // Legacy unsalted format, verified only so the PIN can be
            // migrated to the salted format after a successful unlock.
            val legacy = Base64.encodeToString(
                CryptoPrimitives.sha256("RABTA_2SV:$candidate".toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
            MessageDigest.isEqual(
                storedHashBase64.toByteArray(Charsets.UTF_8),
                legacy.toByteArray(Charsets.UTF_8)
            )
        }
    }

    /** Well-known / guessable PINs are refused when a PIN is set or changed. */
    fun isWeakPin(pin: String): Boolean {
        val clean = pin.trim()
        if (clean.length != 6 || !clean.all { it.isDigit() }) return true
        val digits = clean.map { it.digitToInt() }
        if (digits.distinct().size == 1) return true
        if (digits.zipWithNext().all { (a, b) -> b == a + 1 }) return true
        if (digits.zipWithNext().all { (a, b) -> b == a - 1 }) return true
        if (clean in setOf("123456", "654321", "112233", "121212", "123123", "111222")) return true
        return false
    }
}
