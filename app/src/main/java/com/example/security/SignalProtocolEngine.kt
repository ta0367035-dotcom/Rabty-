package com.example.security

import android.util.Base64
import java.security.KeyPair
import java.security.PublicKey
import java.util.concurrent.ConcurrentHashMap

/**
 * Public prekey bundle published for X3DH asynchronous session establishment.
 */
data class PreKeyBundle(
    val identityKey: PublicKey,
    val signedPreKey: PublicKey,
    val signedPreKeySignature: ByteArray,
    val oneTimePreKey: PublicKey? = null
)

/**
 * Cipher envelope transmitted over the wire (Zero-Knowledge: server sees only ciphertext & ratchet header).
 */
data class SignalCipherEnvelope(
    val senderIdentityKeyBase64: String,
    val dhRatchetPublicKeyBase64: String,
    val messageNumber: Int,
    val previousChainLength: Int,
    val ivBase64: String,
    val ciphertextBase64: String,
    val ephemeralKeyBase64: String? = null // Present on initial X3DH message
)

/**
 * Implements X3DH (Extended Triple Diffie-Hellman) key agreement and the Signal Double Ratchet algorithm.
 */
class SignalProtocolEngine {

    data class IdentityBundle(
        val identityKeyPair: KeyPair,
        val signedPreKeyPair: KeyPair,
        val signedPreKeySignature: ByteArray,
        val oneTimePreKeyPair: KeyPair
    ) {
        fun toPublicBundle(): PreKeyBundle = PreKeyBundle(
            identityKey = identityKeyPair.public,
            signedPreKey = signedPreKeyPair.public,
            signedPreKeySignature = signedPreKeySignature,
            oneTimePreKey = oneTimePreKeyPair.public
        )
    }

    fun generateIdentityBundle(): IdentityBundle {
        val ik = CryptoPrimitives.generateEcKeyPair()
        val spk = CryptoPrimitives.generateEcKeyPair()
        val sig = CryptoPrimitives.signData(ik.private, spk.public.encoded)
        val opk = CryptoPrimitives.generateEcKeyPair()
        return IdentityBundle(ik, spk, sig, opk)
    }

    /**
     * Initiator side of X3DH: verifies peer's Signed PreKey signature, computes DH1..DH4,
     * derives the shared 32-byte Root Key, and initializes a Double Ratchet session.
     */
    fun initiateX3dhSession(
        myIdentity: IdentityBundle,
        peerBundle: PreKeyBundle
    ): Pair<DoubleRatchetSession, PublicKey> {
        val verified = CryptoPrimitives.verifySignature(
            peerBundle.identityKey,
            peerBundle.signedPreKey.encoded,
            peerBundle.signedPreKeySignature
        )
        require(verified) { "Peer Signed PreKey signature verification failed!" }

        val ephemeral = CryptoPrimitives.generateEcKeyPair()
        val dh1 = CryptoPrimitives.ecdhSharedSecret(myIdentity.identityKeyPair.private, peerBundle.signedPreKey)
        val dh2 = CryptoPrimitives.ecdhSharedSecret(ephemeral.private, peerBundle.identityKey)
        val dh3 = CryptoPrimitives.ecdhSharedSecret(ephemeral.private, peerBundle.signedPreKey)
        val dh4 = peerBundle.oneTimePreKey?.let {
            CryptoPrimitives.ecdhSharedSecret(ephemeral.private, it)
        } ?: ByteArray(0)

        val ikm = dh1 + dh2 + dh3 + dh4
        val rootKey = CryptoPrimitives.hkdfSha256(
            ikm = ikm,
            info = "RABTA_X3DH_V1".toByteArray(Charsets.UTF_8),
            outputLength = 32
        )

        val session = DoubleRatchetSession.createAsInitiator(
            myIdentityPublic = myIdentity.identityKeyPair.public,
            peerIdentityPublic = peerBundle.identityKey,
            sharedRootKey = rootKey,
            peerRatchetPublicKey = peerBundle.signedPreKey
        )
        return session to ephemeral.public
    }

