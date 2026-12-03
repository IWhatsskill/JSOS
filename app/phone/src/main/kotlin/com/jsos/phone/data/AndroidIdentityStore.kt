package com.jsos.phone.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jsos.core.openclaw.IdentityStore

/**
 * [IdentityStore] on private SharedPreferences; every value is encrypted with [SecretCipher]
 * before it is written. A value that no longer decrypts (Keystore reset after a device restore)
 * reads as absent and is dropped, so [com.jsos.core.openclaw.DeviceIdentity] generates a fresh
 * key pair instead of failing.
 */
class AndroidIdentityStore(
    context: Context,
    private val cipher: SecretCipher,
    private val log: (String) -> Unit = {},
) : IdentityStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    override fun read(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return runCatching { String(cipher.decrypt(stored), Charsets.UTF_8) }.getOrElse {
            log("identity value $key unreadable, dropped")
            prefs.edit { remove(key) }
            null
        }
    }

    @Synchronized
    override fun write(
        key: String,
        value: String?,
    ) {
        prefs.edit {
            if (value == null) {
                remove(key)
            } else {
                putString(key, cipher.encrypt(value.toByteArray(Charsets.UTF_8)))
            }
        }
    }

    companion object {
        const val PREFS_NAME = "jsos_v2_identity"
    }
}
