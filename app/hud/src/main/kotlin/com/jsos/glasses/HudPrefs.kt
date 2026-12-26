package com.jsos.glasses

import android.content.Context
import androidx.core.content.edit
import com.jsos.design.hud.render.ChatPanelSize
import com.jsos.design.localization.UiLanguages

/** What Core chose for the glasses and they keep between runs; nothing secret. */
internal object HudPrefs {
    private const val PREFS = "jsos_hud"
    private const val KEY_WAKE_ON_STREAM = "wake_on_stream"
    private const val KEY_DARK_VOICE_ENABLED = "dark_voice_enabled"

    /** 2.x "Wake on Stream": new content lights the display; on unless Core said off. */
    fun wakeOnStream(context: Context): Boolean = prefs(context).getBoolean(KEY_WAKE_ON_STREAM, true)

    fun setWakeOnStream(
        context: Context,
        on: Boolean,
    ) = prefs(context).edit { putBoolean(KEY_WAKE_ON_STREAM, on) }

    fun quietUntil(context: Context): Long = prefs(context).getLong("quiet_until", 0L)

    fun setQuietUntil(context: Context, until: Long) = prefs(context).edit { putLong("quiet_until", until) }

    fun darkVoiceEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_DARK_VOICE_ENABLED, false)

    fun setDarkVoiceEnabled(
        context: Context,
        enabled: Boolean,
    ) = prefs(context).edit { putBoolean(KEY_DARK_VOICE_ENABLED, enabled) }

    fun uiLanguage(context: Context): String =
        UiLanguages.normalizedTag(prefs(context).getString("ui_language", "").orEmpty()).orEmpty()

    fun setUiLanguage(context: Context, tag: String) =
        prefs(context).edit { putString("ui_language", tag) }

    fun chatPanelSize(context: Context): ChatPanelSize {
        val name = prefs(context).getString("chat_panel_size", null)
        return ChatPanelSize.entries.firstOrNull { it.name == name } ?: ChatPanelSize.STANDARD
    }

    fun setChatPanelSize(context: Context, size: ChatPanelSize) =
        prefs(context).edit { putString("chat_panel_size", size.name) }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