    /**
     * Responder side of X3DH: computes matching DH1..DH4 using initiator's identity + ephemeral keys.
     */
    fun acceptX3dhSession(
        myIdentity: IdentityBundle,
        peerIdentityKey: PublicKey,
        peerEphemeralKey: PublicKey
    ): DoubleRatchetSession {
        val dh1 = CryptoPrimitives.ecdhSharedSecret(myIdentity.signedPreKeyPair.private, peerIdentityKey)
        val dh2 = CryptoPrimitives.ecdhSharedSecret(myIdentity.identityKeyPair.private, peerEphemeralKey)
        val dh3 = CryptoPrimitives.ecdhSharedSecret(myIdentity.signedPreKeyPair.private, peerEphemeralKey)
        val dh4 = CryptoPrimitives.ecdhSharedSecret(myIdentity.oneTimePreKeyPair.private, peerEphemeralKey)

        val ikm = dh1 + dh2 + dh3 + dh4
        val rootKey = CryptoPrimitives.hkdfSha256(
            ikm = ikm,
            info = "RABTA_X3DH_V1".toByteArray(Charsets.UTF_8),
            outputLength = 32
        )

        return DoubleRatchetSession.createAsResponder(
            myIdentityPublic = myIdentity.identityKeyPair.public,
            peerIdentityPublic = peerIdentityKey,
            sharedRootKey = rootKey,
            myInitialRatchetPair = myIdentity.signedPreKeyPair
        )
    }
}

/**
 * Signal Double Ratchet Session with DH Ratchet + Symmetric KDF Chain + Out-of-Order Skipped Keys.
 */
