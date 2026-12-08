package com.jsos.design.hud.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.ListPanel
import com.jsos.design.hud.HudLine
import com.jsos.design.hud.HudRadius
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.R
import com.jsos.design.hud.render.LocalHudPromptScroll
import com.jsos.design.hud.screens.HudListRow
import com.jsos.design.localization.uiString

/** Outlined grouping: 1 dp 48 % frame, 6 dp radius, optional centred title with a hairline. */
@Composable
fun HudPanel(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    val shape = RoundedCornerShape(HudRadius.panel)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .border(HudLine.hairline, c.lineDefault, shape)
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        title?.let {
            Text(it, style = t.title, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            HudHairline()
        }
        content()
    }
}

/**
 * A list to choose from, drawn as JSOS 2.x draws its overlays (`HudOverlayPanel` with the
 * session, options and sub-menu rows): one full-green frame, a bold title over a full-green
 * line, rows of `>` mark label description `<`, the selected row only framed - no fill - and the
 * gesture hint at the bottom. 2.x sizes times 1.5 in canvas units.
 */
@Composable
fun HudListPanel(
    title: String,
    rows: List<HudListRow>,
    hint: String,
    /** A card's text above the rows (2.x's approval and question cards): what is asked. */
    lines: List<String> = emptyList(),
) {
    val c = JsosHudTheme.colors
    val t = JsosHudTheme.typography
    val row = t.body.copy(fontSize = 18.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
    val small = t.body.copy(fontSize = 15.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.5.dp, c.ink, RoundedCornerShape(9.dp))
                .padding(horizontal = 15.dp, vertical = 15.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = t.title.copy(fontSize = 21.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold),
            color = c.ink,
        )
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.5.dp).drawBehind { drawRect(c.ink) })
        Spacer(Modifier.height(12.dp))
        // Measure the actual space left after title and hint; the optical MID and BOTTOM
        // layouts can fit fewer rows than even a small document window.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            val textLimit = minOf(maxHeight * 0.55f, (maxHeight - ListRowHeight - 8.dp).coerceAtLeast(0.dp))
            Column {
                if (lines.isNotEmpty()) {
                    key(title, lines) {
                        HudPromptText(lines, textLimit, rows.indexOfFirst { it.selected } <= 0, small)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    // Start from physical pixels to avoid clipping the last row on rounding.
                    val spacing = with(LocalDensity.current) { ListSpacing.roundToPx() }
                    val rowHeight = with(LocalDensity.current) { ListRowHeight.roundToPx() }
                    val capacity = if (constraints.hasBoundedHeight) {
                        ((constraints.maxHeight + spacing) / (rowHeight + spacing)).coerceAtLeast(1)
                    } else rows.size.coerceAtLeast(1)
                    val selected = rows.indexOfFirst { it.selected }.coerceAtLeast(0)
                    val first = (selected - capacity / 2).coerceIn(0, (rows.size - capacity).coerceAtLeast(0))
                    Column(verticalArrangement = Arrangement.spacedBy(ListSpacing)) {
                        rows.drop(first).take(capacity).forEach { item ->
                            HudChoiceRow(item, row, small)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            hint,
            style = small.copy(fontSize = 13.5.sp, lineHeight = 13.5.sp),
            color = c.green.copy(alpha = 0.72f),
            maxLines = 1,
        )
    }
}

private val ListRowHeight = 36.dp
private val ListSpacing = 6.dp

@Composable
private fun HudChoiceRow(item: HudListRow, row: TextStyle, small: TextStyle) {
    val c = JsosHudTheme.colors
    val ink = if (item.selected) c.ink else c.green.copy(alpha = if (item.muted) 0.42f else 0.92f)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(ListRowHeight)
                .then(if (item.selected) Modifier.testTag("hud-list-selected") else Modifier)
                .border(
                    if (item.selected) 1.5.dp else 0.dp,
                    if (item.selected) c.ink else Color.Transparent,
                    RoundedCornerShape(6.dp),
                ).padding(horizontal = 10.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(if (item.selected) ">" else " ", style = row, color = c.ink)
        Text(item.mark.ifEmpty { " " }.take(1), style = row, color = c.ink)
        Text(
            item.primary,
            style = row.copy(fontWeight = if (item.selected) FontWeight.Bold else FontWeight.Normal),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (item.secondary.isEmpty()) Modifier.weight(1f) else Modifier.width(150.dp),
        )
        if (item.secondary.isNotEmpty()) {
            Text(
                item.secondary,
                style = small,
                color = c.green.copy(alpha = 0.86f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(if (item.selected) "<" else " ", style = row, color = c.ink)
    }
}

@Composable
private fun HudPromptText(lines: List<String>, limit: Dp, canRead: Boolean, style: TextStyle) {
    val color = JsosHudTheme.colors.green.copy(alpha = 0.92f)
    HudPromptViewport(Modifier.heightIn(max = limit), canRead) {
        for (line in lines) Text(line, color = color, style = style)
    }
}

@Composable
internal fun HudQuestionPanel(panel: ListPanel) {
    val colors = JsosHudTheme.colors
    val type = JsosHudTheme.typography
    val detail = type.body.copy(fontSize = type.body.fontSize * 1.25f, lineHeight = type.body.lineHeight * 1.25f)
    val caption = type.label
    val focused = panel.rows.indexOfFirst { it.selected }.coerceAtLeast(0)
    val answer = panel.rows.getOrNull(focused)
    val marked = panel.rows.count { it.mark == "*" }
    val question = panel.lines.firstOrNull().orEmpty()

    Column(
        Modifier.fillMaxWidth().border(1.5.dp, colors.ink, RoundedCornerShape(9.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(panel.title, style = type.title, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (answer != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiString(R.string.hud_render_answer_index, focused + 1, panel.rows.size), style = caption, color = colors.inkSecondary)
                val status = when {
                    answer.mark == "*" -> uiString(R.string.hud_render_selection_chosen)
                    marked > 0 -> uiString(R.string.hud_render_selection_count, marked)
                    else -> uiString(R.string.hud_render_selection_none)
                }
                Text(status, style = caption, color = if (answer.mark == "*") colors.ink else colors.inkSecondary)
            }
        }
        HudHairline()
        key(panel.title, question, focused) {
            HudPromptViewport(Modifier.weight(1f, fill = false), canRead = true) {
                if (question.isNotBlank()) {
                    // The complete question stays at the first answer. A later choice opens on its own wording.
                    Text(
                        question, style = detail, color = colors.inkPrimary,
                        maxLines = if (focused == 0) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (answer != null) {
                    Text(answer.primary, style = detail.copy(fontWeight = FontWeight.Bold), color = colors.ink)
                    if (answer.secondary.isNotBlank()) Text(answer.secondary, style = detail, color = colors.inkPrimary)
                }
                panel.lines.drop(1).forEach { Text(it, style = caption, color = colors.inkSecondary) }
            }
        }
        if (panel.hint.isNotBlank()) Text(panel.hint, style = caption, color = colors.inkPrimary)
    }
}

@Composable
private fun HudPromptViewport(modifier: Modifier, canRead: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val owner = LocalHudPromptScroll.current
    val scroll = rememberScrollState()
    DisposableEffect(owner, scroll, canRead) {
        val read: (Boolean) -> Boolean = { forward ->
            val fits = scroll.maxValue == 0 || scroll.maxValue == Int.MAX_VALUE
            if (fits || scroll.viewportSize <= 0) false
            else {
                // A little overlap keeps the next paragraph legible during repeated ring swipes.
                val distance = scroll.viewportSize * .8f * (if (forward) 1 else -1)
                scroll.dispatchRawDelta(distance) != 0f
            }
        }
        if (canRead) owner?.reader = read
        onDispose { owner?.let { if (it.reader === read) it.reader = null } }
    }
    Column(
        modifier.fillMaxWidth().verticalScroll(scroll).testTag("hud-prompt-text"),
        verticalArrangement = Arrangement.spacedBy(4.5.dp),
        content = content,
    )
}
