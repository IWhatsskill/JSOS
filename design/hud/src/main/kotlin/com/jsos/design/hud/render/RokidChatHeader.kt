package com.jsos.design.hud.render

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.HudChatHeader
import com.jsos.design.hud.JsosHudTheme

@Composable
internal fun RokidChatHeader(header: HudChatHeader) {
    val agent = header.agent?.takeIf(String::isNotBlank)
    val model = header.model?.takeIf(String::isNotBlank)
    val thinking = header.thinking?.takeIf(String::isNotBlank)
    if (agent == null && model == null && thinking == null) return

    val colors = JsosHudTheme.colors
    val detail = JsosHudTheme.typography.meta.copy(
        fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 14.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.sp,
    )
    Column(Modifier.fillMaxWidth().testTag("hud-chat-header"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (agent != null) {
            Text(
                agent, color = colors.green, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = detail.copy(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
            )
        }
        if (model != null || thinking != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                model?.let {
                    Text(it, Modifier.weight(1f, fill = false), color = colors.green.copy(alpha = .92f),
                        style = detail, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                thinking?.let {
                    Box(
                        Modifier.widthIn(max = 96.dp).testTag("hud-chat-effort")
                            .border(1.dp, colors.lineStrong, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(it.lowercase(), color = colors.green,
                            style = detail.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
