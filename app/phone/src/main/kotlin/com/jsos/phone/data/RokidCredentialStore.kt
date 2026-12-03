package com.jsos.phone.data

import android.content.Context
import androidx.core.content.edit
import com.jsos.transport.rokid.RokidCredentials

/** Rokid developer access key and client secret, encrypted at rest like the gateway token. */
class RokidCredentialStore(
    context: Context,
    private val cipher: SecretCipher,
    private val log: (String) -> Unit = {},
) : RokidCredentials {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var cached: Pair<String, String>? = null

    override val accessKey: String get() = load().first

    override val clientSecret: String get() = load().second

    @Synchronized
    fun save(
        accessKey: String,
        clientSecret: String,
    ) {
        val key = accessKey.trim()
        val secret = clientSecret.trim()
        prefs.edit {
            if (key.isEmpty()) {
                remove(
                    KEY_ACCESS,
                )
            } else {
                putString(KEY_ACCESS, cipher.encrypt(key.toByteArray(Charsets.UTF_8)))
            }
            if (secret.isEmpty()) {
                remove(
                    KEY_SECRET,
                )
            } else {
                putString(KEY_SECRET, cipher.encrypt(secret.toByteArray(Charsets.UTF_8)))
            }
        }
        cached = key to secret
    }

    /** The last Hi Rokid authorization token, so the link comes back after a restart. */
    var hiRokidToken: String?
        get() = read(KEY_HI_ROKID_TOKEN).takeIf { it.isNotEmpty() }
        set(value) =
            prefs.edit {
                if (value.isNullOrBlank()) {
                    remove(KEY_HI_ROKID_TOKEN)
                } else {
                    putString(KEY_HI_ROKID_TOKEN, cipher.encrypt(value.toByteArray(Charsets.UTF_8)))
                }
            }

    private fun load(): Pair<String, String> =
        cached ?: synchronized(this) {
            cached ?: (read(KEY_ACCESS) to read(KEY_SECRET)).also { cached = it }
        }

    private fun read(key: String): String =
        prefs
            .getString(key, null)
            ?.let { stored ->
                runCatching { String(cipher.decrypt(stored), Charsets.UTF_8) }.getOrElse {
                    log("rokid credential unreadable; stored value retained")

                    null
                }
            }.orEmpty()

    companion object {
        const val PREFS_NAME = "jsos_v2_rokid"
        const val KEY_ACCESS = "access_key"
        const val KEY_SECRET = "client_secret"
        const val KEY_HI_ROKID_TOKEN = "hi_rokid_token"
    }
}
