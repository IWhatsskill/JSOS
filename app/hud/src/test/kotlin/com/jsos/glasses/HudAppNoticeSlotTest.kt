package com.jsos.glasses

import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.core.protocol.HudAppNoticePacket
import com.jsos.design.hud.render.HUD_APP_NOTICE_SLIDE_MS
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

    @Test
    fun onlyActionableNoticesRequireAWindow() {
        assertFalse(first.copy(actionable = true).isValid())
        assertFalse(first.copy(windowId = 7L).isValid())
        assertTrue(first.copy(actionable = true, windowId = 7L).isValid())
    }

    @Test
    fun openingConsumesTheCardWithoutAnExitAndBlocksAReplay() = runTest {
        val seen = mutableListOf<HudAppNoticeBody?>()
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) { seen += it }
        val notice = first.copy(actionable = true, windowId = 7L)
        slot.accept(packet(notice))

        assertTrue(slot.isActionable(notice.id))
        slot.consume(notice.id, slideAway = false)
        slot.accept(packet(notice))

        assertFalse(slot.isActionable(notice.id))
        assertNull(slot.current)
        assertNull(slot.leaving)
        assertEquals(listOf(notice, null), seen)
    }

    @Test
    fun swipeLeavesOnlyAnExitFrameAndAnEchoDoesNotInterruptIt() = runTest {
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) {}
        val notice = first.copy(actionable = true, windowId = 7L)
        slot.accept(packet(notice))
        slot.consume(notice.id, slideAway = true)
        slot.accept(packet(HudAppNoticeBody(notice.id, "", "", removed = true)))

        assertFalse(slot.isActionable(notice.id))
        assertNull(slot.current)
        assertEquals(notice, slot.leaving)

        advanceTimeBy(HUD_APP_NOTICE_SLIDE_MS.toLong() - 1)
        runCurrent()
        assertEquals(notice, slot.leaving)
        advanceTimeBy(1)
        runCurrent()
        assertNull(slot.leaving)
    }

    @Test
    fun staleActionCannotConsumeAReplacement() = runTest {
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) {}
        val notice = second.copy(actionable = true, windowId = 7L)
        slot.accept(packet(first.copy(actionable = true, windowId = 7L)))
        advanceTimeBy(3_000)
        slot.accept(packet(notice))

        assertFalse(slot.isActionable(first.id))
        slot.consume(first.id, slideAway = true)
        assertTrue(slot.isActionable(notice.id))
        assertEquals(notice, slot.current)
        assertNull(slot.leaving)
        slot.clear()
    }

    @Test
    fun expiryPreventsInputEvenBeforeTheClearTimerRuns() = runTest {
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) {}
        val notice = first.copy(actionable = true, windowId = 7L)
        slot.accept(packet(notice))

        advanceTimeBy(HudAppNoticeBody.DISPLAY_MS)
        assertFalse(slot.isActionable(notice.id))
        slot.consume(notice.id, slideAway = true)
        assertNull(slot.leaving)
        runCurrent()
        assertNull(slot.current)
    }

    @Test
    fun aPassiveNoticeDoesNotAcceptInputOrReplaceAnActionableNotice() = runTest {
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) {}
        slot.accept(packet(first))

        assertFalse(slot.isActionable(first.id))
        slot.consume(first.id, slideAway = true)
        assertEquals(first, slot.current)

        val active = second.copy(postedAtMs = 100_000, actionable = true, windowId = 7L)
        slot.accept(packet(active))
        slot.accept(packet(first))

        assertEquals(active, slot.current)
        assertTrue(slot.isActionable(active.id))
        slot.clear()
    }

    @Test
    fun clearAllRemovesTheExitFrameImmediately() = runTest {
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) {}
        val notice = first.copy(actionable = true, windowId = 7L)
        slot.accept(packet(notice))
        slot.consume(notice.id, slideAway = true)
        assertEquals(notice, slot.leaving)

        slot.accept(packet(HudAppNoticeBody.clearAll()))
        assertNull(slot.current)
        assertNull(slot.leaving)
        assertFalse(slot.isActionable(notice.id))
    }

    @Test fun tapStartedBeforeReplacementCanOnlyConsumeItsOwnCardOnce() = runTest {
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) {}
        val a = first.copy(actionable = true, windowId = 7L)
        val b = a.copy(id = "b")
        slot.accept(packet(a))
        slot.beginGesture(a.id)
        advanceTimeBy(200)
        slot.accept(packet(b))
        assertTrue(slot.canFinish(a.id))
        assertFalse(slot.canFinish(b.id))
        slot.consume(a.id, slideAway = true)
        assertNull(slot.leaving)
        assertFalse(slot.canFinish(a.id))
        slot.accept(packet(a))
        assertEquals(b, slot.current)
        slot.clear()
    }

    @Test fun invalidatedOrExpiredGestureCannotJumpToNextNotice() = runTest {
        val slot = HudAppNoticeSlot(this, "core", "hud", { 100_000 + testScheduler.currentTime }) {}
        val a = first.copy(actionable = true, windowId = 7L)
        val b = a.copy(id = "b")
        slot.accept(packet(a))
        slot.beginGesture(a.id)
        slot.accept(packet(b))
        slot.accept(packet(HudAppNoticeBody(a.id, "", "", removed = true)))
        assertFalse(slot.canFinish(a.id))
        assertFalse(slot.canFinish(b.id))
        slot.beginGesture(b.id)
        slot.accept(packet(a.copy(windowId = 8L)))
        assertFalse(slot.canFinish(b.id))
        slot.beginGesture(a.id)
        advanceTimeBy(HudAppNoticeBody.DISPLAY_MS)
        assertFalse(slot.canFinish(a.id))
        slot.clear()
    }
}
