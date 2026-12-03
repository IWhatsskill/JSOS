package com.jsos.phone.hud

import com.jsos.core.hud.document.HudChatHeader
import com.jsos.core.hud.document.HudDocumentLimits

/** Retain full labels on the wire. The HUD fits them to its safe area. */
internal fun HudChatHeader.displayable(): HudChatHeader? {
    fun clean(value: String?) = value?.trim()?.takeIf {
        it.isNotEmpty() && it.length <= HudDocumentLimits.MAX_TEXT_CHARS && it.none(Char::isISOControl)
    }
    return HudChatHeader(clean(agent), clean(model), clean(thinking)).takeUnless {
        it.agent == null && it.model == null && it.thinking == null
    }
}
