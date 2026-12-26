package com.jsos.phone.data

import android.content.Context
import androidx.core.content.edit
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudWorkMode
import com.jsos.core.hud.document.ViewCompactTextSize
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.protocol.RingTapAction
import com.jsos.phone.hud.HudDisplay
import com.jsos.phone.hud.RingChoice

/** The wearer's display choice for the glasses, in plain preferences; nothing secret. */
class HudDisplayStore(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var display: HudDisplay
        get() =
            HudDisplay(
                size = enumOr(prefs.getString(KEY_SIZE, ViewSize.COMPACT.name), ViewSize.NORMAL),
                position = enumOr(prefs.getString(KEY_POSITION, null), ViewPosition.FULL),
                showOwn = prefs.getBoolean(KEY_SHOW_OWN, true),
                workMode = enumOr(prefs.getString(KEY_WORK_MODE, null), HudWorkMode.BRIEF),
                layout = HudLayouts.normalize(prefs.getString(KEY_LAYOUT, HudLayouts.ROKID_CHAT)),
                menuStyle = HudMenuStyles.normalize(prefs.getString(KEY_MENU_STYLE, HudMenuStyles.ROKID)),
                compactTextSize = ViewCompactTextSize.entries.firstOrNull {
                    it.name == prefs.getString(KEY_COMPACT_TEXT_SIZE, null)
                },
            )
        set(value) =
            prefs.edit {
                putString(KEY_SIZE, value.size.name)
                putString(KEY_COMPACT_TEXT_SIZE, value.compactTextSize?.name)
                putString(KEY_POSITION, value.position.name)
                putBoolean(KEY_SHOW_OWN, value.showOwn)
                putString(KEY_WORK_MODE, value.workMode.name)
                putString(KEY_LAYOUT, HudLayouts.normalize(value.layout))
                putString(KEY_MENU_STYLE, HudMenuStyles.normalize(value.menuStyle))
            }

    var quietUntil: Long
        get() = prefs.getLong("quiet_until", 0L)
        set(value) = prefs.edit { putLong("quiet_until", value) }

    var talkVisualEnabled: Boolean
        get() = prefs.getBoolean("talk_visual_enabled", true)
        set(value) = prefs.edit { putBoolean("talk_visual_enabled", value) }

    /** 2.x "Wake on Stream", on unless the wearer turned it off. */
    var wakeOnStream: Boolean
        get() = prefs.getBoolean(KEY_WAKE_ON_STREAM, true)
        set(value) = prefs.edit { putBoolean(KEY_WAKE_ON_STREAM, value) }

    /** Allows voice input while the HUD is deliberately dark. */
    var uiLanguage: String
        get() = prefs.getString("ui_language", "").orEmpty()
        set(value) = prefs.edit { putString("ui_language", value) }

    var darkHudVoice: Boolean
        get() = prefs.getBoolean(KEY_DARK_HUD_VOICE, false)
        set(value) = prefs.edit { putBoolean(KEY_DARK_HUD_VOICE, value) }

    /** An unknown stored name (a later build's value) falls back instead of crashing. */
    private inline fun <reified T : Enum<T>> enumOr(
        name: String?,
        fallback: T,
    ): T = enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private companion object {
        const val PREFS = "jsos_hud"
        const val KEY_SIZE = "size"
        const val KEY_COMPACT_TEXT_SIZE = "compact_text_size"
        const val KEY_POSITION = "position"
        const val KEY_SHOW_OWN = "show_own"
        const val KEY_WORK_MODE = "work_mode"
        const val KEY_LAYOUT = "layout"
        const val KEY_MENU_STYLE = "menu_style"
        const val KEY_WAKE_ON_STREAM = "wake_on_stream"
        const val KEY_DARK_HUD_VOICE = "dark_hud_voice"
    }
}

/** The ring's triple and quadruple tap outside JSOS, next to the display choice; nothing secret. */
class RingChoiceStore(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var choice: RingChoice
        get() =
            RingChoice(
                triple = RingTapAction.fromId(prefs.getString(KEY_TRIPLE, null), RingTapAction.TRIPLE_DEFAULT),
                quadruple = RingTapAction.fromId(prefs.getString(KEY_QUADRUPLE, null), RingTapAction.QUADRUPLE_DEFAULT),
            )
        set(value) =
            prefs.edit {
                putString(KEY_TRIPLE, value.triple.id)
                putString(KEY_QUADRUPLE, value.quadruple.id)
            }

    private companion object {
        const val PREFS = "jsos_hud"
        const val KEY_TRIPLE = "ring_triple"
        const val KEY_QUADRUPLE = "ring_quadruple"
    }
}
