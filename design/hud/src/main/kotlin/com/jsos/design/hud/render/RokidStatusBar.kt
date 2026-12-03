package com.jsos.design.hud.render

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.hud.document.HudChatHeader
import com.jsos.core.hud.document.HudNavigation
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ViewPosition
import com.jsos.design.hud.JsosHudTheme
import java.time.Clock
import java.util.Date
import kotlinx.coroutines.delay

internal val LocalRokidClock = staticCompositionLocalOf<Clock> { Clock.systemUTC() }

enum class HudBatteryMark(val description: String) {
    NONE("Brillenakku"), CHARGING("Brillenakku lädt"), FULL_PLUGGED("Brillenakku voll · angeschlossen"),
}

/** Fixed row shared by the chat and the launcher. Every number comes from a device or forecast. */
@Composable
internal fun RokidStatusBar(
    view: HudView,
    modifier: Modifier = Modifier,
    center: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val clock = LocalRokidClock.current
    val now by produceState(clock.millis(), clock) {
        while (true) {
            value = clock.millis()
            delay(60_000L - Math.floorMod(value, 60_000L))
        }
    }
    val time = remember(context, now) { DateFormat.getTimeFormat(context).format(Date(now)) }
    val observed = view.weather?.cachedObservedAt
    val age = observed?.let { (now / 1000L - it).coerceAtLeast(0L) }
    val weather = view.weather?.takeIf { age == null || age <= 3600L }
    val battery = LocalHudBattery.current?.takeIf { it in 0..100 }
    val ink = JsosHudTheme.colors.green
    val style = JsosHudTheme.typography.meta.copy(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 17.sp,
    )
    Row(modifier.fillMaxWidth().height(HudStatusHeight).testTag("rokid-card-footer"),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).height(HudStatusHeight), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(time, Modifier.testTag("hud-clock"), style = style, color = ink, maxLines = 1)
            if (weather != null) {
                val (symbol, description) = when (weather.weatherCode) {
                    0 -> if (weather.isDay) "☀" to "Klar" else "☾" to "Klar"
                    1, 2, 3 -> "☁" to "Bewölkt"
                    45, 48 -> "≋" to "Nebel"
                    71, 73, 75, 77, 85, 86 -> "❄" to "Schnee"
                    95, 96, 99 -> "ϟ" to "Gewitter"
                    in 51..67, in 80..82 -> "☂" to "Niederschlag"
                    else -> "" to "Wetter"
                }
                val ageLabel = age?.let { " · vor ${it / 60} Min." }.orEmpty()
                Text((if (symbol.isEmpty()) "" else "$symbol\uFE0E ") + "${weather.temperatureC}°" + ageLabel,
                    Modifier.testTag("hud-weather").semantics { contentDescription = "$description, ${weather.temperatureC} Grad$ageLabel" },
                    style = style, fontFamily = FontFamily.SansSerif, color = ink, maxLines = 1)
            } else if (view.weatherEnabled) {
                Text("–", Modifier.testTag("hud-weather").semantics { contentDescription = "Standortwetter ausstehend" },
                    style = style, color = ink, maxLines = 1)
            }
        }
        center()
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically) {
            view.measurement?.let { reading ->
                val stamp = reading.observedAtMs?.let { measured ->
                    val date = Date(measured)
                    if (android.text.format.DateUtils.isToday(measured)) DateFormat.getTimeFormat(context).format(date)
                    else DateFormat.getDateFormat(context).format(date)
                }
                val shortLabel = reading.label.substringBefore(" · ")
                val numeric = if (reading.value == "–" || reading.value == "—" || shortLabel == "SpO₂") "$shortLabel ${reading.value}" else reading.value
                val label = listOfNotNull(numeric, stamp).joinToString(" · ")
                Text(label, Modifier.weight(1f, fill = false).testTag("hud-measurement").semantics {
                    contentDescription = listOfNotNull(reading.label, reading.value, reading.detail, stamp).joinToString(", ")
                }, style = style.copy(fontSize = 12.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val mark = LocalHudBatteryMark.current
            if (battery != null || mark != HudBatteryMark.NONE) Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                HudBatteryIcon(battery, mark, Modifier.size(24.dp, 13.dp))
                if (battery != null) Text("$battery%", style = style, color = ink, maxLines = 1)
            }
        }
    }
}

