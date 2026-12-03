package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.HudCommandKinds
import com.jsos.core.protocol.RingTapAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RokidScenesTest {
    @Test
    fun `core commands become the 2x rokid scenes`() {
        assertEquals(RokidScenes.Scene("ar_picture", open = true), RokidScenes.forCommand(HudCommandKinds.AR_PICTURE))
        assertEquals(
            RokidScenes.Scene("mix_record", open = true),
            RokidScenes.forCommand(HudCommandKinds.AR_RECORD_START),
        )
        assertEquals(
            RokidScenes.Scene("mix_record", open = false),
            RokidScenes.forCommand(HudCommandKinds.AR_RECORD_STOP),
        )
        assertNull(RokidScenes.forCommand("self.destruct"))
    }

    @Test
    fun `ring tap actions become the 2x scenes, a second AR REC stops`() {
        assertEquals(
            RokidScenes.Scene("ai_assist", open = true),
            RokidScenes.forTapAction(RingTapAction.ROKID_AI, false),
        )
        assertEquals(
            RokidScenes.Scene("take_picture", open = true),
            RokidScenes.forTapAction(RingTapAction.PHOTO, false),
        )
        assertEquals(
            RokidScenes.Scene("mix_record", open = true),
            RokidScenes.forTapAction(RingTapAction.AR_REC, false),
        )
        assertEquals(
            RokidScenes.Scene("mix_record", open = false),
            RokidScenes.forTapAction(RingTapAction.AR_REC, true),
        )
        assertNull(RokidScenes.forTapAction(RingTapAction.NONE, false))
    }
}
