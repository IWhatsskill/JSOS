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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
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
import com.jsos.design.hud.R
import com.jsos.design.localization.uiString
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
                    0 -> if (weather.isDay) "☀" to uiString(R.string.hud_render_weather_clear) else "☾" to uiString(R.string.hud_render_weather_clear)
                    1, 2, 3 -> "☁" to uiString(R.string.hud_render_weather_cloudy)
                    45, 48 -> "≋" to uiString(R.string.hud_render_weather_fog)
                    71, 73, 75, 77, 85, 86 -> "❄" to uiString(R.string.hud_render_weather_snow)
                    95, 96, 99 -> "ϟ" to uiString(R.string.hud_render_weather_thunder)
                    in 51..67, in 80..82 -> "☂" to uiString(R.string.hud_render_weather_precip)
                    else -> "" to uiString(R.string.hud_render_weather)
                }
                val ageLabel = age?.let { " · " + uiString(R.string.hud_render_weather_age, it / 60L) }.orEmpty()
                val accessibleWeather = uiString(R.string.hud_render_degrees, description, weather.temperatureC) + ageLabel
                Text((if (symbol.isEmpty()) "" else "$symbol\uFE0E ") + "${weather.temperatureC}°",
                    Modifier.testTag("hud-weather").semantics { contentDescription = accessibleWeather },
                    style = style, fontFamily = FontFamily.SansSerif, color = ink, maxLines = 1)
            } else if (view.weatherEnabled) {
                val weatherPending = uiString(R.string.hud_render_weather_pending)
                Text("–", Modifier.testTag("hud-weather").semantics { contentDescription = weatherPending },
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
                Text(numeric, Modifier.weight(1f, fill = false).testTag("hud-measurement").semantics {
                    contentDescription = listOfNotNull(reading.label, reading.value, reading.detail, stamp).joinToString(", ")
                }, style = style.copy(fontSize = 12.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (LocalHudQuiet.current) {
            Text("☾\uFE0E", Modifier.testTag("hud-quiet"), style = style.copy(fontSize = 17.sp), color = ink, maxLines = 1)
        }
        val mark = LocalHudBatteryMark.current
            if (battery != null || mark != HudBatteryMark.NONE) {
                Row(
                    Modifier.width(53.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HudBatteryIcon(battery, mark)
                    Box(Modifier.width(27.dp).testTag("hud-battery-level"), contentAlignment = Alignment.CenterStart) {
                        if (battery != null) Text(battery.toString(), style = style, color = ink, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Invert the power glyph within the filled part so it remains legible on a monochrome display. */
@Composable
internal fun HudBatteryIcon(percent: Int?, mark: HudBatteryMark) {
    val ink = JsosHudTheme.colors.green
    val batteryDescription = uiString(
        when (mark) {
            HudBatteryMark.NONE -> R.string.hud_render_battery
            HudBatteryMark.CHARGING -> R.string.hud_render_battery_charging
            HudBatteryMark.FULL_PLUGGED -> R.string.hud_render_battery_full
        },
    )
    Canvas(Modifier.size(10.dp, 16.dp).testTag("hud-battery-icon").semantics {
        contentDescription = batteryDescription
    }) {
        scale(size.width / 11f, size.height / 18f, Offset.Zero) {
            drawRoundRect(ink, Offset(3.75f, .4f), Size(3.5f, 2.4f), CornerRadius(.65f))
            drawRoundRect(
                ink, Offset(.65f, 2.8f), Size(9.7f, 14.55f), CornerRadius(1.7f),
                style = Stroke(1.05f),
            )
            val innerLeft = 2.25f
            val innerRight = 8.75f
            val innerBottom = 15.85f
            val fill = 11.4f * (percent ?: 0).coerceIn(0, 100) / 100f
            val fillTop = innerBottom - fill
            if (fill > 0) {
                drawRoundRect(
                    ink, Offset(innerLeft, fillTop), Size(innerRight - innerLeft, fill),
                    CornerRadius(minOf(.65f, fill / 2f)),
                )
            }
            if (mark != HudBatteryMark.NONE) {
                val glyph = Path().apply {
                    if (mark == HudBatteryMark.CHARGING) {
                        moveTo(6.6f, 4.7f)
                        lineTo(2.95f, 10.3f)
                        lineTo(5.3f, 10.3f)
                        lineTo(4.5f, 15.1f)
                        lineTo(8.15f, 8.85f)
                        lineTo(5.95f, 8.85f)
                    } else {
                        moveTo(3f, 8.3f)
                        lineTo(3f, 5.85f)
                        lineTo(4.25f, 5.85f)
                        lineTo(4.25f, 8.3f)
                        lineTo(6.75f, 8.3f)
                        lineTo(6.75f, 5.85f)
                        lineTo(8f, 5.85f)
                        lineTo(8f, 10.25f)
                        lineTo(6.2f, 12.1f)
                        lineTo(6.2f, 14.35f)
                        lineTo(4.8f, 14.35f)
                        lineTo(4.8f, 12.1f)
                        lineTo(3f, 10.25f)
                    }
                    close()
                }
                drawPath(glyph, ink)
                if (fill > 0) clipRect(innerLeft, fillTop, innerRight, innerBottom) {
                    drawPath(glyph, Color.Black)
                }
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
    routeActive: Boolean = false,
) {
    Row(modifier.fillMaxWidth().height(40.dp).clipToBounds(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(3f).clipToBounds(), contentAlignment = Alignment.CenterStart) {
            if (appNotice != null) appNotice() else if (chat != null) RokidChatHeader(chat)
        }
        Box(Modifier.weight(2f), contentAlignment = Alignment.CenterEnd) {
            if (navigation != null) {
                NavigationGuidance(navigation)
            } else if (routeActive) {
                Text(
                    uiString(R.string.hud_render_route_active),
                    modifier = Modifier.testTag("hud-navigation"),
                    color = JsosHudTheme.colors.green, style = JsosHudTheme.typography.meta,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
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
                    val muted = JsosHudTheme.colors.inkPrimary
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(uiString(R.string.hud_render_next_turn), style = body.copy(fontSize = 12.sp, lineHeight = 14.sp), color = muted, maxLines = 1)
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
    val muted = JsosHudTheme.colors.inkPrimary
    val title = style.copy(fontWeight = FontWeight.SemiBold)
    when (mode) {
        ChatHeightMode.CHAT -> Unit
        ChatHeightMode.FOCUSED -> Column(modifier.fillMaxWidth().testTag("rokid-gesture-hints")) {
            Box(Modifier.fillMaxWidth()) {
                Text(uiString(R.string.hud_render_scroll), Modifier.align(Alignment.CenterStart), style = style, color = muted)
                Text(uiString(R.string.hud_render_chat_height), Modifier.align(Alignment.Center), style = title, color = ink)
                pinHint?.let { Text(it, Modifier.align(Alignment.CenterEnd), style = style, color = muted) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiString(R.string.hud_render_tap_adjust), style = style, color = muted)
                Text(uiString(R.string.hud_render_next_apps), style = style, color = muted)
            }
        }
        ChatHeightMode.EDITING -> Column(modifier.fillMaxWidth().testTag("rokid-gesture-hints")) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val sizeLabel = uiString(
                    when (size) {
                        ChatPanelSize.SMALL -> R.string.hud_render_height_small
                        ChatPanelSize.STANDARD -> R.string.hud_render_height_standard
                        ChatPanelSize.LARGE -> R.string.hud_render_height_large
                    },
                )
                Text(uiString(R.string.hud_render_height_selected, sizeLabel), style = title, color = ink)
                Text(uiString(R.string.hud_render_tap_save), style = style, color = muted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiString(R.string.hud_render_adjust_height), style = style, color = muted)
                Text(uiString(R.string.hud_render_double_tap_cancel), style = style, color = muted)
            }
        }
    }
}