class DoubleRatchetSession private constructor(
    private val myIdentityPublic: PublicKey,
    private val peerIdentityPublic: PublicKey,
    private var rootKey: ByteArray,
    private var myRatchetPair: KeyPair,
    private var peerRatchetPublic: PublicKey?,
    private var sendingChainKey: ByteArray?,
    private var receivingChainKey: ByteArray?
) {
    private var sendMsgNumber = 0
    private var recvMsgNumber = 0
    private var prevSendingChainLength = 0
    private val skippedMessageKeys = ConcurrentHashMap<Pair<String, Int>, ByteArray>()

    companion object {
        private const val MAX_SKIP = 100

        fun createAsInitiator(
            myIdentityPublic: PublicKey,
            peerIdentityPublic: PublicKey,
            sharedRootKey: ByteArray,
            peerRatchetPublicKey: PublicKey
        ): DoubleRatchetSession {
            val myRatchet = CryptoPrimitives.generateEcKeyPair()
            val dhOut = CryptoPrimitives.ecdhSharedSecret(myRatchet.private, peerRatchetPublicKey)
            val (nextRoot, sendCk) = kdfRootKey(sharedRootKey, dhOut)
            return DoubleRatchetSession(
                myIdentityPublic = myIdentityPublic,
                peerIdentityPublic = peerIdentityPublic,
                rootKey = nextRoot,
                myRatchetPair = myRatchet,
                peerRatchetPublic = peerRatchetPublicKey,
                sendingChainKey = sendCk,
                receivingChainKey = null
            )
        }

        fun createAsResponder(
            myIdentityPublic: PublicKey,
            peerIdentityPublic: PublicKey,
            sharedRootKey: ByteArray,
            myInitialRatchetPair: KeyPair
        ): DoubleRatchetSession {
            return DoubleRatchetSession(
                myIdentityPublic = myIdentityPublic,
                peerIdentityPublic = peerIdentityPublic,
                rootKey = sharedRootKey,
                myRatchetPair = myInitialRatchetPair,
                peerRatchetPublic = null,
                sendingChainKey = null,
                receivingChainKey = null
            )
        }

        private fun kdfRootKey(rk: ByteArray, dhOut: ByteArray): Pair<ByteArray, ByteArray> {
            val derived = CryptoPrimitives.hkdfSha256(
                ikm = dhOut,
                salt = rk,
                info = "RABTA_DR_ROOT".toByteArray(Charsets.UTF_8),
                outputLength = 64
            )
            return derived.copyOfRange(0, 32) to derived.copyOfRange(32, 64)
        }

        private fun kdfChainKey(ck: ByteArray): Pair<ByteArray, ByteArray> {
            val messageKey = CryptoPrimitives.hmacSha256(ck, byteArrayOf(0x01))
            val nextChainKey = CryptoPrimitives.hmacSha256(ck, byteArrayOf(0x02))
            return nextChainKey to messageKey
        }
    }

    @Synchronized
    fun encrypt(plaintext: ByteArray, ephemeralKeyForHeader: PublicKey? = null): SignalCipherEnvelope {
        if (sendingChainKey == null) {
            val peerPub = requireNotNull(peerRatchetPublic) { "Peer ratchet key missing" }
            myRatchetPair = CryptoPrimitives.generateEcKeyPair()
            val dhOut = CryptoPrimitives.ecdhSharedSecret(myRatchetPair.private, peerPub)
            val (nextRoot, sendCk) = kdfRootKey(rootKey, dhOut)
            rootKey = nextRoot
            sendingChainKey = sendCk
        }

        val (nextCk, msgKey) = kdfChainKey(sendingChainKey!!)
        sendingChainKey = nextCk

        val currentMsgNum = sendMsgNumber
        sendMsgNumber++

        val dhPubEncoded = CryptoPrimitives.encodePublicKey(myRatchetPair.public)
        val ad = buildAssociatedData(dhPubEncoded, currentMsgNum, prevSendingChainLength)
        val encrypted = CryptoPrimitives.aesGcmEncrypt(msgKey, plaintext, ad)

        return SignalCipherEnvelope(
            senderIdentityKeyBase64 = CryptoPrimitives.encodePublicKey(myIdentityPublic),
            dhRatchetPublicKeyBase64 = dhPubEncoded,
            messageNumber = currentMsgNum,
            previousChainLength = prevSendingChainLength,
            ivBase64 = Base64.encodeToString(encrypted.iv, Base64.NO_WRAP),
            ciphertextBase64 = Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP),
            ephemeralKeyBase64 = ephemeralKeyForHeader?.let { CryptoPrimitives.encodePublicKey(it) }
        )
    }

    @Synchronized
    fun decrypt(envelope: SignalCipherEnvelope): ByteArray {
        val headerDhKey = envelope.dhRatchetPublicKeyBase64
        val ad = buildAssociatedData(headerDhKey, envelope.messageNumber, envelope.previousChainLength)
        val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)

        // 1. Try skipped message keys first (out-of-order delivery)
        val skippedKey = skippedMessageKeys.remove(headerDhKey to envelope.messageNumber)
        if (skippedKey != null) {
            return CryptoPrimitives.aesGcmDecrypt(skippedKey, iv, ciphertext, ad)
        }

        // 2. Check if peer rotated their DH ratchet key
        val currentPeerEncoded = peerRatchetPublic?.let { CryptoPrimitives.encodePublicKey(it) }
        if (currentPeerEncoded != headerDhKey) {
            skipMessageKeys(envelope.previousChainLength)
            val newPeerPub = CryptoPrimitives.decodePublicKey(headerDhKey)
            dhRatchetStep(newPeerPub)
        }

        // 3. Advance receiving chain to target messageNumber
        skipMessageKeys(envelope.messageNumber)

        val ck = requireNotNull(receivingChainKey) { "Receiving chain key is uninitialized" }
        val (nextCk, msgKey) = kdfChainKey(ck)
        receivingChainKey = nextCk
        recvMsgNumber++

        return CryptoPrimitives.aesGcmDecrypt(msgKey, iv, ciphertext, ad)
    }

    private fun skipMessageKeys(until: Int) {
        val currentRecvCk = receivingChainKey ?: return
        if (recvMsgNumber + MAX_SKIP < until) {
            throw SecurityException("Too many skipped messages ($until - $recvMsgNumber)")
        }
        val peerKeyStr = peerRatchetPublic?.let { CryptoPrimitives.encodePublicKey(it) } ?: return
        var ck = currentRecvCk
        while (recvMsgNumber < until) {
            val (nextCk, msgKey) = kdfChainKey(ck)
            ck = nextCk
            skippedMessageKeys[peerKeyStr to recvMsgNumber] = msgKey
            recvMsgNumber++
        }
        receivingChainKey = ck
    }

    private fun dhRatchetStep(newPeerRatchetPublic: PublicKey) {
        prevSendingChainLength = sendMsgNumber
        sendMsgNumber = 0
        recvMsgNumber = 0
        peerRatchetPublic = newPeerRatchetPublic

        val dhRecv = CryptoPrimitives.ecdhSharedSecret(myRatchetPair.private, newPeerRatchetPublic)
        val (rk1, recvCk) = kdfRootKey(rootKey, dhRecv)
        rootKey = rk1
        receivingChainKey = recvCk

        myRatchetPair = CryptoPrimitives.generateEcKeyPair()
        val dhSend = CryptoPrimitives.ecdhSharedSecret(myRatchetPair.private, newPeerRatchetPublic)
        val (rk2, sendCk) = kdfRootKey(rootKey, dhSend)
        rootKey = rk2
        sendingChainKey = sendCk
    }

    private fun buildAssociatedData(dhPubBase64: String, msgNum: Int, prevLen: Int): ByteArray {
        return "$dhPubBase64|$msgNum|$prevLen".toByteArray(Charsets.UTF_8)
    }

    fun getSafetyNumber(): String =
        CryptoPrimitives.computeSafetyNumber(myIdentityPublic, peerIdentityPublic)
}
