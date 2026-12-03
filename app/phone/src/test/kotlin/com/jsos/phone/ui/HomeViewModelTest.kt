package com.jsos.phone.ui

import com.jsos.core.openclaw.FakeGateway
import com.jsos.design.phone.screens.LatestMessage
import com.jsos.phone.core.GatewaySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = testClient(scope)
    private val runtime = TestRuntime(client)

    @After
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    @Test
    fun `an unconfigured core shows an honest control deck`() =
        runBlocking<Unit> {
            val vm = HomeViewModel(runtime)

            val state = vm.state.first()

            assertFalse(state.gatewayOnline)
            assertEquals("Not configured", state.liveState.first { it.label == "Gateway" }.value)
            assertEquals("—", state.liveState.first { it.label == "Protocol" }.value)
            assertEquals("Main", state.sessionName)
            assertTrue(state.sessions.isEmpty())
            assertNull(state.latest)
        }

    @Test
    fun `a connected gateway fills sessions, protocol and the latest message`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(
                    FakeGateway.sessionRow("agent:main:main", updatedAt = 5),
                    FakeGateway.sessionRow("agent:research:main", updatedAt = 10),
                )
            gateway.history = listOf(FakeGateway.historyMessage("assistant", "Ready when you are.", 1_700_000_000_000))
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = HomeViewModel(runtime, formatTime = { "23:04" })

            vm.connect()

            val state =
                withTimeout(5_000) {
                    vm.state.first { it.gatewayOnline && it.sessions.size == 2 && it.latest != null }
                }
            assertEquals("Main", state.sessionName)
            assertEquals(listOf("Main", "Research"), state.sessions.map { it.name })
            assertTrue(state.sessions.first().selected)
            assertEquals("Connected", state.liveState.first { it.label == "Gateway" }.value)
            assertEquals("5 · ws", state.liveState.first { it.label == "Protocol" }.value)
            assertEquals(LatestMessage("Main", "23:04", "Ready when you are."), state.latest)
        }

    @Test
    fun `a reply elsewhere shows an unread badge until that session is opened`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(FakeGateway.sessionRow("agent:main:main"), FakeGateway.sessionRow("agent:research:main"))
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = HomeViewModel(runtime)
            vm.connect()
            withTimeout(5_000) { vm.state.first { it.gatewayOnline && it.sessions.size == 2 } }

            gateway.pushChatEvent("run-x", "final", "elsewhere", sessionKey = "agent:research:main")

            val unread = withTimeout(5_000) { vm.state.first { s -> s.sessions.any { it.unread == 1 } } }
            val research = unread.sessions.first { it.name == "Research" }
            assertEquals(1, research.unread)
            assertFalse(research.selected)

            vm.selectSession(research)

            val switched =
                withTimeout(5_000) { vm.state.first { s -> s.sessions.first { it.name == "Research" }.selected } }
            assertEquals(0, switched.sessions.first { it.name == "Research" }.unread)
            assertEquals("Research", switched.sessionName)
        }

    @Test
    fun `a session hidden on the phone leaves the chips, the open one never does`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(
                    FakeGateway.sessionRow("agent:main:main", updatedAt = 5),
                    FakeGateway.sessionRow("agent:research:main", updatedAt = 10),
                )
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = HomeViewModel(runtime, formatTime = { "23:04" })
            vm.connect()
            withTimeout(5_000) { vm.state.first { it.gatewayOnline && it.sessions.size == 2 } }

            runtime.setSessionHidden("agent:research:main", hidden = true)
            runtime.setSessionHidden("agent:main:main", hidden = true)

            val hidden = withTimeout(5_000) { vm.state.first { it.sessions.size == 1 } }
            assertEquals(listOf("Main"), hidden.sessions.map { it.name })

            runtime.setSessionHidden("agent:research:main", hidden = false)
            withTimeout(5_000) { vm.state.first { it.sessions.size == 2 } }
        }
}
