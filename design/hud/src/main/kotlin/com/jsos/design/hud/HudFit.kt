package com.jsos.design.hud

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import kotlin.math.min

/**
 * The ghost-safe band at the top, as the scaffold has to draw it right now. JSOS 2.x keeps 82 dp
 * in the glasses' own density; [HudFit] converts that into canvas units.
 */
val LocalHudGhostBand = compositionLocalOf { HudSafeZone.topGhost }

/**
 * Fits the 480 x 640 design canvas onto the real display, whatever its density: the Rokid glasses
 * report 480 x 640 px at density 240, where an unscaled 480 dp canvas is 720 px wide and loses
 * its right and bottom third. The canvas is scaled to the display; the ghost band keeps the
 * physical height 2.x proved (82 dp of the device density, 123 px there). On a 480 x 640 mdpi
 * surface (the screenshot tests) nothing changes.
 */
@Composable
fun HudFit(content: @Composable () -> Unit) {
    val metrics = LocalResources.current.displayMetrics
    val device = LocalDensity.current.density
    val canvas = min(metrics.widthPixels / HudCanvas.width.value, metrics.heightPixels / HudCanvas.height.value)
    if (canvas <= 0f) {
        content()
        return
    }
    val band: Dp = HudSafeZone.topGhost * (device / canvas)
    CompositionLocalProvider(
        LocalDensity provides Density(canvas, fontScale = 1f),
        LocalHudGhostBand provides band,
        content = content,
    )
}
