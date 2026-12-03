package com.jsos.phone.audio

import com.jsos.core.openclaw.TalkState
import com.jsos.core.protocol.HudTalkFrame
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TalkVisualOutputTest {
    @Test fun smallMouthReadsOnlyFreshMeasuredAudioFromItsOwnGeneration() {
        var time = 10L
        val relay = TalkVisualOutput { time }
        relay.offerReading(SpeechMotionFrame(9, 1, .9f, measured = false))
        relay.offer(SpeechMotionFrame(3, 1, .8f))
        assertEquals(0f, relay.measuredLevel(true, 9))
        assertEquals(0f, relay.measuredLevel(false, 9))
        assertEquals(.8f, relay.measuredLevel(false, 3))
        relay.offerReading(SpeechMotionFrame(9, 2, .4f))
        assertEquals(.4f, relay.measuredLevel(true, 9))
        relay.offerReading(SpeechMotionFrame(9, 3, 0f))
        assertEquals(0f, relay.measuredLevel(true, 9))
        relay.offerReading(SpeechMotionFrame(10, 1, .7f))
        assertEquals(0f, relay.measuredLevel(true, 9))
        assertEquals(.7f, relay.measuredLevel(true, 10))
        time += 131L
        assertEquals(0f, relay.measuredLevel(true, 10))
        relay.offer(SpeechMotionFrame(4, 0, reset = true))
        assertEquals(0f, relay.measuredLevel(false, 3))
        assertEquals(0f, relay.measuredLevel(false, 4))
        relay.offerReading(null)
        assertEquals(0f, relay.measuredLevel(true, 10))
    }

    @Test fun smallHeadFollowsActualOutputAndClearImmediatelyEndsIt() = runTest {
        val relay = TalkVisualOutput { testScheduler.currentTime }
        val edges = mutableListOf<Boolean>()
        backgroundScope.launch { relay.audibleLive.collect { edges.add(it) } }
        runCurrent()
        relay.offer(SpeechMotionFrame(1, 1, .6f)); runCurrent()
        relay.offer(SpeechMotionFrame(1, 2)); runCurrent()
        advanceTimeBy(40); runCurrent()
        assertTrue(edges.last()) // brief gap, no document flicker
        relay.offer(SpeechMotionFrame(2, 0, reset = true)); runCurrent()
        assertFalse(edges.last())
        advanceTimeBy(180); runCurrent()
        assertEquals(listOf(false, true, false), edges)
        relay.offer(SpeechMotionFrame(2, 1, .7f)); runCurrent()
        assertTrue(edges.last())
    }

    @Test
    fun retriesAnImmediateCutWhenTheFirstNeutralFrameIsRefused() = runTest {
        val link = MutableStateFlow<HudLinkState>(HudLinkState.Ready(CarrierKind.HI_ROKID, "app", "hud-1", "Test"))
        val live = MutableStateFlow<TalkState>(TalkState.Listening)
        val sent = mutableListOf<HudTalkFrame>()
        var failNext = false
        val relay = TalkVisualOutput { testScheduler.currentTime }
        relay.attach(backgroundScope, link, live, MutableStateFlow(true), { "core" }) { frame ->
            if (failNext) { failNext = false; false } else sent.add(frame)
        }
        runCurrent()
        relay.offer(SpeechMotionFrame(1, 1, .9f)); runCurrent()
        assertTrue(sent.last().speaking)
        failNext = true
        relay.offer(SpeechMotionFrame(2, 0, reset = true)); runCurrent()
        assertTrue(sent.last().speaking)
        advanceTimeBy(31); runCurrent()
        assertFalse(sent.last().speaking)
        assertEquals(2L, sent.last().generation)
    }

    @Test
    fun readingAndLiveUseOneOrderedStreamAndStopReturnsToChat() = runTest {
        val link = MutableStateFlow<HudLinkState>(HudLinkState.Ready(CarrierKind.HI_ROKID, "app", "hud", "Test"))
        val live = MutableStateFlow<TalkState>(TalkState.Idle)
        val enabled = MutableStateFlow(true)
        val sent = mutableListOf<HudTalkFrame>()
        val relay = TalkVisualOutput { testScheduler.currentTime }
        relay.attach(backgroundScope, link, live, enabled, { "core" }, sent::add)
        runCurrent()
        assertFalse(sent.last().present)

        relay.offerReading(SpeechMotionFrame(17, 1, .7f))
        runCurrent()
        assertTrue(sent.last().speaking)
        enabled.value = false
        runCurrent()
        assertFalse(sent.last().present)
        enabled.value = true
        runCurrent()
        assertTrue(sent.last().present)
        relay.offerReading(null)
        runCurrent()
        assertFalse(sent.last().present)

        live.value = TalkState.Listening
        relay.offer(SpeechMotionFrame(1, 1, .8f))
        runCurrent()
        assertTrue(sent.last().speaking)
        val liveGeneration = sent.last().generation
        relay.offerReading(SpeechMotionFrame(18, 1, .3f))
        runCurrent()
        assertEquals(liveGeneration, sent.last().generation)
        live.value = TalkState.Idle
        runCurrent()
        assertTrue(sent.last().speaking)
        assertTrue(sent.last().generation > liveGeneration)
        relay.offerReading(null)
        runCurrent()
        assertFalse(sent.last().present)
        assertTrue(sent.zipWithNext().all { (first, next) ->
            next.sequence > first.sequence && next.generation >= first.generation
        })
    }

    @Test
    fun reconnectAppliesTheLastSelectionToTheNewGlassesSession() = runTest {
        val firstPeer = HudLinkState.Ready(CarrierKind.HI_ROKID, "app", "first", "Test")
        val link = MutableStateFlow<HudLinkState>(firstPeer)
        val enabled = MutableStateFlow(true)
        val sent = mutableListOf<HudTalkFrame>()
        val relay = TalkVisualOutput { testScheduler.currentTime }
        relay.attach(backgroundScope, link, MutableStateFlow(TalkState.Listening), enabled, { "core" }, sent::add)
        runCurrent()
        assertTrue(sent.last().present)

        link.value = HudLinkState.Off
        runCurrent()
        enabled.value = false
        runCurrent()
        val beforeReconnect = sent.size
        link.value = firstPeer.copy(peerSession = "second")
        runCurrent()
        assertEquals(beforeReconnect + 1, sent.size)
        assertEquals("second", sent.last().peer)
        assertFalse(sent.last().present)
        assertFalse(sent.last().speaking)

        enabled.value = true
        runCurrent()
        assertTrue(sent.last().present)
    }

    @Test
    fun onlyCapablePeerGetsActualSpeakerFramesAndImmediateCuts() = runTest {
        val live = MutableStateFlow<TalkState>(TalkState.Listening)
        val enabled = MutableStateFlow(true)
        val basic = HudLinkState.Ready(CarrierKind.HI_ROKID,"app","hud-1")
        val link = MutableStateFlow<HudLinkState>(basic)
        val sent = mutableListOf<HudTalkFrame>()
        val relay = TalkVisualOutput { testScheduler.currentTime }
        relay.attach(backgroundScope, link, live, enabled, { "core" }) { sent.add(it) }
        runCurrent()
        assertTrue(sent.isEmpty())
        link.value = basic.copy(talkVisual = "Test")
        runCurrent()
        assertTrue(sent.last().present)
        assertFalse(sent.last().speaking)
        relay.offer(SpeechMotionFrame(1,1,.6f,.2f,.1f))
        runCurrent()
        assertTrue(sent.last().speaking)
        relay.offer(SpeechMotionFrame(2,0,reset = true))
        runCurrent()
        assertFalse(sent.last().speaking)
        assertTrue(sent.last().present)
        assertEquals(2L,sent.last().generation)
        relay.offer(SpeechMotionFrame(2,1,.7f))
        runCurrent()
        assertTrue(sent.last().speaking)
        live.value = TalkState.Idle
        runCurrent()
        assertFalse(sent.last().present)
        val stopped = sent.size
        relay.offer(SpeechMotionFrame(2,2,.8f))
        runCurrent()
        assertEquals(stopped,sent.size)
        advanceTimeBy(800)
        live.value=TalkState.Listening
        runCurrent()
        assertFalse(sent.last().speaking)
        enabled.value=false
        runCurrent()
        assertFalse(sent.last().present)
        assertTrue(sent.zipWithNext().all { (a,b) -> a.sequence < b.sequence })
    }
}
