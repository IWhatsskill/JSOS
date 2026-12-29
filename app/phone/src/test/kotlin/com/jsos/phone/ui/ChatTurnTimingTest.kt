package com.jsos.phone.ui

import androidx.lifecycle.viewModelScope
import com.jsos.core.openclaw.AgentActivity
import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.Methods
import com.jsos.phone.core.GatewaySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Real phone composer and WebSocket, one fresh loopback gateway per ordering. */
@RunWith(Parameterized::class)
class ChatTurnTimingTest(private val trial: Int) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "timing {0}")
        fun cases() = (0 until 100).toList()
    }

    @get:Rule val main = MainDispatcherRule()

    @Test fun delayedReceiptsKeepTheStreamAndControlsBoundToTheirOwnTurn() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = testClient(scope)
        val gateway = FakeGateway().apply { acknowledgeChatSend = false }
        val runtime = TestRuntime(client)
        val vm = ChatViewModel(runtime)
        try {
            withTimeout(12_000) {
                runtime.saveSettings(GatewaySettings.forGateway(gateway))
                runtime.connect()
                vm.state.first { !it.offline && it.sessionReady && it.sessionKey != null }

                suspend fun submit(text: String, mode: String? = null): String {
                    vm.setComposer(text)
                    vm.send(steer = mode == "steer")
                    vm.send(steer = mode == "steer")
                    val request = gateway.awaitRequest(Methods.CHAT_SEND)
                    val params = request.getValue("params").jsonObject
                    assertEquals(text, params.getValue("message").jsonPrimitive.content)
                    assertEquals(mode, params["queueMode"]?.jsonPrimitive?.content)
                    return request.getValue("id").jsonPrimitive.content
                }
                fun ack(id: String, run: String) {
                    gateway.pushRaw("""{"type":"res","id":"$id","ok":true,"payload":{"runId":"$run"}}""")
                }
                suspend fun accepted(text: String) {
                    vm.state.first { ui -> !ui.sendPending && ui.composerText.isEmpty() && ui.messages.any { it.text == text } }
                }
                suspend fun writing(text: String) {
                    val ui = vm.state.first { s -> s.messages.any { it.text == text } }
                    assertTrue("stream flag for $text", ui.messages.single { it.text == text }.streaming)
                }

                val first = submit("First")
                val early = trial % 4 < 2
                if (!early) {
                    ack(first, "one")
                    if (trial % 4 == 2) accepted("First")
                }
                gateway.pushChatEvent("one", "delta", "Working")
                if (early) {
                    writing("Working")
                    delay((trial + 1).toLong())
                    ack(first, "one")
                    if (trial % 8 == 0) ack(first, "one")
                }
                accepted("First")
                writing("Working")
                assertEquals(AgentActivity.Writing, client.agentActivity.value)
                assertEquals(listOf("First", "Working"), client.messages.value.map { it.content })

                val follow = submit("Next", "followup")
                delay((trial * 7 % 17).toLong())
                ack(follow, "two")
                if (trial % 7 == 0) ack(follow, "two")
                accepted("Next")
                gateway.pushChatEvent("one", "delta", "Working further")
                writing("Working further")
                assertEquals("Queued", vm.state.value.messages.single { it.text == "Next" }.delivery)
                val steer = submit("Focus", "steer")
                delay((trial * 13 % 19).toLong())
                ack(steer, "steering")
                accepted("Focus")
                gateway.pushChatEvent("one", "delta", "Working further now")
                writing("Working further now")
                assertEquals("one", client.stoppableRunId)
                if (trial % 5 == 0) gateway.pushChatEvent("two", "delta", "Second")
                gateway.pushChatEvent("one", "final", "First answer")
                vm.state.first { s -> s.messages.any { it.text == "First answer" } }
                delay((trial * 3 % 11).toLong())
                gateway.pushChatEvent("two", "final", "Second answer")
                val done = vm.state.first { ui ->
                    ui.sessionReady && ui.messages.any { it.text == "Second answer" }
                }
                assertEquals("Answered", done.messages.single { it.text == "Next" }.delivery)
                assertEquals(1, done.messages.count { it.text == "First answer" })
                assertEquals(1, done.messages.count { it.text == "Second answer" })

                if (trial % 5 == 1) {
                    val fast = submit("Fast")
                    gateway.pushChatEvent("fast", "final", "Already complete")
                    vm.state.first { ui -> ui.sessionReady && ui.messages.any { it.text == "Already complete" } }
                    ack(fast, "fast")
                    accepted("Fast")
                    assertEquals(AgentActivity.Ready, client.agentActivity.value)
                    assertEquals(listOf("Fast", "Already complete"), client.messages.value.takeLast(2).map { it.content })
                }

                val last = submit("Last")
                ack(last, "three")
                accepted("Last")
                gateway.pushChatEvent("three", "delta", "Stopping")
                writing("Stopping")
                delay((trial % 9).toLong())
                if (trial % 2 == 0) {
                    vm.setComposer("/stop")
                    vm.send()
                } else {
                    vm.stopReply(client.currentGatewayFingerprint, client.currentSessionKey.value)
                }
                val abort = gateway.awaitRequest(Methods.CHAT_ABORT)
                assertEquals("three", abort.getValue("params").jsonObject.getValue("runId").jsonPrimitive.content)
                gateway.pushChatEvent("three", "aborted", "")
                vm.state.first { it.sessionReady && !it.sendPending && it.composerText.isEmpty() }
                assertEquals(1, gateway.chatAborts.size)
                val expected = listOfNotNull("First", "Next", "Focus", "Fast".takeIf { trial % 5 == 1 }, "Last")
                assertEquals(expected, gateway.chatSends.map { it.getValue("message").jsonPrimitive.content })
                assertEquals(expected.size, gateway.chatSends.map { it.getValue("idempotencyKey") }.distinct().size)
                for (text in expected) assertEquals(1, client.messages.value.count { it.content == text })
                assertTrue(client.messages.value.none { it.content == "/stop" })
            }
        } finally {
            vm.viewModelScope.cancel()
            client.close()
            scope.cancel()
            gateway.close()
        }
    }
}
