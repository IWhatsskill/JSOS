package com.jsos.design.hud.render

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.R
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString

internal val ListPanel.isSettingsMenu: Boolean
    get() = settings && !question && !alert && lines.isEmpty()

internal fun ListPanel.usesRokidListStyle(view: HudView): Boolean =
    isSettingsMenu || (!question && !alert && !handoff && lines.isEmpty() &&
        (view.menuStyle == HudMenuStyles.ROKID || HudLayouts.isRokidConversation(view.layout)))

private val SettingsRowHeight = 34.dp
private val PickerRowHeight = 32.dp
private val ListRowGap = 3.dp
private const val LEGACY_PICKER_HINT = "SWIPE SELECT  TAP OK  2XTAP BACK"

@Composable
internal fun RokidListPanel(panel: ListPanel) {
    val colors = JsosHudTheme.colors
    val ink = colors.green
    val settings = panel.isSettingsMenu
    val rowHeight = if (settings) SettingsRowHeight else PickerRowHeight
    val body = JsosHudTheme.typography.body.copy(
        fontFamily = FontFamily.SansSerif,
        fontSize = if (settings) 15.sp else 14.sp,
        lineHeight = if (settings) 16.sp else 15.sp,
        letterSpacing = 0.sp,
    )
    val detail = body.copy(fontSize = 11.sp, lineHeight = 12.sp)
    Column(
        Modifier.fillMaxWidth()
            .testTag(if (settings) "hud-settings-panel" else "hud-selection-panel")
            .border(1.dp, colors.lineStrong, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(25.dp).padding(horizontal = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsGlyph(if (settings) "settings" else "list", ink)
            Text(
                panel.title, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = body.copy(fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.lineDefault))
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            val step = LocalDensity.current.run { rowHeight.roundToPx() + ListRowGap.roundToPx() }
            val gap = LocalDensity.current.run { ListRowGap.roundToPx() }
            val total = panel.rows.size.coerceAtLeast(1)
            val capacity = if (constraints.hasBoundedHeight) {
                ((constraints.maxHeight + gap) / step).coerceIn(1, total)
            } else total
            val selected = panel.rows.indexOfFirst { it.selected }.coerceAtLeast(0)
            val first = (selected - capacity / 2).coerceIn(0, (panel.rows.size - capacity).coerceAtLeast(0))
            val canScroll = capacity < panel.rows.size
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ListRowGap)) {
                    panel.rows.drop(first).take(capacity).forEach { row ->
                        RokidListRow(row, body, detail, rowHeight, settings)
                    }
                }
                if (canScroll) {
                    val trackHeight = rowHeight * capacity + ListRowGap * (capacity - 1)
                    Canvas(Modifier.height(trackHeight).width(2.dp)) {
                        val thumbHeight = size.height * capacity / panel.rows.size
                        val y = (size.height - thumbHeight) * first / (panel.rows.size - capacity)
                        drawLine(colors.lineDefault, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height),
                            strokeWidth = size.width, cap = StrokeCap.Round)
                        drawLine(ink, Offset(size.width / 2, y + size.width / 2), Offset(size.width / 2, y + thumbHeight - size.width / 2),
                            strokeWidth = size.width, cap = StrokeCap.Round)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.lineDefault))
        Text(
            if (settings || panel.hint.isBlank() || panel.hint == LEGACY_PICKER_HINT)
                uiString(R.string.hud_render_settings_hint) else panel.hint,
            Modifier.align(Alignment.CenterHorizontally),
            color = ink.copy(alpha = .7f), style = detail,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RokidListRow(
    row: ListRow,
    body: TextStyle,
    detail: TextStyle,
    rowHeight: Dp,
    settings: Boolean,
) {
    val colors = JsosHudTheme.colors
    val shape = RoundedCornerShape(5.dp)
    val selected = if (row.selected) {
        Modifier.testTag("hud-list-selected").border(1.dp, colors.green, shape)
    } else Modifier
    val ink = colors.green.copy(alpha = if (row.muted) .48f else if (row.selected) 1f else .90f)
    Row(
        Modifier.fillMaxWidth().height(rowHeight).then(selected).padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.icon.isNotBlank()) SettingsGlyph(row.icon, ink)
        Column(Modifier.weight(1f)) {
            Text(row.primary, color = ink, maxLines = if (settings) 1 else 2, overflow = TextOverflow.Ellipsis,
                style = body.copy(fontWeight = if (row.selected) FontWeight.Bold else FontWeight.Normal))
            if (settings && row.secondary.isNotBlank()) {
                Text(row.secondary, color = ink.copy(alpha = .72f), style = detail,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val trailing = row.valueLabel.ifBlank { if (settings) "" else row.secondary }
        if (trailing.isNotBlank()) {
            Text(trailing, Modifier.widthIn(max = if (settings) 125.dp else 92.dp),
                color = if (settings) ink else ink.copy(alpha = .80f), style = detail,
                maxLines = if (settings) 1 else 2, overflow = TextOverflow.Ellipsis)
        }
        if (row.opensSubmenu) {
            Icon(JsosIcons.ChevronRight, null, Modifier.size(16.dp), tint = ink)
        } else if (row.mark == "*" && row.valueLabel.isBlank()) {
            Icon(JsosIcons.Check, null, Modifier.size(16.dp), tint = ink)
        } else if (!settings && row.mark.isNotBlank()) {
            Text(row.mark.take(1), style = detail, color = ink)
        }
    }
}

@Composable
private fun SettingsGlyph(name: String, ink: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            drawPath(RokidLauncherGlyphs.path(name), ink,
                style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
