package com.jsos.design.watch.screens

import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.jsos.design.icons.JsosIcons
import com.jsos.design.watch.JsosWatchTheme
import kotlin.math.abs

private data class Tool(val title: Int, val page: WatchPage, val icon: ImageVector, val x: Int, val y: Int)

private val tools = listOf(
    Tool(R.string.watch_glasses, WatchPage.Glasses, JsosIcons.Hud, 0, -1),
    Tool(R.string.watch_chat, WatchPage.Chat, JsosIcons.Chat, 1, 0),
    Tool(R.string.watch_voice, WatchPage.Voice, JsosIcons.Mic, 0, 1),
    Tool(R.string.watch_sessions, WatchPage.Sessions, JsosIcons.List, -1, 0),
)

@Composable
internal fun WatchRegie(onBack: () -> Unit, onOpen: (WatchPage) -> Unit) {
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val step = with(LocalDensity.current) { 24.dp.toPx() }
    var travel by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(focus) { focus.requestFocus() }
    Column(
        Modifier.fillMaxSize().onRotaryScrollEvent { e ->
            travel += e.verticalScrollPixels
            if (abs(travel) >= step) {
                val steps = (travel / step).toInt()
                selectedIndex = Math.floorMod(selectedIndex + steps, tools.size)
                travel -= steps * step
            }
            true
        }.focusRequester(focus).focusable(), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WatchPageHeader(uiString(R.string.watch_controls), onBack) { onOpen(WatchPage.Tools) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = 10.dp), contentAlignment = Alignment.Center) {
            val diameter = minOf(maxWidth * .84f, maxHeight)
            RegieWheel(diameter, selectedIndex, { selectedIndex = it }, { onOpen(tools[selectedIndex].page) })
        }
    }
}

@Composable
private fun RegieWheel(diameter: androidx.compose.ui.unit.Dp, selectedIndex: Int, select: (Int) -> Unit, execute: () -> Unit) {
    val c = JsosWatchTheme.colors
    val outer = diameter / 2
    val inner = diameter * .277f
    val middle = (outer + inner) / 2
    Box(Modifier.size(diameter).testTag("regie-ring"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = middle.toPx()
            val pathSize = Size(radius * 2, radius * 2)
            val origin = Offset(center.x - radius, center.y - radius)
            for (i in tools.indices) drawArc(
                color = if (i == selectedIndex) c.accentSoft else c.surfaceRaised,
                startAngle = -132f + i * 90f, sweepAngle = 84f, useCenter = false,
                topLeft = origin, size = pathSize, style = Stroke((outer - inner).toPx()),
            )
        }
        tools.forEachIndexed { index, tool ->
            val title = uiString(tool.title)
            val selected = index == selectedIndex
            Box(Modifier.absoluteOffset(x = middle * tool.x, y = middle * tool.y)
                .size(minOf(44.dp, diameter * .30f)).clip(CircleShape)
                .semantics { contentDescription = title; this.selected = selected }
                .clickable(role = Role.Button, onClick = { select(index) }),
                contentAlignment = Alignment.Center) {
                Icon(tool.icon, null, Modifier.size(minOf(20.dp, diameter * .135f)).testTag("regie-icon-$index"),
                    tint = if (selected) c.accent else c.text)
            }
        }
        Box(Modifier.size(inner * 1.65f).clip(CircleShape).background(c.surfaceRaised)
            .clickable(role = Role.Button, onClickLabel = uiString(R.string.watch_open), onClick = execute)
            .testTag("regie-open"), contentAlignment = Alignment.Center) {
            Text(uiString(tools[selectedIndex].title), color = c.text, fontSize = 11.sp, lineHeight = 13.sp,
                textAlign = TextAlign.Center)
        }
    }
}
