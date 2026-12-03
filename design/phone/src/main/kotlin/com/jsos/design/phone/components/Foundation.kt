package com.jsos.design.phone.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jsos.design.phone.JsosPhoneColors
import com.jsos.design.phone.JsosPhoneSpacing
import com.jsos.design.phone.JsosPhoneTheme

/** Semantic tone of a status signal; colours come from the palette roles, never from here. */
enum class StatusTone { Ok, Live, Busy, Warn, Error, Off }

fun StatusTone.dot(c: JsosPhoneColors): Color =
    when (this) {
        StatusTone.Ok -> c.ok
        StatusTone.Live -> c.accent
        StatusTone.Busy -> c.caution
        StatusTone.Warn -> c.warn
        StatusTone.Error -> c.error
        StatusTone.Off -> c.disabled
    }

fun StatusTone.ink(c: JsosPhoneColors): Color =
    when (this) {
        StatusTone.Ok -> c.okInk
        StatusTone.Live -> c.accentInk
        StatusTone.Busy -> c.cautionInk
        StatusTone.Warn -> c.warnInk
        StatusTone.Error -> c.errorInk
        StatusTone.Off -> c.muted
    }

fun StatusTone.soft(c: JsosPhoneColors): Color =
    when (this) {
        StatusTone.Ok -> c.okSoft
        StatusTone.Live -> c.accentSoft
        StatusTone.Busy -> c.cardAlt
        StatusTone.Warn -> c.warnSoft
        StatusTone.Error -> c.errorSoft
        StatusTone.Off -> c.cardAlt
    }

/** A translucent role composited over a base surface, so alpha roles stay alpha roles. */
fun Modifier.softFill(
    soft: Color,
    base: Color,
    shape: Shape,
): Modifier = background(base, shape).background(soft, shape)

@Composable
fun Dot(
    color: Color,
    size: Dp = 8.dp,
) {
    Box(modifier = Modifier.size(size).background(color, CircleShape))
}

@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    val c = JsosPhoneTheme.colors
    Text(text, modifier = modifier, style = JsosPhoneTheme.typography.sectionLabel, color = c.accentInk)
}

/** The Core card: white, 18 dp radius, cyan outline (strong for primary cards, subtle otherwise). */
@Composable
fun JsosCard(
    modifier: Modifier = Modifier,
    emphasized: Boolean = true,
    padding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout
            .PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = JsosPhoneTheme.colors
    val shape = RoundedCornerShape(JsosPhoneSpacing.panelRadius)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(c.card, shape)
                .border(1.dp, if (emphasized) c.border else c.borderSubtle, shape)
                .padding(padding),
        content = content,
    )
}

@Composable
fun StatusChip(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val c = JsosPhoneTheme.colors
    val textColor = if (tone == StatusTone.Ok || tone == StatusTone.Live) c.text else tone.ink(c)
    Row(
        modifier =
            modifier
                .defaultMinSize(minHeight = 32.dp)
                .background(c.card, CircleShape)
                .border(1.dp, c.borderSubtle, CircleShape)
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Dot(tone.dot(c), 7.dp)
        Text(label, style = JsosPhoneTheme.typography.chip, color = textColor, maxLines = 1, softWrap = false)
    }
}

/** Status chips as an equal-width grid so long labels are never cut off. */
@Composable
fun StatusChipRow(
    chips: List<Pair<String, StatusTone>>,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        chips.forEach { (label, tone) -> StatusChip(label, tone, Modifier.weight(1f)) }
    }
}

/** Compact outlined action (CMD / LIVE, START WAKE, STOP LIVE); 44 dp tall. */
@Composable
fun PillButton(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit = {},
) {
    val c = JsosPhoneTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val border =
        if (destructive) {
            c.error
        } else if (selected) {
            c.accent
        } else {
            c.border
        }
    val fill =
        if (destructive) {
            c.errorSoft
        } else if (selected) {
            c.accentSoft
        } else {
            Color.Transparent
        }
    val ink = if (destructive) c.errorInk else c.accentInk
    Box(
        modifier =
            modifier
                .defaultMinSize(minHeight = 44.dp, minWidth = 64.dp)
                .softFill(fill, c.card, shape)
                .border(1.dp, border, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = JsosPhoneTheme.typography.button, color = ink)
    }
}

/** Two-way segmented control such as the glasses button mode. */
@Composable
fun RowScope.Segmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit = {},
) {
    options.forEachIndexed { index, label ->
        PillButton(label = label, selected = index == selectedIndex, onClick = { onSelect(index) })
    }
}
