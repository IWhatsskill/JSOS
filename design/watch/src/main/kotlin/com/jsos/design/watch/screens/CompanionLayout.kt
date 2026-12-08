package com.jsos.design.watch.screens

import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.jsos.design.icons.JsosIcons
import com.jsos.design.watch.JsosWatchTheme

@Composable
internal fun WatchPageHeader(title: String, back: () -> Unit, more: (() -> Unit)? = null) {
    val c = JsosWatchTheme.colors
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
        Row(
            Modifier.clip(CircleShape).clickable(role = Role.Button, onClickLabel = uiString(R.string.watch_back), onClick = back)
                .heightIn(min = 34.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (LocalLayoutDirection.current == LayoutDirection.Rtl) "›" else "‹", fontSize = 20.sp, lineHeight = 21.sp, color = c.accent)
            Spacer(Modifier.width(5.dp))
            Text(title, style = JsosWatchTheme.typography.action, fontSize = 13.sp, color = c.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (more != null) {
            Box(Modifier.size(34.dp).clip(CircleShape).clickable(role = Role.Button, onClick = more),
                contentAlignment = Alignment.Center) {
                Icon(JsosIcons.More, uiString(R.string.watch_more_tools), Modifier.size(16.dp), tint = c.accent)
            }
        }
    }
}

/** The physical crown scrolls this list, never the projected HUD. */
@Composable
internal fun WatchScroll(
    modifier: Modifier = Modifier,
    reverse: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    LazyColumn(
        modifier = modifier.fillMaxWidth().onRotaryScrollEvent { event ->
            val px = if (reverse) -event.verticalScrollPixels else event.verticalScrollPixels
            list.dispatchRawDelta(px)
            true
        }.focusRequester(focus).focusable(),
        state = list,
        reverseLayout = reverse,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
internal fun WatchRow(
    title: String, detail: String = "", icon: ImageVector? = null, selected: Boolean = false,
    enabled: Boolean = true, choice: Boolean = false, onClick: (() -> Unit)? = null,
) {
    val c = JsosWatchTheme.colors
    val shape = RoundedCornerShape(15.dp)
    val hit = when {
        onClick == null -> Modifier
        choice -> Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        else -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) c.accentSoft else c.surfaceRaised)
            .then(hit).heightIn(min = 42.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = if (enabled) c.accent else c.disabled) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) c.text else c.disabled)
            if (detail.isNotBlank()) Text(detail, fontSize = 10.sp, lineHeight = 13.sp, color = c.muted)
        }
        if (selected) Icon(JsosIcons.Check, uiString(R.string.watch_selected), Modifier.size(15.dp), tint = c.accent)
    }
}

@Composable
internal fun WatchPill(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val c = JsosWatchTheme.colors
    Row(Modifier.clip(CircleShape).background(if (enabled) c.accent else c.surfaceRaised)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val ink = if (enabled) c.background else c.disabled
        Icon(icon, null, Modifier.size(16.dp), tint = ink)
        Text(label, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = ink, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun WatchNote(value: String, color: Color = JsosWatchTheme.colors.muted) {
    if (value.isNotBlank()) Text(value, Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 2.dp),
        color = color, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
}

@Composable
internal fun WatchBubble(who: String, text: String, own: Boolean) {
    val c = JsosWatchTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(start = if (own) 8.dp else 0.dp)
            .clip(RoundedCornerShape(14.dp)).background(if (own) c.accentSoft else c.surfaceRaised)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Text(who, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, color = c.muted)
        Text(text, fontSize = 13.sp, lineHeight = 17.sp, color = c.text)
    }
}
