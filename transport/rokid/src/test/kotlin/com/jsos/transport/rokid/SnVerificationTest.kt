package com.jsos.transport.rokid

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class SnVerificationTest {
    private val secret = "0123456789abcdef-0123456789abcdef"

    @Test
    fun `the payload decrypts to the serial with the SDK's parameters`() {
        val payload = SnVerification.payload("RG1234567890", secret)

        val key = secret.replace("-", "").toByteArray()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(key, 0, 16))
        assertEquals("RG1234567890", String(cipher.doFinal(payload)))
        assertArrayEquals(payload, SnVerification.payload("RG1234567890", secret))
    }

    @Test
    fun `the placeholder is sixteen zero bytes`() {
        assertArrayEquals(ByteArray(16), SnVerification.placeholder())
    }
}
