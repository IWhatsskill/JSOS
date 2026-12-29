package com.jsos.phone.ui

import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.ImageAttachment
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.Methods
import com.jsos.design.phone.screens.Author
import com.jsos.design.phone.screens.MessageKind
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.core.StagedPhoto
import com.jsos.phone.core.DEFAULT_PHOTO_PROMPT
import com.jsos.phone.voice.SpeechResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatViewModelTest {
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
    fun `phone mic shows only its own spoken portion until send and preserves a failed draft`() =
        runBlocking<Unit> {
            val vm = ChatViewModel(runtime)
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { vm.state.first { !it.offline && it.sessionReady } }
            vm.setComposer("Typed on Pixel")
            vm.dictate()
            runtime.speech.partial("…")
            assertEquals(null, runtime.phoneDictationPreview.state.value)
            runtime.speech.partial("spoken")
            val partial = withTimeout(5_000) { runtime.phoneDictationPreview.state.first { it?.text == "spoken" } }
            assertTrue(partial!!.listening)
            runtime.speech.deliver(SpeechResult.Text("spoken words"))
            withTimeout(5_000) { vm.state.first { it.composerText == "Typed on Pixel spoken words" } }
            assertEquals("spoken words", runtime.phoneDictationPreview.state.value?.text)
            assertFalse(runtime.phoneDictationPreview.state.value!!.listening)
            gateway.acknowledgeChatSend = false
            vm.send()
            val request = gateway.awaitRequest(Methods.CHAT_SEND)
            val echoId = checkNotNull(runtime.phoneDictationPreview.state.value?.localMessageId)
            assertEquals("spoken words", runtime.phoneDictationPreview.state.value?.text)
            assertTrue(client.messages.value.none { it.id == echoId })
            val requestId = request.getValue("id").jsonPrimitive.content
            gateway.pushRaw("""{"type":"res","id":"$requestId","ok":true,"payload":{"runId":"run-1"}}""")
            withTimeout(5_000) { vm.state.first { it.composerText.isEmpty() } }
            assertEquals("Typed on Pixel spoken words", client.messages.value.single { it.id == echoId }.content)
            assertEquals(null, runtime.phoneDictationPreview.state.value)

            // A follow-up can be sent while the first reply is active; a refusal restores the draft.
            vm.dictate()
            runtime.speech.deliver(SpeechResult.Text("spoken words"))
            withTimeout(5_000) { runtime.phoneDictationPreview.state.first { it?.text == "spoken words" } }
            vm.send()
            val followUp = gateway.awaitRequest(Methods.CHAT_SEND)
            val followUpId = followUp.getValue("id").jsonPrimitive.content
            gateway.pushRaw("""{"type":"res","id":"$followUpId","ok":false,"error":{"code":"INVALID_REQUEST","message":"Rejected"}}""")
            val failed = withTimeout(5_000) { vm.state.first { !it.sendPending && it.sendProblem != null } }
            assertEquals("spoken words", failed.composerText)
            assertEquals(null, runtime.phoneDictationPreview.state.value?.localMessageId)
        }

    @Test
    fun `editing or leaving the phone conversation invalidates its old mic callback`() =
        runBlocking<Unit> {
            val vm = ChatViewModel(runtime)
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            val initial = withTimeout(5_000) { vm.state.first { !it.offline && it.sessionReady } }
            vm.dictate()
            runtime.speech.partial("partial")
            withTimeout(5_000) { runtime.phoneDictationPreview.state.first { it != null } }
            vm.setComposer("manual edit")
            runtime.speech.deliver(SpeechResult.Text("late"))
            assertEquals(null, runtime.phoneDictationPreview.state.value)
            withTimeout(5_000) { vm.state.first { it.composerText == "manual edit" } }

            vm.dictate()
            vm.selectSession("agent:review:main")
            vm.selectSession(checkNotNull(initial.sessionKey))
            runtime.speech.deliver(SpeechResult.Text("late from another turn"))
            assertEquals(null, runtime.phoneDictationPreview.state.value)
            withTimeout(5_000) { vm.state.first { it.sessionKey == initial.sessionKey && it.composerText == "manual edit" } }
        }

    @Test
    fun `the camera button asks the glasses for a picture and reports back`() =
        runBlocking<Unit> {
            val vm = ChatViewModel(runtime)

            vm.takePhoto()

            assertEquals(1, runtime.hud.photos)
            assertEquals("photo sent", vm.lastPhoto.value)

            runtime.hud.photoSucceeds = false
            vm.takePhoto()
            assertEquals("the glasses are not linked", vm.lastPhoto.value)
        }

    @Test
    fun `the header switch turns speak mode on and off`() =
        runBlocking<Unit> {
            val vm = ChatViewModel(runtime)
            assertFalse(vm.state.first().speakReplies)

            vm.toggleSpeak()

            withTimeout(5_000) { vm.state.first { it.speakReplies } }
            assertEquals(true, runtime.ttsEnabledSaved)

            vm.toggleSpeak()

            withTimeout(5_000) { vm.state.first { !it.speakReplies } }
            assertEquals(false, runtime.ttsEnabledSaved)
        }

    @Test
    fun `repeated sends do not submit twice or clear a newer draft on acknowledgement`() = runBlocking<Unit> {
        val vm = ChatViewModel(runtime)
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        val initial = withTimeout(5_000) { vm.state.first { it.sessionReady && it.sessionKey != null } }
        gateway.acknowledgeChatSend = false
        vm.setComposer("first")
        vm.send()
        val request = gateway.awaitRequest(Methods.CHAT_SEND)
        withTimeout(5_000) { vm.state.first { it.sendPending } }
        vm.setComposer("second")
        vm.send()
        val id = request.getValue("id").jsonPrimitive.content
        gateway.pushRaw("""{"type":"res","id":"$id","ok":true,"payload":{"runId":"first-run"}}""")
        withTimeout(5_000) { vm.state.first { !it.sendPending && it.composerText == "second" } }
        assertEquals("second", vm.composerText(initial.gatewayFingerprint, initial.sessionKey))
        gateway.pushChatEvent("first-run", "final", "done")
        withTimeout(5_000) { vm.state.first { it.sessionReady && it.messages.any { m -> m.text == "done" } } }
        vm.setComposer("must not cross chats", initial.gatewayFingerprint, "other")
        vm.send(initial.gatewayFingerprint, "other")
        vm.send()
        val next = gateway.awaitRequest(Methods.CHAT_SEND)
        assertEquals("second", next.getValue("params").jsonObject.getValue("message").jsonPrimitive.content)
    }

    @Test
    fun imageHistoryHidesTheTransportLineInThePhoneBubble() = runBlocking<Unit> {
        gateway.history = listOf(kotlinx.serialization.json.Json.parseToJsonElement(
            """{"role":"assistant","id":"img","content":[{"type":"text","text":"Before.\n\nMEDIA:/example/sample.png\n\nAfter."},{"type":"image","artifactId":"sample"}]}""",
        ).jsonObject)
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        val vm = ChatViewModel(runtime)
        runtime.connect()
        val bubble = withTimeout(5_000) {
            vm.state.first { it.messages.any { row -> row.hasReplyImages } }.messages.first { it.hasReplyImages }
        }
        assertEquals("Before.\n\nAfter.", bubble.text)
        assertTrue(bubble.hasReplyImages)
    }

    @Test
    fun `sending streams the reply into the feed and clears the composer`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = ChatViewModel(runtime)
            assertTrue(vm.state.first().offline)
            runtime.connect()
            withTimeout(5_000) { vm.state.first { !it.offline && it.sessionReady } }

            vm.setComposer("What is on my calendar?")
            withTimeout(5_000) { vm.state.first { it.composerText == "What is on my calendar?" } }
            vm.send()

            val send = gateway.awaitRequest(Methods.CHAT_SEND)
            assertEquals(
                "What is on my calendar?",
                send["params"]
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonPrimitive
                    ?.contentOrNull,
            )
            val thinking = withTimeout(5_000) { vm.state.first { it.composerText.isEmpty() && it.messages.size == 2 } }
            assertEquals(Author.You, thinking.messages[0].author)
            assertEquals("YOU", thinking.messages[0].label)
            assertTrue(thinking.messages[1].streaming)
            assertFalse(thinking.sessionReady)

            gateway.pushChatEvent("run-1", "delta", "Two things")
            val streaming = withTimeout(5_000) { vm.state.first { it.messages.lastOrNull()?.text == "Two things" } }
            assertTrue(streaming.messages.last().streaming)
            assertEquals("MAIN", streaming.messages.last().label)

            gateway.pushChatEvent("run-1", "final", "Two things tomorrow.")
            val done =
                withTimeout(5_000) {
                    vm.state.first { it.sessionReady && it.messages.lastOrNull()?.text == "Two things tomorrow." }
                }
            assertEquals(2, done.messages.size)
            assertFalse(done.messages.last().streaming)
            assertFalse(done.hasOlder)
        }

    @Test
    fun steerSendsExactlyOnceAndTypedStopTargetsTheOriginalTurn() = runBlocking<Unit> {
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        val vm = ChatViewModel(runtime)
        runtime.connect()
        withTimeout(5_000) { vm.state.first { it.sessionReady && it.sessionKey != null } }
        vm.setComposer("First")
        vm.send()
        withTimeout(5_000) { vm.state.first { !it.sessionReady && !it.sendPending && it.composerText.isEmpty() } }
        gateway.pushChatEvent("run-1", "delta", "Reading")
        withTimeout(5_000) { vm.state.first { it.messages.any { m -> m.text == "Reading" } } }
        vm.setComposer("Adjust")
        vm.send(steer = true)
        withTimeout(5_000) { vm.state.first { !it.sendPending && it.messages.any { m -> m.text == "Adjust" } } }
        assertEquals(2, gateway.chatSends.size)
        assertEquals("steer", gateway.chatSends.last().getValue("queueMode").jsonPrimitive.content)
        assertTrue(gateway.chatAborts.isEmpty())
        vm.setComposer("/stop")
        vm.send()
        withTimeout(5_000) { vm.state.first { !it.sendPending && it.composerText.isEmpty() &&
            (gateway.chatAborts.isNotEmpty() || gateway.chatSends.size > 2) } }
        assertEquals(2, gateway.chatSends.size)
        assertEquals("run-1", gateway.chatAborts.single().getValue("runId").jsonPrimitive.content)
        assertTrue(vm.state.value.messages.none { it.text == "/stop" })
        gateway.pushChatEvent("run-1", "aborted", "")
        withTimeout(5_000) { vm.state.first { it.sessionReady } }
    }

    @Test
    fun rejectedStopKeepsTheDraftAndDoesNotInterruptTheStream() = runBlocking<Unit> {
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        val vm = ChatViewModel(runtime)
        runtime.connect()
        withTimeout(5_000) { vm.state.first { it.sessionReady && it.sessionKey != null } }
        vm.setComposer("First")
        vm.send()
        withTimeout(5_000) { vm.state.first { !it.sessionReady && !it.sendPending && it.composerText.isEmpty() } }
        gateway.abortResult = false
        vm.setComposer("/stop")
        vm.send()
        val state = withTimeout(5_000) { vm.state.first { !it.sendPending && it.sendProblem != null } }
        assertEquals("/stop", state.composerText)
        assertFalse(state.sessionReady)
        assertEquals(1, gateway.chatAborts.size)
        assertEquals(1, gateway.chatSends.size)
        gateway.pushChatEvent("run-1", "final", "complete")
        withTimeout(5_000) { vm.state.first { it.sessionReady && it.messages.any { m -> m.text == "complete" } } }
    }

    @Test
    fun `slash commands are sent and rendered as commands`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = ChatViewModel(runtime)
            runtime.connect()
            withTimeout(5_000) { vm.state.first { it.sessionReady } }

            vm.setComposer("/reset")
            withTimeout(5_000) { vm.state.first { it.composerText == "/reset" } }
            vm.send()

            val send = gateway.awaitRequest(Methods.CHAT_SEND)
            assertEquals(
                "/reset",
                send["params"]
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonPrimitive
                    ?.contentOrNull,
            )
            val state = withTimeout(5_000) { vm.state.first { it.messages.isNotEmpty() } }
            assertEquals(MessageKind.Command, state.messages.first().kind)
        }

    @Test
    fun `the model row offers the gateway's models and a choice goes out as a slash command`() =
        runBlocking<Unit> {
            gateway.models = FakeGateway.modelsPayload()
            gateway.sessions =
                listOf(
                    JsonObject(
                        FakeGateway.sessionRow("agent:main:main") +
                            mapOf(
                                "modelProvider" to JsonPrimitive("anthropic"),
                                "model" to JsonPrimitive("claude-opus-5"),
                                "thinkingLevel" to JsonPrimitive("high"),
                                "fastMode" to JsonPrimitive(false),
                            ),
                    ),
                )
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.setModelHidden("anthropic/claude-opus-5", hidden = true)
            val vm = ChatViewModel(runtime)
            runtime.connect()

            val offered =
                withTimeout(5_000) {
                    vm.state.first { state -> state.models.any { it.label == "Claude Opus 5" && it.selected } }
                }
            val activeModel = offered.models.single { it.selected }
            assertEquals("anthropic/claude-opus-5", activeModel.ref)
            assertTrue(activeModel.hidden)
            assertEquals("Claude Opus 5", offered.model)
            assertEquals("high", offered.thinkingLevel)
            assertEquals("off", offered.fastMode)

            vm.showModel(activeModel.ref)
            val restored =
                withTimeout(5_000) {
                    vm.state.first { state -> state.models.any { it.ref == activeModel.ref && !it.hidden } }
                }
            assertEquals(activeModel.ref, restored.models.single { it.selected }.ref)
            vm.selectModel("openai/gpt-5.5")

            val send = gateway.awaitRequest(Methods.CHAT_SEND)
            assertEquals(
                "/model openai/gpt-5.5",
                send["params"]
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonPrimitive
                    ?.contentOrNull,
            )
        }

    @Test
    fun `agent selection keeps drafts with the session and excludes hidden routes`() =
        runBlocking<Unit> {
            val main = "agent:main:main"
            val visible = "agent:review:main"
            val hidden = "agent:review:work"
            gateway.sessions = listOf(
                FakeGateway.sessionRow(main, updatedAt = 1),
                FakeGateway.sessionRow(visible, updatedAt = 2),
                FakeGateway.sessionRow(hidden, updatedAt = 3),
            )
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.setSessionHidden(hidden, hidden = true)
            val vm = ChatViewModel(runtime)
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.refreshSessions()
            withTimeout(5_000) { vm.state.first { it.agents.any { agent -> agent.name == "Review" } && it.sessions.size == 3 } }
            vm.setComposer("First draft")
            vm.selectAgent("review")
            val other = withTimeout(5_000) { vm.state.first { it.sessionKey == visible } }
            assertEquals("", other.composerText)
            assertEquals("Review", other.agentName)
            vm.setComposer("Second draft")
            vm.selectAgent("main")
            withTimeout(5_000) { vm.state.first { it.sessionKey == main && it.composerText == "First draft" } }
            vm.selectAgent("review")
            withTimeout(5_000) { vm.state.first { it.sessionKey == visible && it.composerText == "Second draft" } }
        }

    @Test
    fun `an agent can be selected when its only session is hidden`() =
        runBlocking<Unit> {
            val main = "agent:main:main"
            val review = "agent:review:main"
            gateway.sessions = listOf(FakeGateway.sessionRow(main), FakeGateway.sessionRow(review))
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.setSessionHidden(review, hidden = true)
            val vm = ChatViewModel(runtime)
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.refreshSessions()

            val choices = withTimeout(5_000) { vm.state.first { it.sessionKey == main && it.sessions.size == 2 } }
            assertTrue(choices.agents.single { it.id == "review" }.enabled)
            assertTrue(choices.sessions.single { it.key == review }.hidden)

            vm.selectSession(review)
            assertEquals(main, client.currentSessionKey.value)
            vm.selectAgent("review")

            val selected = withTimeout(5_000) { vm.state.first { it.sessionKey == review } }
            assertEquals("review", selected.agents.single { it.selected }.id)
            assertTrue(selected.sessions.single { it.key == review }.hidden)
            assertEquals(setOf(review), runtime.hiddenSessions.value)
        }

    @Test
    fun `the session row switches, hides and shows sessions`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(
                    FakeGateway.sessionRow("agent:main:main", updatedAt = 5),
                    FakeGateway.sessionRow("agent:research:main", updatedAt = 10),
                )
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = ChatViewModel(runtime)
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.refreshSessions()

            val listed = withTimeout(5_000) { vm.state.first { it.sessions.size == 2 } }
            assertEquals("open", listed.sessions.single { it.selected }.detail)
            assertTrue(listed.sessions.none { it.hidden })

            vm.hideSession("agent:research:main")
            val hidden = withTimeout(5_000) { vm.state.first { state -> state.sessions.any { it.hidden } } }
            assertEquals("agent:research:main", hidden.sessions.single { it.hidden }.key)

            client.switchSession("agent:research:main", loadHistory = false)
            val opened =
                withTimeout(5_000) {
                    vm.state.first { state -> state.sessions.any { it.key == "agent:research:main" && it.selected } }
                }
            val activeSession = opened.sessions.single { it.selected }
            assertTrue(activeSession.hidden)
            assertEquals(activeSession.name, opened.sessionName)

            vm.showSession("agent:research:main")
            withTimeout(5_000) { vm.state.first { state -> state.sessions.none { it.hidden } } }

            vm.selectSession("agent:main:main")
            withTimeout(5_000) { client.currentSessionKey.first { it == "agent:main:main" } }
        }

    @Test
    fun `phone attachments stay in the originating conversation and can send without text`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = ChatViewModel(runtime)
            runtime.connect()
            withTimeout(5_000) { vm.state.first { it.sessionReady && it.sessionKey != null } }
            val first = requireNotNull(vm.attachmentOwner())
            val image = StagedPhoto(ImageAttachment("AAAA", "phone-photo.jpg"), preview = "test-preview")
            assertTrue(vm.stagePhonePhoto(first, image))
            vm.takePhoto()
            client.switchSession("other-session", loadHistory = false)
            assertFalse(requireNotNull(runtime.pendingGlassesResult)(image))
            assertTrue(runtime.stagedPhotos.value.isEmpty())
            assertFalse(vm.stagePhonePhoto(first, image))
            assertFalse(vm.insertAttachmentText(first, "old location"))
            withTimeout(5_000) { vm.state.first { it.sessionKey == "other-session" && it.pendingPhotos == 0 } }
            client.switchSession(first.session, loadHistory = false)
            withTimeout(5_000) { vm.state.first { it.sessionKey == first.session && it.pendingPhotos == 1 } }
            vm.send()
            val params = requireNotNull(gateway.awaitRequest(Methods.CHAT_SEND)["params"]?.jsonObject)
            assertEquals(first.session, params["sessionKey"]?.jsonPrimitive?.contentOrNull)
            assertEquals(DEFAULT_PHOTO_PROMPT, params["message"]?.jsonPrimitive?.contentOrNull)
            assertEquals(1, params["attachments"]?.jsonArray?.size)
            withTimeout(5_000) { while (runtime.notedPhotos.isEmpty()) delay(10) }
            assertEquals(DEFAULT_PHOTO_PROMPT to listOf("test-preview"), runtime.notedPhotos.single())
            assertEquals(DEFAULT_PHOTO_PROMPT, client.messages.value.last { it.role == Role.User }.content)
        }

    @Test fun delayedGlassesResultNeverAppearsInOrSendsFromAnotherChat() = runBlocking<Unit> {
        val vm = ChatViewModel(runtime)
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        withTimeout(5_000) { vm.state.first { it.sessionReady && it.sessionKey != null } }
        val origin = requireNotNull(vm.attachmentOwner())
        vm.selectSession("other-session")
        withTimeout(5_000) { vm.state.first { it.sessionKey == "other-session" && it.sessionReady } }
        runtime.photos.stage(StagedPhoto(ImageAttachment("R0xBU1NFUw==","camera.jpg"), owner = origin))
        vm.setComposer("Nur dieser Text")
        vm.send()
        val send = gateway.awaitRequest(Methods.CHAT_SEND).getValue("params").jsonObject
        assertTrue(send["attachments"]?.jsonArray.isNullOrEmpty())
        assertEquals(0, vm.state.value.pendingPhotos)
        vm.selectSession(origin.session)
        withTimeout(5_000) { vm.state.first { it.sessionKey == origin.session && it.pendingPhotos == 1 } }
    }

    @Test fun rejectedMixedPhotoBatchReturnsOnlyToTheSendingChatAndCanBeRetried() = runBlocking<Unit> {
        val vm = ChatViewModel(runtime)
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        val first = withTimeout(5_000) { vm.state.first { it.sessionReady && it.sessionKey != null } }
        val owner = requireNotNull(vm.attachmentOwner())
        val glasses = StagedPhoto(ImageAttachment("R0xBU1NFUw==", "glasses.jpg"), owner = owner)
        val phone = StagedPhoto(ImageAttachment("UEhPTkU=", "pixel.jpg"))
        assertTrue(runtime.photos.stage(glasses))
        assertTrue(vm.stagePhonePhoto(owner, phone))
        vm.setComposer("Bilder aus A")
        gateway.acknowledgeChatSend = false
        vm.send()
        val failed = gateway.awaitRequest(Methods.CHAT_SEND)
        vm.selectSession("other-session")
        withTimeout(5_000) { vm.state.first { it.sessionKey == "other-session" && it.pendingPhotos == 0 } }
        val id = failed.getValue("id").jsonPrimitive.content
        gateway.pushRaw("""{"type":"res","id":"$id","ok":false,"error":{"code":"UNAVAILABLE","message":"test rejection"}}""")
        withTimeout(5_000) { runtime.phonePhotoDrafts.photos.first { it[owner]?.size == 1 } }
        assertEquals("", vm.composerText(first.gatewayFingerprint,"other-session"))
        assertEquals(null, vm.state.value.sendProblem)
        withTimeout(5_000) { runtime.stagedPhotos.first { list -> list.singleOrNull()?.owner == owner } }
        assertEquals(0, vm.state.value.pendingPhotos)

        vm.selectSession(requireNotNull(first.sessionKey))
        withTimeout(5_000) { vm.state.first { it.sessionReady && it.pendingPhotos == 2 && it.sendProblem != null } }
        assertEquals("Bilder aus A",vm.state.value.composerText)
        gateway.acknowledgeChatSend = true
        vm.send()
        val retry = gateway.awaitRequest(Methods.CHAT_SEND).getValue("params").jsonObject
        assertEquals(first.sessionKey, retry.getValue("sessionKey").jsonPrimitive.content)
        assertEquals(2, retry.getValue("attachments").jsonArray.size)
        withTimeout(5_000) { vm.state.first { !it.sendPending && it.pendingPhotos == 0 && it.sendProblem == null } }
    }

    @Test
    fun `a staged photo goes with the next message, not with a command, and can be dropped`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            val vm = ChatViewModel(runtime)
            val home = HomeViewModel(runtime)
            runtime.connect()
            withTimeout(5_000) { vm.state.first { it.sessionReady } }

            runtime.photos.stage(StagedPhoto(ImageAttachment("AAAA", "glasses-photo.jpg"), owner = requireNotNull(vm.attachmentOwner())))
            withTimeout(5_000) { vm.state.first { it.pendingPhotos == 1 } }
            withTimeout(5_000) { home.state.first { it.pendingPhotos == 1 } }

            vm.setComposer("Was ist das?")
            withTimeout(5_000) { vm.state.first { it.composerText == "Was ist das?" } }
            vm.send()

            val send = gateway.awaitRequest(Methods.CHAT_SEND)
            assertEquals("Was ist das?", send["params"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull)
            val attachments = send["params"]?.jsonObject?.get("attachments")?.jsonArray
            assertEquals(1, attachments?.size)
            withTimeout(5_000) { vm.state.first { it.pendingPhotos == 0 } }
            withTimeout(5_000) { while (runtime.notedPhotos.isEmpty()) delay(10) }
            assertEquals("Was ist das?", runtime.notedPhotos.single().first)

            runtime.photos.stage(StagedPhoto(ImageAttachment("BBBB", "glasses-photo.jpg"), owner = requireNotNull(vm.attachmentOwner())))
            withTimeout(5_000) { vm.state.first { it.pendingPhotos == 1 } }
            vm.dropPhoto()
            withTimeout(5_000) { vm.state.first { it.pendingPhotos == 0 } }
        }

    @Test fun pendingQuestionDoesNotStealTheAssistantStreamingCursor() = runBlocking<Unit> {
        val vm = ChatViewModel(runtime)
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        withTimeout(5_000) { vm.state.first { !it.offline && it.sessionReady } }
        vm.setComposer("First")
        vm.send()
        gateway.awaitRequest(Methods.CHAT_SEND)
        withTimeout(5_000) {
            vm.state.first { ui ->
                !ui.sessionReady && !ui.sendPending && ui.composerText.isEmpty() &&
                    ui.messages.any { it.author == Author.You && it.text == "First" }
            }
        }
        gateway.pushChatEvent("run-1", "delta", "Working")
        withTimeout(5_000) { vm.state.first { state -> state.messages.any { it.text == "Working" && it.streaming } } }
        vm.setComposer("Another question")
        vm.send()
        vm.send()
        withTimeout(5_000) { vm.state.first { state -> state.messages.any { it.text == "Another question" } } }
        gateway.pushChatEvent("run-1", "delta", "Working further")
        val state = withTimeout(5_000) { vm.state.first { feed -> feed.messages.any { it.text == "Working further" } } }
        assertTrue(state.messages.single { it.text == "Working further" }.streaming)
        assertEquals("Queued", state.messages.single { it.text == "Another question" }.delivery)
        vm.setComposer("Not submitted")
        gateway.pushChatEvent("run-1", "final", "First answer")
        gateway.pushChatEvent("run-2", "final", "Second answer")
        val done = withTimeout(5_000) { vm.state.first { feed -> feed.messages.any { it.text == "Second answer" } } }
        assertEquals("Not submitted", done.composerText)
        assertEquals(2, gateway.chatSends.size)
        assertEquals("followup", gateway.chatSends.last()["queueMode"]?.jsonPrimitive?.content)
        assertEquals("Answered", done.messages.single { it.text == "Another question" }.delivery)
    }
}
