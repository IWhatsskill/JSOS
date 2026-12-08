package com.jsos.design.hud.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsos.design.hud.HudCanvas
import com.jsos.design.hud.HudLine
import com.jsos.design.hud.HudSafeZone
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.LocalHudGhostBand
import com.jsos.design.hud.R
import com.jsos.design.hud.screens.PulseState
import com.jsos.design.localization.uiString

/**
 * The part of the display the HUD uses (JSOS 2.x `HudPosition`, device-proven): FULL everything
 * below the ghost band, MID the upper [HudSafeZone.MID_HEIGHT_FRACTION] with the same top band,
 * BOTTOM the lower half, which lies below the band by itself.
 */
enum class HudPosition(
    val heightFraction: Float,
    val alignment: Alignment,
    val belowGhostBand: Boolean,
) {
    FULL(1f, Alignment.TopStart, belowGhostBand = true),
    MID(HudSafeZone.MID_HEIGHT_FRACTION, Alignment.TopStart, belowGhostBand = true),
    BOTTOM(0.5f, Alignment.BottomStart, belowGhostBand = false),
}

/**
 * The 480 x 640 glasses canvas. Content starts below the ghost-safe band and fills the part of
 * the display [position] names; [guide] draws that band as a faint dashed line for design
 * previews - never on the glasses.
 */
@Composable
fun HudScaffold(
    guide: Boolean = false,
    position: HudPosition = HudPosition.FULL,
    extendBottomHeader: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = JsosHudTheme.colors
    val band = LocalHudGhostBand.current
    // A lower chat can put its notification row just above the lower half, still below the protected band.
    val headroom = if (extendBottomHeader && position == HudPosition.BOTTOM) {
        (HudCanvas.height * (1f - position.heightFraction) - band).coerceIn(0.dp, 24.dp)
    } else 0.dp
    Box(
        modifier =
            Modifier
                .width(HudCanvas.width)
                .height(HudCanvas.height)
                .background(c.background)
                .clipToBounds(),
    ) {
        if (guide) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val y = band.toPx()
                drawLine(
                    color = c.lineTrace,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = HudLine.hairline.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                )
            }
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(HudCanvas.height * position.heightFraction + headroom)
                    .align(position.alignment)
                    .clipToBounds()
                    .padding(
                        top = if (position.belowGhostBand) band + 6.dp else 6.dp,
                        start = 14.dp,
                        end = 14.dp,
                        bottom = 10.dp,
                    ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/**
 * The top strip as JSOS 2.x draws it (`VoiceStatusStrip`): the pulse word in bold on the left
 * (with a ring while a channel is open), the status line on the right at 86 % - no divider below.
 */
@Composable
fun HudTopStrip(
    pulse: PulseState,
    meta: String,
    trailing: @Composable () -> Unit = {},
) {
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth().height(33.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.5.dp),
    ) {
        if (pulse.ring) {
            Box(
                modifier =
                    Modifier
                        .size(13.dp)
                        .then(
                            if (pulse == PulseState.LISTEN) {
                                Modifier.background(c.ink, CircleShape)
                            } else {
                                Modifier.border(HudLine.strong, c.ink, CircleShape)
                            },
                        ),
            )
        }
        val pulseLabel = uiString(
            when (pulse) {
                PulseState.READY -> R.string.hud_render_pulse_ready
                PulseState.THINK -> R.string.hud_render_pulse_think
                PulseState.LIVE -> R.string.hud_render_pulse_live
                PulseState.LISTEN -> R.string.hud_render_pulse_listen
                PulseState.DONE -> R.string.hud_render_pulse_done
                PulseState.ERROR -> R.string.hud_render_pulse_error
                PulseState.LOAD -> R.string.hud_render_pulse_load
                PulseState.WAKE -> R.string.hud_render_pulse_wake
                PulseState.HEAR -> R.string.hud_render_pulse_hear
            },
        )
        Text(pulseLabel, style = t.strip.copy(fontWeight = FontWeight.Bold), color = c.ink,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(
            meta,
            style = t.meta,
            color = c.green.copy(alpha = 0.86f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
fun HudHairline() {
    Box(modifier = Modifier.fillMaxWidth().height(HudLine.hairline).background(JsosHudTheme.colors.lineMuted))
}

@Composable
fun HudHint(text: String) {
    Text(
        text,
        style = JsosHudTheme.typography.hint,
        color = JsosHudTheme.colors.inkSecondary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}
