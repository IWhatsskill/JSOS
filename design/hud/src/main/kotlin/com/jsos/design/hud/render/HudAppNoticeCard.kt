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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.hud.JsosHudTheme

const val HUD_APP_NOTICE_SLIDE_MS = 160

/** A clipped header card. The HUD Activity routes input for the exact visible notice. */
@Composable
fun HudAppNoticeCard(
    app: String,
    title: String,
    preview: String,
    noticeId: String = "$app:$title",
    actionable: Boolean = false,
    leaving: Boolean = false,
) {
    val ink = JsosHudTheme.colors.green
    val shape = RoundedCornerShape(7.dp)
    val reducedMotion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val entrance = remember(noticeId, reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(entrance, leaving) {
        val target = if (leaving) 0f else 1f
        if (reducedMotion) entrance.snapTo(target)
        else entrance.animateTo(target, tween(HUD_APP_NOTICE_SLIDE_MS, easing = LinearOutSlowInEasing))
    }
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
        val detail = preview.ifBlank { if (actionable) "Tippen · wegwischen" else "" }
        if (detail.isNotBlank()) Text(detail, color = ink.copy(alpha = .85f), fontSize = 13.sp, lineHeight = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
