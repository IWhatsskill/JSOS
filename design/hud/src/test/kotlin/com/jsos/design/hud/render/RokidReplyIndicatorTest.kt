package com.jsos.design.hud.render

import com.jsos.core.hud.document.Emphasis
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.TextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RokidReplyIndicatorTest {
    private val olderReply = Message("Agent", "Earlier response")
    private val user = Message("YOU", "A new question", MessageKind.RECENT, own = true)
    private val wait = Message("Agent", "…", MessageKind.STREAMING)
    private val note = Message("JSOS", "Notice", MessageKind.RECENT)

    @Test
    fun newestLongReplyKeepsAllItsContinuationBlocks() {
        val first = Message("Agent", "First part", MessageKind.RECENT)
        val last = first.copy(text = "Last part")
        assertEquals(listOf(first, last), newestHudReply(listOf(olderReply, user, first, last), waiting = false))
    }

    @Test
    fun firstImageIsAnAnswerEvenWithoutAccompanyingText() {
        val history = listOf(user, wait.copy(text = "", thumbnails = listOf("preview")))
        val state = rokidReplyPresentation(Pulse.THINK, history)
        assertFalse(state.thinking)
        assertEquals(history, state.entries)
    }

    @Test
    fun waitMarkerIsReplacedEvenAfterOlderReplyAndBeforeANotice() {
        val history = listOf(olderReply, user)
        val state = rokidReplyPresentation(Pulse.THINK, history + wait + note)
        assertTrue(state.thinking)
        assertEquals(history + note, state.entries)
        assertTrue(rokidReplyPresentation(Pulse.THINK, listOf(olderReply, wait)).thinking)
    }

    @Test
    fun onlyAWaitingTurnShowsTheDots() {
        val answer = Message("Agent", "F", MessageKind.STREAMING)
        assertFalse(rokidReplyPresentation(Pulse.THINK, listOf(user, answer, note)).thinking)
        assertFalse(rokidReplyPresentation(Pulse.THINK, listOf(user, answer.copy(tier = MessageKind.RECENT))).thinking)
        for (pulse in Pulse.entries.filterNot { it == Pulse.THINK }) {
            assertFalse(rokidReplyPresentation(pulse, listOf(user)).thinking)
        }
        val tool = wait.copy(text = "Working · search")
        assertEquals(RokidReplyPresentation(listOf(user, tool), true), rokidReplyPresentation(Pulse.THINK, listOf(user, tool)))
    }

    @Test
    fun confirmedWaitUsesOneIndicatorEvenWhenTheQuestionIsHidden() {
        val history = listOf(olderReply, user, note)
        val waiting = rokidReplyPresentation(Pulse.THINK, history, awaitingReply = true)
        assertEquals(history, waiting.entries)
        assertEquals(1, waiting.indicatorAfter(waiting.thinking))
        val hidden = rokidReplyPresentation(Pulse.THINK, listOf(olderReply), awaitingReply = true)
        assertEquals(0, hidden.indicatorAfter(hidden.thinking))
    }

    @Test
    fun completedWaitStaysOffWhileOtherParticipantsAreStillBusy() {
        val history = listOf(olderReply, user, note)
        val answered = rokidReplyPresentation(Pulse.THINK, history, awaitingReply = false)
        assertFalse(answered.thinking)
        assertEquals(history, answered.entries)
        assertFalse(rokidReplyPresentation(Pulse.LISTEN, history, awaitingReply = true).thinking)
    }

    @Test
    fun extensionBusyRequiresAnUnansweredVisibleTurn() {
        assertTrue(rokidReplyPresentation(Pulse.THINK, listOf(olderReply, user, note)).thinking)
        assertFalse(rokidReplyPresentation(Pulse.THINK, listOf(olderReply)).thinking)
        assertFalse(rokidReplyPresentation(Pulse.THINK, listOf(user.copy(tier = MessageKind.STREAMING))).thinking)
        val empty = listOf<HudNode>(TextBlock("Open", Emphasis.MUTED))
        assertFalse(rokidReplyPresentation(Pulse.THINK, empty).thinking)
    }
    @Test fun activityMinimumAndTimerAreLocal() {
        val frame = IndicatorFrame(com.jsos.core.hud.document.HudWork.SEARCH, 300L)
        assertEquals(750L, frame.delayFor(com.jsos.core.hud.document.HudWork.READ, 550L))
        assertEquals(0L, frame.delayFor(com.jsos.core.hud.document.HudWork.SEARCH, 400L))
        assertEquals("", frame.elapsed(10_299L))
        assertEquals(" 0:10", frame.elapsed(10_300L))
        assertEquals(" 0:42", frame.elapsed(42_300L))
        assertEquals(" 1:00", frame.elapsed(60_300L))
        assertFalse(rokidReplyPresentation(Pulse.READY, listOf(user, wait), awaitingReply = true).thinking)
    }
}
