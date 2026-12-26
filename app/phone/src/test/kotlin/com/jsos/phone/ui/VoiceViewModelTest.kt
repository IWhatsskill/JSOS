package com.jsos.phone.ui

import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.Methods
import com.jsos.core.openclaw.objectOrNull
import com.jsos.core.openclaw.string
import com.jsos.design.phone.components.StatusTone
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.voice.SpeechResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VoiceViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = testClient(scope)
    private val runtime = TestRuntime(client)

    @After
    fun tearDown() {
        runtime.talk.stop()
        client.close()
        scope.cancel()
        gateway.close()
    }

    @Test
    fun `status reflects connection and microphone permission`() =
        runBlocking<Unit> {
            val vm = VoiceViewModel(runtime)
            assertEquals("OFFLINE", vm.state.first().engineStatus)
            assertFalse(vm.startLiveTalk())

            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            val connected = withTimeout(5_000) { vm.state.first { it.engineStatus != "OFFLINE" } }
            assertEquals("MIC PERMISSION", connected.engineStatus)
            assertEquals(StatusTone.Warn, connected.engineTone)

            vm.setMicGranted(true)
            val ready = withTimeout(5_000) { vm.state.first { it.engineStatus == "READY" } }
            assertFalse(ready.liveTalk.live)
        }

    @Test
    fun `tapping the voice engine sends one spoken message as voice`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            val vm = VoiceViewModel(runtime)
            vm.setMicGranted(true)
            withTimeout(5_000) { vm.state.first { it.engineStatus == "READY" } }

            assertTrue(vm.listenOnce())
            withTimeout(5_000) { vm.state.first { it.engineStatus == "LISTENING" } }
            assertEquals(listOf("de-DE"), runtime.speech.languages)
            assertTrue(runtime.speech.deliver(SpeechResult.Text("slash reset")))

            val send = gateway.awaitRequest(Methods.CHAT_SEND).objectOrNull("params")
            assertEquals("/reset", send.string("message"))
            withTimeout(5_000) { vm.state.first { it.engineStatus == "SENT" } }
            assertTrue(
                client.messages.value
                    .last()
                    .voice,
            )
            val chat = ChatViewModel(runtime)
            val voiced = withTimeout(5_000) { chat.state.first { s -> s.messages.any { it.label == "YOU · VOICE" } } }
            assertEquals("/reset", voiced.messages.first { it.label == "YOU · VOICE" }.text)
        }

    @Test
    fun `final only one shot stays in the panel until the matching chat message is accepted`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            val vm = VoiceViewModel(runtime)
            vm.setMicGranted(true)
            withTimeout(5_000) { vm.state.first { it.engineStatus == "READY" } }
            gateway.acknowledgeChatSend = false
            assertTrue(vm.listenOnce())
            runtime.speech.deliver(SpeechResult.Text("Hallo JSOS"))
            val request = gateway.awaitRequest(Methods.CHAT_SEND)
            val line = checkNotNull(runtime.phoneDictationPreview.state.value)
            val echoId = checkNotNull(line.localMessageId)
            assertEquals("Hallo JSOS", line.text)
            assertFalse(line.listening)
            assertTrue(client.messages.value.none { it.id == echoId })
            val requestId = request.getValue("id").jsonPrimitive.content
            gateway.pushRaw("""{"type":"res","id":"$requestId","ok":true,"payload":{"runId":"run-1"}}""")
            withTimeout(5_000) { runtime.phoneDictationPreview.state.first { it == null } }
            assertEquals("Hallo JSOS", client.messages.value.single { it.id == echoId }.content)
        }

    @Test
    fun `one shot shows recognised words only and never mirrors a local command`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            val vm = VoiceViewModel(runtime)
            vm.setMicGranted(true)
            withTimeout(5_000) { vm.state.first { it.engineStatus == "READY" } }
            assertTrue(vm.listenOnce())
            runtime.speech.partial("…")
            assertEquals(null, runtime.phoneDictationPreview.state.value)
            runtime.speech.partial("hello")
            val line = withTimeout(5_000) { runtime.phoneDictationPreview.state.first { it?.text == "hello" } }
            assertEquals(client.currentGatewayFingerprint, line!!.owner.gateway)
            runtime.speech.partial("take photo")
            assertEquals(null, runtime.phoneDictationPreview.state.value)
            runtime.speech.deliver(SpeechResult.Text("take photo"))
            assertEquals(null, runtime.phoneDictationPreview.state.value)
            val stage = checkNotNull(runtime.pendingGlassesResult)
            assertTrue(client.messages.value.isEmpty())
            client.disconnect()
            assertFalse(stage(com.jsos.phone.core.StagedPhoto(com.jsos.core.openclaw.ImageAttachment("YQ==", "probe.jpg"))))
            assertTrue(runtime.phonePhotoDrafts.photos.value.isEmpty())
        }

    @Test
    fun `agent wake routes a named request and sleeps on ruhe`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(FakeGateway.sessionRow("agent:main:main"), FakeGateway.sessionRow("agent:review:main"))
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            val vm = VoiceViewModel(runtime)
            vm.setMicGranted(true)
            withTimeout(5_000) { vm.state.first { it.engineStatus == "READY" } }

            assertTrue(vm.startWake())
            gateway.awaitRequest(Methods.SESSIONS_LIST)
            withTimeout(5_000) { client.sessions.first { list -> list.any { it.key == "agent:review:main" } } }
            val armed = withTimeout(5_000) { vm.state.first { it.wakeOn } }
            assertEquals("ARMED · say an agent name first", armed.wakeHint)

            assertTrue(runtime.speech.deliver(SpeechResult.Text("Review, wie spät ist es")))

            val send = gateway.awaitRequest(Methods.CHAT_SEND).objectOrNull("params")
            assertEquals("wie spät ist es", send.string("message"))
            assertEquals("agent:review:main", send.string("sessionKey"))
            withTimeout(5_000) { vm.state.first { it.wakeHint.startsWith("REVIEW") } }
            assertTrue(runtime.speech.listening)

            assertTrue(runtime.speech.deliver(SpeechResult.Text("Ruhe")))

            val off = withTimeout(5_000) { vm.state.first { !it.wakeOn } }
            assertEquals("Say an agent name first. Continue speaking without repeating it.", off.wakeHint)
        }

    @Test
    fun `live talk runs on the gateway with elapsed time and transcript`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            var now = 1_000_000L
            val vm = VoiceViewModel(runtime, clock = { now })
            vm.setMicGranted(true)
            withTimeout(5_000) { vm.state.first { it.engineStatus == "READY" } }

            assertTrue(vm.startLiveTalk())

            gateway.awaitRequest(Methods.TALK_SESSION_CREATE)
            val listening = withTimeout(5_000) { vm.state.first { it.liveTalk.transcript == "listening" } }
            assertTrue(listening.liveTalk.live)
            assertEquals("00:00", listening.liveTalk.elapsed)

            now += 65_000
            gateway.pushTalkEvent("transcript") {
                put("role", "user")
                put("text", "Wie spät ist es?")
                put("final", true)
            }
            val talking = withTimeout(5_000) { vm.state.first { it.liveTalk.transcript?.startsWith("you:") == true } }
            assertEquals("you: Wie spät ist es?", talking.liveTalk.transcript)
            assertEquals("01:05", talking.liveTalk.elapsed)

            vm.stopLiveTalk()

            gateway.awaitRequest(Methods.TALK_SESSION_CLOSE)
            val idle = withTimeout(5_000) { vm.state.first { !it.liveTalk.live } }
            assertEquals("READY", idle.engineStatus)
            assertEquals(null, idle.liveTalk.elapsed)
        }
}
