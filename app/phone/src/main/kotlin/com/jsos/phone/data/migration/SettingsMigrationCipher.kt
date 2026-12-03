package com.jsos.phone.data.migration

import java.nio.ByteBuffer
import java.security.Key
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * In-memory envelope for a single settings migration request. The Android channel must
 * authenticate both apps separately. This envelope protects the payload and binds its request.
 */
internal object SettingsMigrationCipher {
    const val REQUEST_NONCE_BYTES = 32
    const val MAX_PUBLIC_KEY_BYTES = 1_024
    const val MAX_PLAINTEXT_BYTES = 128 * 1_024

    private const val MAGIC = 0x4A534D47 // JSMG
    private const val VERSION = 1
    private const val RSA_BITS = 2_048
    private const val WRAPPED_KEY_BYTES = RSA_BITS / 8
    private const val AES_KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
    private const val HEADER_BYTES = 4 + 1 + WRAPPED_KEY_BYTES + IV_BYTES + 4
    const val MAX_SEALED_BYTES = HEADER_BYTES + MAX_PLAINTEXT_BYTES + TAG_BYTES

    private val requestContext =
        (
            "JSOS settings migration\n" +
                "schema=1\n" +
                "from=com.jsos.phone.v2test\n" +
                "to=com.jsos.phone.v2\n"
        ).encodeToByteArray()
    private val random = SecureRandom()
    private val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)

    fun generateKeyPair(): KeyPair =
        KeyPairGenerator
            .getInstance("RSA")
            .apply { initialize(RSAKeyGenParameterSpec(RSA_BITS, RSAKeyGenParameterSpec.F4), random) }
            .generateKeyPair()

    fun seal(
        publicKeyEncoded: ByteArray,
        requestNonce: ByteArray,
        plaintext: ByteArray,
    ): ByteArray {
        require(requestNonce.size == REQUEST_NONCE_BYTES) { "Invalid migration nonce size" }
        require(publicKeyEncoded.size in 1..MAX_PUBLIC_KEY_BYTES) { "Invalid migration public key size" }
        require(plaintext.size in 1..MAX_PLAINTEXT_BYTES) { "Invalid migration payload size" }

        val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKeyEncoded))
        require(
            publicKey is RSAPublicKey &&
                publicKey.modulus.bitLength() == RSA_BITS &&
                publicKey.publicExponent == RSAKeyGenParameterSpec.F4,
        ) { "Unsupported migration public key" }

        val aesKey = ByteArray(AES_KEY_BYTES).also(random::nextBytes)
        try {
            val wrappedKey = rsa(Cipher.ENCRYPT_MODE, publicKey).doFinal(aesKey)
            check(wrappedKey.size == WRAPPED_KEY_BYTES)
            val iv = ByteArray(IV_BYTES).also(random::nextBytes)
            // Big-endian magic, version, fixed RSA block, IV, then exact GCM ciphertext length.
            val header =
                ByteBuffer
                    .allocate(HEADER_BYTES)
                    .putInt(MAGIC)
                    .put(VERSION.toByte())
                    .put(wrappedKey)
                    .put(iv)
                    .putInt(plaintext.size + TAG_BYTES)
                    .array()
            val ciphertext = gcm(Cipher.ENCRYPT_MODE, aesKey, iv, requestNonce, header).doFinal(plaintext)
            return header + ciphertext
        } finally {
            aesKey.fill(0)
        }
    }

    fun open(
        privateKey: PrivateKey,
        requestNonce: ByteArray,
        sealed: ByteArray,
    ): ByteArray {
        require(requestNonce.size == REQUEST_NONCE_BYTES) { "Invalid migration nonce size" }
        require(sealed.size in (HEADER_BYTES + TAG_BYTES + 1)..MAX_SEALED_BYTES) { "Invalid migration envelope size" }
        require(privateKey is RSAPrivateKey && privateKey.modulus.bitLength() == RSA_BITS) {
            "Unsupported migration private key"
        }

        val buffer = ByteBuffer.wrap(sealed)
        require(buffer.int == MAGIC && buffer.get() == VERSION.toByte()) { "Unsupported migration envelope" }
        val wrappedKey = ByteArray(WRAPPED_KEY_BYTES)
        val iv = ByteArray(IV_BYTES)
        buffer.get(wrappedKey)
        buffer.get(iv)
        val ciphertextBytes = buffer.int
        require(ciphertextBytes == buffer.remaining()) { "Invalid migration ciphertext length" }

        val aesKey = rsa(Cipher.DECRYPT_MODE, privateKey).doFinal(wrappedKey)
        try {
            require(aesKey.size == AES_KEY_BYTES) { "Invalid migration data key" }
            val header = sealed.copyOfRange(0, HEADER_BYTES)
            return gcm(Cipher.DECRYPT_MODE, aesKey, iv, requestNonce, header)
                .doFinal(sealed, HEADER_BYTES, ciphertextBytes)
        } finally {
            aesKey.fill(0)
        }
    }

    private fun rsa(
        mode: Int,
        key: Key,
    ): Cipher = Cipher.getInstance("RSA/ECB/OAEPPadding").apply { init(mode, key, oaep, random) }

    private fun gcm(
        mode: Int,
        key: ByteArray,
        iv: ByteArray,
        requestNonce: ByteArray,
        header: ByteArray,
    ): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, iv))
            updateAAD(requestContext)
            updateAAD(requestNonce)
            updateAAD(header)
        }
}
