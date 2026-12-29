package com.jsos.phone.hud

import com.jsos.core.hud.document.HudChatHeader
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudPatch
import com.jsos.core.hud.document.HudPatchPart
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.openclaw.ApprovalKind
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.Methods
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.PendingApproval
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionInfo
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.extension.phone.ExtensionHudEntry
import com.jsos.extension.phone.ExtensionHudView
import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.ui.MainDispatcherRule
import com.jsos.phone.ui.TestRuntime
import com.jsos.phone.ui.awaitRequest
import com.jsos.phone.ui.feedNow
import com.jsos.phone.ui.forGateway
import com.jsos.phone.ui.linkNow
import com.jsos.phone.ui.testClient
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class HudProjectionTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeGateway()

    // CoreContainer serializes HUD projection on Main.immediate; keep real time and the same ordering here.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val client = testClient(scope)
    private val runtime = TestRuntime(client)
    private val sent = CopyOnWriteArrayList<HudDocument>()
    private val photoNotesFlow = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    private val projection =
        HudProjection(
            client = client,
            peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
            send = {
                sent += it
                true
            },
            scope = scope,
            clock = { 1_700_000_000_000L },
            debounceMs = 30,
        )

    @After
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    private fun messagesOf(document: HudDocument) = (document.root as Panel).children.filterIsInstance<Message>()

    private fun stripOf(document: HudDocument) = (document.root as Panel).children.first() as TopStrip

    private suspend fun awaitDocument(predicate: (HudDocument) -> Boolean): HudDocument = awaitDocument(sent, predicate)

    private suspend fun awaitDocument(
        documents: List<HudDocument>,
        predicate: (HudDocument) -> Boolean,
    ): HudDocument =
        withTimeout(5_000) {
            while (documents.none(predicate)) delay(10)
            documents.last(predicate)
        }

    @Test
    fun `the glasses carry whole replies and get changes as patches, the whole document on request`() =
        runBlocking<Unit> {
            val patches = CopyOnWriteArrayList<HudPatch>()
            val glasses =
                HudProjection(
                    client = client,
                    peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
                    menu = flowOf(HudMenuState()),
                    photoNotes = photoNotesFlow,
                    send = {
                        sent += it
                        true
                    },
                    sendPatch = {
                        patches += it
                        true
                    },
                    scope = scope,
                    clock = { 1_700_000_000_000L },
                    debounceMs = 30,
                )
            val long = "Satz. ".repeat(300)
            photoNotesFlow.value = emptyMap()
            client.appendLocalMessage(Role.Assistant, long, voice = false)
            glasses.start()
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")

            // The first document goes whole, with the reply whole (the watch would cut it at 320).
            val first = awaitDocument { doc -> messagesOf(doc).isNotEmpty() }
            assertEquals(long.trim(), messagesOf(first).single().text)

            // The next change travels as a patch that copies the reply.
            client.appendLocalMessage(Role.User, "Danke", voice = false)
            val patch =
                withTimeout(5_000) {
                    while (patches.isEmpty()) delay(10)
                    patches.last()
                }
            val applied = patch.applyTo(first)!!
            assertEquals(listOf(long.trim(), "Danke"), messagesOf(applied).map { it.text })
            assertTrue(patch.parts.any { it is HudPatchPart.Copy })

            // The photos sent with a message stand on it (2.x), found by the message's id.
            val danke = client.messages.value.last()
            photoNotesFlow.value = mapOf(danke.id to listOf("AAAA"))
            withTimeout(5_000) {
                while (patches.none { patch ->
                        patch.parts.any {
                            (it as? HudPatchPart.Put)?.node.let { node ->
                                node is Message &&
                                    node.thumbnails == listOf("AAAA")
                            }
                        }
                    }
                ) {
                    delay(10)
                }
            }

            // Glasses that missed the base ask; the next document goes whole again.
            val whole = sent.size
            glasses.resync()
            withTimeout(5_000) { while (sent.size == whole) delay(10) }
            assertEquals(listOf(long.trim(), "Danke"), messagesOf(sent.last()).map { it.text })
        }

    @Test
    fun incomingImageKeepsBothParagraphsWithoutTheLocalFileDirective() = runBlocking<Unit> {
        val mode = MutableStateFlow(HudDisplay(layout = HudLayouts.ROKID_CHAT))
        val chat = HudProjection(
            client,
            runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
            menu = flowOf(HudMenuState()),
            display = mode,
            photoNotes = photoNotesFlow,
            send = sent::add,
            scope = scope,
            debounceMs = 20,
        )
        gateway.history = listOf(kotlinx.serialization.json.Json.parseToJsonElement(
            """{"role":"assistant","id":"img","content":[{"type":"text","text":"Before.\n\nMEDIA:/example/sample.png\n\nAfter."},{"type":"image","artifactId":"sample"}]}""",
        ) as kotlinx.serialization.json.JsonObject)
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        val row = withTimeout(5_000) {
            client.messages.first { items -> items.any { it.images.isNotEmpty() } }.first { it.images.isNotEmpty() }
        }
        photoNotesFlow.value = mapOf(row.id to listOf("AAAA"))
        chat.start()
        runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
        for (layout in listOf(HudLayouts.ROKID_CHAT, HudLayouts.GLANCE)) {
            mode.value = mode.value.copy(layout = layout)
            val doc = awaitDocument { it.view.layout == layout && messagesOf(it).any { m -> m.thumbnails.isNotEmpty() } }
            val image = messagesOf(doc).single { it.thumbnails.isNotEmpty() }
            assertEquals("Before.\n\nAfter.", image.text)
            assertEquals(listOf("AAAA"), image.thumbnails)
        }
        photoNotesFlow.value = mapOf(row.id to emptyList())
        val failed = awaitDocument { messagesOf(it).any { m -> m.text.contains("Image unavailable") } }
        assertTrue(messagesOf(failed).none { it.text.contains("MEDIA:") })
    }

    @Test
    fun `frame and free view keep three backend paragraphs and the older transcript`() =
        runBlocking<Unit> {
            val chosen = MutableStateFlow(HudDisplay(layout = HudLayouts.ROKID_CHAT))
            val chat =
                HudProjection(
                    client,
                    runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
                    menu = flowOf(HudMenuState()),
                    display = chosen,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 20,
                )
            val answer = "**First paragraph.**\n\nSecond paragraph.\n\nThird paragraph."
            client.appendLocalMessage(Role.Assistant, "Earlier reply", voice = false)
            client.appendLocalMessage(Role.Assistant, answer, voice = false)
            chat.start()
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            for (mode in listOf(HudLayouts.ROKID_CHAT, HudLayouts.GLANCE)) {
                chosen.value = chosen.value.copy(layout = mode)
                val document = awaitDocument { it.view.layout == mode && messagesOf(it).size == 2 }
                assertTrue(document.view.focusLatestReply)
                assertEquals(
                    listOf("Earlier reply", "First paragraph.\n\nSecond paragraph.\n\nThird paragraph."),
                    messagesOf(document).map(Message::text),
                )
            }
        }

    @Test
    fun `nothing leaves while the glasses are not linked, then the conversation follows the feed`() =
        runBlocking<Unit> {
            projection.start()
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            delay(150)
            assertTrue(sent.isEmpty())

            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            val first = awaitDocument { true }
            assertEquals(1, first.revision)
            assertEquals(Pulse.READY, stripOf(first).pulse)
            assertTrue(stripOf(first).meta.startsWith("[OK] | "))

            assertTrue(client.sendMessage("Was steht morgen an?"))
            gateway.awaitRequest(Methods.CHAT_SEND)
            val asked = awaitDocument { doc -> messagesOf(doc).any { it.text == "Was steht morgen an?" } }
            // The own entry is RECENT; while the agent thinks a "…" entry follows it.
            val own = messagesOf(asked).first { it.text == "Was steht morgen an?" }
            assertEquals(MessageKind.RECENT, own.tier)
            assertEquals("YOU", own.label)

            gateway.pushChatEvent("run-1", "delta", "Zwei **Termine**")
            val streaming =
                awaitDocument { doc ->
                    messagesOf(
                        doc,
                    ).lastOrNull()?.let { it.tier == MessageKind.STREAMING && it.text == "Zwei Termine" } ==
                        true
                }
            assertEquals(Pulse.THINK, stripOf(streaming).pulse)

            gateway.pushChatEvent("run-1", "final", "Zwei Termine, Zahnarzt und Review.")
            val done =
                awaitDocument { doc ->
                    messagesOf(doc).lastOrNull()?.text == "Zwei Termine, Zahnarzt und Review."
                }
            // 2.x: the newest entry is drawn brighter than the ones before it.
            assertEquals(MessageKind.RECENT, messagesOf(done).last().tier)
            assertEquals(MessageKind.OLDER, messagesOf(done).first().tier)
            assertEquals(Pulse.READY, stripOf(done).pulse)
            assertTrue(done.revision > streaming.revision)
            assertEquals(sent.map { it.revision }.sorted(), sent.map { it.revision })
        }

    @Test
    fun `while a call runs the glasses show what is being said, and drop it when the call ends`() =
        runBlocking<Unit> {
            val talking = MutableStateFlow(false)
            val spoken = MutableStateFlow<Pair<String, String>?>(null)
            val documents = CopyOnWriteArrayList<HudDocument>()
            val call =
                HudProjection(
                    client = client,
                    peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
                    talking = talking,
                    menu = MutableStateFlow(HudMenuState()),
                    spoken = spoken,
                    send = {
                        documents += it
                        true
                    },
                    scope = scope,
                    clock = { 1_700_000_000_000L },
                    debounceMs = 30,
                )
            call.start()
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            awaitDocument(documents) { true }

            // The call starts and the wearer speaks: the line stands on the glasses right away.
            talking.value = true
            spoken.value = "user" to "Wie wird das Wetter morgen"
            val heard =
                awaitDocument(documents) { doc -> messagesOf(doc).any { it.text == "Wie wird das Wetter morgen" } }
            val spokenEntry = messagesOf(heard).last()
            assertEquals("YOU", spokenEntry.label)
            assertEquals(MessageKind.STREAMING, spokenEntry.tier)
            assertEquals(Pulse.LIVE, stripOf(heard).pulse)
            assertTrue((heard.root as Panel).talkVisual)

            // The answer replaces it; only ever one live line.
            spoken.value = "assistant" to "Morgen bleibt es trocken"
            val answered =
                awaitDocument(documents) { doc -> messagesOf(doc).any { it.text == "Morgen bleibt es trocken" } }
            assertEquals(MessageKind.STREAMING, messagesOf(answered).last().tier)
            assertTrue(messagesOf(answered).none { it.text == "Wie wird das Wetter morgen" })

            // The call ends: nothing of it stays on the glasses.
            val mark = documents.size
            talking.value = false
            val ended =
                withTimeout(5_000) {
                    while (documents.size <= mark) delay(10)
                    documents.last()
                }
            assertEquals(Pulse.READY, stripOf(ended).pulse)
            assertTrue(!(ended.root as Panel).talkVisual)
            assertTrue(messagesOf(ended).none { it.text == "Morgen bleibt es trocken" })
        }

    @Test
    fun `reading a chat reply yields to dictation and navigation and returns its text on stop`() =
        runBlocking<Unit> {
            val reading = MutableStateFlow<HudReadingSource?>(null)
            val dictation = MutableStateFlow(HudDictation())
            val menuState = MutableStateFlow(HudMenuState(talkVisualLabel = "Face", talkVisualEnabled = true))
            client.appendLocalMessage(Role.Assistant, "Answer in the chat", voice = false)
            val surface =
                HudProjection(
                    client = client,
                    peer = flowOf("glasses"),
                    menu = menuState,
                    reading = reading,
                    dictation = dictation,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            val initial = awaitDocument { messagesOf(it).any { m -> m.text == "Answer in the chat" } }
            assertTrue(!(initial.root as Panel).talkVisual)

            suspend fun after(
                previous: HudDocument,
                visible: Boolean,
            ) = awaitDocument {
                it.revision > previous.revision && (it.root as Panel).talkVisual == visible
            }
            val key = client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION
            reading.value = HudReadingSource.Chat(key)
            val started = after(initial, true)
            assertTrue(!surface.build(client.linkNow().copy(sessionKey = "other-chat"), client.feedNow()).talkVisual)

            dictation.value = HudDictation(listening = true)
            val listening = after(started, false)
            dictation.value = HudDictation()
            val resumed = after(listening, true)
            surface.openMenu()
            val menu = after(resumed, false)
            surface.toContent()
            val content = after(menu, true)

            menuState.value = menuState.value.copy(talkVisualEnabled = false)
            val disabled = after(content, false)
            menuState.value = menuState.value.copy(talkVisualEnabled = true)
            val enabled = after(disabled, true)
            reading.value = null
            val stopped = after(enabled, false)
            assertEquals("Answer in the chat", messagesOf(stopped).last().text)
        }

    @Test
    fun `a local spoken reply is not flashed as text before its audio and comes back on stop`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            runtime.tts.setEnabled(true)
            val notice = MutableStateFlow<String?>(null)
            val surface =
                HudProjection(
                    client = client,
                    peer = flowOf("glasses"),
                    reading = runtime.tts.readingSource,
                    queuedReading = runtime.tts.queuedReading,
                    notice = notice,
                    menu = flowOf(HudMenuState(speaking = true, talkVisualEnabled = true, talkVisualLabel = "Face")),
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            assertTrue(client.sendMessage("Count"))
            gateway.awaitRequest(Methods.CHAT_SEND)
            awaitDocument { messagesOf(it).any { m -> m.text == "Count" } }
            gateway.pushChatEvent("run-1", "delta", "Answer in progress")
            withTimeout(5_000) { client.messages.first { list -> list.any { it.content == "Answer in progress" } } }
            val drafting = surface.build(client.linkNow(), client.feedNow())
            assertTrue(drafting.children.filterIsInstance<Message>().none { it.text == "Answer in progress" })
            assertTrue(!drafting.talkVisual)

            gateway.pushChatEvent("run-1", "final", "Answer in full")
            withTimeout(5_000) { runtime.tts.queuedReading.first { it != null } }
            // A fallback notice may outlast a short answer; the actual reading still gets the screen.
            notice.value = "Device voice"
            val waiting = awaitDocument { messagesOf(it).any { m -> m.text == "Device voice" } }
            assertTrue(!(waiting.root as Panel).readingVisual)
            assertTrue(messagesOf(waiting).none { it.text == "Answer in full" })
            assertTrue(messagesOf(waiting).any { it.text == "Count" })
            // The queue is published before routing and before the fake registers its first-word callback.
            withTimeout(5_000) { while ("Answer in full" !in runtime.ttsEngine.spoken) delay(5) }
            runtime.ttsEngine.playFirstWord()
            withTimeout(5_000) { runtime.tts.readingSource.first { it != null } }
            val audible = awaitDocument { it.revision > waiting.revision && (it.root as Panel).readingVisual }
            assertTrue((audible.root as Panel).talkVisual)
            assertTrue(messagesOf(audible).none { it.text == "Answer in full" })
            runtime.tts.stop()
            val chat =
                awaitDocument {
                    it.revision > audible.revision &&
                        messagesOf(it).any { m -> m.text == "Answer in full" }
                }
            assertTrue(!(chat.root as Panel).readingVisual)
            assertTrue(!(chat.root as Panel).talkVisual)
        }

    @Test
    fun `only the extension that owns the audible reply can show its face`() =
        runBlocking<Unit> {
            val reading = MutableStateFlow<HudReadingSource?>(HudReadingSource.Extension("room"))
            val room =
                object : ExtensionHudApp {
                    override val id = "room"
                    override val label = "ROOM"
                    override val icon = "list"
                    override val view = MutableStateFlow(ExtensionHudView(title = "ROOM"))

                    override fun onAction(
                        action: String,
                        value: String,
                    ) = Unit

                    override fun onSend(
                        text: String,
                        photos: List<ByteArray>,
                    ) = false
                }
            val surface =
                HudProjection(
                    client = client,
                    peer = flowOf("glasses"),
                    menu = flowOf(HudMenuState(talkVisualLabel = "Face", talkVisualEnabled = true)),
                    apps = flowOf(listOf(room)),
                    reading = reading,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            val chat = awaitDocument { true }
            assertTrue(!(chat.root as Panel).talkVisual)
            surface.openApp(room.id)
            val speaking = awaitDocument { stripOf(it).meta.contains("ROOM") && (it.root as Panel).talkVisual }
            reading.value = HudReadingSource.Extension("other-app")
            assertTrue((speaking.root as Panel).readingVisual)
            val other = awaitDocument { it.revision > speaking.revision && !(it.root as Panel).talkVisual }
            assertTrue(stripOf(other).meta.contains("ROOM"))
            reading.value = HudReadingSource.Extension(room.id)
            val again = awaitDocument { it.revision > other.revision && (it.root as Panel).talkVisual }
            reading.value = null
            val stopped = awaitDocument { it.revision > again.revision && !(it.root as Panel).talkVisual }
            assertTrue(stripOf(stopped).meta.contains("ROOM"))
        }

    @Test
    fun `the spoken line gives way to the same sentence in the feed`() =
        runBlocking<Unit> {
            client.appendLocalMessage(Role.User, "Wie wird das Wetter morgen", voice = true)
            val talking = MutableStateFlow(true)
            val spoken = MutableStateFlow<Pair<String, String>?>("user" to "Wie wird das Wetter morgen")
            val documents = CopyOnWriteArrayList<HudDocument>()
            val call =
                HudProjection(
                    client = client,
                    peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
                    talking = talking,
                    spoken = spoken,
                    send = {
                        documents += it
                        true
                    },
                    scope = scope,
                    clock = { 1_700_000_000_000L },
                    debounceMs = 30,
                )
            call.start()
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            val document = awaitDocument(documents) { doc -> messagesOf(doc).isNotEmpty() }
            assertEquals(1, messagesOf(document).count { it.text == "Wie wird das Wetter morgen" })
        }

    @Test
    fun `the speaker label fits the narrow column on the glasses`() {
        assertEquals("REVIEW", HudProjection.shortLabel("Review · Review"))
        assertEquals("REVIEW", HudProjection.shortLabel("Discord · Review"))
        assertEquals("MAIN", HudProjection.shortLabel("Main"))
        assertEquals("VERSAMMLU", HudProjection.shortLabel("Versammlungsraum"))
        assertEquals("AGENT", HudProjection.shortLabel("  ·  "))
    }

    @Test
    fun `a notice from Core stands under the conversation and goes again`() =
        runBlocking<Unit> {
            client.appendLocalMessage(Role.Assistant, "Hallo", voice = false)
            val notice = MutableStateFlow<String?>(null)
            val documents = CopyOnWriteArrayList<HudDocument>()
            val surface =
                HudProjection(
                    client = client,
                    peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
                    notice = notice,
                    send = {
                        documents += it
                        true
                    },
                    scope = scope,
                    clock = { 1_700_000_000_000L },
                    debounceMs = 30,
                )
            surface.start()
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            awaitDocument(documents) { doc -> messagesOf(doc).isNotEmpty() }

            notice.value = "Live Talk needs the microphone. Open JSOS Core on the phone and allow it."
            val shown =
                awaitDocument(documents) { doc -> messagesOf(doc).any { it.label == HudProjection.NOTICE_LABEL } }
            val last = messagesOf(shown).last()
            assertEquals(HudProjection.NOTICE_LABEL, last.label)
            assertEquals(MessageKind.RECENT, last.tier)
            assertEquals("Hallo", messagesOf(shown).first().text)

            notice.value = null
            val gone =
                awaitDocument(documents) { doc ->
                    messagesOf(doc).none { it.label == HudProjection.NOTICE_LABEL } &&
                        doc.revision > shown.revision
                }
            assertEquals(listOf("Hallo"), messagesOf(gone).map { it.text })
        }

    @Test
    fun `offline shows the error pulse and long entries are trimmed`() =
        runBlocking<Unit> {
            client.appendLocalMessage(Role.Assistant, "x".repeat(HudProjection.MAX_CHARS_OLDER + 50), voice = false)
            client.appendLocalMessage(Role.User, "y".repeat(HudProjection.MAX_CHARS_LATEST + 50), voice = false)

            val root = projection.build(client.linkNow(), client.feedNow())

            val strip = root.children.first() as TopStrip
            assertEquals(Pulse.ERROR, strip.pulse)
            assertTrue(strip.meta.startsWith("[ERR] | "))
            assertTrue(strip.meta.contains(" | MAIN | "))
            val entries = root.children.filterIsInstance<Message>()
            // The older entry is cut short, the latest one keeps more; both end with an ellipsis.
            assertEquals(HudProjection.MAX_CHARS_OLDER + 1, entries.first().text.length)
            assertEquals(HudProjection.MAX_CHARS_LATEST + 1, entries.last().text.length)
            assertTrue(entries.all { it.text.endsWith("…") })
        }

    @Test
    fun `the display choice travels with the document and shapes what fits`() =
        runBlocking<Unit> {
            client.appendLocalMessage(Role.User, "Frage eins", voice = false)
            client.appendLocalMessage(Role.Assistant, "Antwort eins", voice = false)
            client.appendLocalMessage(Role.User, "Frage zwei", voice = false)
            client.appendLocalMessage(Role.Assistant, "z".repeat(HudProjection.MAX_CHARS_LATEST), voice = false)
            val display = MutableStateFlow(HudDisplay())
            val documents = CopyOnWriteArrayList<HudDocument>()
            val surface =
                HudProjection(
                    client = client,
                    peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
                    display = display,
                    send = {
                        documents += it
                        true
                    },
                    scope = scope,
                    clock = { 1_700_000_000_000L },
                    debounceMs = 30,
                )
            surface.start()
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            val full = awaitDocument(documents) { messagesOf(it).size == 3 }
            assertEquals(HudView(), full.view)

            // Bottom half, large text: one entry, cut to what large text fits, and the view says so.
            display.value = HudDisplay(ViewSize.LARGE, ViewPosition.BOTTOM)
            val bottom = awaitDocument(documents) { it.view.position == ViewPosition.BOTTOM }
            assertEquals(HudView(ViewSize.LARGE, ViewPosition.BOTTOM), bottom.view)
            assertEquals(1, messagesOf(bottom).size)
            assertEquals((HudProjection.MAX_CHARS_LATEST * 0.56f).toInt() + 1, messagesOf(bottom).single().text.length)

            // Own messages off: only the agent's entries remain.
            display.value = HudDisplay(showOwn = false)
            val agentOnly = awaitDocument(documents) { it.view == HudView() && it.revision > bottom.revision }
            assertTrue(messagesOf(agentOnly).none { it.label == "YOU" })
            assertEquals(2, messagesOf(agentOnly).size)
        }

    @Test
    fun `framed reading keeps a growing answer past the normal streaming preview and retains the end on completion`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            val chosen = MutableStateFlow(HudDisplay(layout = "rokid_chat"))
            val surface =
                HudProjection(
                    client = client,
                    peer = flowOf("glasses"),
                    menu = flowOf(HudMenuState()),
                    display = chosen,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            assertTrue(client.sendMessage("Count"))
            gateway.awaitRequest(Methods.CHAT_SEND)
            val draft = "Start " + "word ".repeat(170) + "first ending"
            gateway.pushChatEvent("run-1", "delta", draft)
            val first =
                awaitDocument {
                    messagesOf(it).any { row ->
                        row.text == draft &&
                            row.tier == MessageKind.STREAMING
                    }
                }
            chosen.value = HudDisplay(layout = HudLayouts.GLANCE)
            val floating = awaitDocument { it.revision > first.revision && it.view.layout == HudLayouts.GLANCE }
            assertEquals(first.view.windowId, floating.view.windowId)
            assertEquals(draft, messagesOf(floating).last().text)
            chosen.value = HudDisplay()
            val preview = awaitDocument { it.revision > floating.revision && it.view.layout == "classic" }
            assertTrue(messagesOf(preview).last().text.startsWith("…"))
            chosen.value = HudDisplay(layout = "rokid_chat")
            val full = draft + " more words".repeat(450) + " final ending"
            gateway.pushChatEvent("run-1", "delta", full)
            val long =
                awaitDocument {
                    it.view.layout == "rokid_chat" &&
                        messagesOf(it).any { row ->
                            row.text.endsWith("final ending") &&
                                row.tier == MessageKind.STREAMING
                        }
                }
            val tail = messagesOf(long).last().text
            assertTrue(tail.startsWith("…"))
            assertTrue(tail.length <= com.jsos.core.hud.document.HudDocumentLimits.MAX_TEXT_CHARS)
            gateway.pushChatEvent("run-1", "final", full)
            val finished =
                awaitDocument {
                    it.revision > long.revision &&
                        messagesOf(it).any { row ->
                            row.text.endsWith("final ending") && row.tier == MessageKind.RECENT
                        }
                }
            val parts = messagesOf(finished).filter { !it.own && it.tier == MessageKind.RECENT }
            assertTrue(parts.size > 1)
            assertEquals(full, parts.joinToString("") { it.text })
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun firstDocumentIncludesPickerUpdatesQueuedDuringConnection() =
        runTest {
            val sessions = MutableStateFlow(emptyList<SessionInfo>())
            val hidden = setOf("agent:main:main", "agent:helper:main")
            val pickerAtSend = mutableListOf<List<String>>()
            lateinit var surface: HudProjection
            surface =
                HudProjection(
                    client,
                    flowOf("glasses"),
                    menu = flowOf(HudMenuState()),
                    hidden = flowOf(hidden),
                    displayedSessions = sessions,
                    send = {
                        pickerAtSend.add(surface.rows(HudList.SESSIONS).map { row -> row.label })
                    },
                    scope = backgroundScope,
                    debounceMs = 80,
                )
            surface.start()
            runCurrent() // First link snapshot lacks sessions. No real-time wall-clock assumptions.
            sessions.value =
                listOf(
                    SessionInfo("agent:main:main"),
                    SessionInfo("agent:helper:main"),
                    SessionInfo("agent:lab:main"),
                )
            runCurrent()
            advanceTimeBy(80)
            runCurrent()
            assertEquals("SHOW HIDDEN (2)", pickerAtSend.first().last())
            assertEquals(hidden, surface.rows(HudList.HIDDEN_SESSIONS).map { it.value }.toSet())
        }

    @Test fun spokenPinUsesOnlyTheDeliveredFreeCardOfTheCurrentSession() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            val draft = MutableStateFlow(HudDictation())
            val photos = MutableStateFlow(emptyList<String>())
            val surface =
                HudProjection(
                    client,
                    flowOf("hud"),
                    menu = flowOf(HudMenuState()),
                    staged = photos,
                    dictation = draft,
                    display = flowOf(HudDisplay(layout = HudLayouts.GLANCE)),
                    send = sent::add,
                    scope = scope,
                    debounceMs = 20,
                )
            surface.start()
            client.appendLocalMessage(Role.User, "Example")
            val chat = awaitDocument { messagesOf(it).any { m -> m.text == "Example" } }
            withTimeout(5_000) { while (surface.visiblePinWindow("hud") != chat.view.windowId) delay(5) }
            assertNull(surface.visiblePinWindow("other-peer"))
            draft.value = HudDictation(listening = true)
            val listening =
                awaitDocument {
                    it.revision > chat.revision &&
                        (it.root as Panel).children.any { node ->
                            node is com.jsos.core.hud.document.StagedInput && node.text.isEmpty() && node.listening
                        }
                }
            assertEquals(chat.view.windowId, listening.view.windowId)
            assertEquals(listening.view.windowId, surface.visiblePinWindow("hud"))
            draft.value = HudDictation("Anpinnen")
            surface.focusSend(draft.value)
            val dictated =
                awaitDocument {
                    it.revision > chat.revision &&
                        (it.root as Panel).children.any { node ->
                            node is com.jsos.core.hud.document.StagedInput && node.text == "Anpinnen"
                        }
                }
            assertEquals(chat.view.windowId, dictated.view.windowId)
            assertEquals(dictated.view.windowId, surface.visiblePinWindow("hud"))
            photos.value = listOf("")
            val withPhoto =
                awaitDocument {
                    it.revision > dictated.revision &&
                        (it.root as Panel).children.any { node ->
                            node is com.jsos.core.hud.document.StagedInput && node.photos == 1
                        }
                }
            assertNull(surface.visiblePinWindow("hud"))
            photos.value = emptyList()
            draft.value = HudDictation()
            awaitDocument {
                it.revision > withPhoto.revision &&
                    (it.root as Panel).children.none { node ->
                        node is com.jsos.core.hud.document.StagedInput
                    }
            }
            surface.openMenu()
            assertNull(surface.visiblePinWindow("hud"))
            surface.toContent()
            assertEquals(chat.view.windowId, surface.visiblePinWindow("hud"))
            client.switchSession("agent:work:unseen", loadHistory = false)
            assertNull(surface.visiblePinWindow("hud"))
        }

    @Test fun readingGenerationOwnsItsMeterEvenWhenTheAvatarIsOff() =
        runBlocking<Unit> {
            val chat = HudReadingSource.Chat(OpenClawClient.MAIN_SESSION)
            val reading = MutableStateFlow<HudReadingSource?>(chat)
            val playout = MutableStateFlow(HudPlayoutTurns())
            var amplitude = .2f
            val surface =
                HudProjection(
                    client,
                    flowOf("hud"),
                    menu = flowOf(HudMenuState(talkVisualEnabled = false)),
                    display = flowOf(HudDisplay(layout = HudLayouts.ROKID_CHAT)),
                    reading = reading,
                    playout = playout,
                    outputLevel = { _, src, gen -> if (src == chat && gen == playout.value.reading) amplitude else 0f },
                    send = sent::add,
                    scope = scope,
                    debounceMs = 5,
                )
            surface.start()
            val withoutAudio = awaitDocument { it.view.companion == HudCompanionPhase.SPEAKING }
            assertEquals(0L, withoutAudio.view.speakerTurn)
            playout.value = HudPlayoutTurns(reading = 11L)
            val first = awaitDocument { it.view.speakerTurn > 0L }
            assertEquals(0L, first.view.microphoneTurn)
            assertEquals(.2f, surface.liveAudioSample(first.view.speakerTurn, 101L)?.level)
            amplitude = .8f
            assertEquals(.8f, surface.liveAudioSample(first.view.speakerTurn, 102L)?.level)
            playout.value = HudPlayoutTurns(reading = 12L)
            val second = awaitDocument { it.view.speakerTurn > 0 && it.view.speakerTurn != first.view.speakerTurn }
            assertEquals(null, surface.liveAudioSample(first.view.speakerTurn, 105))
            assertEquals(.8f, surface.liveAudioSample(second.view.speakerTurn, 105)?.level)
            reading.value = HudReadingSource.Chat("other-session")
            awaitDocument { it.revision > second.revision && it.view.speakerTurn == 0L }
            assertEquals(null, surface.liveAudioSample(second.view.speakerTurn, 106))
        }

    @Test fun voiceViewKeepsTheSamePlayoutTurnAndRestoresTheUpdatedTranscript() =
        runBlocking<Unit> {
            gateway.history = listOf(FakeGateway.historyMessage("assistant", "Before switching", 1))
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.messages.first { it.any { row -> row.content == "Before switching" } } }
            val chat = HudReadingSource.Chat(checkNotNull(client.currentSessionKey.value))
            val reading = MutableStateFlow<HudReadingSource?>(chat)
            val surface =
                HudProjection(
                    client,
                    flowOf("hud"),
                    menu = flowOf(HudMenuState(photoAnalysisAvailable = true, continuousListening = true)),
                    display = flowOf(HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ARC)),
                    reading = reading,
                    playout = flowOf(HudPlayoutTurns(reading = 11L)),
                    outputLevel = { _, src, gen -> if (src == chat && gen == 11L) .6f else 0f },
                    send = sent::add,
                    scope = scope,
                    debounceMs = 5,
                )
            surface.start()
            awaitDocument { it.view.segmentedLauncher }
            surface.showChat()
            val before =
                awaitDocument {
                    it.view.speakerTurn > 0L &&
                        messagesOf(it).any { m -> m.text == "Before switching" }
                }
            surface.openBelowMenu()
            surface.toggleVoiceView()
            val head = awaitDocument { it.view.voiceOnly && it.view.speakerTurn == before.view.speakerTurn }
            assertEquals(before.view.windowId, head.view.windowId)
            assertEquals(.6f, surface.liveAudioSample(head.view.speakerTurn, 101L)?.level)

            client.appendLocalMessage(Role.Assistant, "While in voice mode")
            awaitDocument { it.view.voiceOnly && messagesOf(it).any { m -> m.text == "While in voice mode" } }
            surface.openBelowMenu()
            surface.toggleVoiceView()
            val panel =
                awaitDocument {
                    it.revision > head.revision &&
                        !it.view.voiceOnly &&
                        it.view.speakerTurn == before.view.speakerTurn &&
                        messagesOf(it).any { m -> m.text == "While in voice mode" }
                }
            assertTrue(messagesOf(panel).any { it.text == "Before switching" })
            assertEquals(head.view.windowId, panel.view.windowId)
            assertTrue(panel.view.continuousListening)
        }

    @Test fun headerUsesOnlyTheVisibleConversationAndRefreshesTheAgentName() =
        runBlocking<Unit> {
            gateway.mainSessionKey = "agent:review:main"
            gateway.sessions =
                listOf(
                    buildJsonObject {
                        put("key", gateway.mainSessionKey)
                        put("displayName", "A conversation title")
                        put("modelRef", "mock/example-model")
                        put("thinkingLevel", "medium")
                    },
                )
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.modelOptions.first { it.currentRef == "mock/example-model" } }
            val ext =
                object : ExtensionHudApp {
                    override val id = "room"
                    override val label = "ROOM"
                    override val icon = "speak"
                    override val view = MutableStateFlow(ExtensionHudView(title = "ROOM"))

                    override fun onAction(
                        action: String,
                        value: String,
                    ) = Unit

                    override fun onSend(
                        text: String,
                        photos: List<ByteArray>,
                    ) = false
                }
            val surface =
                HudProjection(
                    client,
                    flowOf("hud"),
                    menu = flowOf(HudMenuState()),
                    display = flowOf(HudDisplay(layout = HudLayouts.ROKID_CHAT)),
                    apps = flowOf(listOf(ext)),
                    send = sent::add,
                    scope = scope,
                    debounceMs = 5,
                )
            surface.start()
            val first = awaitDocument { it.view.chatHeader?.model == "example-model" }
            assertEquals("MED", first.view.chatHeader?.thinking)
            assertTrue(
                first.view.chatHeader
                    ?.agent
                    .equals("review", ignoreCase = true),
            )
            client.listAgents()
            val named = awaitDocument { it.view.chatHeader?.agent == "Review" }
            surface.openApp(ext.id)
            val unknown = awaitDocument { it.revision > named.revision && stripOf(it).meta.contains("ROOM") }
            assertNull(unknown.view.chatHeader)
            val own = HudChatHeader("Extension agent", "Extension model", "LOW")
            ext.view.value = ext.view.value.copy(chatHeader = own)
            val confirmed = awaitDocument { it.view.chatHeader == own }
            assertEquals(unknown.view.windowId, confirmed.view.windowId)
            surface.openList(HudList.OPTIONS)
            val list =
                awaitDocument {
                    it.revision > confirmed.revision &&
                        it.root.let { node -> (node as Panel).children.any { child -> child is ListPanel } }
                }
            assertNull(list.view.chatHeader)
        }

    @Test fun differentSnapshotAlreadyPresentAtSubscriptionIsNotDropped() =
        runBlocking<Unit> {
            val window =
                object : ExtensionHudApp {
                    override val id = "room"
                    override val label = "ROOM"
                    override val icon = "speak"
                    override val view =
                        MutableStateFlow(
                            ExtensionHudView(
                                title = "ROOM",
                                entries = listOf(ExtensionHudEntry("answer", "First")),
                            ),
                        )

                    override fun onAction(
                        action: String,
                        value: String,
                    ) = Unit

                    override fun onSend(
                        text: String,
                        photos: List<ByteArray>,
                    ) = false
                }
            val surface =
                HudProjection(
                    client,
                    flowOf("hud"),
                    menu = flowOf(HudMenuState()),
                    display = flowOf(HudDisplay(layout = HudLayouts.ROKID_CHAT)),
                    apps = flowOf(listOf(window)),
                    send = { doc ->
                        sent.add(doc)
                        if (messagesOf(doc).any { it.text == "First" }) {
                            window.view.value =
                                window.view.value.copy(
                                    entries = listOf(ExtensionHudEntry("answer", "Changed during first send")),
                                    companion = HudCompanionPhase.SPEAKING,
                                )
                        }
                        true
                    },
                    scope = scope,
                    debounceMs = 30,
                )
            surface.start()
            awaitDocument { true }
            surface.openApp(window.id)
            val first = awaitDocument { messagesOf(it).any { row -> row.text == "First" } }
            val second = awaitDocument { messagesOf(it).any { row -> row.text == "Changed during first send" } }
            assertEquals(first.windowKey, second.windowKey)
            assertEquals(HudCompanionPhase.SPEAKING, second.view.companion)
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun extensionDictationTracksOnlyTheCurrentAppWindowAndPeer() =
        runTest {
            val room =
                object : ExtensionHudApp {
                    override val id = "room"
                    override val label = "ROOM"
                    override val icon = "speak"
                    override val view = MutableStateFlow(ExtensionHudView(title = "ROOM"))

                    override fun onAction(
                        action: String,
                        value: String,
                    ) = Unit

                    override fun onSend(
                        text: String,
                        photos: List<ByteArray>,
                    ) = false
                }
            val peer = MutableStateFlow<String?>("glasses")
            val documents = mutableListOf<HudDocument>()
            val surface =
                HudProjection(
                    client,
                    peer,
                    menu = flowOf(HudMenuState()),
                    apps = flowOf(listOf(room)),
                    send = documents::add,
                    scope = backgroundScope,
                    debounceMs = 5,
                )
            surface.start()
            runCurrent()
            advanceTimeBy(5)
            runCurrent()
            assertNull(surface.extensionDictationWindow(room.id, "glasses"))

            surface.openApp(room.id)
            val firstWindow = documents.last().view.windowId
            assertTrue(firstWindow > 0)
            assertEquals(firstWindow, surface.extensionDictationWindow(room.id, "glasses"))
            surface.openMenu()
            assertEquals(firstWindow, surface.extensionDictationWindow(room.id, "glasses"))
            assertNull(surface.extensionDictationWindow("another-app", "glasses"))

            surface.closeApp()
            assertNull(surface.extensionDictationWindow(room.id, "glasses"))
            surface.openApp(room.id)
            val reopenedWindow = documents.last().view.windowId
            assertTrue(reopenedWindow > firstWindow)
            assertEquals(reopenedWindow, surface.extensionDictationWindow(room.id, "glasses"))

            peer.value = "replacement-glasses"
            runCurrent()
            advanceTimeBy(5)
            runCurrent()
            assertNull(surface.extensionDictationWindow(room.id, "glasses"))
            assertEquals(
                documents.last().view.windowId,
                surface.extensionDictationWindow(room.id, "replacement-glasses"),
            )
        }

    @Test fun extensionInputBargeInAndStopStayInTheSameCard() =
        runBlocking<Unit> {
            val room =
                object : ExtensionHudApp {
                    override val id = "e"
                    override val label = "ROOM"
                    override val icon = "speak"
                    override val view = MutableStateFlow(ExtensionHudView(title = "ROOM"))
                    override val microphoneLevel = MutableStateFlow(0.7f)
                    override val speakerLevel = MutableStateFlow(0.3f)

                    override fun onAction(
                        action: String,
                        value: String,
                    ) = Unit

                    override fun onSend(
                        text: String,
                        photos: List<ByteArray>,
                    ) = false
                }
            val surface =
                HudProjection(
                    client,
                    flowOf("hud"),
                    menu = flowOf(HudMenuState()),
                    display = flowOf(HudDisplay(layout = HudLayouts.ROKID_CHAT)),
                    apps = flowOf(listOf(room)),
                    send = sent::add,
                    scope = scope,
                    debounceMs = 100,
                )
            surface.start()
            awaitDocument { it.view.companion == HudCompanionPhase.IDLE }
            surface.openApp(room.id)
            val idle = awaitDocument { stripOf(it).meta.contains("ROOM") }
            room.view.value = room.view.value.copy(companion = HudCompanionPhase.SPEAKING)
            val speech = awaitDocument { it.view.companion == HudCompanionPhase.SPEAKING }
            assertTrue(speech.view.speakerTurn > 0L)
            assertEquals(0L, speech.view.microphoneTurn)
            assertEquals(0.3f, surface.liveAudioSample(speech.view.speakerTurn, 41L)?.level)
            room.speakerLevel.value = 0f
            assertEquals(0f, surface.liveAudioSample(speech.view.speakerTurn, 42L)?.level)
            room.view.value = room.view.value.copy(companion = HudCompanionPhase.LISTENING)
            val cut =
                awaitDocument { it.revision > speech.revision && it.view.companion == HudCompanionPhase.LISTENING }
            assertTrue(cut.view.microphoneTurn > 0)
            assertEquals(0L, cut.view.speakerTurn)
            assertTrue(cut.view.microphoneTurn != speech.view.speakerTurn)
            assertEquals(null, surface.liveAudioSample(speech.view.speakerTurn, 43L))
            assertEquals(.7f, surface.liveAudioSample(cut.view.microphoneTurn, 42L)?.level)
            room.view.value = room.view.value.copy(companion = HudCompanionPhase.IDLE)
            val stop = awaitDocument { it.revision > cut.revision && it.view.companion == HudCompanionPhase.IDLE }
            assertTrue(listOf(speech, cut, stop).all { it.view.windowId == idle.view.windowId })
            assertEquals(0L, stop.view.microphoneTurn)
            assertEquals(null, surface.liveAudioSample(cut.view.microphoneTurn, 44L))
        }

    @Test
    fun `microphone before first words belongs only to the same visible chat and turn`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            val owner =
                AttachmentOwner(
                    checkNotNull(client.currentGatewayFingerprint),
                    client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION,
                )
            val turns = MutableStateFlow<MeterTurn?>(null)
            val chosen = MutableStateFlow(HudDisplay(layout = HudLayouts.ROKID_CHAT))
            val surface =
                HudProjection(
                    client,
                    peer = flowOf("glasses"),
                    menu = flowOf(HudMenuState()),
                    display = chosen,
                    microphoneTurns = turns,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            val idle = awaitDocument { it.view.layout == HudLayouts.ROKID_CHAT }
            turns.value = MeterTurn(7, owner, "phone")
            val listening = awaitDocument { it.revision > idle.revision && it.view.microphoneTurn == 7L }
            assertEquals(HudCompanionPhase.LISTENING, listening.view.companion)
            assertTrue(surface.showsMeter("glasses", 7))
            assertTrue(!surface.showsMeter("previousHud", 7))
            chosen.value = chosen.value.copy(layout = HudLayouts.GLANCE)
            val floating = awaitDocument { it.revision > listening.revision && it.view.layout == HudLayouts.GLANCE }
            assertEquals(listening.view.windowId, floating.view.windowId)
            assertEquals(HudCompanionPhase.LISTENING, floating.view.companion)
            assertEquals(7L, floating.view.microphoneTurn)
            assertEquals(0L, floating.view.speakerTurn)
            assertTrue(floating.view.chatHeightControl)
            assertTrue(listening.view.chatHeader != null)
            assertEquals(listening.view.chatHeader, floating.view.chatHeader)
            turns.value = MeterTurn(8, owner.copy(session = "another-session"), "phone")
            val other = awaitDocument { it.revision > listening.revision && it.view.microphoneTurn == 0L }
            turns.value = MeterTurn(9, owner, "phone")
            assertEquals(HudCompanionPhase.IDLE, other.view.companion)
            val current = awaitDocument { it.revision > other.revision && it.view.microphoneTurn == 9L }
            surface.openMenu()
            val controls = awaitDocument { it.revision > current.revision && it.view.microphoneTurn == 9L }
            assertEquals(HudCompanionPhase.LISTENING, controls.view.companion)
            surface.openList(HudList.OPTIONS)
            val menu = awaitDocument { it.revision > controls.revision && it.view.microphoneTurn == 0L }
            assertEquals(null, menu.view.companion)
            assertTrue(!surface.showsMeter("glasses", 9))
            turns.value = null
            surface.toContent()
            awaitDocument { it.revision > menu.revision && it.view.microphoneTurn == 0L }
        }

    @Test
    fun `phone speech belongs only to its open Rokid card and never creates glass send controls`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            val key = client.currentSessionKey.value ?: OpenClawClient.MAIN_SESSION
            val owner = AttachmentOwner(checkNotNull(client.currentGatewayFingerprint), key)
            val phone = MutableStateFlow<HudPhoneDictationLine?>(null)
            val chosen = MutableStateFlow(HudDisplay(layout = "rokid_chat"))
            val surface =
                HudProjection(
                    client = client,
                    peer = flowOf("glasses"),
                    menu = flowOf(HudMenuState()),
                    display = chosen,
                    phoneDictation = phone,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            awaitDocument { it.view.layout == "rokid_chat" }
            phone.value = HudPhoneDictationLine(owner, "Spoken example", true)
            val partial = awaitDocument { messagesOf(it).any { row -> row.text == "Spoken example" && row.own } }
            chosen.value = chosen.value.copy(layout = HudLayouts.GLANCE)
            val floating = awaitDocument { it.revision > partial.revision && it.view.layout == HudLayouts.GLANCE }
            assertTrue(messagesOf(floating).any { it.text == "Spoken example" && it.own })
            assertEquals(partial.view.windowId, floating.view.windowId)
            assertTrue((partial.root as Panel).children.none { it is com.jsos.core.hud.document.StagedInput })
            assertTrue(
                surface
                    .build(client.linkNow().copy(sessionKey = "other"), client.feedNow())
                    .children
                    .filterIsInstance<Message>()
                    .none { it.text == "Spoken example" },
            )
            assertTrue(
                surface
                    .build(client.linkNow().copy(gatewayFingerprint = "other"), client.feedNow())
                    .children
                    .filterIsInstance<Message>()
                    .none { it.text == "Spoken example" },
            )

            chosen.value = HudDisplay()
            val classic = awaitDocument { it.revision > partial.revision && it.view.layout == "classic" }
            assertTrue(messagesOf(classic).none { it.text == "Spoken example" })
            chosen.value = HudDisplay(layout = "rokid_chat")
            phone.value = HudPhoneDictationLine(owner, "Spoken example", false)
            val completed =
                awaitDocument {
                    it.revision > classic.revision &&
                        messagesOf(it).any { row ->
                            row.text == "Spoken example" && row.tier == MessageKind.RECENT
                        }
                }
            // The identical earlier message is real. Only a matching send ID consumes the preview.
            val id = "dictation-local-echo"
            phone.value = HudPhoneDictationLine(owner, "Spoken example", false, localMessageId = id)
            client.appendLocalMessage(Role.User, "Spoken example", voice = true)

            fun visibleQuestions() =
                surface
                    .build(client.linkNow(), client.feedNow())
                    .children
                    .filterIsInstance<Message>()
                    .count { it.text == "Spoken example" }
            assertEquals(2, visibleQuestions())
            assertTrue(client.sendMessage("Spoken example", voice = true, localMessageId = id))
            assertEquals(
                id,
                client.messages.value
                    .last { it.role == Role.User }
                    .id,
            )
            assertEquals(2, visibleQuestions())
            phone.value = null
            gateway.pushChatEvent("run-1", "final", "Delivered")
            val committed =
                awaitDocument {
                    it.revision > completed.revision &&
                        messagesOf(it).any { row -> row.text == "Delivered" }
                }
            assertEquals(2, messagesOf(committed).count { it.text == "Spoken example" })
        }

    @Test
    fun `with the avatar off both turns stay in the card through audible playback`() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            runtime.tts.setEnabled(true)
            val menu =
                MutableStateFlow(HudMenuState(speaking = true, talkVisualEnabled = false, talkVisualLabel = "Face"))
            val surface =
                HudProjection(
                    client = client,
                    peer = flowOf("glasses"),
                    menu = menu,
                    display = flowOf(HudDisplay(layout = "rokid_chat")),
                    reading = runtime.tts.readingSource,
                    queuedReading = runtime.tts.queuedReading,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            assertTrue(client.sendMessage("A spoken question", voice = true))
            gateway.awaitRequest(Methods.CHAT_SEND)
            gateway.pushChatEvent("run-1", "final", "An audible reply")
            val text = awaitDocument { messagesOf(it).any { row -> row.text == "An audible reply" } }
            withTimeout(5_000) { while (runtime.ttsEngine.spoken.isEmpty()) delay(10) }
            runtime.ttsEngine.playFirstWord()
            withTimeout(5_000) { runtime.tts.readingSource.first { it != null } }
            val read = surface.build(client.linkNow(), client.feedNow())
            assertTrue(!read.talkVisual && !read.readingVisual)
            val mouth = awaitDocument { it.revision > text.revision && it.view.companion == HudCompanionPhase.SPEAKING }
            assertEquals(text.view.windowId, mouth.view.windowId)
            assertEquals(
                listOf(
                    "A spoken question",
                    "An audible reply",
                ),
                read.children.filterIsInstance<Message>().takeLast(2).map {
                    it.text
                },
            )
            menu.value = menu.value.copy(talkVisualEnabled = true)
            val face = awaitDocument { it.revision > text.revision && (it.root as Panel).readingVisual }
            assertTrue((face.root as Panel).talkVisual)
            runtime.ttsEngine.finish()
            val back =
                awaitDocument {
                    it.revision > face.revision &&
                        !(it.root as Panel).readingVisual &&
                        messagesOf(it).any { row -> row.text == "An audible reply" }
                }
            assertEquals(listOf("A spoken question", "An audible reply"), messagesOf(back).takeLast(2).map { it.text })
            assertEquals(HudCompanionPhase.IDLE, back.view.companion)
        }

    @Test
    fun `choosing a layout updates the open surface and is resent on reconnect`() =
        runBlocking<Unit> {
            val peer = MutableStateFlow<String?>(null)
            val chosen = MutableStateFlow(HudDisplay())
            val messages = CopyOnWriteArrayList<HudDocument>()
            val surface =
                HudProjection(
                    client = client,
                    peer = peer,
                    menu = flowOf(HudMenuState()),
                    display = chosen,
                    send = messages::add,
                    scope = scope,
                    debounceMs = 10,
                )
            client.appendLocalMessage(Role.Assistant, "Same conversation", voice = false)
            surface.start()
            chosen.value = chosen.value.copy(layout = "focus")
            peer.value = "glasses-first"
            val first = awaitDocument(messages) { it.view.layout == "focus" && messagesOf(it).isNotEmpty() }

            surface.openMenu(1)
            val open = awaitDocument(messages) { it.revision > first.revision && surface.focus == HudFocus.Menu(1) }
            chosen.value = chosen.value.copy(layout = "dialog")
            val switched = awaitDocument(messages) { it.revision > open.revision && it.view.layout == "dialog" }
            assertEquals(open.root, switched.root)
            assertEquals(HudFocus.Menu(1), surface.focus)
            chosen.value = chosen.value.copy(layout = "rokid_chat")
            val framed = awaitDocument(messages) { it.revision > switched.revision && it.view.layout == "rokid_chat" }
            assertEquals(switched.root, framed.root)
            peer.value = "glasses-second"
            val connected = awaitDocument(messages) { it.revision > framed.revision && it.view.layout == "rokid_chat" }
            assertEquals(framed.root, connected.root)
            surface.toContent()
            chosen.value = chosen.value.copy(layout = "glance")
            val end = awaitDocument(messages) { it.revision > connected.revision && it.view.layout == "glance" }
            assertEquals("Same conversation", messagesOf(end).last().text)
        }

    @Test
    fun `a surface without a menu (the watch) shows no cards`() =
        runBlocking<Unit> {
            val cards =
                HudPrompts(
                    approvals = MutableStateFlow(listOf(PendingApproval(id = "e1", kind = ApprovalKind.EXEC))),
                    questions = MutableStateFlow(emptyList()),
                    decide = { _, _ -> null },
                    answer = { _, _ -> null },
                    cancel = { null },
                    voiceConnection = { "local" to "glasses" },
                    onSpeak = { false },
                    onStopSpeaking = {},
                    scope = scope,
                )
            val watch =
                HudProjection(
                    client = client,
                    peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
                    prompts = cards,
                    send = {
                        sent += it
                        true
                    },
                    scope = scope,
                    clock = { 1_700_000_000_000L },
                    debounceMs = 30,
                )
            watch.start()
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")

            val first = awaitDocument { true }
            assertTrue((first.root as Panel).children.none { it is ListPanel })
            assertEquals(Pulse.READY, stripOf(first).pulse)
        }

    @Test fun followUpCannotClipTheLastAssistantAnswer() =
        runBlocking<Unit> {
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.loadHistory()
            val chosen = MutableStateFlow(HudDisplay(layout = HudLayouts.ROKID_CHAT))
            val surface =
                HudProjection(
                    client,
                    flowOf("glasses"),
                    menu = flowOf(HudMenuState()),
                    display = chosen,
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            assertTrue(client.sendMessage("Count"))
            gateway.pushChatEvent("run-1", "delta", "First")
            awaitDocument { messagesOf(it).any { row -> row.text == "First" } }
            assertTrue(
                client.sendMessage(
                    "Next",
                    localMessageId = null,
                    queueMode = com.jsos.core.openclaw.ChatQueueMode.FollowUp,
                ),
            )
            val body =
                "first paragraph\n\n" + "middle ".repeat(1700).trimEnd() + "\n\nhttps://example.org/check final mark"
            gateway.pushChatEvent("run-1", "delta", "First still growing")
            awaitDocument {
                messagesOf(it).any { row ->
                    row.text == "First still growing" &&
                        row.tier == MessageKind.STREAMING
                }
            }
            gateway.pushChatEvent("run-1", "final", body)
            val doc =
                awaitDocument {
                    messagesOf(it).any { row ->
                        row.text.endsWith("final mark") &&
                            row.tier == MessageKind.RECENT
                    }
                }
            assertEquals(
                body,
                messagesOf(doc).filter { !it.own && it.tier == MessageKind.RECENT }.joinToString("") { it.text },
            )
            chosen.value = HudDisplay(layout = HudLayouts.GLANCE)
            val free = awaitDocument { it.view.layout == HudLayouts.GLANCE }
            assertEquals(
                body,
                messagesOf(free).filter { !it.own && it.tier == MessageKind.RECENT }.joinToString("") { it.text },
            )
        }

    @Test fun ringReadsEveryBlockIncludingPartialGatewayPagesAndReturnsToLive() =
        runBlocking<Unit>(scope.coroutineContext.minusKey(kotlinx.coroutines.Job)) {
            var total = 217
            gateway.historyOverride = { args ->
                val end = args?.get("cursor")?.jsonPrimitive?.content?.toInt() ?: total
                val first = (end - 47).coerceAtLeast(0)
                FakeGateway.PluginAnswer.Ok(buildJsonObject {
                    put("sessionId", "history-test")
                    put("messages", JsonArray((first until end).map { n ->
                        buildJsonObject {
                            put("id", "entry-$n")
                            put("role", "assistant")
                            put("content", "line-$n")
                            put("timestamp", 1_700_000_000_000L + n)
                        }
                    }))
                    if (first > 0) put("olderCursor", first.toString())
                })
            }
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.loadHistory()
            val surface =
                HudProjection(
                    client,
                    flowOf("glasses"),
                    menu = flowOf(HudMenuState()),
                    display = flowOf(HudDisplay(layout = HudLayouts.GLANCE)),
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            fun ids(doc: HudDocument) = messagesOf(doc).map { it.text.removePrefix("line-").toInt() }
            awaitDocument { messagesOf(it).lastOrNull()?.text == "line-216" }
            val covered = mutableSetOf<Int>()
            var current = ids(sent.last())
            covered.addAll(current)
            for (step in 1..70) {
                if (current.first() == 0) break
                val previousEnd = current.last()
                val edge = current.first()
                assertTrue(surface.older())
                withTimeout(3_000) {
                    while (ids(sent.last()).firstOrNull()?.let { it >= edge } != false) delay(10)
                }
                current = ids(sent.last())
                assertEquals((current.first()..current.last()).toList(), current)
                assertTrue(current.last() == edge - 1 || current.last() == previousEnd)
                covered.addAll(current)
                if (step == 6) {
                    total++
                    client.loadHistory()
                    delay(70)
                    assertEquals(current, ids(sent.last()))
                }
            }
            assertEquals((0..216).toSet(), covered)
            assertTrue(sent.any { stripOf(it).pulse == Pulse.LOAD })
            assertTrue(surface.older())
            awaitDocument { doc -> (doc.root as Panel).children.any { it is com.jsos.core.hud.document.TextBlock && it.text == HudProjection.BEGINNING } }
            for (step in 1..40) {
                if (sent.last().view.historyDepth == 0) break
                val end = ids(sent.last()).last()
                assertTrue(surface.newer())
                if (sent.last().view.historyDepth > 0) assertEquals(end + 1, ids(sent.last()).first())
            }
            assertEquals(0, sent.last().view.historyDepth)
            assertEquals(217, ids(sent.last()).last())
            assertTrue(gateway.chatSends.isEmpty())
        }

    // Match Core's single dispatcher. A sender can expose the document before publish()
    // commits olderReplyPage. A ring action on a second thread can then skip a page.
    @Test fun followUpHistoryRetainsOlderAnswerAndRingCanReadBothDirections() =
        runBlocking<Unit>(scope.coroutineContext.minusKey(kotlinx.coroutines.Job)) {
            val long = "Grüße aus dem Café 🌍 und zurück.\n\n".repeat(2200) + "END A"
            val latest = "B".repeat(6000) + "END B"
            gateway.history =
                listOf(
                    FakeGateway.historyMessage("assistant", long, 11),
                    FakeGateway.historyMessage("user", "Second", 12),
                    FakeGateway.historyMessage("assistant", latest, 13),
                )
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.loadHistory()
            val surface =
                HudProjection(
                    client,
                    flowOf("glasses"),
                    menu = flowOf(HudMenuState()),
                    display = flowOf(HudDisplay(layout = HudLayouts.GLANCE)),
                    send = sent::add,
                    scope = scope,
                    debounceMs = 10,
                )
            surface.start()
            val first = awaitDocument { messagesOf(it).any { row -> row.text.endsWith("END B") } }
            // Older history may first have to be admitted into the phone's conversation window.
            var doc = first

            fun body(frame: HudDocument) = messagesOf(frame).filter { !it.own }.joinToString("") { it.text }
            var result = body(doc)
            for (i in 0 until 12) {
                if (result.length >= long.length + latest.length) break
                val previous = doc
                assertTrue(surface.older())
                doc = awaitDocument { it.revision > previous.revision && body(it) != body(previous) }
                val part = body(doc)
                result = if (part.endsWith(result)) part else part + result
            }
            assertEquals(long.length + latest.length, result.length)
            assertEquals(long + latest, result)
            assertTrue(surface.newer())
            assertTrue(surface.newest() || body(sent.last()).endsWith("END B"))
            assertTrue(body(sent.last()).endsWith("END B"))
        }

    @Test fun spokenShowChatLeavesTheHeadWithoutChangingSessionOrListening() =
        runBlocking<Unit> {
            gateway.history = listOf(FakeGateway.historyMessage("assistant", "Before switching", 1))
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.messages.first { it.any { row -> row.content == "Before switching" } } }
            val selection = client.selectionStamp
            val surface =
                HudProjection(
                    client,
                    flowOf("hud"),
                    menu = flowOf(HudMenuState(photoAnalysisAvailable = true, continuousListening = true)),
                    display = flowOf(HudDisplay(layout = HudLayouts.GLANCE, menuStyle = HudMenuStyles.ARC)),
                    send = sent::add,
                    scope = scope,
                    debounceMs = 5,
                )
            surface.start()
            awaitDocument { it.view.segmentedLauncher }
            surface.showChat()
            surface.openBelowMenu()
            surface.toggleVoiceView()
            val head = awaitDocument { it.view.voiceOnly }
            client.appendLocalMessage(Role.Assistant, "Updated answer")
            awaitDocument { it.view.voiceOnly && messagesOf(it).any { row -> row.text == "Updated answer" } }
            surface.revealChatPanel()
            val restored =
                awaitDocument {
                    it.revision > head.revision &&
                        !it.view.voiceOnly &&
                        messagesOf(it).any { row -> row.text == "Updated answer" }
                }
            assertEquals(HudLayouts.GLANCE, restored.view.layout)
            assertEquals(head.view.windowId, restored.view.windowId)
            assertEquals(selection, client.selectionStamp)
            assertTrue(restored.view.continuousListening)
            assertTrue(gateway.chatSends.isEmpty())
        }
}
