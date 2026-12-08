package com.jsos.design.hud.render

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.jsos.core.hud.document.ViewPosition

/** The HUD's fixed safe area keeps the face still when the ring controls appear. */
@Composable
internal fun RokidVoiceView(
    companion: @Composable (Modifier) -> Unit,
    controls: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().testTag("rokid-voice-view")) {
        val width = minOf(maxWidth * .42f, maxHeight * .45f, 182.dp)
        companion(Modifier.align(Alignment.Center).size(width, width * (2f / 3f)).testTag("rokid-voice-avatar"))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = hudStatusLift(ViewPosition.FULL) - HudStatusHeight)
                .testTag("rokid-voice-controls"),
        ) {
            controls()
        }
    }
}
