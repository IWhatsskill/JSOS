package com.jsos.phone.data.migration

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import java.security.GeneralSecurityException

class SettingsMigrationCipherTest {
    private val keys = SettingsMigrationCipher.generateKeyPair()
    private val nonce = ByteArray(SettingsMigrationCipher.REQUEST_NONCE_BYTES)
    private val payload = "Synthetic settings fixture".encodeToByteArray()

    @Test
    fun `same plaintext is sealed differently and both envelopes open`() {
        val first = SettingsMigrationCipher.seal(keys.public.encoded, nonce, payload)
        val second = SettingsMigrationCipher.seal(keys.public.encoded, nonce, payload)

        assertFalse(first.contentEquals(second))
        assertArrayEquals(payload, SettingsMigrationCipher.open(keys.private, nonce, first))
        assertArrayEquals(payload, SettingsMigrationCipher.open(keys.private, nonce, second))
    }

    @Test
    fun `different nonce key or encrypted bytes reject authentication`() {
        val original = SettingsMigrationCipher.seal(keys.public.encoded, nonce, payload)
        val wrongNonce = nonce.copyOf().apply { this[0] = 1 }
        val wrongKey = SettingsMigrationCipher.generateKeyPair().private
        val changedBody = original.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        val changedIv = original.copyOf().apply { this[IV_OFFSET] = (this[IV_OFFSET].toInt() xor 1).toByte() }

        assertThrows(GeneralSecurityException::class.java) {
            SettingsMigrationCipher.open(keys.private, wrongNonce, original)
        }
        assertThrows(GeneralSecurityException::class.java) {
            SettingsMigrationCipher.open(wrongKey, nonce, original)
        }
        assertThrows(GeneralSecurityException::class.java) {
            SettingsMigrationCipher.open(keys.private, nonce, changedBody)
        }
        assertThrows(GeneralSecurityException::class.java) {
            SettingsMigrationCipher.open(keys.private, nonce, changedIv)
        }
    }

    @Test
    fun `wrong envelope version lengths or trailing data are rejected`() {
        val original = SettingsMigrationCipher.seal(keys.public.encoded, nonce, payload)
        val wrongVersion = original.copyOf().apply { this[VERSION_OFFSET] = 2 }
        val wrongLength = original.copyOf().apply { ByteBuffer.wrap(this).putInt(CIPHERTEXT_LENGTH_OFFSET, 1) }

        for (invalid in listOf(wrongVersion, original.copyOf(original.size - 1), original + 0.toByte(), wrongLength)) {
            assertThrows(IllegalArgumentException::class.java) {
                SettingsMigrationCipher.open(keys.private, nonce, invalid)
            }
        }
    }

    @Test
    fun `payload and public key have explicit size limits`() {
        val limit = ByteArray(SettingsMigrationCipher.MAX_PLAINTEXT_BYTES)
        val sealed = SettingsMigrationCipher.seal(keys.public.encoded, nonce, limit)
        assertEquals(SettingsMigrationCipher.MAX_SEALED_BYTES, sealed.size)
        assertArrayEquals(limit, SettingsMigrationCipher.open(keys.private, nonce, sealed))
        assertThrows(IllegalArgumentException::class.java) {
            SettingsMigrationCipher.seal(keys.public.encoded, nonce, limit + 0.toByte())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsMigrationCipher.seal(ByteArray(SettingsMigrationCipher.MAX_PUBLIC_KEY_BYTES + 1), nonce, payload)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsMigrationCipher.seal(keys.public.encoded, nonce.copyOf(nonce.size - 1), payload)
        }
    }

    private companion object {
        const val VERSION_OFFSET = 4
        const val IV_OFFSET = 5 + 256
        const val CIPHERTEXT_LENGTH_OFFSET = IV_OFFSET + 12
    }
}
