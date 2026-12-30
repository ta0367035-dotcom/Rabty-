package com.example.security

import android.util.Base64
import org.json.JSONObject
import java.security.PrivateKey
import java.security.PublicKey

/**
 * Per-message hybrid encryption for chat messages that leave the phone.
 *
 * Scheme (ECIES-style, built only from [CryptoPrimitives]):
 *  1. A fresh random 256-bit content key encrypts the plaintext payload
 *     with AES-256-GCM. The associated data binds the ciphertext to
 *     chatId | senderId | messageId | type, so a ciphertext cannot be
 *     replayed into another chat/message.
 *  2. For every recipient (the other participants AND the sender, so the
 *     sender's own history/other install can read it) a fresh ephemeral
 *     P-256 key pair does ECDH against that recipient's published identity
 *     public key; HKDF-SHA256 turns the shared secret into a wrapping key
 *     that AES-256-GCM-wraps the content key.
 *  3. Only the JSON envelope below is uploaded. It contains ciphertext and
 *     wrapped keys, never plaintext.
 *
 * The same fan-out is used for direct and group chats: every group member
 * gets their own wrapped copy of the content key. There is no shared group
 * key and no sender-key distribution state to lose or desync.
 *
 * Honest limits (do not advertise more than this):
 *  - Recipient identity keys are fetched from the server directory, so a
 *    malicious/compromised server could substitute a key (no safety-number
 *    verification UI exists yet).
 *  - No forward secrecy against later compromise of a recipient's identity
 *    private key, and no post-compromise security / ratcheting.
 *  - One identity key per install: reinstalling or a new phone means old
 *    messages cannot be read there (no key backup/transfer yet).
 *  - Metadata (participants, sender, type, timing, reactions, media size)
 *    is still visible to the server.
 */
object MessageCipher {

    const val ENVELOPE_VERSION = 1
    const val ALGORITHM = "ECIES-P256-HKDF-SHA256-AES256GCM"

    fun associatedData(
        chatId: String,
        senderId: String,
        messageId: String,
        type: String
    ): ByteArray =
        "rabta-msg-v1|$chatId|$senderId|$messageId|$type".toByteArray(Charsets.UTF_8)

    /**
     * Encrypts [plaintext] for every uid in [recipients] (uid -> published
     * identity public key) and returns the JSON envelope to upload.
     */
    fun encrypt(
        plaintext: ByteArray,
        associatedData: ByteArray,
        recipients: Map<String, PublicKey>
    ): String {
        require(recipients.isNotEmpty()) { "At least one recipient key is required" }
        val contentKey = CryptoPrimitives.randomBytes(32)
        val encrypted = CryptoPrimitives.aesGcmEncrypt(contentKey, plaintext, associatedData)

        val wraps = JSONObject()
        for ((uid, recipientPublicKey) in recipients) {
            val ephemeral = CryptoPrimitives.generateEcKeyPair()
            val sharedSecret =
                CryptoPrimitives.ecdhSharedSecret(ephemeral.private, recipientPublicKey)
            val wrappingKey = CryptoPrimitives.hkdfSha256(
                ikm = sharedSecret,
                salt = CryptoPrimitives.sha256(ephemeral.public.encoded),
                info = "RABTA_WRAP_V1|$uid".toByteArray(Charsets.UTF_8),
                outputLength = 32
            )
            val wrapped = CryptoPrimitives.aesGcmEncrypt(wrappingKey, contentKey, associatedData)
            wraps.put(
                uid,
                JSONObject()
                    .put("eph", CryptoPrimitives.encodePublicKey(ephemeral.public))
                    .put("iv", Base64.encodeToString(wrapped.iv, Base64.NO_WRAP))
                    .put("wrappedKey", Base64.encodeToString(wrapped.ciphertext, Base64.NO_WRAP))
            )
        }

        return JSONObject()
            .put("v", ENVELOPE_VERSION)
            .put("alg", ALGORITHM)
            .put("iv", Base64.encodeToString(encrypted.iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP))
            .put("wraps", wraps)
            .toString()
    }

    /**
     * Decrypts an envelope addressed to [myUid] with this device's identity
     * private key. Returns null (never throws) when the envelope is missing,
     * malformed, addressed to someone else, tampered with, or was encrypted
     * for a different key (e.g. before a reinstall).
     */
    fun decrypt(
        envelopeJson: String,
        myUid: String,
        myPrivateKey: PrivateKey,
        associatedData: ByteArray
    ): ByteArray? = runCatching {
        val root = JSONObject(envelopeJson)
        require(root.optInt("v") == ENVELOPE_VERSION) { "Unsupported envelope version" }
        val wrap = root.getJSONObject("wraps").optJSONObject(myUid) ?: return@runCatching null
        val ephemeralPublic = CryptoPrimitives.decodePublicKey(wrap.getString("eph"))
        val sharedSecret = CryptoPrimitives.ecdhSharedSecret(myPrivateKey, ephemeralPublic)
        val wrappingKey = CryptoPrimitives.hkdfSha256(
            ikm = sharedSecret,
            salt = CryptoPrimitives.sha256(ephemeralPublic.encoded),
            info = "RABTA_WRAP_V1|$myUid".toByteArray(Charsets.UTF_8),
            outputLength = 32
        )
        val contentKey = CryptoPrimitives.aesGcmDecrypt(
            key32 = wrappingKey,
            iv = Base64.decode(wrap.getString("iv"), Base64.NO_WRAP),
            ciphertext = Base64.decode(wrap.getString("wrappedKey"), Base64.NO_WRAP),
            associatedData = associatedData
        )
        require(contentKey.size == 32) { "Unwrapped content key has wrong size" }
        CryptoPrimitives.aesGcmDecrypt(
            key32 = contentKey,
            iv = Base64.decode(root.getString("iv"), Base64.NO_WRAP),
            ciphertext = Base64.decode(root.getString("ciphertext"), Base64.NO_WRAP),
            associatedData = associatedData
        )
    }.getOrNull()
}
