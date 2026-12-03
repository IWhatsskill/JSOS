package com.jsos.design.hud.render

import android.graphics.Bitmap
import android.graphics.Color as PixelColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudCompanionPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w480dp-h640dp-mdpi")
class RokidCompanionTest {
    @get:Rule val compose = createComposeRule()

    private fun render(phase: State<HudCompanionPhase>, level: State<Float>?, seed: Int = 29, speaker: State<Float>? = null) {
        val random = Random(seed)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            RokidCompanion(phase.value, Modifier.size(72.dp, 48.dp).background(Color.Black).testTag("companion"), level, random, speaker)
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun image(): Bitmap =
        compose.onNodeWithTag("companion").captureToImage().asAndroidBitmap()

    private fun waveInk(bitmap: Bitmap = image(), columns: IntRange = 2..12): Int =
        columns.sumOf { x -> (10..35).sumOf { y -> PixelColor.green(bitmap.getPixel(x, y)) } }

    private fun highestWavePixel(bitmap: Bitmap, columns: IntRange): Int =
        (0 until bitmap.height).first { y -> columns.any { x -> PixelColor.green(bitmap.getPixel(x, y)) > 25 } }

    private fun eyes(bitmap: Bitmap): Int =
        (20..25).sumOf { y -> (27..44).count { x -> PixelColor.green(bitmap.getPixel(x, y)) > 150 } }

    private fun update(change: () -> Unit) {
        compose.runOnIdle {
            change()
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun wavesFollowQuietAndLoudSamplesFadeOnSilenceAndStopImmediately() {
        val phase = mutableStateOf(HudCompanionPhase.LISTENING)
        val level = mutableFloatStateOf(0f)
        render(phase, level)
        compose.mainClock.advanceTimeBy(650)
        val silent = image()
        assertEquals(0, waveInk(silent))

        update { level.floatValue = .22f }
        compose.mainClock.advanceTimeBy(130)
        val quiet = image()
        assertTrue(waveInk(quiet) > 0)

        update { level.floatValue = 1f }
        compose.mainClock.advanceTimeBy(130)
        val loud = image()
        assertTrue(waveInk(loud) > 2 * waveInk(quiet))

        update { level.floatValue = 0f }
        compose.mainClock.advanceTimeBy(40)
        assertTrue(waveInk() > 0)
        compose.mainClock.advanceTimeBy(210)
        assertEquals(0, waveInk())

        update { level.floatValue = 1f; phase.value = HudCompanionPhase.LISTENING }
        compose.mainClock.advanceTimeBy(130)
        assertTrue(waveInk() > 0)
        update { phase.value = HudCompanionPhase.IDLE }
        assertEquals(0, waveInk())
        update { phase.value = HudCompanionPhase.LISTENING; level.floatValue = Float.NaN }
        compose.mainClock.advanceTimeBy(200)
        assertEquals(0, waveInk())
        save("test-head-silent", silent)
        save("test-head-quiet", quiet)
        save("test-head-loud", loud)
    }

    @Test
    fun listeningStatusAloneNeverDrawsAudioWaves() {
        val phase = mutableStateOf(HudCompanionPhase.LISTENING)
        render(phase, null)
        for (next in listOf(HudCompanionPhase.LISTENING, HudCompanionPhase.THINKING, HudCompanionPhase.IDLE)) {
            update { phase.value = next }
            compose.mainClock.advanceTimeBy(240)
            assertEquals(0, waveInk())
        }
    }

    @Test
    fun thinkingMovesTheHeadWithoutUsingEitherAudioMeter() {
        val phase = mutableStateOf(HudCompanionPhase.IDLE)
        render(phase, mutableFloatStateOf(1f), speaker = mutableFloatStateOf(1f))
        val resting = image()
        update { phase.value = HudCompanionPhase.THINKING }

        // These observations all precede the earliest independent eye blink.
        var movedPixels = 0
        repeat(7) {
            compose.mainClock.advanceTimeBy(130L)
            val thinking = image()
            val change = (2..32).sumOf { y ->
                (17..54).count { x ->
                    abs(PixelColor.green(thinking.getPixel(x, y)) - PixelColor.green(resting.getPixel(x, y))) > 20
                }
            }
            movedPixels = maxOf(movedPixels, change)
            // The tilted ears can reach beyond the resting silhouette. Measure outside that
            // silhouette, where a full-scale input or output would light the outer arcs.
            assertEquals(0, waveInk(thinking, 2..9))
            assertEquals(0, waveInk(thinking, 62..69))
        }
        assertTrue("Thinking needs a visible pose movement: changed pixels=$movedPixels", movedPixels >= 15)
        update { phase.value = HudCompanionPhase.IDLE }
        assertTrue("Stopping thinking restores the resting pose", resting.sameAs(image()))
    }

    @Test
    fun speakingWavesFollowOutputOnBothSidesAndStopOnTheFirstSilentFrame() {
        val left = 2..12
        val right = 59..69
        val phase = mutableStateOf(HudCompanionPhase.SPEAKING)
        val output = mutableFloatStateOf(0f)
        render(phase, mutableFloatStateOf(1f), speaker = output)

        fun assertNoWaves() {
            val current = image()
            assertEquals("Left wave is unlit", 0, waveInk(current, left))
            assertEquals("Right wave is unlit", 0, waveInk(current, right))
        }
        assertNoWaves() // A hot microphone is not this phase's meter.

        update { output.floatValue = .24f }
        val quiet = image()
        val quietLeft = waveInk(quiet, left)
        val quietRight = waveInk(quiet, right)
        assertTrue("Quiet playback must reach both sides", quietLeft > 0 && quietRight > 0)
        update { output.floatValue = 1f }
        val loud = image()
        val loudLeft = waveInk(loud, left)
        val loudRight = waveInk(loud, right)
        assertTrue("Louder playback must strengthen both sides", loudLeft > 2 * quietLeft && loudRight > 2 * quietRight)
        assertTrue("Left and right waves should have comparable intensity",
            abs(loudLeft - loudRight) <= maxOf(loudLeft, loudRight) / 4)
        assertTrue("A louder left arc reaches higher", highestWavePixel(loud, left) < highestWavePixel(quiet, left))
        assertTrue("A louder right arc reaches higher", highestWavePixel(loud, right) < highestWavePixel(quiet, right))

        for (silence in listOf(0f, .01f, Float.NaN, Float.POSITIVE_INFINITY)) {
            update { output.floatValue = silence }
            assertNoWaves()
        }
        update { output.floatValue = 1f }
        assertTrue(waveInk() > 0)
        update { phase.value = HudCompanionPhase.IDLE }
        assertNoWaves()
    }

    @Test
    fun independentIdleBlinksCloseBothEyesBrieflyAndLeaveTheRestStill() {
        val seed = 49
        val schedule = Random(seed)
        val firstPause = schedule.nextLong(4_500L, 9_501L)
        val secondPause = schedule.nextLong(4_500L, 9_501L)
        assertTrue(firstPause != secondPause)
        render(mutableStateOf(HudCompanionPhase.IDLE), null, seed)
        val open = image()
        val openEyes = eyes(open)
        assertTrue(openEyes > 0)
        var closed: Bitmap? = null
        for (pause in listOf(firstPause, secondPause)) {
            // Cover clock-frame rounding and the preceding blink's last few frames.
            compose.mainClock.advanceTimeBy(pause - 320)
            assertTrue(open.sameAs(image()))
            val candidates = List(46) {
                compose.mainClock.advanceTimeByFrame()
                image()
            }
            val shut = candidates.minBy(::eyes)
            assertTrue("Eye highlights should close; open=$openEyes, shut=${eyes(shut)}", eyes(shut) < openEyes / 2)
            for (y in 0 until open.height) for (x in 0 until open.width) {
                if (y !in 18..27 || x !in 26..45) assertEquals(open.getPixel(x, y), shut.getPixel(x, y))
            }
            assertTrue(open.sameAs(candidates.last()))
            if (closed == null) closed = shut
        }
        save("test-head-closed", checkNotNull(closed))
    }

    @Test
    fun mouthTracksLoudQuietAndPausesInOneReplyWithoutAnAnimationClock() {
        val phase = mutableStateOf(HudCompanionPhase.SPEAKING)
        val output = mutableFloatStateOf(0f)
        render(phase, mutableFloatStateOf(1f), speaker = output)
        fun mouthInk(): Int {
            val b = image()
            return (26..31).sumOf { y -> (32..39).count { x -> PixelColor.green(b.getPixel(x, y)) > 150 } }
        }
        assertEquals(0, mouthInk()) // A hot microphone cannot animate playback.
        update { output.floatValue = 1f }
        val loud = mouthInk()
        assertTrue(loud >= 10)
        for (elapsed in listOf(96L, 175L, 260L)) {
            compose.mainClock.advanceTimeBy(elapsed)
            assertEquals(loud, mouthInk())
        }
        update { output.floatValue = .24f }
        val quiet = mouthInk()
        assertTrue(quiet in 1 until loud)
        for (value in listOf(0f, .01f, Float.NaN)) {
            update { output.floatValue = value }
            assertEquals(0, mouthInk())
        }
        update { output.floatValue = .8f }
        assertTrue(mouthInk() > quiet)
        update { phase.value = HudCompanionPhase.LISTENING }
        assertEquals(0, mouthInk())
        update { phase.value = HudCompanionPhase.IDLE }
        assertEquals(0, mouthInk())
    }

    @Test
    fun playbackWithoutAnOutputMeterHoldsTheMouthStill() {
        render(mutableStateOf(HudCompanionPhase.SPEAKING), mutableFloatStateOf(1f))
        val still = image()
        compose.mainClock.advanceTimeBy(900)
        assertTrue(still.sameAs(image()))
    }

    private fun save(name: String, bitmap: Bitmap) {
        val dir = System.getenv("JSOS_HUD_PREVIEW_DIR") ?: return
        File(dir, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
