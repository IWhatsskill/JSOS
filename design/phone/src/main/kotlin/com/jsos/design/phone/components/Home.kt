package com.jsos.design.phone.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.screens.GlassesMode
import com.jsos.design.phone.screens.LatestMessage
import com.jsos.design.phone.screens.LiveStateRow
import com.jsos.design.phone.screens.SessionChipState
import com.jsos.design.phone.screens.ValueTone

@Composable
fun LiveStateCard(
    rows: List<LiveStateRow>,
    onDisconnect: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Live State", style = t.cardTitle, color = c.text)
            Box(
                modifier =
                    Modifier
                        .size(44.dp)
                        .softFill(c.errorSoft, c.card, CircleShape)
                        .border(1.dp, c.error, CircleShape)
                        .clickable(onClick = onDisconnect),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    JsosIcons.Power,
                    contentDescription = "Disconnect",
                    tint = c.errorInk,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(row.label, style = t.body, color = c.muted, modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (row.tone == ValueTone.Live) Dot(c.accent)
                        Text(row.value, style = t.monoValue, color = row.tone.color(c))
                    }
                }
            }
        }
    }
}

private fun ValueTone.color(c: com.jsos.design.phone.JsosPhoneColors): Color =
    when (this) {
        ValueTone.Plain -> c.text
        ValueTone.Ok -> c.okInk
        ValueTone.Accent -> c.accentInk
        ValueTone.Live -> c.accentInk
        ValueTone.Muted -> c.disabled
        ValueTone.Warn -> c.warnInk
    }

/** The one big action on Home: talk to the active session. Camera capture beside it. */
@Composable
fun PrimaryActionBar(
    label: String,
    onTalk: () -> Unit = {},
    onCamera: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 56.dp)
                    .background(c.accent, shape)
                    .clickable(onClick = onTalk),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            Icon(JsosIcons.Voice, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(22.dp))
            Text(label, style = JsosPhoneTheme.typography.primaryButton, color = c.onAccent)
        }
        Box(
            modifier =
                Modifier
                    .size(56.dp)
                    .background(c.card, shape)
                    .border(1.dp, c.accent, shape)
                    .clickable(onClick = onCamera),
            contentAlignment = Alignment.Center,
        ) {
            Icon(JsosIcons.Camera, contentDescription = "Photo", tint = c.accent, modifier = Modifier.size(22.dp))
        }
    }
}

data class QuickAction(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
    /** Stable navigation key; the label is only for display. */
    val id: String = label,
)

@Composable
fun QuickActionGrid(
    actions: List<QuickAction>,
    onAction: (QuickAction) -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("QUICK ACTIONS")
        // Four to a row; a fifth (an extension's screen) starts the next one.
        actions.chunked(TILES_PER_ROW).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { action ->
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 68.dp)
                                .then(
                                    if (action.selected) {
                                        Modifier.softFill(c.accentSoft, c.card, shape).border(1.dp, c.accent, shape)
                                    } else {
                                        Modifier.background(c.cardAlt, shape).border(1.dp, c.borderSubtle, shape)
                                    },
                                ).clickable { onAction(action) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Icon(action.icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(22.dp))
                        Text(
                            action.label,
                            style = JsosPhoneTheme.typography.tile,
                            color = c.text,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
                repeat(TILES_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private const val TILES_PER_ROW = 4

@Composable
fun GlassesButtonCard(
    mode: GlassesMode,
    state: String,
    onMode: (GlassesMode) -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(JsosIcons.Wave, contentDescription = null, tint = c.accent, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Glasses button", style = t.subtitle.copy(fontSize = t.monoMeta.fontSize), color = c.muted)
                Text(mode.name.uppercase(), style = t.cardTitle.copy(letterSpacing = 1.sp), color = c.text)
                Text(state, style = t.monoMeta, color = c.disabled)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Segmented(
                    options = listOf("CMD", "LIVE"),
                    selectedIndex = mode.ordinal,
                    onSelect = { onMode(GlassesMode.entries[it]) },
                )
            }
        }
    }
}

@Composable
fun SessionChipRow(
    sessions: List<SessionChipState>,
    onSelect: (SessionChipState) -> Unit = {},
    onNew: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("SESSIONS")
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            sessions.forEach { session ->
                Row(
                    modifier =
                        Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .then(
                                if (session.selected) {
                                    Modifier
                                        .softFill(
                                            c.accentSoft,
                                            c.card,
                                            CircleShape,
                                        ).border(1.dp, c.accent, CircleShape)
                                } else {
                                    Modifier.background(c.card, CircleShape).border(1.dp, c.borderSubtle, CircleShape)
                                },
                            ).clickable { onSelect(session) }
                            .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(session.name, style = t.monoChip, color = c.text, maxLines = 1, softWrap = false)
                    if (session.unread > 0) {
                        Box(
                            modifier =
                                Modifier
                                    .defaultMinSize(
                                        minWidth = 20.dp,
                                        minHeight = 20.dp,
                                    ).background(c.accent, CircleShape)
                                    .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(session.unread.toString(), style = t.tab, color = c.onAccent)
                        }
                    }
                }
            }
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .background(c.card, CircleShape)
                        .drawBehind {
                            drawCircle(
                                color = c.border,
                                style =
                                    Stroke(
                                        width = 1.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
                                    ),
                            )
                        }.clickable(onClick = onNew),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    JsosIcons.Plus,
                    contentDescription = "New session",
                    tint = c.accentInk,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
fun LatestCard(
    latest: LatestMessage,
    pendingPhotos: Int,
    onOpen: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard(
        emphasized = false,
        padding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        modifier = Modifier.clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel("LATEST")
                    Text("${latest.time} · ${latest.sender}", style = t.monoMeta, color = c.muted)
                }
                Text(
                    latest.text,
                    style = t.body,
                    color = c.text,
                    maxLines = 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Text("Pending photos $pendingPhotos", style = t.monoMeta, color = c.muted)
            }
            Icon(JsosIcons.ChevronRight, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
        }
    }
}
