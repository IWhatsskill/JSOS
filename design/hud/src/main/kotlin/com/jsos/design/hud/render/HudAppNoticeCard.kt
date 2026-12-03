package com.jsos.design.hud.render

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.hud.JsosHudTheme

/** The notice slides into its own clipped header cell. It never handles input. */
@Composable
fun HudAppNoticeCard(app: String, title: String, preview: String) {
    val ink = JsosHudTheme.colors.green
    val shape = RoundedCornerShape(7.dp)
    val entrance = remember(app, title) { Animatable(0f) }
    LaunchedEffect(entrance) { entrance.animateTo(1f, tween(160, easing = LinearOutSlowInEasing)) }
    Column(
        Modifier.fillMaxWidth().graphicsLayer { translationX = -size.width * (1f - entrance.value) }
            .testTag("hud-app-notice").background(Color.Black, shape).border(1.dp, ink.copy(alpha = .7f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(app, Modifier.widthIn(max = 108.dp), color = ink, fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (title.isNotBlank()) Text(title, color = ink, fontSize = 13.sp, lineHeight = 17.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (preview.isNotBlank()) Text(preview, color = ink.copy(alpha = .85f), fontSize = 13.sp, lineHeight = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
