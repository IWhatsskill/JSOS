package com.jsos.design.hud.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.hud.HudLine
import com.jsos.design.hud.HudRadius
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.screens.SendMode
import com.jsos.design.icons.JsosIcons

/**
 * The input row as JSOS 2.x draws it (`InputStagingArea`): the waiting photos as small previews
 * on the left (green-filtered like 2.x; a photo glyph where no preview came), SEND and, for
 * dictated text, CLEAR on the right. [selected] is the wearer's focus in that row - a photo index,
 * [photos] for SEND, [photos] + 1 for CLEAR, -1 for none: a selected photo gets a thick frame and a
 * cross (a tap removes it), a selected button a frame. The [transcript] stands above in an
 * outlined box, with a cursor while the phone is [listening]. No fills. 2.x sizes times 1.5.
 */
@Composable
fun HudStagingBox(
    photos: Int,
    transcript: String,
    thumbnails: List<ImageBitmap> = emptyList(),
    selected: Int = -1,
    listening: Boolean = false,
    showTranscript: Boolean = true,
    showSend: Boolean = true,
) {
    if (!showTranscript && photos == 0 && !showSend) return
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    val small = t.menu.copy(fontSize = 12.sp, lineHeight = 12.sp)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (showTranscript && (transcript.isNotEmpty() || listening)) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, c.green.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Text(if (listening) "$transcript\u2588" else transcript, style = t.body, color = c.ink)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            repeat(photos) { index ->
                val chosen = index == selected
                Box(
                    modifier =
                        Modifier
                            .padding(end = 6.dp)
                            .size(width = 54.dp, height = 40.5.dp)
                            .border(
                                if (chosen) 3.dp else 1.5.dp,
                                if (chosen) c.ink else c.green.copy(alpha = 0.42f),
                                RoundedCornerShape(3.dp),
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    val preview = thumbnails.getOrNull(index)
                    if (preview != null) {
                        Image(
                            preview,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = GreenOnly,
                            modifier = Modifier.size(width = 54.dp, height = 40.5.dp),
                        )
                    } else {
                        Icon(
                            JsosIcons.Photo,
                            contentDescription = null,
                            tint = c.green.copy(alpha = 0.82f),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    if (chosen) {
                        Text(
                            "\u2715",
                            style = t.body.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                            color = c.ink,
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (transcript.isNotBlank() && !listening) {
                StagingButton("\u2715", "CLEAR", chosen = selected == photos + 1, small = small)
            }
            if (showSend) StagingButton("\u21B5", "SEND", chosen = selected == photos, small = small)
        }
    }
}

/** A button of the input row: glyph and label, framed when chosen, never filled. */
@Composable
private fun StagingButton(
    glyph: String,
    label: String,
    chosen: Boolean,
    small: TextStyle,
) {
    val c = JsosHudTheme.colors
    Row(
        modifier =
            Modifier
                .border(
                    if (chosen) 1.5.dp else 0.dp,
                    if (chosen) c.ink else Color.Transparent,
                    RoundedCornerShape(6.dp),
                ).padding(horizontal = 15.dp, vertical = 4.5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(glyph, style = small.copy(fontSize = 15.sp), color = if (chosen) c.ink else c.green.copy(alpha = 0.92f))
        Text(
            label,
            style = small.copy(fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal),
            color = if (chosen) c.ink else c.green.copy(alpha = 0.72f),
        )
    }
}

/** 2.x's green-only colour matrix for photo previews (the display has no other hue), also on messages. */
internal val GreenOnly =
    ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0f,
                0f,
                0f,
                0f,
                0f,
                0.3f,
                0.59f,
                0.11f,
                0f,
                0f,
                0f,
                0f,
                0f,
                0f,
                0f,
                0f,
                0f,
                0f,
                1f,
                0f,
            ),
        ),
    )

/** SEND ASK / SEND AUTO chips with the gesture hint on the right. */
@Composable
fun HudSendModeRow(
    mode: SendMode,
    hint: String,
) {
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    val shape = RoundedCornerShape(HudRadius.control)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SendMode.entries.forEach { option ->
                val selected = option == mode
                Box(
                    modifier =
                        Modifier
                            .defaultMinSize(minHeight = 26.dp)
                            .border(HudLine.hairline, if (selected) c.ink else c.lineMuted, shape)
                            .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "SEND ${option.name.uppercase()}",
                        style = t.menu,
                        color = if (selected) c.ink else c.inkSecondary,
                    )
                }
            }
        }
        Text(hint, style = t.hint, color = c.inkSecondary)
    }
}
