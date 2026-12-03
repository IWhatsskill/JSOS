package com.jsos.transport.rokid

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The SN check the CXR-M SDK runs after the Bluetooth socket is up: it decrypts the payload with
 * the client secret (AES/CBC/PKCS5Padding, key = secret bytes, IV = its first 16 bytes) and looks
 * for the glasses' serial number in the result. JSOS 2.x learned the recipe the hard way; V2
 * keeps it byte for byte.
 */
object SnVerification {
    const val PLACEHOLDER_BYTES = 16

    /** Dashes are removed before use, as JSOS 2.x does; the raw secret still goes to the SDK. */
    fun payload(
        serialNumber: String,
        clientSecret: String,
    ): ByteArray {
        val keyBytes = clientSecret.replace("-", "").toByteArray(Charsets.UTF_8)
        require(keyBytes.size >= PLACEHOLDER_BYTES) { "client secret too short" }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            IvParameterSpec(keyBytes, 0, PLACEHOLDER_BYTES),
        )
        return cipher.doFinal(serialNumber.toByteArray(Charsets.UTF_8))
    }

    /** What the SDK gets before the serial number is known; SN_CHECK_FAILED follows by design. */
    fun placeholder(): ByteArray = ByteArray(PLACEHOLDER_BYTES)
}
