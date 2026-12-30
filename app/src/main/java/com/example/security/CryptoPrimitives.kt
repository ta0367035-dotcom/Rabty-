package com.example.security

import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Standard, independently verifiable JCA cryptographic primitives:
 * - ECDH (secp256r1 / P-256)
 * - ECDSA (SHA256withECDSA)
 * - HKDF-SHA256 (RFC 5869)
 * - HMAC-SHA256
 * - AES-256-GCM (128-bit auth tag, 96-bit nonce)
 * - PBKDF2-HMAC-SHA256
 */
object CryptoPrimitives {

    private const val EC_CURVE = "secp256r1"
    private const val AES_GCM_ALGO = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun generateEcKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(EC_CURVE), secureRandom)
        return generator.generateKeyPair()
    }

    fun encodePublicKey(publicKey: PublicKey): String =
        Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)

    fun decodePublicKey(encoded: String): PublicKey {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    fun encodePrivateKey(privateKey: PrivateKey): String =
        Base64.encodeToString(privateKey.encoded, Base64.NO_WRAP)

    fun decodePrivateKey(encoded: String): PrivateKey {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))
    }

    fun ecdhSharedSecret(privateKey: PrivateKey, peerPublicKey: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peerPublicKey, true)
        return agreement.generateSecret()
    }

    fun signData(privateKey: PrivateKey, data: ByteArray): ByteArray {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey, secureRandom)
        signature.update(data)
        return signature.sign()
    }

    fun verifySignature(publicKey: PublicKey, data: ByteArray, signatureBytes: ByteArray): Boolean {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initVerify(publicKey)
        signature.update(data)
        return signature.verify(signatureBytes)
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /**
     * RFC 5869 HKDF-SHA256 Extract + Expand.
     */
    fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray = ByteArray(32),
        info: ByteArray,
        outputLength: Int = 32
    ): ByteArray {
        val prk = hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val result = ByteArray(outputLength)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < outputLength) {
            val input = ByteArray(t.size + info.size + 1)
            System.arraycopy(t, 0, input, 0, t.size)
            System.arraycopy(info, 0, input, t.size, info.size)
            input[input.size - 1] = counter.toByte()
            t = hmacSha256(prk, input)
            val copyLen = minOf(t.size, outputLength - offset)
            System.arraycopy(t, 0, result, offset, copyLen)
            offset += copyLen
            counter++
        }
        return result
    }

    data class AesGcmResult(val iv: ByteArray, val ciphertext: ByteArray)

    fun aesGcmEncrypt(
        key32: ByteArray,
        plaintext: ByteArray,
        associatedData: ByteArray = ByteArray(0)
    ): AesGcmResult {
        require(key32.size == 32) { "AES-256-GCM requires a 32-byte key" }
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_ALGO)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        val ciphertext = cipher.doFinal(plaintext)
        return AesGcmResult(iv, ciphertext)
    }

    fun aesGcmDecrypt(
        key32: ByteArray,
        iv: ByteArray,
        ciphertext: ByteArray,
        associatedData: ByteArray = ByteArray(0)
    ): ByteArray {
        require(key32.size == 32) { "AES-256-GCM requires a 32-byte key" }
        val cipher = Cipher.getInstance(AES_GCM_ALGO)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        return cipher.doFinal(ciphertext)
    }

    fun pbkdf2Sha256(password: CharArray, salt: ByteArray, iterations: Int = 100_000, keyLengthBits: Int = 256): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, keyLengthBits)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also { secureRandom.nextBytes(it) }

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    /**
     * Generates a deterministic 60-digit Safety Number from two identity public keys,
     * formatted in 12 groups of 5 digits for out-of-band verification.
     */
    fun computeSafetyNumber(myIdentityKey: PublicKey, peerIdentityKey: PublicKey): String {
        val myBytes = myIdentityKey.encoded
        val peerBytes = peerIdentityKey.encoded
        val first = if (myBytes.contentEquals(peerBytes) || compareUnsigned(myBytes, peerBytes) <= 0) myBytes else peerBytes
        val second = if (first === myBytes) peerBytes else myBytes

        var digest = sha256(first + second)
        // 5 iterations of key-fingerprint stretching
        repeat(5) {
            digest = sha256(digest + first + second)
        }
        val digits = StringBuilder()
        var i = 0
        while (digits.length < 60) {
            val chunk = ((digest[i % digest.size].toInt() and 0xFF) shl 8) or
                (digest[(i + 1) % digest.size].toInt() and 0xFF)
            digits.append(String.format("%05d", chunk % 100_000))
            i += 2
        }
        return digits.substring(0, 60).chunked(5).joinToString(" ")
    }

    private fun compareUnsigned(a: ByteArray, b: ByteArray): Int {
        val len = minOf(a.size, b.size)
        for (i in 0 until len) {
            val diff = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            if (diff != 0) return diff
        }
        return a.size - b.size
    }
}
