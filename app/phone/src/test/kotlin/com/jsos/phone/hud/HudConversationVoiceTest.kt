package com.jsos.phone.hud

import com.jsos.core.hud.document.HudCompanionPhase.*
import com.jsos.core.openclaw.AgentActivity
import com.jsos.extension.phone.ExtensionHudEntry
import com.jsos.extension.phone.ExtensionHudView
import com.jsos.phone.core.AttachmentOwner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudConversationVoiceTest {
    private val owner = AttachmentOwner("gw", "test")

    @Test fun onlyConfirmedOutputSpeaksAndInputCutsIt() {
        val busy = ExtensionHudView("agent", busy = true)
        val listening = busy.copy(companion = LISTENING)
        val live = HudLiveVoice(owner, audible = true)
        fun phase(dictating: Boolean = false, reading: Boolean = false, voice: HudLiveVoice? = null,
                  app: ExtensionHudView? = null, activity: AgentActivity = AgentActivity.Ready) =
            companionPhase(dictating, reading, voice, app, activity)
        assertEquals(IDLE, phase())
        assertEquals(THINKING, phase(app = busy))
        assertEquals(IDLE, phase(app = busy.copy(companion = IDLE)))
        assertEquals(THINKING, phase(activity = AgentActivity.Thinking))
        assertEquals(IDLE, phase(activity = AgentActivity.Writing))
        val answer = ExtensionHudEntry("answer", "First words", streaming = true)
        assertEquals(IDLE, phase(app = busy.copy(entries = listOf(answer))))
        assertEquals(THINKING, phase(app = busy.copy(entries = listOf(answer.copy(own = true)))))
        assertEquals(THINKING, phase(app = busy.copy(entries = listOf(answer.copy(text = "")))))
        assertEquals(SPEAKING, phase(reading = true))
        assertEquals(SPEAKING, phase(voice = live))
        assertEquals(LISTENING, phase(voice = live.copy(audible = false)))
        assertEquals(SPEAKING, phase(app = busy.copy(companion = SPEAKING)))
        assertEquals(LISTENING, phase(dictating = true, reading = true, voice = live))
        assertEquals(LISTENING, phase(reading = true, app = listening))
    }

    @Test fun extensionInputIsSubscribedOnlyWhileTheVisibleGlassesKeepPolling() = runTest {
        val meter = HudVoiceMeter(backgroundScope)
        val input = MutableStateFlow(.4f)
        val frame = meter.bind(owner, input) { input.value }
        assertEquals(0, input.subscriptionCount.value)
        assertNull(meter.sample(frame + 1, 0))
        assertEquals(.4f, meter.sample(frame, 0)?.level)
        assertEquals(1, input.subscriptionCount.value)
        advanceTimeBy(400)
        meter.sample(frame, 400)
        runCurrent()
        advanceTimeBy(400); runCurrent()
        assertEquals(1, input.subscriptionCount.value)
        advanceTimeBy(250); runCurrent()
        assertEquals(0, input.subscriptionCount.value)
        meter.sample(frame, 1050)
        assertEquals(1, input.subscriptionCount.value)
        meter.bind(null)
        runCurrent()
        assertEquals(0, input.subscriptionCount.value)
        assertNull(meter.sample(frame, 1051))
    }

    @Test fun replacingThePlayingGenerationRetiresTheOldReply() = runTest {
        val meter = HudVoiceMeter(backgroundScope)
        val chat = HudReadingSource.Chat(owner.session)
        val one = meter.bind(owner, voice = PlayoutOwner(chat, 2)) { .5f }
        assertEquals(one, meter.bind(owner, voice = PlayoutOwner(chat, 2)) { 0f })
        val two = meter.bind(owner, voice = PlayoutOwner(chat, 3)) { .25f }
        assertNotEquals(one, two)
        assertNull(meter.sample(one, 100))
        assertEquals(.25f, meter.sample(two, 100)!!.level)
        val live = meter.bind(owner, voice = PlayoutOwner(null, 3)) { .75f }
        assertNotEquals(two, live)
        assertNull(meter.sample(two, 100))
        meter.bind(null)
        assertNull(meter.sample(live, 101))
    }

    @Test fun microphoneReadsOnlyTheCurrentOwnerAndNeverReplaysTheOldTurn() = runTest {
        val meter = HudVoiceMeter(backgroundScope)
        var level = 0.1f
        val first = meter.bind(owner) { level }
        assertEquals(MeterReading(first, 0.1f, 20L), meter.sample(first, 20))
        level = 0f
        assertEquals(first, meter.bind(owner) { level })
        assertEquals(0f, meter.sample(first, 30)!!.level)
        assertEquals(0L, meter.bind(owner, null))
        assertNull(meter.sample(first, 40))
        val next = meter.bind(owner.copy(hudApp = "extension")) { 0.8f }
        assertNotEquals(first, next)
        assertNull(meter.sample(first, 50))
        assertEquals(0.8f, meter.sample(next, 50)!!.level)
        meter.bind(owner.copy(hudApp = "extension")) { Float.NaN }
        assertNull(meter.sample(next, 60))
    }
}
