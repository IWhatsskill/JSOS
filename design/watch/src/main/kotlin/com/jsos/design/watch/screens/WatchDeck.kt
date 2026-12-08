package com.jsos.design.watch.screens

import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.jsos.core.protocol.WatchWire
import com.jsos.design.icons.JsosIcons
import com.jsos.design.watch.JsosWatchTheme
import kotlin.math.abs

/** The three fixed zones never expose the upper pixels of another scrolling card. */
@Composable
internal fun WatchDeck(state: CompanionState, time: String, open: (WatchPage) -> Unit, dictate: () -> Unit) {
    val c = JsosWatchTheme.colors
    val s = state.snapshot
    val focus = remember { FocusRequester() }
    val detent = with(LocalDensity.current) { 26.dp.toPx() }
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(focus) { focus.requestFocus() }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("watch-deck").onRotaryScrollEvent {
        rotation += it.verticalScrollPixels
        if (abs(rotation) >= detent) {
            rotation = 0f
            open(WatchPage.Regie)
        }
        true
    }.focusRequester(focus).focusable()) {
        val width = maxWidth
        Column(
            Modifier.fillMaxSize().padding(top = maxHeight * .11f, bottom = maxHeight * .17f),
            verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val online = state.current && s?.connected == true
                Text(if (online) uiString(R.string.watch_core_online) else state.linkLabel, Modifier.widthIn(max = width * .65f),
                    color = if (online) c.ok else c.muted, fontSize = 10.sp, lineHeight = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(time, color = c.text, fontSize = 28.sp, lineHeight = 30.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1)
            }
            Row(Modifier.width(width * .82f).clip(RoundedCornerShape(15.dp)).background(c.surfaceRaised)
                .clickable(role = Role.Button, onClick = { open(WatchPage.Chat) }).heightIn(min = 40.dp)
                .padding(horizontal = 10.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(JsosIcons.Chat, null, Modifier.size(16.dp), tint = c.accent)
                Column(Modifier.weight(1f)) {
                    Text(s?.sessionName?.ifBlank { uiString(R.string.watch_chat) } ?: uiString(R.string.watch_chat), color = c.text, fontSize = 13.sp,
                        lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = if (state.current && s?.busy == true) uiString(R.string.watch_replying) else s?.agentName.orEmpty()
                    if (subtitle.isNotBlank()) Text(subtitle, color = c.muted, fontSize = 10.sp, lineHeight = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(JsosIcons.ChevronRight,null,Modifier.size(12.dp),tint = c.muted)
            }
            Row(Modifier.width(width * .72f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val bridge = s != null && s.currentChannel != "core"
                DeckAction(Modifier.weight(1.13f), if (bridge) uiString(R.string.watch_dictate) else uiString(R.string.watch_live_talk), JsosIcons.Mic,
                    selected = true, enabled = !bridge || state.can(WatchWire.SEND)) {
                    if (bridge) dictate() else open(WatchPage.Voice)
                }
                DeckAction(Modifier.weight(1f), uiString(R.string.watch_controls), JsosIcons.Settings, selected = false) { open(WatchPage.Regie) }
            }
        }
    }
}

@Composable
private fun DeckAction(modifier: Modifier, label: String, icon: ImageVector, selected: Boolean,
                       enabled: Boolean = true, onClick: () -> Unit) {
    val c = JsosWatchTheme.colors
    val ink = if (selected && enabled) c.background else c.text
    Column(modifier.clip(CircleShape).background(if (selected && enabled) c.accent else c.surfaceRaised)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 38.dp)
        .padding(horizontal = 3.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(icon,null,Modifier.size(13.dp),tint = ink)
        Text(label,color = ink,fontSize = 10.sp,lineHeight = 12.sp,fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
