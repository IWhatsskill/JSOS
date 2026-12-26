package com.jsos.design.hud.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.screens.HudMessageKind
import com.jsos.design.hud.screens.HudMessageState

/**
 * One conversation entry, drawn as JSOS 2.x draws it (`ChatMessageItem`): a thin outlined row at
 * 94 % of the width, the wearer's own on the right, the speaker in bold before the text. Nothing
 * is filled - low tints dither on the waveguide. The current entry (newest or streaming) has an
 * 82 % outline and full text, older ones a 42 % outline and 82 % text; a streaming reply ends in a
 * block caret. Sizes are the 2.x dp values times 1.5, the glasses' density, in canvas units.
 */
@Composable
fun HudMessage(
    message: HudMessageState,
    thumbnails: List<ImageBitmap> = emptyList(),
) {
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    val current = message.kind != HudMessageKind.Older
    val outline = c.green.copy(alpha = if (current) 0.82f else 0.42f)
    val ink = c.green.copy(alpha = if (current) 1f else 0.82f)
    val text = message.lines.joinToString("\n") + if (message.kind == HudMessageKind.Streaming) "█" else ""
    val body = t.body.copy(lineHeight = t.body.fontSize, letterSpacing = 0.sp)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 1.5.dp),
        horizontalAlignment = if (message.own) Alignment.End else Alignment.Start,
    ) {
        HudMessagePhotos(thumbnails, incoming = !message.own)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth(0.94f)
                    .border(0.6.dp, outline, RoundedCornerShape(7.5.dp))
                    .padding(horizontal = 7.5.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                message.label,
                style = body.copy(fontWeight = FontWeight.Bold),
                color = ink,
                modifier = Modifier.widthIn(min = 66.dp, max = 138.dp).padding(end = 6.dp),
            )
            Text(
                text,
                style = body.copy(fontSize = body.fontSize * t.transcriptScale),
                color = ink,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun HudMessagePhotos(thumbnails: List<ImageBitmap>, incoming: Boolean = false) {
    val c = JsosHudTheme.colors
    val width = when {
        !incoming -> 36.dp
        thumbnails.size == 1 -> 148.dp
        thumbnails.size == 2 -> 108.dp
        else -> 70.dp
    }
    val height = if (incoming) 82.dp else 27.dp
    if (thumbnails.isNotEmpty()) {
        Row(modifier = Modifier.padding(bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(4.5.dp)) {
            thumbnails.forEach { photo ->
                Image(
                    photo,
                    contentDescription = null,
                    contentScale = if (incoming) ContentScale.Fit else ContentScale.Crop,
                    colorFilter = GreenOnly,
                    modifier =
                        Modifier
                            .size(width = width, height = height)
                        .then(if (incoming) Modifier.testTag("hud-reply-image") else Modifier)
                            .border(1.5.dp, c.green.copy(alpha = 0.5f), RoundedCornerShape(1.5.dp)),
                )
            }
        }
    }
}
