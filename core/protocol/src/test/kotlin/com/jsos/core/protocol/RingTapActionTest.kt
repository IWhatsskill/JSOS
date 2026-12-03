package com.jsos.core.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class RingTapActionTest {
    @Test
    fun `the choices cycle and travel as one short value`() {
        assertEquals(RingTapAction.PHOTO, RingTapAction.ROKID_AI.next())
        assertEquals(RingTapAction.ROKID_AI, RingTapAction.NONE.next())
        assertEquals(
            "rokid_ai,photo",
            RingTapAction.encode(RingTapAction.TRIPLE_DEFAULT, RingTapAction.QUADRUPLE_DEFAULT),
        )
        assertEquals(RingTapAction.AR_REC to RingTapAction.NONE, RingTapAction.decode("ar_rec,none"))
        // Anything unknown (an EXIT from 2.x, a later action) falls back to the defaults.
        assertEquals(RingTapAction.ROKID_AI to RingTapAction.PHOTO, RingTapAction.decode("exit"))
        assertEquals("", HudCommandBody("ring.reconnect").value)
    }
}
