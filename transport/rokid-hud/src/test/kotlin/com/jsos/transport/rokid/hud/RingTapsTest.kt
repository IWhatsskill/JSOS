package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.RingKeys
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RingTapsTest {
    @Test
    fun doubleTapPreservesTheCardSeenAtTheFirstPhysicalKey() = runTest {
        var card = "A"
        var captured = ""
        val events = mutableListOf<Pair<RingGesture,String>>()
        val taps = RingTaps(backgroundScope, onSequenceStart = { captured = card }) { events += it to captured }
        taps.onKeyDown(RingKeys.KEY_PLAY, 1000)
        card = "B"
        taps.onKeyDown(RingKeys.KEY_PLAY, 1200)
        advanceTimeBy(RingTaps.WINDOW_MS); runCurrent()
        assertEquals(listOf(RingGesture.DOUBLE_TAP to "A"), events)
    }

    @Test
    fun `skips swipe at once, taps are counted up to four, bounces are dropped`() =
        runTest {
            val seen = mutableListOf<RingGesture>()
            val taps = RingTaps(this) { seen += it }

            assertTrue(taps.onKeyDown(RingKeys.KEY_PREVIOUS, 0))
            assertTrue(taps.onKeyDown(RingKeys.KEY_NEXT, 10))
            assertFalse(taps.onKeyDown(4, 20))
            assertEquals(listOf(RingGesture.SWIPE_FORWARD, RingGesture.SWIPE_BACKWARD), seen)

            // One tap resolves once the window has passed without another.
            taps.onKeyDown(RingKeys.KEY_PLAY_PAUSE, 1_000)
            advanceTimeBy(RingTaps.WINDOW_MS + 1)
            assertEquals(RingGesture.TAP, seen.last())

            // Three taps within the window, one bounce among them.
            taps.onKeyDown(RingKeys.KEY_PLAY_PAUSE, 5_000)
            taps.onKeyDown(RingKeys.KEY_PLAY_PAUSE, 5_030)
            taps.onKeyDown(RingKeys.KEY_PLAY_PAUSE, 5_400)
            taps.onKeyDown(RingKeys.KEY_HEADSET_HOOK, 5_900)
            advanceTimeBy(RingTaps.WINDOW_MS + 1)
            assertEquals(RingGesture.TRIPLE_TAP, seen.last())

            // The fourth tap resolves at once.
            val before = seen.size
            listOf(9_000L, 9_300L, 9_600L, 9_900L).forEach { taps.onKeyDown(RingKeys.KEY_PLAY, it) }
            runCurrent()
            assertEquals(before + 1, seen.size)
            assertEquals(RingGesture.QUADRUPLE_TAP, seen.last())
        }

    @Test
    fun `packets carry the 2x touch control bytes and their sum`() {
        val config = R08Packets.touchConfig(R08Packets.APP_TYPE_MUSIC_KEYS, 5)
        assertEquals(16, config.size)
        assertEquals(listOf(0x3B, 0x02, 0x00, 0x01, 0x05), config.take(5).map { it.toInt() and 0xFF })
        assertEquals((0x3B + 0x02 + 0x01 + 0x05) and 0xFF, config.last().toInt() and 0xFF)
        assertEquals(0x02, R08Packets.sleepWake(R08Packets.APP_TYPE_MUSIC_KEYS, 1)[2].toInt())
        assertEquals(0x01, R08Packets.gestureConfig(0, 0)[2].toInt())
        assertTrue(R08Packets.isRing("r08-5A1F"))
        assertFalse(R08Packets.isRing("Galaxy Buds"))
    }
}
