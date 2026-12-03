package com.jsos.core.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HudTalkReceiverTest {
    private val mouth = HudTalkFrame("core-A", "hud-A", 1, 1, true, true, .6f, .4f, .2f)

    @Test
    fun bargeInCannotBeUndoneByDelayedSpeechOrPreviousLink() {
        val hud = HudTalkReceiver()
        hud.bind("core-A","hud-A")
        assertTrue(hud.accept(mouth, 100))
        val cut = mouth.resting().copy(sequence = 2, generation = 2)
        assertTrue(hud.accept(cut, 110))
        assertEquals(cut, hud.current)
        assertFalse(hud.accept(mouth.copy(sequence = 3), 115))
        assertFalse(hud.accept(mouth, 117))
        assertTrue(hud.accept(mouth.copy(sequence = 4, generation = 2), 125))
        assertTrue(hud.accept(cut.copy(sequence = 5, present = false), 140))
        assertNull(hud.current)
        hud.bind("core-B","hud-B")
        assertFalse(hud.accept(mouth.copy(sequence = 500), 160))
        assertTrue(hud.accept(mouth.copy(owner = "core-B", peer = "hud-B"), 170))
    }

    @Test
    fun motionExpiresToNeutralBeforePresenceExpires() {
        val hud = HudTalkReceiver()
        hud.bind(mouth.owner,mouth.peer)
        hud.accept(mouth, 50)
        hud.expire(50 + HudTalkReceiver.MOUTH_TIMEOUT_MS - 1)
        assertTrue(assertNotNull(hud.current).speaking)
        hud.expire(50 + HudTalkReceiver.MOUTH_TIMEOUT_MS)
        assertFalse(assertNotNull(hud.current).speaking)
        hud.expire(50 + HudTalkReceiver.PRESENT_TIMEOUT_MS)
        assertNull(hud.current)
        assertFalse(hud.accept(mouth, 2500))
    }

    @Test
    fun payloadFitsOneDirectFrameAndRejectsBadFeatures() {
        val sample = mouth.copy(owner = "f".repeat(36), peer = "e".repeat(36), sequence = Long.MAX_VALUE, generation = Long.MAX_VALUE)
        val wire = ProtocolJson.codec.encodeToJsonElement(HudTalkFrame.serializer(),sample)
        assertEquals(sample,HudTalkFrame.read(wire))
        assertTrue(ProtocolJson.encode(Envelope(type = HudTalkFrame.TYPE, seq = Long.MAX_VALUE, body = wire)).length <= LinkLimits.MAX_DIRECT_CHARS)
        assertFalse(mouth.copy(level = Float.NaN).valid())
        assertFalse(mouth.copy(noisiness = 2f).valid())
        assertFalse(mouth.copy(present = false).valid())
    }
}
