package com.jsos.phone.data

import android.content.Context
import androidx.core.content.edit
import com.jsos.phone.core.GlassesVoiceMode

/** Plain preferences for voice features; nothing secret lives here. */
class VoiceSettingsStore(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var ttsEnabled: Boolean
        get() = prefs.getBoolean(KEY_TTS_ENABLED, false)
        set(value) = prefs.edit { putBoolean(KEY_TTS_ENABLED, value) }

    /** What the glasses' voice button does; 2.x's default is COMMAND (dictation). */
    var glassesMode: GlassesVoiceMode
        get() = GlassesVoiceMode.fromId(prefs.getString(KEY_GLASSES_MODE, null))
        set(value) = prefs.edit { putString(KEY_GLASSES_MODE, value.id) }

    /** 2.x SEND AUTO: dictated text goes out without SEND. */
    var sendAuto: Boolean
        get() = prefs.getBoolean(KEY_SEND_AUTO, false)
        set(value) = prefs.edit { putBoolean(KEY_SEND_AUTO, value) }

    /** The chosen speech recogniser's id; null until the user chooses one. */
    var recognizer: String?
        get() = prefs.getString(KEY_RECOGNIZER, null)
        set(value) = prefs.edit { if (value == null) remove(KEY_RECOGNIZER) else putString(KEY_RECOGNIZER, value) }

    /** the user's own words for the recognisers, as typed (comma or line separated). */
    var recognitionWords: String
        get() = prefs.getString(KEY_RECOGNITION_WORDS, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_RECOGNITION_WORDS, value) }

    private companion object {
        const val PREFS = "jsos_voice"
        const val KEY_TTS_ENABLED = "tts_enabled"
        const val KEY_GLASSES_MODE = "glasses_voice_mode"
        const val KEY_SEND_AUTO = "voice_send_auto"
        const val KEY_RECOGNIZER = "recognizer"
        const val KEY_RECOGNITION_WORDS = "recognition_words"
    }
}
