package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPair
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * This install's long-lived identity key pair (P-256), used by
 * [MessageCipher]. The public key is published to Firestore
 * (public_keys/{uid}) so other Rabta installs can encrypt to this device.
 *
 * Storage: the private key bytes are wrapped with an AES-256-GCM key that
 * lives in the Android KeyStore (never leaves it) and the wrapped blob is
 * kept in private SharedPreferences, excluded from backup rules. The
 * private key itself is never uploaded anywhere.
 *
 * Honest limits: one key per install. If the app is uninstalled, the
 * KeyStore entry is invalidated, or the user moves to a new phone, a new
 * identity key is generated and messages encrypted to the old key cannot
 * be read on this install (there is no key backup/transfer yet). Losing
 * the wrapped blob therefore means losing old-message readability, not
 * losing the account.
 */
class DeviceKeyManager(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // The cache is shared by every DeviceKeyManager instance in the process
    // (repository, chat repository, ...). A per-instance cache would keep
    // the private key alive in memory after a wipe, and the next account
    // signed in on this process would silently re-publish the old key.
    @Synchronized
    fun keyPair(): KeyPair {
        sharedCached?.let { return it }
        val loaded = loadStoredKeyPair()
        val pair = loaded ?: generateAndStoreKeyPair()
        sharedCached = pair
        return pair
    }

    /**
     * Permanently destroys this install's identity keys: the wrapped
     * private key in preferences, the Android KeyStore wrap key, and the
     * in-memory copy shared by all instances. The next keyPair() call
     * generates a fresh identity; messages encrypted to the old key can
     * no longer be read on this phone.
     */
    @Synchronized
    fun wipeKeys() {
        sharedCached = null
        runCatching { prefs.edit().clear().commit() }
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(WRAP_KEY_ALIAS)) {
                keyStore.deleteEntry(WRAP_KEY_ALIAS)
            }
        }
    }

    fun publicKeyBase64(): String =
        CryptoPrimitives.encodePublicKey(keyPair().public)

    /** Short fingerprint of this device's real identity public key. */
    fun getMyIdentityFingerprint(): String {
        val hash = CryptoPrimitives.sha256(keyPair().public.encoded)
        return Base64.encodeToString(hash, Base64.NO_WRAP).take(24)
    }

    private fun loadStoredKeyPair(): KeyPair? = runCatching {
        val wrappedB64 = prefs.getString(KEY_WRAPPED_PRIVATE, null) ?: return null
        val ivB64 = prefs.getString(KEY_WRAP_IV, null) ?: return null
        val publicB64 = prefs.getString(KEY_PUBLIC, null) ?: return null
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(
            Cipher.DECRYPT_MODE,
            keyStoreWrapKey(),
            GCMParameterSpec(GCM_TAG_BITS, Base64.decode(ivB64, Base64.NO_WRAP))
        )
        val privateBytes = cipher.doFinal(Base64.decode(wrappedB64, Base64.NO_WRAP))
        KeyPair(
            CryptoPrimitives.decodePublicKey(publicB64),
            CryptoPrimitives.decodePrivateKey(
                Base64.encodeToString(privateBytes, Base64.NO_WRAP)
            )
        )
    }.getOrNull()

    private fun generateAndStoreKeyPair(): KeyPair {
        val pair = CryptoPrimitives.generateEcKeyPair()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, keyStoreWrapKey())
        val wrapped = cipher.doFinal(pair.private.encoded)
        prefs.edit()
            .putString(KEY_WRAPPED_PRIVATE, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString(KEY_WRAP_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_PUBLIC, CryptoPrimitives.encodePublicKey(pair.public))
            .apply()
        return pair
    }

    private fun keyStoreWrapKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(WRAP_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                WRAP_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        @Volatile
        private var sharedCached: KeyPair? = null

        const val PREFS_NAME = "rabta_device_keys"
        private const val KEY_WRAPPED_PRIVATE = "wrapped_private_key"
        private const val KEY_WRAP_IV = "wrap_iv"
        private const val KEY_PUBLIC = "identity_public_key"
        private const val WRAP_KEY_ALIAS = "rabta_identity_wrap_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
