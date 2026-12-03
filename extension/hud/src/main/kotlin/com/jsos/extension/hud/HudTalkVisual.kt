package com.jsos.extension.hud

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jsos.core.protocol.HudTalkFrame

/** Optional glasses-local rendering of a Core Live Talk call. No image or audio data crosses this API. */
interface HudTalkVisual {
    val label: String

    @Composable
    fun Render(frame: HudTalkFrame, modifier: Modifier)
}
