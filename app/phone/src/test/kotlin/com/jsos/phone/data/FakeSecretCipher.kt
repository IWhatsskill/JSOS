package com.jsos.phone.data

import java.util.Base64

/** Reversible stand-in for the Keystore cipher; anything without its prefix fails to decrypt. */
class FakeSecretCipher : SecretCipher {
    override fun encrypt(plain: ByteArray): String = PREFIX + Base64.getEncoder().encodeToString(plain.reversedArray())

    override fun decrypt(stored: String): ByteArray {
        require(stored.startsWith(PREFIX)) { "not written by the fake cipher" }
        return Base64.getDecoder().decode(stored.removePrefix(PREFIX)).reversedArray()
    }

    companion object {
        const val PREFIX = "fake:"
    }
}
