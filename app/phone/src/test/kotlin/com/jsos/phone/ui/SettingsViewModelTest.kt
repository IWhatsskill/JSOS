package com.jsos.phone.ui

import com.jsos.core.openclaw.FakeGateway
import com.jsos.design.phone.components.StatusTone
import com.jsos.design.phone.screens.HudCarrier
import com.jsos.design.phone.screens.HudDeviceState
import com.jsos.design.phone.screens.ReplyMode
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.core.RokidKeys
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.DiscoveredGlasses
import com.jsos.transport.rokid.HudLinkState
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {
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
    fun deviceRecoveryIsExplicitAndOnlyOfferedAfterRepeatedReadFailures() = runBlocking<Unit> {
        val vm = SettingsViewModel(runtime)
        val settings = runtime.settings.value
        runtime.identityReadFailures.value = 1
        vm.recoverDevice()
        assertEquals(0, runtime.repairs)
        runtime.identityReadFailures.value = 2
        withTimeout(5_000) { vm.state.first { it.gateway?.identityFailures == 2 } }
        assertEquals(0, runtime.repairs)
        vm.recoverDevice()
        withTimeout(5_000) { vm.state.first { it.gateway?.identityFailures == 0 } }
        assertEquals(1, runtime.repairs)
        assertEquals(settings, runtime.settings.value)
    }

    @Test
    fun `wake on stream, brightness on the direct link and forgetting the glasses reach the runtime`() =
        runBlocking<Unit> {
            runtime.hud.canReconnect = true
            val vm = SettingsViewModel(runtime)
            val hud = withTimeout(5_000) { vm.state.first { it.hud != null } }.hud!!
            assertTrue(hud.wakeOnStream)
            assertEquals(0, hud.brightness)
            assertTrue(hud.canForget)

            vm.setWakeOnStream(false)
            vm.setBrightness(7)
            withTimeout(5_000) { vm.state.first { it.hud?.wakeOnStream == false && it.hud?.brightness == 7 } }
            vm.forget()
            assertEquals(1, runtime.hud.forgets)

            // Over Hi Rokid the phone cannot set the brightness, and there is nothing to forget.
            runtime.hud.chooseCarrier(com.jsos.transport.rokid.CarrierKind.HI_ROKID)
            val hiRokid = withTimeout(5_000) { vm.state.first { it.hud?.brightness == null } }.hud!!
            assertEquals(false, hiRokid.canForget)
        }

    @Test
    fun `the voice row steps through the recognition languages`() =
        runBlocking<Unit> {
            val vm = SettingsViewModel(runtime)
            val first = withTimeout(5_000) { vm.state.first { row -> row.rows.any { it.section == "VOICE MATRIX" } } }
            assertTrue(
                first.rows
                    .first()
                    .detail
                    .startsWith("Deutsch · de-DE"),
            )

            vm.onRow("VOICE MATRIX")
            assertEquals("en-US", runtime.settings.value.locale)
            withTimeout(5_000) {
                vm.state.first {
                    it.rows
                        .first()
                        .detail
                        .startsWith("English (US)")
                }
            }
            vm.onRow("WATCH")
            assertEquals("en-US", runtime.settings.value.locale)
        }

    @Test
    fun `rokid keys are edited as a draft and saved through the runtime`() =
        runBlocking<Unit> {
            val vm = SettingsViewModel(runtime)
            val initial = requireNotNull(vm.state.first().hud)
            assertEquals("OFFLINE", initial.status)
            assertFalse(initial.credentialsSaved)
            assertEquals(HudCarrier.Direct, initial.carrier)
            assertTrue(
                vm.state.value.rows
                    .none { it.section == "HUD LINK" },
            )

            vm.editAccessKey("key-1")
            vm.editClientSecret("secret-1")
            val edited = withTimeout(5_000) { vm.state.first { it.hud?.clientSecret == "secret-1" } }
            assertEquals("key-1", edited.hud?.accessKey)
            assertEquals(RokidKeys(), runtime.hud.keys.value)

            vm.saveKeys()

            assertEquals(RokidKeys("key-1", "secret-1"), runtime.hud.keys.value)
            val saved = withTimeout(5_000) { vm.state.first { it.hud?.credentialsSaved == true } }
            // Stored keys leave the screen: no fields, no values, until CHANGE KEYS.
            assertFalse(requireNotNull(saved.hud).editingKeys)
            assertEquals("", saved.hud?.accessKey)
            assertEquals("", saved.hud?.clientSecret)

            vm.editKeys()

            val editing = withTimeout(5_000) { vm.state.first { it.hud?.editingKeys == true } }
            assertEquals("key-1", editing.hud?.accessKey)
            assertFalse(requireNotNull(editing.hud).keysRevealed)
            vm.toggleKeysVisible()
            withTimeout(5_000) { vm.state.first { it.hud?.keysRevealed == true } }
            vm.cancelKeys()
            val hidden = withTimeout(5_000) { vm.state.first { it.hud?.editingKeys == false } }
            assertEquals("", hidden.hud?.accessKey)
            assertFalse(requireNotNull(hidden.hud).keysRevealed)
        }

    @Test
    fun `scan results become device rows, pairing and the carrier choice reach the runtime`() =
        runBlocking<Unit> {
            runtime.hud.keys.value = RokidKeys("key", "secret")
            val vm = SettingsViewModel(runtime)
            assertTrue(vm.scan())
            assertEquals(1, runtime.hud.scans)
            val glasses = DiscoveredGlasses("Rokid Glasses", "AA:BB:CC:DD:7F:3A", -60, Any())
            runtime.hud.devices.value = listOf(glasses)

            val scanned = withTimeout(5_000) { vm.state.first { it.hud?.devices?.isNotEmpty() == true } }
            assertEquals(listOf(HudDeviceState("Rokid Glasses", "7F:3A")), scanned.hud?.devices)
            assertTrue(requireNotNull(scanned.hud).scanning)

            vm.pair(HudDeviceState("Rokid Glasses", "7F:3A"))
            assertEquals(glasses, runtime.hud.paired)

            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.DIRECT, "3.0.0-dev")
            val online = withTimeout(5_000) { vm.state.first { it.hud?.status == "ONLINE" } }
            assertTrue(requireNotNull(online.hud).connected)
            assertEquals("CXR-M direct · HUD 3.0.0-dev", online.hud?.detail)

            vm.chooseCarrier(HudCarrier.HiRokid)
            assertEquals(CarrierKind.HI_ROKID, runtime.hud.carrier.value)
            withTimeout(5_000) { vm.state.first { it.hud?.carrier == HudCarrier.HiRokid } }
            vm.connectHiRokid("token-1")
            assertEquals(listOf("token-1"), runtime.hud.tokens)
        }

    @Test
    fun `the card offers deployment only on a carrier that can, and reports what happened`() =
        runBlocking<Unit> {
            val vm = SettingsViewModel(runtime)
            assertTrue(requireNotNull(vm.state.first().hud).canDeploy)

            vm.startHud()
            assertEquals(1, runtime.hud.hudStarts)

            runtime.hud.canDeploy = false
            val without = SettingsViewModel(runtime)
            assertFalse(requireNotNull(without.state.first().hud).canDeploy)
        }

    @Test
    fun `reply mode mirrors the read-aloud switch and persists it`() =
        runBlocking<Unit> {
            val vm = SettingsViewModel(runtime)
            val initial = vm.state.first()
            assertEquals(ReplyMode.Text, initial.replyMode)
            assertFalse(initial.rows.any { it.section == "RESPONSE VOICE" })

            vm.setReplyMode(ReplyMode.Speak)

            withTimeout(5_000) { vm.state.first { it.replyMode == ReplyMode.Speak } }
            assertEquals(true, runtime.ttsEnabledSaved)

            vm.setReplyMode(ReplyMode.Text)

            withTimeout(5_000) { vm.state.first { it.replyMode == ReplyMode.Text } }
            assertEquals(false, runtime.ttsEnabledSaved)
        }

    @Test
    fun `the form starts in setup, saving stores the draft and connects`() =
        runBlocking<Unit> {
            val target = GatewaySettings.forGateway(gateway)
            val vm = SettingsViewModel(runtime)

            val initial = vm.state.first()
            val form = requireNotNull(initial.gateway)
            assertEquals("", form.host)
            assertEquals("SETUP", form.status)
            assertEquals(StatusTone.Off, form.tone)
            assertFalse(form.connected)
            assertEquals("3.0.0-test", initial.version)
            assertEquals("0123456789ab", form.deviceId)

            vm.editHost(target.host)
            vm.editToken(target.token)
            val edited = withTimeout(5_000) { vm.state.first { it.gateway?.token == target.token } }
            assertEquals(target.host, edited.gateway?.host)
            assertEquals(GatewaySettings(), runtime.settings.value)

            vm.save()

            assertEquals(target, runtime.settings.value)
            assertEquals(1, runtime.connects)
            val online = withTimeout(5_000) { vm.state.first { it.gateway?.status == "ONLINE" } }
            val onlineForm = requireNotNull(online.gateway)
            assertTrue(onlineForm.connected)
            assertEquals("ws · protocol 5", onlineForm.transport)

            vm.disconnect()

            val offline = withTimeout(5_000) { vm.state.first { it.gateway?.status == "OFFLINE" } }
            assertFalse(requireNotNull(offline.gateway).connected)
            assertEquals(1, runtime.disconnects)
        }

    @Test
    fun `a refused session list shows in SYSTEM LINK and goes with the next list`() =
        runBlocking<Unit> {
            val vm = SettingsViewModel(runtime)
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { vm.state.first { it.gateway?.status == "ONLINE" } }

            gateway.sessionsRefusal = "INVALID_REQUEST" to "missing scope: operator.read"
            client.refreshSessions()
            withTimeout(5_000) {
                vm.state.first { it.gateway?.sessionList == "INVALID_REQUEST: missing scope: operator.read" }
            }

            gateway.sessionsRefusal = null
            client.refreshSessions()
            withTimeout(5_000) { vm.state.first { it.gateway?.sessionList == null } }
        }

    @Test
    fun `pairing shows as pairing`() =
        runBlocking<Unit> {
            gateway.authMode = FakeGateway.AuthMode.PAIRING_REQUIRED
            gateway.enqueueUpgrade()
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = SettingsViewModel(runtime)

            runtime.connect()

            val pairing = withTimeout(5_000) { vm.state.first { it.gateway?.status == "PAIRING" } }
            assertEquals(StatusTone.Busy, requireNotNull(pairing.gateway).tone)
        }
}
