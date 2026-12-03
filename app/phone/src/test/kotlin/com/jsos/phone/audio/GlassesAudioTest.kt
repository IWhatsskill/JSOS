package com.jsos.phone.audio

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassesAudioTest {
    private val earbuds = AudioPort(1, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Buds Pro", "AA:01")
    private val glassesSco = AudioPort(2, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Rokid Glasses", "BB:02")
    private val speaker = AudioPort(3, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Pixel", "")

    @Test
    fun `the glasses are found by name before any other headset, or by their media output's address`() {
        assertEquals(glassesSco, GlassesAudio.glasses(listOf(speaker, earbuds, glassesSco), emptyList()))

        // Named plainly as a headset, but at the address of the glasses' media output.
        val plain = AudioPort(4, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Headset", "CC:03")
        val media = AudioPort(5, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "RG-glasses", "CC:03")
        assertEquals(plain, GlassesAudio.glasses(listOf(earbuds, plain), listOf(media)))

        // Earbuds alone are no glasses.
        assertNull(GlassesAudio.glasses(listOf(speaker, earbuds), emptyList()))
    }

    @Test
    fun `their microphone is the Bluetooth input at their address, by name, or the only one`() {
        val micGlasses = AudioPort(12, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Headset", "BB:02")
        val micBuds = AudioPort(11, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Buds Pro", "AA:01")
        val builtIn = AudioPort(10, AudioDeviceInfo.TYPE_BUILTIN_MIC, "Pixel", "")
        assertEquals(micGlasses, GlassesAudio.input(glassesSco, listOf(builtIn, micBuds, micGlasses)))

        val named = AudioPort(13, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Rokid Glasses", "")
        assertEquals(named, GlassesAudio.input(glassesSco.copy(address = ""), listOf(micBuds, named)))

        assertEquals(micBuds, GlassesAudio.input(glassesSco.copy(address = ""), listOf(builtIn, micBuds)))
        // Not listed yet: the built-in microphone never stands in.
        assertNull(GlassesAudio.input(glassesSco, listOf(builtIn)))
    }

    @Test
    fun `a recording counts once it goes through the glasses, asked for once their input is listed`() {
        var listed: Int? = null
        var routed: Int? = 10
        val asked = mutableListOf<Int>()
        var steps = 0
        val ok =
            GlassesAudio.awaitRouted(
                input = { listed },
                routed = { routed },
                prefer = { id ->
                    asked += id
                    // Android honours the wish a moment later.
                    true
                },
                wanted = { true },
                sleep = {
                    steps++
                    if (steps == 2) listed = 12
                    if (steps == 4) routed = 12
                },
            )
        assertTrue(ok)
        // Asked once, not on every step.
        assertEquals(listOf(12), asked)
    }

    @Test
    fun `it gives up after its time, or at once when the recording is no longer wanted`() {
        var steps = 0
        assertFalse(
            GlassesAudio.awaitRouted(
                input = { 12 },
                routed = { 10 },
                prefer = { false },
                wanted = { true },
                sleep = { steps++ },
            ),
        )
        assertEquals(40, steps)

        assertFalse(
            GlassesAudio.awaitRouted(
                input = { 12 },
                routed = { 12 },
                prefer = { true },
                wanted = { false },
                sleep = {},
            ),
        )
    }
}
