package com.jsos.phone.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jsos.phone.tts.TtsCatalog
import com.jsos.phone.tts.TtsOutput
import com.jsos.phone.tts.TtsProvider
import com.jsos.phone.tts.TtsSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The reading voice on private preferences: provider, voice and model plain, the two API keys
 * encrypted with the same Keystore cipher as the gateway token. A key that cannot be decrypted
 * (Keystore reset) is dropped and has to be entered again.
 */
class TtsSettingsStore(
    context: Context,
    private val cipher: SecretCipher,
    private val log: (String) -> Unit = {},
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<TtsSettings> = _settings.asStateFlow()

    @Synchronized
    fun save(settings: TtsSettings) {
        val clean =
            TtsCatalog.sanitizeOpenAi(
                settings.copy(elevenLabsKey = settings.elevenLabsKey.trim(), openAiKey = settings.openAiKey.trim()),
            )
        prefs.edit {
            putString(KEY_PROVIDER, clean.provider.name)
            putString(KEY_ELEVENLABS_VOICE_ID, clean.elevenLabsVoiceId)
            putString(KEY_ELEVENLABS_VOICE_NAME, clean.elevenLabsVoiceName)
            putString(KEY_OPENAI_MODEL, clean.openAiModel)
            putString(KEY_OPENAI_VOICE, clean.openAiVoice)
            putFloat(KEY_SPEED, clean.speed)
            putString(KEY_OUTPUT, clean.output.name)
            putSecret(KEY_ELEVENLABS_KEY, clean.elevenLabsKey)
            putSecret(KEY_OPENAI_KEY, clean.openAiKey)
        }
        _settings.value = clean
        log("tts settings saved: ${clean.provider.label}, usable=${clean.usable}")
    }

    private fun SharedPreferences.Editor.putSecret(
        key: String,
        value: String,
    ) {
        if (value.isEmpty()) remove(key) else putString(key, cipher.encrypt(value.toByteArray(Charsets.UTF_8)))
    }

    private fun secret(key: String): String =
        prefs
            .getString(key, null)
            ?.let { stored ->
                runCatching { String(cipher.decrypt(stored), Charsets.UTF_8) }.getOrElse {
                    log("tts key unreadable; stored value retained")

                    null
                }
            }.orEmpty()

    private fun load(): TtsSettings =
        TtsCatalog.sanitizeOpenAi(
            TtsSettings(
                provider =
                    TtsProvider.entries.firstOrNull { it.name == prefs.getString(KEY_PROVIDER, null) }
                        ?: TtsProvider.DEVICE,
                elevenLabsKey = secret(KEY_ELEVENLABS_KEY),
                elevenLabsVoiceId = prefs.getString(KEY_ELEVENLABS_VOICE_ID, null).orEmpty(),
                elevenLabsVoiceName = prefs.getString(KEY_ELEVENLABS_VOICE_NAME, null).orEmpty(),
                openAiKey = secret(KEY_OPENAI_KEY),
                openAiModel = prefs.getString(KEY_OPENAI_MODEL, null) ?: TtsCatalog.DEFAULT_OPENAI_MODEL,
                openAiVoice = prefs.getString(KEY_OPENAI_VOICE, null).orEmpty(),
                speed = prefs.getFloat(KEY_SPEED, TtsCatalog.DEFAULT_SPEED),
                output =
                    TtsOutput.entries.firstOrNull { it.name == prefs.getString(KEY_OUTPUT, null) } ?: TtsOutput.GLASSES,
            ),
        )

    companion object {
        const val PREFS_NAME = "jsos_v2_tts"
        const val KEY_PROVIDER = "provider"
        const val KEY_SPEED = "speed"
        const val KEY_OUTPUT = "output"
        const val KEY_ELEVENLABS_KEY = "elevenlabs_key"
        const val KEY_ELEVENLABS_VOICE_ID = "elevenlabs_voice_id"
        const val KEY_ELEVENLABS_VOICE_NAME = "elevenlabs_voice_name"
        const val KEY_OPENAI_KEY = "openai_key"
        const val KEY_OPENAI_MODEL = "openai_model"
        const val KEY_OPENAI_VOICE = "openai_voice"
    }
}
