package com.jsos.design.phone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

/** Stable ids are stored on the phone; the HUD and Watch use their own palettes. */
enum class PhoneColorWorld(
    val id: String,
    val label: String,
) {
    Aurora("aurora", "Polarlicht"),
    Apricot("apricot", "Aprikose"),
    Cobalt("cobalt", "Kobalt"),
    Absolutely("absolutely", "Absolutely"),
    ;

    companion object {
        val defaultWorld: PhoneColorWorld get() = Absolutely

        fun fromId(id: String?): PhoneColorWorld = entries.firstOrNull { it.id == id } ?: defaultWorld
    }
}

internal val LocalPhoneWorld = staticCompositionLocalOf { PhoneColorWorld.defaultWorld }
internal val LocalSelectPhoneWorld = staticCompositionLocalOf<((PhoneColorWorld) -> Unit)?> { null }

val PhoneColorWorld.colors: JsosPhoneColors
    get() =
        when (this) {
            PhoneColorWorld.Aurora -> AuroraColors
            PhoneColorWorld.Apricot -> ApricotColors
            PhoneColorWorld.Cobalt -> CobaltColors
            PhoneColorWorld.Absolutely -> AbsolutelyColors
        }

private val AuroraColors =
    JsosPhoneLightColors.copy(
        screenTop = Color(0xFF17182F),
        screenMid = Color(0xFF11142E),
        screenBottom = Color(0xFF182248),
        card = Color(0xFF1B2449),
        cardAlt = Color(0xFF263760),
        cardDark = Color(0xFF111632),
        text = Color(0xFFF4F6FF),
        mutedStrong = Color(0xFFD8E1F2),
        muted = Color(0xFFC0D0E7),
        disabled = Color(0xFFA8B5D0),
        accent = Color(0xFF7AF4E5),
        onAccent = Color(0xFF0B2432),
        accentInk = Color(0xFF7AF4E5),
        accentSoft = Color(0xFF263C59),
        border = Color(0xFF6176A5),
        borderSubtle = Color(0xFF435684),
        ok = Color(0xFF87EFAD),
        okInk = Color(0xFFA6F3C1),
        okSoft = Color(0xFF21413F),
        caution = Color(0xFFFFDB7F),
        cautionInk = Color(0xFFFFE6A3),
        warn = Color(0xFFFFB67B),
        warnInk = Color(0xFFFFC598),
        warnSoft = Color(0xFF483441),
        error = Color(0xFFFF8FA3),
        errorInk = Color(0xFFFFB1BF),
        errorSoft = Color(0xFF47283C),
        scrim = Color(0xB4050A1D),
    )

private val ApricotColors =
    JsosPhoneLightColors.copy(
        screenTop = Color(0xFFFFF1DD),
        screenMid = Color(0xFFFFF4E8),
        screenBottom = Color(0xFFFDE7DF),
        card = Color(0xFFFFF8EE),
        cardAlt = Color(0xFFFFECD9),
        cardDark = Color(0xFFF5D6CD),
        text = Color(0xFF341C35),
        mutedStrong = Color(0xFF4F3045),
        muted = Color(0xFF664456),
        disabled = Color(0xFF775568),
        accent = Color(0xFF713656),
        onAccent = Color(0xFFFFF8ED),
        accentInk = Color(0xFF713656),
        accentSoft = Color(0xFFF4DCE4),
        border = Color(0xFF9C7586),
        borderSubtle = Color(0xFFC8A5AD),
        ok = Color(0xFF126641),
        okInk = Color(0xFF126641),
        okSoft = Color(0xFFD8EFDB),
        caution = Color(0xFF855D04),
        cautionInk = Color(0xFF745000),
        warn = Color(0xFF965516),
        warnInk = Color(0xFF814314),
        warnSoft = Color(0xFFFFE2C2),
        error = Color(0xFFA33C49),
        errorInk = Color(0xFF882E3F),
        errorSoft = Color(0xFFFFDCE0),
        scrim = Color(0x84432139),
    )

