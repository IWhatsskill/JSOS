package com.jsos.design.watch.components

import com.jsos.design.watch.R
import com.jsos.design.localization.uiString

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.jsos.design.icons.JsosIcons
import com.jsos.design.watch.JsosWatchColors
import com.jsos.design.watch.JsosWatchTheme
import com.jsos.design.watch.screens.WatchTone

fun WatchTone.color(c: JsosWatchColors): Color =
    when (this) {
        WatchTone.Ok -> c.ok
        WatchTone.Live -> c.accent
        WatchTone.Busy -> c.caution
        WatchTone.Warn -> c.warn
        WatchTone.Error -> c.error
        WatchTone.Off -> c.disabled
    }

/** The round face: black stays black, content centred inside the safe circle. */
@Composable
fun WatchScaffold(
    verticalPadding: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = JsosWatchTheme.colors
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(c.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** Session and model line in accent small caps, one line. */
@Composable
fun WatchTitle(text: String) {
    Text(
        text.uppercase(),
        style = JsosWatchTheme.typography.title,
        color = JsosWatchTheme.colors.accent,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The big word: READY, THINK, OFFLINE - with its tone dot. */
@Composable
fun WatchStatus(
    label: String,
    tone: WatchTone,
) {
    val c = JsosWatchTheme.colors
    val color = tone.color(c)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.size(9.dp).background(color, CircleShape))
        Text(label, style = JsosWatchTheme.typography.status, color = color, maxLines = 1, softWrap = false)
    }
}

/** Primary wrist action as a 46 dp round button with its label; selected = 16 % accent fill. */
@Composable
fun ActionButton(
    label: String,
    icon: ImageVector,
    selected: Boolean = false,
    onClick: () -> Unit = {},
) {
    val c = JsosWatchTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier =
                Modifier
                    .size(46.dp)
                    .background(c.surface, CircleShape)
                    .then(if (selected) Modifier.background(c.accentSoft, CircleShape) else Modifier)
                    .border(1.dp, if (selected) c.accent else c.border, CircleShape)
                    .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = c.accent, modifier = Modifier.size(22.dp))
        }
        Text(label, style = JsosWatchTheme.typography.action, color = if (selected) c.text else c.muted)
    }
}

/** One line of status dots: `● Gateway  ● HUD off`. */
@Composable
fun StatusLine(items: List<Pair<String, WatchTone>>) {
    val c = JsosWatchTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { (label, tone) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(modifier = Modifier.size(6.dp).background(tone.color(c), CircleShape))
                Text(label, style = JsosWatchTheme.typography.meta, color = c.text, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Listening ring: a halo at 60 % accent around a disc with the microphone. */
@Composable
fun TalkRing() {
    val c = JsosWatchTheme.colors
    Box(modifier = Modifier.size(60.dp), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.fillMaxSize().border(2.dp, c.accent.copy(alpha = 0.6f), CircleShape))
        Box(
            modifier =
                Modifier
                    .size(48.dp)
                    .background(c.background, CircleShape)
                    .background(c.accentSoft, CircleShape)
                    .border(2.dp, c.accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(JsosIcons.Mic, contentDescription = null, tint = c.accent, modifier = Modifier.size(22.dp))
        }
    }
}

/** Live transcript, quoted and muted, one line inside the round face. */
@Composable
fun WatchCaption(text: String) {
    Text(
        "“$text”",
        style = JsosWatchTheme.typography.caption,
        color = JsosWatchTheme.colors.muted,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 150.dp),
    )
}

/** Destructive wrist action: red outline, red label, stop glyph, 36 dp tall. */
@Composable
fun StopPill(
    label: String = uiString(R.string.watch_stop),
    onClick: () -> Unit = {},
) {
    val c = JsosWatchTheme.colors
    Row(
        modifier =
            Modifier
                .defaultMinSize(minWidth = 88.dp, minHeight = 36.dp)
                .background(c.surface, CircleShape)
                .border(1.dp, c.error, CircleShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(JsosIcons.Stop, contentDescription = null, tint = c.error, modifier = Modifier.size(14.dp))
        Text(label, style = JsosWatchTheme.typography.action, color = c.error)
    }
}
