package com.jsos.phone.ui

import com.jsos.core.openclaw.FakeGateway
import com.jsos.design.phone.screens.VoiceProvider
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.tts.TtsCatalog
import com.jsos.phone.tts.TtsProvider
import com.jsos.phone.tts.TtsSettings
import com.jsos.phone.tts.TtsVoice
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

class VoiceSettingsViewModelTest {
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
    fun `elevenlabs is set up from the card, the key never shows, voices come from the account`() =
        runBlocking<Unit> {
            runtime.voices = { listOf(TtsVoice("v1", "Rachel"), TtsVoice("v2", "Adam")) }
            val vm = VoiceSettingsViewModel(runtime)
            assertEquals(VoiceProvider.Device, withTimeout(5_000) { vm.state.first() }.provider)

            vm.selectProvider(VoiceProvider.ElevenLabs)
            vm.loadVoices()
            assertEquals(
                "Enter the ElevenLabs key first",
                withTimeout(5_000) {
                    vm.state.first { it.status.startsWith("Enter") }
                }.status,
            )

            vm.editKey("el-secret")
            vm.loadVoices()
            val loaded = withTimeout(5_000) { vm.state.first { it.voices.size == 2 && it.voiceId == "v1" } }
            assertEquals(listOf("el-secret"), runtime.voiceKeys)
            assertTrue(loaded.dirty)

            vm.selectVoice("v2")
            vm.save()
            val saved = withTimeout(5_000) { vm.state.first { !it.dirty } }
            assertEquals(
                TtsSettings(
                    provider = TtsProvider.ELEVENLABS,
                    elevenLabsKey = "el-secret",
                    elevenLabsVoiceId = "v2",
                    elevenLabsVoiceName = "Adam",
                ),
                runtime.ttsSettings.value,
            )
            assertTrue(saved.keyStored)
            assertEquals("", saved.apiKey)
            assertFalse(saved.toString().contains("el-secret"))
        }

    @Test
    fun `an empty key field keeps the stored key, and openai voices follow the model`() =
        runBlocking<Unit> {
            runtime.saveTtsSettings(TtsSettings(provider = TtsProvider.OPENAI, openAiKey = "oa-secret"))
            val vm = VoiceSettingsViewModel(runtime)
            val ready = withTimeout(5_000) { vm.state.first { it.provider == VoiceProvider.OpenAi } }
            assertEquals("In use · OpenAI · cedar", ready.status)
            assertTrue(ready.voices.any { it.id == "cedar" })

            vm.selectModel("tts-1")
            val legacy = withTimeout(5_000) { vm.state.first { it.model == "tts-1" } }
            assertEquals("coral", legacy.voiceId)
            assertFalse(legacy.voices.any { it.id == "cedar" })

            vm.save()
            withTimeout(5_000) { vm.state.first { !it.dirty } }
            assertEquals("oa-secret", runtime.ttsSettings.value.openAiKey)
            assertEquals("tts-1", runtime.ttsSettings.value.openAiModel)
        }

    @Test
    fun `Realtime starts with Cedar and keeps the selected supported voice and stored key`() =
        runBlocking<Unit> {
            val model = TtsCatalog.REALTIME_OPENAI_MODEL
            runtime.saveTtsSettings(
                TtsSettings(
                    provider = TtsProvider.OPENAI,
                    openAiKey = "oa-secret",
                    openAiModel = "tts-1",
                    openAiVoice = "ash",
                ),
            )
            val vm = VoiceSettingsViewModel(runtime)
            val initial = withTimeout(5_000) { vm.state.first { it.provider == VoiceProvider.OpenAi } }
            assertEquals("tts-1", initial.model)
            assertEquals("ash", initial.voiceId)
            assertTrue(model in initial.models)

            vm.selectModel(model)
            val selected = withTimeout(5_000) { vm.state.first { it.model == model } }
            assertEquals("cedar", selected.voiceId)
            assertEquals(
                listOf("alloy", "ash", "ballad", "coral", "echo", "sage", "shimmer", "verse", "marin", "cedar"),
                selected.voices.map { it.id },
            )
            assertEquals("tts-1", runtime.ttsSettings.value.openAiModel)

            vm.selectVoice("marin")
            withTimeout(5_000) { vm.state.first { it.voiceId == "marin" } }
            vm.selectModel(model)
            vm.save()
            assertEquals(model, runtime.ttsSettings.value.openAiModel)
            assertEquals("marin", runtime.ttsSettings.value.openAiVoice)
            assertEquals("oa-secret", runtime.ttsSettings.value.openAiKey)
        }

    @Test
    fun `home tells whether replies are read and by which voice`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.saveTtsSettings(TtsSettings(provider = TtsProvider.OPENAI, openAiKey = "oa-secret"))
            val home = HomeViewModel(runtime)
            val off = withTimeout(5_000) { home.state.first() }
            assertEquals("OFF", off.liveState.first { it.label == "TTS" }.value)
            assertEquals("Ready", off.liveState.first { it.label == "Voice" }.value)

            runtime.tts.setEnabled(true)
            val on =
                withTimeout(5_000) {
                    home.state.first { state ->
                        state.liveState.first { it.label == "TTS" }.value !=
                            "OFF"
                    }
                }
            assertEquals("ON · OpenAI · cedar", on.liveState.first { it.label == "TTS" }.value)
        }
}
