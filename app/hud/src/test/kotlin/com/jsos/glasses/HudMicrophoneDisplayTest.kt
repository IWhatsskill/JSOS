package com.jsos.glasses

import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.Pulse
import com.jsos.core.protocol.HudMicrophoneLevel
import com.jsos.core.protocol.HudMicrophoneRead
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudMicrophoneDisplayTest {
    @Test fun activeCameraOnlyMetersAnExplicitlyListeningVisibleChat() {
        val strip = TopStrip(Pulse.LIVE, "")
        val panel = Panel(listOf(strip), outlined = false)
        val view = HudView(layout = HudLayouts.ROKID_CHAT, companion = HudCompanionPhase.LISTENING, microphoneTurn = 5)
        val doc = HudDocument(1, panel, view)
        assertEquals(5L, doc.companionMeterTurn(cameraActive = true))
        val floating = doc.copy(view = view.copy(layout = HudLayouts.GLANCE))
        assertEquals(5L, floating.companionMeterTurn(cameraActive = true))
        assertEquals(0L, floating.copy(view = floating.view.copy(companion = null)).companionMeterTurn(cameraActive = true))
        assertEquals(0L, floating.copy(root = panel.copy(children = listOf(strip, ListPanel("Choice", emptyList())))).companionMeterTurn(cameraActive = true))
        for (closed in listOf(
            doc.copy(view = view.copy(companion = null)),
            doc.copy(view = view.copy(companion = HudCompanionPhase.SPEAKING)),
            doc.copy(view = view.copy(microphoneTurn = 0)),
            doc.copy(view = view.copy(layout = HudLayouts.CLASSIC)),
            doc.copy(root = panel.copy(outlined = true)),
            doc.copy(root = panel.copy(children = listOf(strip, ListPanel("Menu", emptyList())))),
        )) assertEquals(0L, closed.companionMeterTurn(cameraActive = true))
        // Legacy dictation has a turn but no explicit phase; its pre-camera behavior stays available.
        assertEquals(5L, doc.copy(view = view.copy(companion = null)).companionMeterTurn(cameraActive = false))
    }

    @Test fun speakerTurnIsExclusiveAndRequiresActivePlayback() {
        val view = HudView(layout = HudLayouts.ROKID_CHAT, companion = HudCompanionPhase.SPEAKING, speakerTurn = 7)
        val doc = HudDocument(1, Panel(listOf(TopStrip(Pulse.LIVE, "")), outlined = false), view)
        assertEquals(7L, doc.companionMeterTurn(cameraActive = false))
        val floating = doc.copy(view = view.copy(layout = HudLayouts.GLANCE))
        assertEquals(7L, floating.companionMeterTurn(cameraActive = false))
        assertEquals(0L, floating.copy(view = floating.view.copy(microphoneTurn = 5)).companionMeterTurn(cameraActive = false))
        assertEquals(0L, floating.copy(view = floating.view.copy(companion = HudCompanionPhase.IDLE)).companionMeterTurn(cameraActive = true))
        assertEquals(7L, doc.companionMeterTurn(cameraActive = true))
        for (invalid in listOf(view.copy(microphoneTurn = 7), view.copy(speakerTurn = 0),
            view.copy(companion = HudCompanionPhase.IDLE), view.copy(companion = HudCompanionPhase.LISTENING),
            view.copy(companion = null))) {
            assertEquals(0L, doc.copy(view = invalid).companionMeterTurn(cameraActive = false))
        }
    }

    @Test fun previouslyLoudPlaybackExpiresWhileTheNextReplyIsStillInFlight() = runTest {
        val replies = MutableSharedFlow<HudMicrophoneLevel>(extraBufferCapacity = 8)
        val reads = mutableListOf<HudMicrophoneRead>()
        val levels = mutableListOf<Float>()
        val run = launch {
            followCompanionLevel("core", "hud", 7, replies, { reads += it; true }, { testScheduler.currentTime }, levels::add)
        }
        runCurrent()
        val first = reads.single()
        advanceTimeBy(52)
        replies.emit(HudMicrophoneLevel(first, 90))
        runCurrent()
        assertEquals(.9f, levels.last(), 0f)
        advanceTimeBy(HudMicrophoneLevel.LIFETIME_MS - 52L)
        runCurrent()
        assertEquals(2, reads.size)
        assertEquals(0f, levels.last(), 0f)
        replies.emit(HudMicrophoneLevel(first, 99))
        runCurrent()
        assertEquals(0f, levels.last(), 0f)
        run.cancel()
    }

    @Test fun onlyLatestReadCanDriveVisibleTurnAndLossReturnsToSilence() = runTest {
        val replies = MutableSharedFlow<HudMicrophoneLevel>(extraBufferCapacity = 8)
        val reads = mutableListOf<HudMicrophoneRead>()
        val levels = mutableListOf<Float>()
        val run = launch {
            followCompanionLevel("core", "hud", 4, replies, { reads += it; true }, { testScheduler.currentTime }, levels::add)
        }
        runCurrent()
        val first = reads.single()
        replies.emit(HudMicrophoneLevel(first.copy(owner = "oldCore"), 100))
        runCurrent()
        assertTrue(levels.isEmpty())
        replies.emit(HudMicrophoneLevel(first, 65))
        runCurrent()
        assertEquals(.65f, levels.last(), .01f)
        advanceTimeBy(90); runCurrent()
        val second = reads.last()
        assertNotEquals(first.at, second.at)
        replies.emit(HudMicrophoneLevel(first, 99))
        runCurrent()
        replies.emit(HudMicrophoneLevel(second.copy(turn = 3), 100))
        runCurrent()
        assertEquals(listOf(.65f), levels)
        advanceTimeBy(HudMicrophoneLevel.LIFETIME_MS + 2); runCurrent()
        assertEquals(0f, levels.last(), 0f)
        val fresh = reads.last()
        replies.emit(HudMicrophoneLevel(fresh.copy(peer = "otherHud"), 100))
        runCurrent()
        replies.emit(HudMicrophoneLevel(fresh, 42))
        runCurrent()
        assertEquals(.42f, levels.last(), .01f)
        run.cancel(); runCurrent()
        assertEquals(0f, levels.last(), 0f)
    }
}
