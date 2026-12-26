package com.jsos.phone.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jsos.phone.core.GatewaySettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Gateway host, locale and (encrypted) token on private SharedPreferences, exposed as a flow. */
class GatewaySettingsStore(
    context: Context,
    private val cipher: SecretCipher,
    private val log: (String) -> Unit = {},
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<GatewaySettings> = _settings.asStateFlow()

    @Synchronized
    fun save(settings: GatewaySettings) {
        val normalized = settings.copy(host = settings.host.trim(), token = settings.token.trim())
        prefs.edit {
            putString(KEY_HOST, normalized.host)
            putString(KEY_LOCALE, normalized.locale)
            putBoolean(KEY_CHAT_ALIAS, normalized.useChatAlias)
            if (normalized.token.isEmpty()) {
                remove(KEY_TOKEN)
            } else {
                putString(KEY_TOKEN, cipher.encrypt(normalized.token.toByteArray(Charsets.UTF_8)))
            }
        }
        _settings.value = normalized
    }

    @Synchronized
    fun setRecognitionLocale(id: String) {
        if (_settings.value.locale == id) return
        prefs.edit { putString(KEY_LOCALE, id) }
        _settings.value = _settings.value.copy(locale = id)
    }

    @Synchronized
    fun setChatAlias(enabled: Boolean) {
        if (_settings.value.useChatAlias == enabled) return
        prefs.edit { putBoolean(KEY_CHAT_ALIAS, enabled) }
        _settings.value = _settings.value.copy(useChatAlias = enabled)
    }

    private fun load(): GatewaySettings {
        val token =
            prefs.getString(KEY_TOKEN, null)?.let { stored ->
                runCatching { String(cipher.decrypt(stored), Charsets.UTF_8) }.getOrElse {
                    log("gateway token unreadable; stored value retained")

                    null
                }
            }
        return GatewaySettings(
            host = prefs.getString(KEY_HOST, null).orEmpty(),
            token = token.orEmpty(),
            locale = prefs.getString(KEY_LOCALE, null) ?: GatewaySettings.DEFAULT_LOCALE,
            useChatAlias = prefs.getBoolean(KEY_CHAT_ALIAS, false),
        )
    }

    companion object {
        const val PREFS_NAME = "jsos_v2_gateway"
        const val KEY_HOST = "host"
        const val KEY_TOKEN = "token"
        const val KEY_LOCALE = "locale"
        internal const val KEY_CHAT_ALIAS = "use_chat_alias"
    }
}
