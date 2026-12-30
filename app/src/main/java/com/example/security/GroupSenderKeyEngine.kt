package com.example.security

import android.util.Base64
import java.security.KeyPair
import java.security.PublicKey
import java.util.concurrent.ConcurrentHashMap

data class SenderKeyDistributionMessage(
    val groupId: String,
    val senderId: String,
    val keyId: Int,
    val iteration: Int,
    val chainKeyBase64: String,
    val signingPublicKeyBase64: String
)

data class GroupCipherEnvelope(
    val groupId: String,
    val senderId: String,
    val keyId: Int,
    val iteration: Int,
    val ivBase64: String,
    val ciphertextBase64: String,
    val signatureBase64: String
)

/**
 * Implements Signal-style Sender Keys group E2EE with forward-ratcheting chain keys,
 * ECDSA message authentication, and deterministic key rotation on group membership changes.
 */
class GroupSenderKeyEngine {

    private data class SenderKeyState(
        val keyId: Int,
        var iteration: Int,
        var chainKey: ByteArray,
        val signingKeyPair: KeyPair?, // Non-null only for our own sender state
        val signingPublicKey: PublicKey
    )

    // (groupId, senderId) -> SenderKeyState
    private val states = ConcurrentHashMap<Pair<String, String>, SenderKeyState>()

    @Synchronized
    fun createOrRotateMySenderKey(groupId: String, mySenderId: String): SenderKeyDistributionMessage {
        val prevKeyId = states[groupId to mySenderId]?.keyId ?: 0
        val newKeyId = prevKeyId + 1
        val chainKey = CryptoPrimitives.randomBytes(32)
        val signingPair = CryptoPrimitives.generateEcKeyPair()

        val state = SenderKeyState(
            keyId = newKeyId,
            iteration = 0,
            chainKey = chainKey,
            signingKeyPair = signingPair,
            signingPublicKey = signingPair.public
        )
        states[groupId to mySenderId] = state

        return SenderKeyDistributionMessage(
            groupId = groupId,
            senderId = mySenderId,
            keyId = newKeyId,
            iteration = 0,
            chainKeyBase64 = Base64.encodeToString(chainKey, Base64.NO_WRAP),
            signingPublicKeyBase64 = CryptoPrimitives.encodePublicKey(signingPair.public)
        )
    }

    @Synchronized
    fun processDistributionMessage(msg: SenderKeyDistributionMessage) {
        val state = SenderKeyState(
            keyId = msg.keyId,
            iteration = msg.iteration,
            chainKey = Base64.decode(msg.chainKeyBase64, Base64.NO_WRAP),
            signingKeyPair = null,
            signingPublicKey = CryptoPrimitives.decodePublicKey(msg.signingPublicKeyBase64)
        )
        states[msg.groupId to msg.senderId] = state
    }

    @Synchronized
    fun encryptGroupMessage(groupId: String, mySenderId: String, plaintext: ByteArray): GroupCipherEnvelope {
        val state = states[groupId to mySenderId]
            ?: error("Sender key not initialized for group=$groupId sender=$mySenderId")
        val signingPriv = state.signingKeyPair?.private
            ?: error("Cannot encrypt without private signing key")

        val msgKey = deriveGroupMessageKey(state.chainKey)
        state.chainKey = advanceGroupChainKey(state.chainKey)
        val currentIter = state.iteration
        state.iteration++

        val ad = "$groupId|$mySenderId|${state.keyId}|$currentIter".toByteArray(Charsets.UTF_8)
        val encrypted = CryptoPrimitives.aesGcmEncrypt(msgKey, plaintext, ad)
        val signature = CryptoPrimitives.signData(signingPriv, encrypted.iv + encrypted.ciphertext + ad)

        return GroupCipherEnvelope(
            groupId = groupId,
            senderId = mySenderId,
            keyId = state.keyId,
            iteration = currentIter,
            ivBase64 = Base64.encodeToString(encrypted.iv, Base64.NO_WRAP),
            ciphertextBase64 = Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP),
            signatureBase64 = Base64.encodeToString(signature, Base64.NO_WRAP)
        )
    }

    @Synchronized
    fun decryptGroupMessage(envelope: GroupCipherEnvelope): ByteArray {
        val state = states[envelope.groupId to envelope.senderId]
            ?: error("Missing sender key state for group=${envelope.groupId} sender=${envelope.senderId}")

        require(state.keyId == envelope.keyId) {
            "Sender key rotated (expected keyId=${state.keyId}, got ${envelope.keyId})"
        }
        require(envelope.iteration >= state.iteration) {
            "Replay or stale iteration (${envelope.iteration} < ${state.iteration})"
        }

        val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)
        val sig = Base64.decode(envelope.signatureBase64, Base64.NO_WRAP)
        val ad = "${envelope.groupId}|${envelope.senderId}|${envelope.keyId}|${envelope.iteration}".toByteArray(Charsets.UTF_8)

        val validSig = CryptoPrimitives.verifySignature(state.signingPublicKey, iv + ciphertext + ad, sig)
        require(validSig) { "Group message ECDSA signature verification failed!" }

        while (state.iteration < envelope.iteration) {
            state.chainKey = advanceGroupChainKey(state.chainKey)
            state.iteration++
        }

        val msgKey = deriveGroupMessageKey(state.chainKey)
        state.chainKey = advanceGroupChainKey(state.chainKey)
        state.iteration++

        return CryptoPrimitives.aesGcmDecrypt(msgKey, iv, ciphertext, ad)
    }

    fun getCurrentKeyId(groupId: String, senderId: String): Int? =
        states[groupId to senderId]?.keyId

    private fun deriveGroupMessageKey(chainKey: ByteArray): ByteArray =
        CryptoPrimitives.hmacSha256(chainKey, byteArrayOf(0x11))

    private fun advanceGroupChainKey(chainKey: ByteArray): ByteArray =
        CryptoPrimitives.hmacSha256(chainKey, byteArrayOf(0x12))
}

/**
 * Encrypts voice notes, images, videos, and documents using per-attachment AES-256-GCM keys
 * and SHA-256 ciphertext integrity verification.
 */
object MediaCipher {

    data class EncryptedMediaBlob(
        val keyBase64: String,
        val ivBase64: String,
        val sha256DigestBase64: String,
        val encryptedBytes: ByteArray
    )

    fun encryptMedia(plainBytes: ByteArray): EncryptedMediaBlob {
        val key = CryptoPrimitives.randomBytes(32)
        val encrypted = CryptoPrimitives.aesGcmEncrypt(key, plainBytes)
        val digest = CryptoPrimitives.sha256(encrypted.ciphertext)
        return EncryptedMediaBlob(
            keyBase64 = Base64.encodeToString(key, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(encrypted.iv, Base64.NO_WRAP),
            sha256DigestBase64 = Base64.encodeToString(digest, Base64.NO_WRAP),
            encryptedBytes = encrypted.ciphertext
        )
    }

    fun decryptMedia(blob: EncryptedMediaBlob): ByteArray {
        val actualDigest = CryptoPrimitives.sha256(blob.encryptedBytes)
        val expectedDigest = Base64.decode(blob.sha256DigestBase64, Base64.NO_WRAP)
        require(actualDigest.contentEquals(expectedDigest)) { "Encrypted media integrity check failed!" }

        val key = Base64.decode(blob.keyBase64, Base64.NO_WRAP)
        val iv = Base64.decode(blob.ivBase64, Base64.NO_WRAP)
        return CryptoPrimitives.aesGcmDecrypt(key, iv, blob.encryptedBytes)
    }
}