/** Invert the power glyph within the filled part so it remains legible on a monochrome display. */
@Composable
internal fun HudBatteryIcon(
    percent: Int?,
    mark: HudBatteryMark,
    modifier: Modifier = Modifier.size(21.dp, 11.dp),
) {
    val ink = JsosHudTheme.colors.green
    Canvas(modifier.testTag("hud-battery-icon").semantics {
        contentDescription = mark.description
    }) {
        val stroke = size.height / 11f
        val caseWidth = size.width - 3 * stroke
        drawRect(ink, Offset(stroke / 2, stroke / 2),
            Size(caseWidth - stroke, size.height - stroke), style = Stroke(stroke))
        drawRect(ink, Offset(caseWidth, size.height * .3f), Size(2 * stroke, size.height * .4f))
        val fill = (caseWidth - 4 * stroke).coerceAtLeast(0f) * (percent ?: 0) / 100f
        val top = 2 * stroke
        if (fill > 0) drawRect(ink, Offset(2 * stroke, top), Size(fill, (size.height - 4 * stroke).coerceAtLeast(0f)))
        if (mark != HudBatteryMark.NONE) {
            val x = caseWidth / 2
            val y = size.height / 2
            val glyph = Path().apply {
                if (mark == HudBatteryMark.CHARGING) {
                    moveTo(x + 2.8f * stroke, y - 4f * stroke)
                    lineTo(x - 3.5f * stroke, y + .8f * stroke)
                    lineTo(x - .5f * stroke, y + .8f * stroke)
                    lineTo(x - 2.2f * stroke, y + 4f * stroke)
                    lineTo(x + 3.5f * stroke, y - .8f * stroke)
                    lineTo(x + .5f * stroke, y - .8f * stroke)
                } else {
                    // Two contacts above the housing and a cable below.
                    moveTo(x - 3.2f * stroke, y - 1.4f * stroke)
                    lineTo(x - 2.6f * stroke, y - 1.4f * stroke)
                    lineTo(x - 2.6f * stroke, y - 4f * stroke)
                    lineTo(x - 1.2f * stroke, y - 4f * stroke)
                    lineTo(x - 1.2f * stroke, y - 1.4f * stroke)
                    lineTo(x + 1.2f * stroke, y - 1.4f * stroke)
                    lineTo(x + 1.2f * stroke, y - 4f * stroke)
                    lineTo(x + 2.6f * stroke, y - 4f * stroke)
                    lineTo(x + 2.6f * stroke, y - 1.4f * stroke)
                    lineTo(x + 3.2f * stroke, y - 1.4f * stroke)
                    lineTo(x + 3.2f * stroke, y + .4f * stroke)
                    lineTo(x + 1f * stroke, y + 2.5f * stroke)
                    lineTo(x + 1f * stroke, y + 4f * stroke)
                    lineTo(x - 1f * stroke, y + 4f * stroke)
                    lineTo(x - 1f * stroke, y + 2.5f * stroke)
                    lineTo(x - 3.2f * stroke, y + .4f * stroke)
                }
                close()
            }
            drawPath(glyph, ink)
            if (fill > 0) clipRect(2 * stroke, top, 2 * stroke + fill, size.height - top) {
                drawPath(glyph, Color.Black)
            }
        }
    }
}

internal val HudChatGap = 12.dp
internal val HudStatusHeight = 24.dp

internal fun hudStatusLift(position: ViewPosition): Dp = when (position) {
    ViewPosition.FULL -> 130.dp
    ViewPosition.MID -> 66.dp
    ViewPosition.BOTTOM -> 106.dp
}

/** Both sides keep their footprint even when a route ends or a notification expires. */
@Composable
internal fun HudHeader(
    navigation: HudNavigation?,
    appNotice: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    chat: HudChatHeader? = null,
) {
    Row(modifier.fillMaxWidth().height(40.dp).clipToBounds(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(3f).clipToBounds(), contentAlignment = Alignment.CenterStart) {
            if (appNotice != null) appNotice() else if (chat != null) RokidChatHeader(chat)
        }
        Box(Modifier.weight(2f), contentAlignment = Alignment.CenterEnd) {
            if (navigation != null) NavigationGuidance(navigation)
        }
    }
}