private val CobaltColors =
    AuroraColors.copy(
        screenTop = Color(0xFF1D2C75),
        screenMid = Color(0xFF142362),
        screenBottom = Color(0xFF121D4E),
        card = Color(0xFF202F77),
        cardAlt = Color(0xFF2B4096),
        cardDark = Color(0xFF172461),
        text = Color(0xFFFFFEF4),
        mutedStrong = Color(0xFFE1E7FF),
        muted = Color(0xFFCBD8FF),
        disabled = Color(0xFFAFBDE7),
        accent = Color(0xFFE6FA78),
        onAccent = Color(0xFF161E47),
        accentInk = Color(0xFFE6FA78),
        accentSoft = Color(0xFF334588),
        border = Color(0xFF7288D7),
        borderSubtle = Color(0xFF5265A9),
        ok = Color(0xFF92F2AF),
    )

// Warm charcoal with terracotta controls and lighter ink for small labels.
private val AbsolutelyColors =
    JsosPhoneLightColors.copy(
        screenTop = Color(0xFF30302E),
        screenMid = Color(0xFF30302E),
        screenBottom = Color(0xFF30302E),
        card = Color(0xFF272725),
        cardAlt = Color(0xFF3D3C39),
        cardDark = Color(0xFF232321),
        text = Color(0xFFF5F2ED),
        mutedStrong = Color(0xFFDFDAD1),
        muted = Color(0xFFC6C1B8),
        disabled = Color(0xFFA19C94),
        accent = Color(0xFFD97757),
        onAccent = Color(0xFF211B18),
        accentInk = Color(0xFFF4A486),
        accentSoft = Color(0xFF52382F),
        border = Color(0xFF66625C),
        borderSubtle = Color(0xFF494743),
        ok = Color(0xFF22C55E),
        okInk = Color(0xFF54D881),
        okSoft = Color(0xFF213326),
        caution = Color(0xFFF59E0B),
        cautionInk = Color(0xFFF5B54E),
        warn = Color(0xFFF59E0B),
        warnInk = Color(0xFFF5B54E),
        warnSoft = Color(0xFF392F22),
        error = Color(0xFFF87171),
        errorInk = Color(0xFFFF9992),
        errorSoft = Color(0xFF3A2725),
        scrim = Color(0xAD191815),
    )

/** Brushes and path geometry are cached by size; scrolling the content leaves the scene fixed. */
@Composable
fun Modifier.phoneScene(): Modifier {
    val world = JsosPhoneTheme.world
    val c = JsosPhoneTheme.colors
    return drawWithCache {
        val w = size.width
        val h = size.height
        val flare =
            when (world) {
                PhoneColorWorld.Aurora -> Color(0x64088E99)
                PhoneColorWorld.Apricot -> Color(0x9CFFB56D)
                PhoneColorWorld.Cobalt -> Color(0xA8304ACC)
                PhoneColorWorld.Absolutely -> return@drawWithCache onDrawBehind { drawRect(c.screenTop) }
            }
        val ground = Brush.linearGradient(listOf(c.screenTop, c.screenMid, c.screenBottom), Offset.Zero, Offset(w, h))
        val light = Brush.radialGradient(listOf(flare, Color.Transparent), Offset(w, 0f), w.coerceAtLeast(1f))
        val side =
            Brush.radialGradient(
                listOf(
                    if (world ==
                        PhoneColorWorld.Apricot
                    ) {
                        Color(0x68FFB6A5)
                    } else {
                        Color(0x66673AB0)
                    },
                    Color.Transparent,
                ),
                Offset(-0.15f * w, h * if (world == PhoneColorWorld.Apricot) 0.58f else 0.14f),
                w.coerceAtLeast(1f),
            )
        val band =
            Path().apply {
                moveTo(0f, h * 0.78f)
                lineTo(w, h * 0.45f)
                lineTo(w, h * 0.54f)
                lineTo(0f, h * 0.87f)
                close()
            }
        onDrawBehind {
            drawRect(ground)
            drawRect(light)
            if (world == PhoneColorWorld.Cobalt) drawPath(band, Color(0x283B56DD)) else drawRect(side)
        }
    }
}
