package com.jsos.glasses

import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudAppNoticeSlotTest {
    private val first = HudAppNoticeBody("a", "Testpost", "Erste Meldung", postedAtMs = 100_000)
    private val second = HudAppNoticeBody("b", "Testkalender", "Zweite Meldung", "Neutrale Vorschau", postedAtMs = 103_000)
    private fun packet(value: HudAppNoticeBody) = HudAppNoticePacket("core", "hud", value)

    @Test fun replacementOwnsItsTimerAndOnlyItsDismissalCanClearIt() = runTest {
        val seen = mutableListOf<HudAppNoticeBody?>()
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) { seen += it }
        slot.accept(packet(first))
        advanceTimeBy(3000)
        slot.accept(packet(second))
        slot.accept(packet(HudAppNoticeBody("a", "", "", removed = true)))
        advanceTimeBy(2500)
        assertEquals(listOf(first,second),seen)
        slot.accept(packet(second))
        advanceTimeBy(2501)
        runCurrent()
        assertEquals(listOf(first,second,null),seen)
        slot.accept(packet(first.copy(postedAtMs = 100_000 + testScheduler.currentTime)))
        slot.accept(packet(HudAppNoticeBody.clearAll()))
        assertNull(seen.last())
    }

    @Test fun rejectsStaleConnectionsAndMalformedCardsAndClearsOnLifecycleExit() = runTest {
        val seen = mutableListOf<HudAppNoticeBody?>()
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) { seen += it }
        slot.accept(packet(first).copy(owner = "old"))
        slot.accept(packet(first).copy(peer = "different"))
        slot.accept(packet(first.copy(id = "not a valid id")))
        slot.accept(packet(first.copy(title = "a".repeat(97))))
        assertTrue(seen.isEmpty())
        slot.accept(packet(first))
        slot.clear()
        advanceTimeBy(8_000)
        assertEquals(listOf(first,null),seen)
    }
}
