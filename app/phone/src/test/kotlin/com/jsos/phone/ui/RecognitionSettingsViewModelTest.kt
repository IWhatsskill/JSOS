package com.jsos.phone.ui

import com.jsos.core.openclaw.FakeGateway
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

class RecognitionSettingsViewModelTest {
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
    fun `choosing OpenAI asks for its key, SAVE stores the key for both voices and the choice with the words`() =
        runBlocking<Unit> {
            val vm = RecognitionSettingsViewModel(runtime)
            val first = withTimeout(5_000) { vm.state.first() }
            assertEquals(listOf("PHONE", "OPENAI", "ELEVENLABS"), first.options.map { it.name })
            assertFalse(first.needsKey)

            vm.choose("openai")
            val asking = withTimeout(5_000) { vm.state.first { it.choice == "openai" } }
            assertTrue(asking.needsKey)
            assertFalse(asking.keyStored)
            assertEquals("OpenAI needs its key", asking.status)

            vm.editKey("oa-key")
            vm.editWords("Mama, Tante Erna")
            assertTrue(
                withTimeout(5_000) { vm.state.first { it.words == "Mama, Tante Erna" && it.apiKey == "oa-key" } }.dirty,
            )
            vm.save()

            assertEquals("oa-key", runtime.ttsSettings.value.openAiKey)
            assertEquals("openai", runtime.recognition.value.choice)
            assertEquals("Mama, Tante Erna", runtime.recognition.value.words)
            val saved = withTimeout(5_000) { vm.state.first { !it.dirty } }
            assertEquals("Saved", saved.status)
            assertTrue(saved.keyStored)
            assertEquals("", saved.apiKey)
        }
}
