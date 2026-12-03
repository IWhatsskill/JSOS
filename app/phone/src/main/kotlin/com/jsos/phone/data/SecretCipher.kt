package com.jsos.phone.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts small secrets for storage at rest; the stored form is an opaque string. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): String

    fun decrypt(stored: String): ByteArray
}

/**
 * AES-256-GCM with a key that never leaves the Android Keystore (same scheme as JSOS 2.x
 * `SecurePrefs`). Stored form: `base64(iv):base64(ciphertext)`.
 */
class KeystoreSecretCipher(
    private val alias: String = DEFAULT_ALIAS,
) : SecretCipher {
    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    override fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plain)
        return encode(cipher.iv) + ":" + encode(encrypted)
    }

    override fun decrypt(stored: String): ByteArray {
        val parts = stored.split(":", limit = 2)
        require(parts.size == 2) { "stored secret has no iv" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val existing = keyStore.getKey(alias, null) as? SecretKey ?: error("No key available for stored value")
        cipher.init(Cipher.DECRYPT_MODE, existing, GCMParameterSpec(GCM_TAG_BITS, decode(parts[0])))
        return cipher.doFinal(decode(parts[1]))
    }

    @Synchronized
    private fun key(): SecretKey {
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)

    companion object {
        const val DEFAULT_ALIAS = "jsos.v2.secrets"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val KEY_BITS = 256
    }
}
