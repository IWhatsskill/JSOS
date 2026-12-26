package com.jsos.design.hud.render

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.components.HudMessagePhotos

/** Keeps the complete scrollback above the current turn, using the HUD's existing ring scroll. */
@Composable
internal fun StyledConversation(
    modifier: Modifier,
    layout: String,
    entries: List<HudNode>,
    scroll: HudConversationScroll,
    indicatorAfter: Int?,
) {
    val last = entries.indexOfLast { it is Message }
    val currentStart = when {
        layout == HudLayouts.DIALOG -> entries.indices.filter { entries[it] is Message }.takeLast(4).first()
        layout == HudLayouts.FOCUS && !(entries[last] as Message).own &&
            (entries.getOrNull(last - 1) as? Message)?.own == true -> last - 1
        else -> last
    }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
        val height = maxHeight
        FollowNewest(Modifier.fillMaxWidth().height(height), scroll, entries) {
            if (indicatorAfter == -1) HudThinkingIndicator()
            for (index in 0 until currentStart) {
                val entry = entries[index]
                if (entry is Message) StyledMessage(entry, layout, current = false) else HudNodeView(entry)
                if (index == indicatorAfter) HudThinkingIndicator()
            }
            Column(
                Modifier.fillMaxWidth().heightIn(min = height),
                verticalArrangement = Arrangement.spacedBy(
                    if (layout == HudLayouts.DIALOG) 10.dp else 9.dp,
                    Alignment.Top,
                ),
            ) {
                for (index in currentStart..entries.lastIndex) {
                    val entry = entries[index]
                    if (entry is Message) StyledMessage(entry, layout, current = index == last) else HudNodeView(entry)
                    if (index == indicatorAfter) HudThinkingIndicator()
                }
            }
        }
    }
}

@Composable
private fun StyledMessage(message: Message, layout: String, current: Boolean) {
    val colors = JsosHudTheme.colors
    val typography = JsosHudTheme.typography
    val body = typography.body
    val ink = if (current) colors.ink else colors.inkPrimary
    val focus = layout == HudLayouts.FOCUS
    val dialog = layout == HudLayouts.DIALOG
    val size = body.fontSize * when {
        focus && current -> 2.96f
        dialog && current -> 2.10f
        else -> 1.76f
    }
    val border = when {
        dialog || current -> Modifier.drawBehind {
            val width = (if (current) 3.dp else 1.dp).toPx()
            drawLine(if (current) ink else colors.lineMuted, Offset(width / 2f, 0f), Offset(width / 2f, this.size.height), width)
        }
        else -> Modifier
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 3.dp).then(border)
            .padding(start = if (focus && !current) 0.dp else 13.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        HudMessagePhotos(rememberThumbnails(message.thumbnails), incoming = !message.own)
        if (message.label.isNotBlank()) Text(
            text = message.label,
            style = body.copy(fontSize = body.fontSize * 1.18f, fontWeight = FontWeight.Medium),
            color = ink,
        )
        Text(
            text = message.text + if (message.tier == MessageKind.STREAMING) "█" else "",
            style = body.copy(
                fontSize = size * typography.transcriptScale,
                lineHeight = size * 1.22f,
                fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
                letterSpacing = 0.sp,
            ),
            color = ink,
        )
    }
}