@Composable
private fun NavigationGuidance(navigation: HudNavigation) {
    val ink = JsosHudTheme.colors.green
    val body = JsosHudTheme.typography.body.copy(fontFamily = FontFamily.SansSerif)
    val primary = navigation.maneuver.takeIf { it in arrowLabels }
    val next = navigation.nextManeuver.takeIf { primary != null && it in arrowLabels }
    val distance = navigation.distance.takeIf { primary != null && it.isNotBlank() }
    val label = when {
        distance != null -> distance
        next != null -> navigation.primaryInstruction.orEmpty().ifBlank { arrowLabels.getValue(navigation.maneuver) }
        else -> navigation.instruction.ifBlank { navigation.distance }
    }
    Row(
        Modifier.testTag("hud-navigation").semantics { contentDescription = navigation.instruction },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (primary != null) ManeuverArrow(primary, 36.dp, ink, 3.2f)
        if (label.isNotBlank() || next != null) {
            Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.End) {
                if (label.isNotBlank()) {
                    val style = if (distance != null) {
                        body.copy(fontSize = 21.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        body.copy(fontSize = 15.sp, lineHeight = 18.sp)
                    }
                    Text(label, style = style, color = ink, maxLines = if (next == null && distance == null) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (next != null) {
                    val muted = ink.copy(alpha = .8f)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("danach", style = body.copy(fontSize = 12.sp, lineHeight = 14.sp), color = muted, maxLines = 1)
                        ManeuverArrow(next, 16.dp, muted, 2.5f)
                    }
                }
            }
        }
    }
}

private val arrowLabels = mapOf("left" to "Links", "right" to "Rechts", "straight" to "Geradeaus", "uturn" to "Wenden")

@Composable
private fun ManeuverArrow(direction: String, diameter: Dp, ink: Color, strokeWidth: Float) {
    Canvas(Modifier.size(diameter).testTag("hud-arrow-$direction")) {
        val arrow = Path().apply {
            when (direction) {
                "straight" -> {
                    moveTo(12f, 21f); lineTo(12f, 3f)
                    moveTo(6f, 9f); lineTo(12f, 3f); lineTo(18f, 9f)
                }
                "uturn" -> {
                    moveTo(18f, 21f); lineTo(18f, 10f); cubicTo(18f, 1f, 6f, 1f, 6f, 10f); lineTo(6f, 17f)
                    moveTo(2f, 13f); lineTo(6f, 17f); lineTo(10f, 13f)
                }
                else -> {
                    val left = direction == "left"
                    val stem = if (left) 18f else 6f
                    val tip = if (left) 3f else 21f
                    val wing = if (left) 9f else 15f
                    moveTo(stem, 21f); lineTo(stem, 13f); cubicTo(stem, 9f, stem, 8f, 12f, 8f); lineTo(tip, 8f)
                    moveTo(wing, 2f); lineTo(tip, 8f); lineTo(wing, 14f)
                }
            }
        }
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            drawPath(arrow, ink, style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun RokidGestureHints(
    pinHint: String?,
    modifier: Modifier,
    size: ChatPanelSize,
    mode: ChatHeightMode,
) {
    val style = JsosHudTheme.typography.body.copy(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 15.sp)
    val ink = JsosHudTheme.colors.green
    val muted = ink.copy(alpha = .62f)
    val title = style.copy(fontWeight = FontWeight.SemiBold)
    when (mode) {
        ChatHeightMode.CHAT -> Unit
        ChatHeightMode.FOCUSED -> Column(modifier.fillMaxWidth().testTag("rokid-gesture-hints")) {
            Box(Modifier.fillMaxWidth()) {
                Text("Blättern", Modifier.align(Alignment.CenterStart), style = style, color = muted)
                Text("Chathöhe", Modifier.align(Alignment.Center), style = title, color = ink)
                pinHint?.let { Text(it, Modifier.align(Alignment.CenterEnd), style = style, color = muted) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Tippen zum Verstellen", style = style, color = ink)
                Text("Weiter: Apps", style = style, color = muted)
            }
        }
        ChatHeightMode.EDITING -> Column(modifier.fillMaxWidth().testTag("rokid-gesture-hints")) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Chathöhe · ${size.label}", style = title, color = ink)
                Text("Tippen zum Speichern", style = style, color = ink)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Vor: größer · Zurück: kleiner", style = style, color = muted)
                Text("Doppeltipp: Abbrechen", style = style, color = muted)
            }
        }
    }
}
