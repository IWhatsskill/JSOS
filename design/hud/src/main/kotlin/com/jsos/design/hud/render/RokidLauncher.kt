package com.jsos.design.hud.render

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.MenuBar
import com.jsos.design.hud.JsosHudTheme
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The unwrapped target keeps animation moving across the seam between the last and first app. */
internal fun nextRailSlot(previous: Int, index: Int, count: Int): Int {
    if (count < 2) return 0
    val current = Math.floorMod(previous, count)
    var delta = index - current
    if (delta > count / 2) delta -= count
    if (delta < -count / 2) delta += count
    return previous + delta
}

@Composable
internal fun RokidLauncher(menu: MenuBar, view: HudView, appNotice: (@Composable () -> Unit)? = null) {
    val home = menu.selected !in menu.items.indices
    val statusLift = hudStatusLift(view.position)
    Box(Modifier.fillMaxSize().testTag(if (home) "rokid-home" else "rokid-apps")) {
        if (!home) {
            Layout(
                content = { FloatingRail(menu, compact = false, jarvis = view.segmentedLauncher) },
                modifier = Modifier.fillMaxSize(),
            ) { children, viewport ->
                val rail = children.single().measure(viewport.copy(minHeight = 0))
                val centerTop = (viewport.maxHeight - rail.height) / 2
                val statusTop = viewport.maxHeight - (statusLift + HudStatusHeight).roundToPx()
                val maxRailTop = statusTop - HudChatGap.roundToPx() - rail.height
                layout(viewport.maxWidth, viewport.maxHeight) {
                    rail.placeRelative(0, minOf(centerTop, maxRailTop).coerceAtLeast(0))
                }
            }
        }
        HudHeader(view.navigation, appNotice, Modifier.align(Alignment.TopCenter))
        RokidStatusBar(view, Modifier.align(Alignment.BottomCenter).offset(y = -statusLift)) {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                AreaGlyph("home", "Home", active = home)
                AreaGlyph("apps", "Apps", active = !home)
            }
        }
    }
}

/** Main launcher wraps; an in-app strip shows the real ends and retains the app's own controls. */
@Composable
internal fun FloatingRail(menu: MenuBar, compact: Boolean, modifier: Modifier = Modifier, jarvis: Boolean = false) {
    val items = menu.items
    if (items.isEmpty()) return
    val index = menu.selected.coerceIn(items.indices)
    val motion = remember(items, compact) { Animatable(index.toFloat()) }
    val logical = remember(items, compact) { intArrayOf(index) }
    val entrance = remember(compact) { Animatable(if (compact) 1f else 0f) }
    LaunchedEffect(entrance) { if (!compact) entrance.animateTo(1f, tween(180, easing = FastOutSlowInEasing)) }
    LaunchedEffect(items, index, compact) {
        logical[0] = if (compact) index else nextRailSlot(logical[0], index, items.size)
        motion.animateTo(logical[0].toFloat(), tween(148, easing = FastOutSlowInEasing))
    }
    val colors = JsosHudTheme.colors
    val selectedName = items[index].label
    Column(
        modifier.fillMaxWidth().clipToBounds().graphicsLayer {
            translationX = (1f - entrance.value) * 70.dp.toPx()
            alpha = entrance.value
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 8.dp),
    ) {
        val iconHeight = when {
            compact -> 31.dp
            jarvis -> 72.dp
            else -> 64.dp
        }
        Canvas(Modifier.fillMaxWidth().height(iconHeight).testTag("rokid-icons")) {
            val current = motion.value
            val pitch = size.width / when {
                jarvis -> 3.45f
                compact -> 5.4f
                else -> 5.65f
            }
            val extent = 2.65f
            for (slot in ceil(current - extent).toInt()..floor(current + extent).toInt()) {
                if (compact && slot !in items.indices) continue
                val distance = abs(slot - current)
                // A short set shows each real item exactly once, including at the circular seam.
                if (!compact && items.size < 6 &&
                    (slot < current.roundToInt() - items.size / 2 || slot >= current.roundToInt() + (items.size + 1) / 2)
                ) continue
                val item = items[Math.floorMod(slot, items.size)]
                val focus = 1f - distance.coerceAtMost(1f)
                val diameter = when {
                    jarvis && compact -> 14.5f + 4.5f * focus
                    jarvis -> 29f + 12f * focus
                    compact -> 19f + 6f * focus
                    else -> 33f + 13f * focus
                }.dp.toPx()
                val luminance = railIconLuminance(distance, compact, jarvis)
                val iconY = center.y - if (jarvis) 1.dp.toPx() else 0f
                val origin = Offset(center.x + (slot - current) * pitch, iconY)
                glyph(item.icon, origin, diameter, colors.green.copy(alpha = luminance))
            }
            if (jarvis) selectionArc(compact, colors.green)
        }
        Text(
            selectedName, Modifier.testTag("rokid-selected"),
            style = JsosHudTheme.typography.body.copy(
                fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
                fontSize = if (compact) 13.sp else 20.sp, lineHeight = if (compact) 16.sp else 24.sp,
            ),
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.ink,
        )
    }
}

/** The footer uses brighter neighbors while preserving smooth changes during a swipe. */
internal fun railIconLuminance(distance: Float, compact: Boolean, jarvis: Boolean): Float {
    if (!compact) {
        val falloff = if (jarvis) .42f else .29f
        return (1f - falloff * distance).coerceIn(.24f, 1f)
    }
    return when {
        distance <= 1f -> 1f - .30f * distance
        distance <= 2f -> .70f - .25f * (distance - 1f)
        else -> .45f
    }
}

/** A stationary mark identifies the focus as the glyphs glide past it. */
private fun DrawScope.selectionArc(compact: Boolean, ink: Color) {
    val radiusX = (if (compact) 14.dp else 28.dp).toPx()
    val radiusY = (if (compact) 7.dp else 16.dp).toPx()
    val bottom = size.height - (if (compact) 3.dp else 11.dp).toPx()
    drawArc(ink.copy(alpha = .8f), startAngle = 57f, sweepAngle = 66f, useCenter = false,
        topLeft = Offset(center.x - radiusX, bottom - 2 * radiusY),
        size = Size(2 * radiusX, 2 * radiusY),
        style = Stroke(width = (if (compact) 1.dp else 1.5.dp).toPx(), cap = StrokeCap.Round))
}

@Composable
private fun AreaGlyph(icon: String, description: String, active: Boolean) {
    val ink = JsosHudTheme.colors.green
    val marker = if (active) Modifier.border(1.5.dp, ink, CircleShape) else Modifier
    Canvas(Modifier.size(HudStatusHeight).then(marker).semantics { contentDescription = description }) {
        glyph(icon, center, size.minDimension * .72f, ink)
    }
}

private fun DrawScope.glyph(name: String, at: Offset, diameter: Float, color: Color) {
    val factor = diameter / 24f
    withTransform({
        translate(at.x - diameter / 2, at.y - diameter / 2)
        scale(factor, factor, Offset.Zero)
    }) {
        drawPath(RokidLauncherGlyphs.path(name), color, style = Stroke(width = 1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
