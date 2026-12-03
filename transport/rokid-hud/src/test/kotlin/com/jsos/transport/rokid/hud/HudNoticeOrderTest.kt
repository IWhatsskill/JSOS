package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import org.junit.Assert.*
import org.junit.Test

class HudNoticeOrderTest {
    @Test fun delayedDisplayNeverResurrectsAPreviouslyRemovedOrClearedCard() {
        val gate = HudNoticeOrder()
        val post = HudAppNoticePacket("a","b", HudAppNoticeBody("first", "Test", "Titel", postedAtMs = 100_000))
        fun remove(id: String) = post.copy(notice = HudAppNoticeBody(id,"","",removed = true))
        assertNotNull(gate.accept(2,remove("first"),"a","b",100_006))
        assertNull(gate.accept(1,post,"a","b",100_007))
        assertNotNull(gate.accept(4,post.copy(notice = HudAppNoticeBody.clearAll()),"a","b",100_008))
        assertNull(gate.accept(3,post,"a","b",100_009))
        assertNull(gate.accept(5,post,"a","b",200_000))
        assertNull(gate.accept(12,post.copy(peer = "stale"),"a","b",100_100))
        assertNotNull(gate.accept(6,post,"a","b",100_100))
        assertNotNull(gate.accept(1,post.copy(owner = "new"),"new","b",100_200))
        assertNull(gate.accept(7,post,"new","b",100_200))
    }
}
