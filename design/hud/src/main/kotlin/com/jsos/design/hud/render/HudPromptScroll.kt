package com.jsos.design.hud.render

import androidx.compose.runtime.staticCompositionLocalOf

/** A prompt consumes a ring swipe while its text can move; the next swipe at the edge changes the choice. */
class HudPromptScroll {
    internal var reader: ((Boolean) -> Boolean)? = null

    fun move(forward: Boolean): Boolean = reader?.invoke(forward) == true
}

val LocalHudPromptScroll = staticCompositionLocalOf<HudPromptScroll?> { null }
