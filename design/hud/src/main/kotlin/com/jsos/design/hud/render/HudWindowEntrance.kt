package com.jsos.design.hud.render

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer

/** The contents stay mounted; only the incoming window's drawing layer moves inside the safe area. */
@Composable
internal fun HudWindowEntrance(
    windowKey: String,
    covered: Boolean,
    content: @Composable () -> Unit,
) {
    // The classic menu strip sits in the chat. Showing or hiding it keeps the same window and pin.
    val page = if (windowKey.startsWith("menu:")) "content:" + windowKey.substringAfter(':') else windowKey
    var previous by remember { mutableStateOf(page) }
    val motion = remember(page, covered) {
        // The first composition can be a wake from manual darkness. The launcher owns its own entrance.
        val enter = page != previous && page.isNotEmpty() && page != "home" && page != "apps" && !covered
        Animatable(if (enter) 0f else 1f)
    }
    SideEffect { previous = page }
    LaunchedEffect(motion) {
        if (motion.value < 1f) motion.animateTo(1f, tween(210, easing = LinearOutSlowInEasing))
    }
    Box(
        Modifier.fillMaxSize().clipToBounds().graphicsLayer {
            val remaining = 1f - motion.value
            translationX = -size.width * remaining
            translationY = -size.height * remaining
        },
    ) { content() }
}
