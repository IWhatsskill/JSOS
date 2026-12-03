package com.jsos.design.phone.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.jsos.design.icons.JsosIcons
import com.jsos.design.phone.JsosPhoneSpacing
import com.jsos.design.phone.JsosPhoneTheme

data class Fact(
    val label: String,
    val value: String,
    val tone: StatusTone? = null,
    val accent: Boolean = false,
)

/** Engine summary card (Voice Engine, TTS Engine): icon, mono title, three facts, chevron. */
@Composable
fun EngineCard(
    title: String,
    icon: ImageVector,
    facts: List<Fact>,
    onClick: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    JsosCard(
        modifier = Modifier.clickable(onClick = onClick),
        padding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(30.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = t.monoTitle, color = c.accentInk)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    facts.forEach { fact ->
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                fact.label,
                                style = t.monoLabel.copy(letterSpacing = t.monoMeta.letterSpacing),
                                color = c.muted,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                fact.tone?.let { Dot(it.dot(c)) }
                                val color =
                                    when {
                                        fact.tone != null -> fact.tone.ink(c)
                                        fact.accent -> c.accentInk
                                        else -> c.text
                                    }
                                Text(fact.value, style = t.monoChip, color = color)
                            }
                        }
                    }
                }
            }
            Icon(JsosIcons.ChevronRight, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
        }
    }
}

/** Card with a title, a mono state word, an action button row and an optional hint (Agent Wake, Live Talk). */
@Composable
fun ToggleCard(
    title: String,
    state: String,
    stateTone: StatusTone,
    live: Boolean = false,
    hint: String? = null,
    actions: @Composable () -> Unit,
    extra: @Composable (() -> Unit)? = null,
) {
    val c = JsosPhoneTheme.colors
    val t = JsosPhoneTheme.typography
    val shape = RoundedCornerShape(JsosPhoneSpacing.panelRadius)
    val outer =
        if (live) {
            Modifier
                .background(c.accentSoft, RoundedCornerShape(JsosPhoneSpacing.panelRadius + 3.dp))
                .padding(3.dp)
        } else {
            Modifier
        }
    Column(
        modifier =
            outer
                .fillMaxWidth()
                .background(c.card, shape)
                .border(1.dp, if (live) c.accent else c.border, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(title, style = t.cardTitle, color = c.text)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (stateTone == StatusTone.Live) Dot(c.accent)
                Text(
                    state,
                    style = t.monoChip.copy(fontSize = t.bodySmall.fontSize, letterSpacing = t.button.letterSpacing),
                    color =
                        if (stateTone ==
                            StatusTone.Off
                        ) {
                            c.disabled
                        } else {
                            stateTone.ink(c)
                        },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            extra?.let {
                Box(modifier = Modifier.weight(1f)) { it() }
            }
            if (extra == null) Box(modifier = Modifier.weight(1f))
            actions()
        }
        hint?.let { Text(it, style = t.monoBody.copy(lineHeight = t.body.lineHeight), color = c.muted) }
    }
}

/** Static waveform for a live audio state. */
@Composable
fun Waveform(bars: List<Int> = listOf(10, 18, 26, 14, 22, 8, 16, 24, 12, 20, 9)) {
    val c = JsosPhoneTheme.colors
    Row(
        modifier = Modifier.height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        bars.forEach { h ->
            Box(modifier = Modifier.width(3.dp).height(h.dp).background(c.accent, RoundedCornerShape(2.dp)))
        }
    }
}

@Composable
fun NoteBox(lines: List<String>) {
    val c = JsosPhoneTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(
                    c.cardDark,
                    RoundedCornerShape(14.dp),
                ).padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        lines.forEach {
            Text(
                it,
                style = JsosPhoneTheme.typography.monoBody.copy(fontSize = JsosPhoneTheme.typography.monoChip.fontSize),
                color = c.mutedStrong,
            )
        }
    }
}
