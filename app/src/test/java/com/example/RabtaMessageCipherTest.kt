package com.example

import com.example.security.CryptoPrimitives
import com.example.security.MessageCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real two-party checks for the message envelope that leaves the phone:
 * sender and recipient hold different key pairs, only ciphertext is in
 * the envelope, and wrong keys / tampering / replay into another message
 * all fail. This is code-level proof only; the two-phone test is still
 * required before any user-visible encryption claim.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RabtaMessageCipherTest {

    private val aad = MessageCipher.associatedData("chat_1", "alice", "msg_1", "TEXT")
    private val payload =
        """{"content":"Assalam o Alaikum secret text","replyToSnippet":"old","mediaUrl":"https://example.com/x.jpg"}"""

    @Test
    fun `direct message decrypts for recipient and sender, envelope has no plaintext`() {
        val alice = CryptoPrimitives.generateEcKeyPair()
        val bob = CryptoPrimitives.generateEcKeyPair()
        val envelope = MessageCipher.encrypt(
            plaintext = payload.toByteArray(Charsets.UTF_8),
            associatedData = aad,
            recipients = mapOf("alice" to alice.public, "bob" to bob.public)
        )
        assertFalse(envelope.contains("secret text"))
        assertFalse(envelope.contains("example.com"))
        assertEquals(
            payload,
            String(
                MessageCipher.decrypt(envelope, "bob", bob.private, aad)!!,
                Charsets.UTF_8
            )
        )
        // Sender self-wrap: own history / second install with same key.
        assertEquals(
            payload,
            String(
                MessageCipher.decrypt(envelope, "alice", alice.private, aad)!!,
                Charsets.UTF_8
            )
        )
    }

    @Test
    fun `group fan-out decrypts for every member and nobody else`() {
        val alice = CryptoPrimitives.generateEcKeyPair()
        val bob = CryptoPrimitives.generateEcKeyPair()
        val charlie = CryptoPrimitives.generateEcKeyPair()
        val eve = CryptoPrimitives.generateEcKeyPair()
        val envelope = MessageCipher.encrypt(
            plaintext = payload.toByteArray(Charsets.UTF_8),
            associatedData = aad,
            recipients = mapOf(
                "alice" to alice.public,
                "bob" to bob.public,
                "charlie" to charlie.public
            )
        )
        assertEquals(
            payload,
            String(
                MessageCipher.decrypt(envelope, "charlie", charlie.private, aad)!!,
                Charsets.UTF_8
            )
        )
        // Eve has no wrapped key in the envelope.
        assertNull(MessageCipher.decrypt(envelope, "eve", eve.private, aad))
        // Eve cannot use Bob's wrap with her own private key.
        assertNull(MessageCipher.decrypt(envelope, "bob", eve.private, aad))
    }

    @Test
    fun `tampered ciphertext and replay into another message both fail`() {
        val alice = CryptoPrimitives.generateEcKeyPair()
        val bob = CryptoPrimitives.generateEcKeyPair()
        val envelope = MessageCipher.encrypt(
            plaintext = payload.toByteArray(Charsets.UTF_8),
            associatedData = aad,
            recipients = mapOf("alice" to alice.public, "bob" to bob.public)
        )
        val root = org.json.JSONObject(envelope)
        val cipherBytes = android.util.Base64.decode(
            root.getString("ciphertext"), android.util.Base64.NO_WRAP
        )
        cipherBytes[0] = (cipherBytes[0].toInt() xor 0xFF).toByte()
        root.put(
            "ciphertext",
            android.util.Base64.encodeToString(cipherBytes, android.util.Base64.NO_WRAP)
        )
        assertNull(MessageCipher.decrypt(root.toString(), "bob", bob.private, aad))

        // Same envelope presented as a different message id must fail (AAD).
        val otherAad = MessageCipher.associatedData("chat_1", "alice", "msg_2", "TEXT")
        assertNull(MessageCipher.decrypt(envelope, "bob", bob.private, otherAad))
    }
}
