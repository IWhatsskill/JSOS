package com.jsos.phone.hud

import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudDocumentLimits
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.HudPatch
import com.jsos.core.hud.document.HudPrediction
import com.jsos.core.hud.document.HudValidation
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TextBlock
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.validate
import com.jsos.core.openclaw.ApprovalKind
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.ImageAttachment
import com.jsos.core.openclaw.Methods
import com.jsos.core.openclaw.PendingApproval
import com.jsos.core.openclaw.Role
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.protocol.Envelope
import com.jsos.core.protocol.GestureRecognizer
import com.jsos.core.protocol.HudInputBody
import com.jsos.core.protocol.HudInputKinds
import com.jsos.core.protocol.HudInputSources
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.SurfaceTypes
import com.jsos.extension.phone.ChatHandoff
import com.jsos.extension.phone.ExtensionHudApp
import com.jsos.extension.phone.ExtensionHudBox
import com.jsos.extension.phone.ExtensionHudEntry
import com.jsos.extension.phone.ExtensionHudList
import com.jsos.extension.phone.ExtensionHudRow
import com.jsos.extension.phone.ExtensionHudView
import com.jsos.extension.phone.HandoffChat
import com.jsos.extension.phone.HandoffMessage
import com.jsos.extension.phone.HandoffTranscript
import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.core.GatewaySettings
import com.jsos.phone.core.HudSendDraft
import com.jsos.phone.core.HudSendRecovery
import com.jsos.phone.core.StagedPhoto
import com.jsos.phone.ui.MainDispatcherRule
import com.jsos.phone.ui.TestRuntime
import com.jsos.phone.ui.awaitRequest
import com.jsos.phone.ui.forGateway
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class HudInputRouterTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val gateway = FakeGateway()

    // Match the serialized input and publication performed by Core on Main.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val client = testClient(scope)
    private val runtime = TestRuntime(client)
    private val sent = CopyOnWriteArrayList<HudDocument>()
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
    private var voiceCalls = 0
    private var photoCalls = 0
    private var darkVoiceCalls = 0
    private var hudHiddenCalls = 0
    private var ringExtensionCalls = 0
    private val darkStates = mutableListOf<Boolean>()
    private val noticeActions = mutableListOf<Pair<String, Boolean>>()
    private val returnChoices = mutableListOf<Pair<String, Boolean>>()
    private val router =
        HudInputRouter(
            client,
            projection,
            onVoice = { voiceCalls++ },
            onPhoto = { photoCalls++ },
            onRingExtension = { ringExtensionCalls++ },
            onAppNoticeAction = { id, open -> noticeActions += id to open },
            onReplyVisibility = { id, open -> returnChoices += id to open },
            onHudHidden = { hudHiddenCalls++ },
            onManualDarkChanged = { darkStates += it },
            onDarkVoice = { darkVoiceCalls++ },
        )

    @Test
    fun `a locally hidden HUD can close continuous capture without routing a ring action`() {
        input(HudInputKinds.HUD_HIDDEN, HudInputSources.RING)
        input(HudInputKinds.HUD_HIDDEN, HudInputSources.HUD)
        assertEquals(1, hudHiddenCalls)
        assertEquals(0, voiceCalls)
    }

    @After
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    private fun texts(document: HudDocument) =
        (document.root as Panel).children.filterIsInstance<Message>().map { it.text }

    private fun meta(document: HudDocument) = ((document.root as Panel).children.first() as TopStrip).meta

    private fun input(
        kind: String,
        source: String = HudInputSources.TOUCHPAD,
        noticeId: String? = null,
    ) = router.handle(
        Envelope(
            type = SurfaceTypes.HUD_INPUT,
            seq = 1,
            body =
                ProtocolJson.codec.encodeToJsonElement(
                    HudInputBody.serializer(),
                    HudInputBody(kind, source, noticeId = noticeId),
                ),
        ),
    )

    @Test
    fun onlyTheNewestWakeCanBeClaimedOnceOnTheOriginalLinkAndSelection() {
        val slot = com.jsos.phone.core.ReplySlot()
        val peer = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
        fun request(id: String) = com.jsos.phone.core.PendingReply(
            id, peer, "Test", "current", "session", null, null, 1L to 0L, 3000L,
        )
        slot.current = request("first")
        val second = request("second")
        slot.current = second
        assertNull(slot.claim("first", peer, "current", 100))
        assertEquals(second, slot.claim("second", peer, "current", 120))
        assertNull(slot.claim("second", peer, "current", 123))
        slot.current = request("stale")
        assertNull(slot.claim("stale", peer, "changed", 200))
        slot.current = request("expired")
        assertNull(slot.claim("expired", peer, "current", 3001))
        slot.current = request("new-link")
        assertNull(slot.claim("new-link", HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev"), "current", 300))
    }

    @Test
    fun onlyTheHudCanConfirmAnAutomaticReturn() {
        val id = java.util.UUID.randomUUID().toString()
        input(HudInputKinds.REPLY_OPEN, HudInputSources.RING, id)
        input(HudInputKinds.REPLY_OPEN, HudInputSources.HUD, "bad")
        input(HudInputKinds.REPLY_OPEN, HudInputSources.HUD, id)
        input(HudInputKinds.REPLY_STAY, HudInputSources.HUD, id)
        assertEquals(listOf(id to true, id to false), returnChoices)
        assertTrue(noticeActions.isEmpty())
    }

    @Test
    fun `the ring opens and dismisses only a tagged notice`() {
        input(HudInputKinds.APP_NOTICE_OPEN, HudInputSources.RING, "notice-1")
        input(HudInputKinds.APP_NOTICE_DISMISS, HudInputSources.RING, "notice-2")

        assertEquals(listOf("notice-1" to true, "notice-2" to false), noticeActions)
    }

    @Test
    fun `notice actions ignore other sources and missing or invalid IDs`() {
        for (kind in listOf(HudInputKinds.APP_NOTICE_OPEN, HudInputKinds.APP_NOTICE_DISMISS)) {
            for (source in listOf(HudInputSources.TOUCHPAD, HudInputSources.KEY, HudInputSources.HUD)) {
                input(kind, source, "notice-1")
            }
            for (id in listOf(null, "", "with space", "with.dot", "a".repeat(65))) {
                input(kind, HudInputSources.RING, id)
            }
        }

        assertTrue(noticeActions.isEmpty())
    }

    @Test
    fun `a notice ID cannot fall through to an unrelated input route`() {
        input(HudInputKinds.PHOTO, HudInputSources.RING, "notice-1")
        input(HudInputKinds.VOICE, HudInputSources.RING, "notice-1")
        input(HudInputKinds.RING_EXTENSION, HudInputSources.RING, "notice-1")
        input(HudInputKinds.DARK_VOICE, HudInputSources.RING, "notice-1")
        input(HudInputKinds.MANUAL_DARK_ON, HudInputSources.HUD, "notice-1")
        input(HudInputKinds.MANUAL_DARK_OFF, HudInputSources.HUD, "notice-1")

        assertEquals(0, photoCalls)
        assertEquals(0, voiceCalls)
        assertEquals(0, ringExtensionCalls)
        assertEquals(0, darkVoiceCalls)
        assertTrue(darkStates.isEmpty())
        assertTrue(noticeActions.isEmpty())
    }

    @Test
    fun `manual display state comes from the HUD and not a ring gesture`() {
        input(HudInputKinds.MANUAL_DARK_ON, HudInputSources.RING)
        input(HudInputKinds.MANUAL_DARK_ON, HudInputSources.HUD)
        input(HudInputKinds.MANUAL_DARK_OFF, HudInputSources.TOUCHPAD)
        input(HudInputKinds.MANUAL_DARK_OFF, HudInputSources.HUD)

        assertEquals(listOf(true, false), darkStates)
        assertEquals(0, voiceCalls)
    }

    @Test
    fun `a dark voice gesture uses the explicit voice route`() {
        input(HudInputKinds.DARK_VOICE, HudInputSources.HUD)
        input(HudInputKinds.DARK_VOICE, HudInputSources.RING)
        input(HudInputKinds.DARK_VOICE, HudInputSources.KEY)

        assertEquals(2, darkVoiceCalls)
        assertEquals(0, voiceCalls)
    }

    private suspend fun awaitDocument(predicate: (HudDocument) -> Boolean): HudDocument =
        withTimeout(5_000) {
            while (sent.none(predicate)) delay(10)
            sent.last(predicate)
        }

    @Test
    fun `swipes move the window, a tap returns to the newest entry`() =
        runBlocking<Unit> {
            gateway.history =
                (0..5).map {
                    FakeGateway.historyMessage(
                        if (it % 2 ==
                            0
                        ) {
                            "user"
                        } else {
                            "assistant"
                        },
                        "Eintrag $it",
                        1_000L + it,
                    )
                }
            projection.start()
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            withTimeout(5_000) { client.messages.first { it.size == 6 } }
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            val newest = awaitDocument { texts(it).contains("Eintrag 5") }
            assertEquals(listOf("Eintrag 3", "Eintrag 4", "Eintrag 5"), texts(newest))
            assertTrue(meta(newest), !meta(newest).contains(" | -"))

            input(HudInputKinds.OLDER)
            input(HudInputKinds.OLDER)

            val back = awaitDocument { texts(it).contains("Eintrag 1") }
            assertEquals(listOf("Eintrag 1", "Eintrag 2", "Eintrag 3"), texts(back))
            assertTrue(meta(back).endsWith("-2"))

            input(HudInputKinds.NEWER)
            val oneForward = awaitDocument { meta(it).endsWith("-1") }
            assertEquals(listOf("Eintrag 2", "Eintrag 3", "Eintrag 4"), texts(oneForward))

            input(HudInputKinds.NEWEST)
            val home = awaitDocument { texts(it).contains("Eintrag 5") && sent.last().revision > back.revision }
            assertEquals(listOf("Eintrag 3", "Eintrag 4", "Eintrag 5"), texts(home))

            // Already at the newest entry: nothing new goes over the link.
            val before = sent.size
            input(HudInputKinds.NEWEST)
            input(HudInputKinds.NEWER)
            delay(100)
            assertEquals(before, sent.size)
        }

    @Test
    fun `a double tap walks the session list and a hold toggles talking`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(
                    FakeGateway.sessionRow("agent:main:main", updatedAt = 5),
                    FakeGateway.sessionRow("agent:review:main", updatedAt = 10),
                )
            projection.start()
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            // Core loads the list itself on connect (CoreContainer); here the client is bare.
            client.refreshSessions()
            withTimeout(5_000) { client.sessions.first { it.size == 2 } }
            client.switchSession("agent:main:main", loadHistory = false)

            input(HudInputKinds.SESSION_NEXT, HudInputSources.RING)

            withTimeout(5_000) { client.currentSessionKey.first { it == "agent:review:main" } }
            gateway.awaitRequest(Methods.SESSIONS_MESSAGES_SUBSCRIBE)

            input(HudInputKinds.VOICE)
            input(HudInputKinds.VOICE)
            assertEquals(2, voiceCalls)

            input(HudInputKinds.PHOTO, HudInputSources.RING)
            assertEquals(1, photoCalls)

            // An unknown intent is ignored, never guessed.
            input("teleport")
            assertEquals(2, voiceCalls)
        }

    // ---- the glasses with their menu, laid out and driven as 2.x ----

    private val menuState = MutableStateFlow(HudMenuState())
    private val display = MutableStateFlow(HudDisplay())
    private val previews = MutableStateFlow<List<String>>(emptyList())
    private val dictated = MutableStateFlow(HudDictation())
    private val recovery = HudSendRecovery()
    private val hidden = MutableStateFlow<Set<String>>(emptySet())
    private val hiddenModels = MutableStateFlow<Set<String>>(emptySet())
    private val calls = CopyOnWriteArrayList<String>()
    private val appsFlow = MutableStateFlow<List<ExtensionHudApp>>(emptyList())
    private val waitingApprovals = MutableStateFlow<List<PendingApproval>>(emptyList())
    private val waitingQuestions = MutableStateFlow<List<com.jsos.core.openclaw.PendingQuestion>>(emptyList())
    private val cards =
        HudPrompts(
            approvals = waitingApprovals,
            questions = waitingQuestions,
            decide = { id, decision ->
                calls += "decide $id $decision"
                null
            },
            answer = { id, _ ->
                calls += "answer $id"
                null
            },
            cancel = { null },
            voiceConnection = { "local" to "glasses" },
            onSpeak = { false },
            onStopSpeaking = {},
            scope = scope,
        )
    private val glasses =
        HudProjection(
            prompts = cards,
            failedInputs = recovery.failed.map { failed -> failed.mapValues { it.value.input() } },
            client = client,
            peer = runtime.hudLink.map { (it as? HudLinkState.Ready)?.peerSession },
            staged = previews,
            display = display,
            dictation = dictated,
            hidden = hidden,
            hiddenModels = hiddenModels,
            menu = menuState,
            apps = appsFlow,
            send = {
                sent += it
                true
            },
            scope = scope,
            clock = { 1_700_000_000_000L },
            debounceMs = 30,
            menuIdleMs = 600,
        )
    private var onNewHudChat: () -> Unit = { calls += "new session" }
    private val menuRouter =
        HudInputRouter(
            client,
            glasses,
            prompts = cards,
            onVoice = { calls += "voice" },
            onContinuousListen = {
                calls += "continuous"
                menuState.value = menuState.value.copy(continuousListening = !menuState.value.continuousListening)
            },
            onPhoto = { calls += "photo" },
            onPhotoAnalysis = { calls += "analyze photo" },
            onTts = { calls += "tts" },
            onTtsSource = { calls += "source" },
            onTtsOut = { calls += "tts out" },
            onUiLanguage = { calls += "language $it" },
            onCommand = { calls += "command $it" },
            onDisplay = { calls += "display $it" },
            onAr = { calls += "ar $it" },
            onRing = { calls += "ring $it" },
            onSendPhotos = { calls += "send photos" },
            onRemovePhoto = { calls += "remove $it" },
            onClearText = { calls += "clear" },
            onExit = { calls += "exit" },
            onHudClosed = { calls += "closed" },
            onNewSession = { onNewHudChat() },
            onSendMode = { calls += "send mode" },
            onMeasurement = { id ->
                calls += "measurement $id"
                val sample =
                    id?.let {
                        com.jsos.core.hud.document
                            .HudMeasurement("Tempo", "5 km/h", "Pixel · GPS")
                    }
                menuState.value = menuState.value.copy(selectedMeasurement = id, measurement = sample)
            },
            onQuiet = { minutes ->
                calls += "quiet $minutes"
                menuState.value = menuState.value.copy(quietUntil = com.jsos.core.protocol.HudQuiet.deadline(minutes, 100L))
            },
            onAppNoticesEnabled = { enabled ->
                calls += "notices $enabled"
                menuState.value = menuState.value.copy(appNoticesEnabled = enabled)
            },
            onTalkVisualEnabled = { enabled ->
                calls += "visual $enabled"
                menuState.value = menuState.value.copy(talkVisualEnabled = enabled)
            },
            onDarkHudVoice = {
                calls += "dark voice"
                menuState.value = menuState.value.copy(darkHudVoice = !menuState.value.darkHudVoice)
            },
            hidden = { hidden.value },
            onShowSession = { key ->
                calls += "show session $key"
                hidden.value = hidden.value - key
            },
            onShowModel = { ref ->
                calls += "show model $ref"
                hiddenModels.value = hiddenModels.value - ref
            },
            readyHudPeer = { (runtime.hudLink.value as? HudLinkState.Ready)?.peerSession },
            localHudSession = { "test-core" },
        )

    private fun menuInput(
        kind: String,
        source: String = HudInputSources.TOUCHPAD,
        bound: com.jsos.core.protocol.HudPromptTarget? = target(sent.lastOrNull()),
    ) = menuRouter.handle(
        Envelope(
            type = SurfaceTypes.HUD_INPUT,
            seq = 1,
            body =
                ProtocolJson.codec.encodeToJsonElement(
                    HudInputBody.serializer(),
                    HudInputBody(kind, source, prompt = bound),
                ),
        ),
    )

    private fun touchDoubleTap() {
        var captured: com.jsos.core.protocol.HudPromptTarget? = null
        val touch =
            GestureRecognizer(scope, { captured = target(sent.lastOrNull()) }) { gesture ->
                menuInput(gesture.toInputKind(HudInputSources.TOUCHPAD), bound = captured)
            }
        touch.down(50f, 50f, 10_000)
        touch.up(50f, 50f, 10_050)
        touch.down(50f, 50f, 10_100)
        touch.up(50f, 50f, 10_150)
    }

    private fun target(doc: HudDocument?): com.jsos.core.protocol.HudPromptTarget? =
        doc?.let { d ->
            listPanelOf(d)?.takeIf { it.alert }?.let { panel ->
                com.jsos.core.protocol
                    .HudPromptTarget("local", d.view.windowId, panel.rows.indexOfFirst { it.selected })
            }
        }

    private fun countedInput(
        kind: String,
        n: Long,
        target: com.jsos.core.protocol.HudPromptTarget? = target(sent.lastOrNull()),
        source: String = HudInputSources.RING,
    ) = menuRouter.handle(
        Envelope(
            type = SurfaceTypes.HUD_INPUT,
            seq = n,
            body =
                ProtocolJson.codec.encodeToJsonElement(
                    HudInputBody.serializer(),
                    HudInputBody(kind, source, n, target),
                ),
        ),
    )

    private fun menuOf(document: HudDocument) =
        (document.root as Panel).children.filterIsInstance<MenuBar>().singleOrNull()

    private fun pageOf(document: HudDocument) =
        menuOf(document)
            ?.page()
            ?.first
            ?.map { it.label }
            .orEmpty()

    private fun listPanelOf(document: HudDocument) =
        (document.root as Panel).children.filterIsInstance<ListPanel>().singleOrNull()

    private fun stagedOf(document: HudDocument) =
        (document.root as Panel).children.filterIsInstance<StagedInput>().singleOrNull()

    private suspend fun linkedGlasses(sessions: Int = 0) {
        if (sessions > 0) {
            gateway.sessions =
                listOf(
                    FakeGateway.sessionRow("agent:main:main", updatedAt = 5),
                    FakeGateway.sessionRow("agent:review:main", updatedAt = 10),
                    FakeGateway.sessionRow("agent:lab:main", updatedAt = 15),
                ).take(sessions)
        }
        glasses.start()
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
        if (sessions > 0) {
            client.refreshSessions()
            withTimeout(5_000) { client.sessions.first { it.size == sessions } }
            client.switchSession("agent:main:main", loadHistory = false)
        }
        runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
        // The first picture means the projection has the sessions and the models.
        awaitDocument { true }
    }

    @Test
    fun anOldReplyCannotReplaceAUserSelectionOrApproval() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            linkedGlasses(sessions = 3)
            val peer = (runtime.hudLink.value as HudLinkState.Ready).peerSession
            val window = checkNotNull(glasses.replyWindow(peer, null))
            val stamp = client.selectionStamp
            client.switchSession("agent:lab:main", loadHistory = false)
            assertFalse(glasses.openReply(peer, window, stamp, "agent:main:main", null, null))
            assertEquals("agent:lab:main", client.currentSessionKey.value)
            val question = com.jsos.core.openclaw.QuestionItem(
                "one", "Test", "Test?", listOf(com.jsos.core.openclaw.QuestionOption("OK")),
            )
            waitingQuestions.value = listOf(
                com.jsos.core.openclaw.PendingQuestion("q", listOf(question), expiresAtMs = System.currentTimeMillis() + 60_000),
            )
            awaitDocument { listPanelOf(it)?.question == true }
            assertNull(glasses.replyWindow(peer, null))
        }

    @Test
    fun `reply routing opens the matching conversation only from an unchanged window`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID)
            val app = FakeHudApp()
            appsFlow.value = listOf(app)
            linkedGlasses(sessions = 2)
            awaitDocument { menuOf(it)?.items?.any { row -> row.label == app.launcherLabel } == true }
            val peer = (runtime.hudLink.value as HudLinkState.Ready).peerSession
            val window = checkNotNull(glasses.replyWindow(peer, app.id))
            val stamp = client.selectionStamp
            assertFalse(glasses.openReply(peer, window, stamp, null, app.id, "old-room"))
            assertTrue(glasses.openReply(peer, window, stamp, null, app.id, app.replyContext))
            assertEquals(app, glasses.openApp)
            assertNull(glasses.replyWindow(peer, null))
            glasses.showHome()
            val home = checkNotNull(glasses.replyWindow(peer, null))
            assertFalse(glasses.openReply(peer, home, "old", "agent:main:main", null, null))
            assertFalse(glasses.openReply(peer, home, stamp, "unknown", null, null))
            assertTrue(glasses.openReply(peer, home, stamp, "agent:main:main", null, null))
            assertEquals(HudFocus.Content, glasses.focus)
            assertNull(glasses.openApp)
            dictated.value = HudDictation("draft")
            awaitDocument { stagedOf(it)?.text == "draft" }
            assertNull(glasses.replyWindow(peer, app.id))
            assertNull(glasses.replyWindow("wrong-peer", null))
        }

    @Test
    fun `launch opens the active gateway chat at the newest entry instead of an extension`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            gateway.history =
                (0..5).map {
                    FakeGateway.historyMessage(if (it % 2 == 0) "user" else "assistant", "Eintrag $it", 1_000L + it)
                }
            val app = FakeHudApp()
            appsFlow.value = listOf(app)
            linkedGlasses(sessions = 2)
            val session = "agent:review:main"
            client.switchSession(session, loadHistory = false)
            val history = client.loadHistory(session)
            assertEquals(6, history.size)
            awaitDocument { menuOf(it)?.items?.any { item -> item.label == app.launcherLabel } == true }
            glasses.showChat()
            val newest = awaitDocument { texts(it).lastOrNull() == "Eintrag 5" }
            glasses.openApp(app.id)
            assertEquals(app, glasses.openApp)
            val extension =
                awaitDocument { it.revision > newest.revision && texts(it).lastOrNull() == "Hallo aus dem Raum" }

            countedInput(HudInputKinds.OPEN_CHAT, 1, source = HudInputSources.HUD)

            val opened = awaitDocument { it.revision > extension.revision && it.input == 1L }
            assertEquals("Eintrag 5", texts(opened).last())
            assertNull(glasses.openApp)
            assertNull(menuOf(opened))
            assertEquals(HudFocus.Content, glasses.focus)
            assertEquals(session, client.currentSessionKey.value)
        }

    @Test
    fun `an opted-in conversation delivers explicit wait and chat height controls`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID)
            val app = FakeHudApp()
            app.view.value =
                app.view.value.copy(
                    busy = true,
                    awaitingReply = true,
                    conversationControls = true,
                )
            appsFlow.value = listOf(app)
            linkedGlasses()
            awaitDocument { menuOf(it)?.items?.any { item -> item.label == app.launcherLabel } == true }

            glasses.openApp(app.id)
            val waiting = awaitDocument { it.view.awaitingReply == true }
            assertEquals(HudCompanionPhase.THINKING, waiting.view.companion)
            assertTrue(waiting.view.chatHeightControl)

            // Other participants may still be busy once the first real answer has arrived.
            app.view.value = app.view.value.copy(awaitingReply = false)
            val finished = awaitDocument { it.view.awaitingReply == false }
            assertEquals(HudCompanionPhase.IDLE, finished.view.companion)
        }

    @Test
    fun `a launch before the first projection applies after the initial menu style`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "3.0.0-dev")
            countedInput(HudInputKinds.OPEN_CHAT, 1, source = HudInputSources.HUD)
            glasses.start()

            val opened = awaitDocument { it.input == 1L }
            assertEquals(HudMenuStyles.ROKID, opened.view.menuStyle)
            assertNull(menuOf(opened))
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `a repeated launch and ordinary sync keep the wearers new focus`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            linkedGlasses()
            countedInput(HudInputKinds.OPEN_CHAT, 1, source = HudInputSources.HUD)
            awaitDocument { it.input == 1L }
            glasses.showApps()
            val apps = awaitDocument { menuOf(it)?.let { bar -> bar.launcher && bar.selected >= 0 } == true }

            countedInput(HudInputKinds.OPEN_CHAT, 1, source = HudInputSources.HUD)
            val retry = awaitDocument { it.revision > apps.revision }
            assertEquals("apps", retry.windowKey)
            assertEquals(1L, retry.input)

            countedInput(HudInputKinds.OPEN_CHAT, 2, source = HudInputSources.RING)
            menuInput(HudInputKinds.SYNC, source = HudInputSources.HUD)
            val synced = awaitDocument { it.revision > retry.revision }
            assertEquals("apps", synced.windowKey)
            assertEquals(1L, synced.input)
        }

    @Test
    fun `launch while a prompt is pending keeps the prompt on screen`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            linkedGlasses()
            waitingApprovals.value = listOf(PendingApproval(id = "a", kind = ApprovalKind.EXEC, command = "ls"))
            val approval = awaitDocument { listPanelOf(it)?.alert == true }

            countedInput(HudInputKinds.OPEN_CHAT, 1, target = null, source = HudInputSources.HUD)

            val response = awaitDocument { it.input == 1L }
            assertEquals(approval.view.windowId, response.view.windowId)
            assertEquals(listPanelOf(approval), listPanelOf(response))
            assertTrue(calls.none { it.startsWith("decide ") })
            waitingApprovals.value = emptyList()
            awaitDocument { it.revision > response.revision && listPanelOf(it) == null }
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `a notice opens only its delivered chat window and closing returns to that chat`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT)
            val app = FakeHudApp()
            appsFlow.value = listOf(app)
            linkedGlasses(sessions = 2)
            val chat = checkNotNull(client.currentSessionKey.value)
            val peer = (runtime.hudLink.value as HudLinkState.Ready).peerSession
            val window =
                withTimeout(5_000) {
                    var current = glasses.noticeWindow(peer)
                    while (current == null) {
                        delay(10)
                        current = glasses.noticeWindow(peer)
                    }
                    checkNotNull(current)
                }
            var preparations = 0

            fun prepare(): Boolean {
                preparations++
                return true
            }

            assertFalse(glasses.openNoticeApp(app.id, "notice-stale", peer, window + 1, ::prepare))
            assertEquals(0, preparations)
            assertTrue(glasses.openNoticeApp(app.id, "notice-live", peer, window, ::prepare))
            val opened = awaitDocument { it.view.noticeApp == "notice-live" }
            assertEquals(app, glasses.openApp)
            assertEquals(1, preparations)

            glasses.closeApp()
            awaitDocument { it.revision > opened.revision && it.view.noticeApp == null }
            assertNull(glasses.openApp)
            assertEquals(HudFocus.Content, glasses.focus)
            assertEquals(chat, client.currentSessionKey.value)
        }

    @Test
    fun delayedFailureOnlyReturnsToItsOwnerAfterNewInputIsGone() =
        runBlocking<Unit> {
            linkedGlasses(sessions = 2)
            val first =
                AttachmentOwner(
                    checkNotNull(client.currentGatewayFingerprint),
                    checkNotNull(client.currentSessionKey.value),
                )
            val second =
                first.copy(
                    session =
                        client.sessions.value
                            .first { it.key != first.session }
                            .key,
                )
            val original =
                HudSendDraft(first, "old draft", listOf(StagedPhoto(ImageAttachment("photo", "test.jpg"), "preview")))
            assertTrue(recovery.begin(first, null))
            client.switchSession(second.session, loadHistory = false)
            dictated.value = HudDictation("new draft", listening = true)
            val other = awaitDocument { stagedOf(it)?.text == "new draft" }
            recovery.finish(original, sent = false)
            assertNull(recovery.failed.value[second])
            dictated.value = HudDictation()
            val emptyOther = awaitDocument { it.revision > other.revision && stagedOf(it) == null }
            // Fresh words still take precedence over a retained failure when the owner returns.
            dictated.value = HudDictation("new draft", listening = true)
            val editing = awaitDocument { it.revision > emptyOther.revision && stagedOf(it)?.text == "new draft" }
            client.switchSession(first.session, loadHistory = false)
            val fresh = awaitDocument { it.revision > editing.revision && stagedOf(it)?.text == "new draft" }
            assertEquals(0, stagedOf(fresh)?.photos)
            assertTrue(!recovery.begin(first, null))
            assertTrue(recovery.begin(second, null))
            recovery.finish(HudSendDraft(second, "elsewhere", emptyList()), sent = true)
            dictated.value = HudDictation()
            val old = awaitDocument { it.revision > fresh.revision && stagedOf(it)?.text == original.text }
            assertEquals(listOf("preview"), stagedOf(old)?.thumbnails)
            assertTrue(stagedOf(old)?.canSend == true)
            assertTrue(recovery.begin(first, original))
            assertTrue(!recovery.begin(first, original))
            recovery.finish(original, sent = true)
            awaitDocument { it.revision > old.revision && stagedOf(it) == null }
        }

    @Test fun spokenSlotsOpenOnlyTheConfirmedAppAndNeverChooseAnUnrelatedMenuAction() =
        runBlocking<Unit> {
            val requested = mutableListOf<String>()
            val app =
                object : ExtensionHudApp by FakeHudApp("coding-room", "Coding Room") {
                    override fun selectVoiceSlot(name: String): Pair<Boolean, String>? {
                        requested.add(name)
                        return (name == "Work") to name
                    }
                }
            appsFlow.value = listOf(app, FakeHudApp("storage", "Storage"))
            linkedGlasses()
            glasses.openMenu()
            awaitDocument { menuOf(it)?.items?.count { row -> row.label == "BOX" } == 2 }
            assertFalse(glasses.selectVoiceSlot("box", "Work").first)
            assertFalse(glasses.selectVoiceSlot("Storage", "Work").first)
            assertTrue(requested.isEmpty())
            assertFalse(glasses.selectVoiceSlot("codingroom", "Unknown").first)
            assertNull(glasses.openApp)
            assertTrue(glasses.selectVoiceSlot("coding-room", "Work").first)
            assertTrue(glasses.openApp === app)
            assertEquals(listOf("Unknown", "Work"), requested)
        }

    @Test fun spokenSessionsUseOnlyVisibleRoomsAndNeverCreateOne() =
        runBlocking<Unit> {
            linkedGlasses(sessions = 3)
            val current = client.currentSessionKey.value
            val lab = "agent:lab:main"
            val other = "agent:review:main"

            fun name(room: SessionInfo) = if (room.key == lab || room.key == other) "Research room" else room.name
            assertFalse(glasses.openVoiceSession("Research room", emptySet(), ::name).first)
            assertFalse(glasses.openVoiceSession(other, setOf(other), ::name).first)
            assertFalse(glasses.openVoiceSession("Research", emptySet(), ::name).first)
            assertEquals(current, client.currentSessionKey.value)
            assertTrue(glasses.openVoiceSession(" research ROOM ", setOf(other), ::name).first)
            assertEquals(lab, client.currentSessionKey.value)
            assertEquals(HudFocus.Content, glasses.focus)
            client.disconnect()
            assertFalse(glasses.openVoiceSession(lab, emptySet(), ::name).first)
            FakeGateway().use { next ->
                client.connect(next.start())
                withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
                assertFalse(glasses.openVoiceSession(lab, emptySet(), ::name).first)
            }
        }

    @Test
    fun spokenAppNamesRequireAnUnambiguousDestination() =
        runBlocking<Unit> {
            val first = FakeHudApp("first-room")
            appsFlow.value = listOf(first, FakeHudApp("second-room"))
            linkedGlasses()
            glasses.openMenu()
            awaitDocument { menuOf(it)?.items?.count { row -> row.label == "BOX" } == 2 }
            assertEquals(false, glasses.openNamedView("Test Room"))
            assertEquals(null, glasses.openApp)
            assertEquals(null, glasses.openNamedView("Unknown"))
            assertEquals(true, glasses.openNamedView("first-room"))
            assertEquals(first, glasses.openApp)
            assertEquals(true, glasses.openNamedView("Chat"))
            assertEquals(null, glasses.openApp)
        }

    @Test
    fun `equally named apps and nested windows have distinct ids while updates and selection keep theirs`() =
        runBlocking<Unit> {
            val first = FakeHudApp("first-room")
            val second = FakeHudApp("second-room")
            val longName = "Forschungsrunde für Kameratests und Spracherkennung"
            val original =
                first.view.value.lists
                    .getValue("agents")
            val agents =
                original.copy(
                    rows =
                        listOf(original.rows.first().copy(label = longName)) + original.rows.drop(1),
                )
            first.view.value = first.view.value.copy(lists = mapOf("agents" to agents, "another" to agents))
            appsFlow.value = listOf(first, second)
            linkedGlasses()
            glasses.openMenu()
            awaitDocument { menuOf(it)?.items?.count { row -> row.label == "BOX" } == 2 }
            glasses.openApp(first.id)
            val one = awaitDocument { texts(it).contains("Hallo aus dem Raum") }
            first.view.value = first.view.value.copy(entries = listOf(ExtensionHudEntry("Lab", "Second message")))
            val change = awaitDocument { it.revision > one.revision && texts(it).contains("Second message") }
            assertEquals(one.windowKey, change.windowKey)
            assertTrue(glasses.openAppList("agents"))
            val list = sent.last()
            assertEquals(longName, listPanelOf(list)?.rows?.firstOrNull()?.primary)
            menuInput(HudInputKinds.NEWER)
            assertEquals(list.windowKey, sent.last().windowKey)
            assertTrue(glasses.openAppList("another"))
            val nested = sent.last()
            assertEquals(listPanelOf(list)?.title, listPanelOf(nested)?.title)
            assertTrue(list.windowKey != nested.windowKey)
            menuInput(HudInputKinds.BACK)
            assertEquals(HudFocus.List(HudList.APP, 1), glasses.focus)
            val parent = sent.last()
            assertEquals(listPanelOf(list)?.title, listPanelOf(parent)?.title)
            assertTrue(parent.windowKey != nested.windowKey)
            glasses.openApp(second.id)
            val two = awaitDocument { it.revision > parent.revision && it.windowKey.startsWith("content:") }
            assertTrue(one.windowKey != two.windowKey)
        }

    @Test
    fun `pin row is available from the chat in both menu styles and returns to the same conversation`() =
        runBlocking<Unit> {
            linkedGlasses(sessions = 2)
            val session = client.currentSessionKey.value
            for (style in listOf(HudMenuStyles.CLASSIC, HudMenuStyles.ROKID)) {
                if (style == HudMenuStyles.ROKID) {
                    display.value = HudDisplay(menuStyle = style)
                    awaitDocument { it.view.menuStyle == style && menuOf(it)?.selected == -1 }
                    menuInput(HudInputKinds.NEWER)
                    menuInput(HudInputKinds.NEWEST)
                }
                assertEquals(HudFocus.Content, glasses.focus)
                menuInput(HudInputKinds.MENU)
                val root = menuOf(awaitDocument { it.view.menuStyle == style && menuOf(it)?.selected == 0 })!!
                val toolsLabel = if (style == HudMenuStyles.ROKID) "AR-Werkzeuge" else "AR"
                val tools = root.items.indexOfFirst { it.label == toolsLabel }
                assertTrue(tools >= 0)
                repeat(tools) { menuInput(HudInputKinds.NEWER) }
                menuInput(HudInputKinds.NEWEST)
                val panel =
                    listPanelOf(
                        awaitDocument {
                            it.view.menuStyle == style &&
                                listPanelOf(it)?.title == "AR TOOLS"
                        },
                    )!!
                assertEquals("Anpinnen", panel.rows.single { it.selected }.primary)
                assertEquals(ListRow.ACTION_CHAT_PIN, panel.rows.first().actionId)
                assertTrue(panel.rows.drop(1).all { it.actionId.isEmpty() })
                menuInput(HudInputKinds.NEWEST)
                assertEquals(HudFocus.Content, glasses.focus)
                assertEquals(session, client.currentSessionKey.value)
                assertTrue(calls.isEmpty())
            }
        }

    @Test
    fun quietSelectionByRingReturnsToTheSameCarouselEntry() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            menuState.value = HudMenuState(quietUntil = 0L)
            linkedGlasses()
            val launcher = checkNotNull(menuOf(awaitDocument { menuOf(it)?.items?.any { row -> row.icon == "quiet" } == true }))
            val index = launcher.items.indexOfFirst { it.icon == "quiet" }
            repeat(index + 1) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            val origin = glasses.focus
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertEquals(HudList.QUIET, (glasses.focus as HudFocus.List).list)
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertEquals(listOf("quiet 30"), calls)
            assertEquals(origin, glasses.focus)
        }

    @Test
    fun `Rokid carousel starts at Chat and follows the preferred apps in both directions`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            val reports = FakeHudApp("reports", "Reports")
            val notes = FakeHudApp("room", "Notes", launcherPosition = 3)
            val viewer = FakeHudApp("camera-app", "Viewer", launcherPosition = -4)
            val files = FakeHudApp("files", "Files")
            val workspace = FakeHudApp("coding-app", "Workspace", launcherPosition = 2)
            appsFlow.value = listOf(reports, notes, viewer, files, workspace)
            linkedGlasses()
            var shown = awaitDocument { doc -> menuOf(doc)?.items?.any { it.label == viewer.launcherLabel } == true }
            var number = 0L
            val catalog = menuOf(shown)!!.items.map { it.label }
            assertEquals(listOf("Chat", "Sitzungen", "Workspace", "Notes"), catalog.take(4))
            assertEquals(listOf("Viewer", "HUD-Position", "Einstellungen", "JSOS beenden"), catalog.takeLast(4))
            assertEquals(listOf("Reports", "Files"), catalog.filter { it in setOf("Reports", "Files") })
            assertEquals(catalog.size, catalog.toSet().size)

            fun selected(doc: HudDocument): String? = menuOf(doc)!!.let { it.items.getOrNull(it.selected)?.label }
            for (source in listOf(HudInputSources.RING, HudInputSources.TOUCHPAD)) {
                fun swipe(
                    step: Int,
                    expected: String?,
                ) {
                    val prediction = requireNotNull(HudPrediction.swipe(shown, step, null))
                    val gesture = if (step > 0) HudInputKinds.NEWER else HudInputKinds.OLDER
                    countedInput(gesture, ++number, source = source)
                    shown = sent.last { it.input == number }
                    assertEquals("$source predicted", expected, selected(prediction))
                    assertEquals("$source acknowledged", expected, selected(shown))
                }

                assertEquals(HudFocus.Home, glasses.focus)
                swipe(-1, null) // A left swipe on Home must not wrap straight into Exit.
                listOf("Chat", "Sitzungen", "Workspace", "Notes").forEach { swipe(1, it) }
                listOf("Workspace", "Sitzungen", "Chat").forEach { swipe(-1, it) }
                listOf("JSOS beenden", "Einstellungen", "HUD-Position", "Viewer").forEach { swipe(-1, it) }
                listOf("HUD-Position", "Einstellungen", "JSOS beenden", "Chat").forEach { swipe(1, it) }
                countedInput(HudInputKinds.BACK, ++number, source = source)
                shown = sent.last { it.input == number }
                assertNull(selected(shown))
            }
        }

    @Test
    fun `missing preferred carousel apps leave no holes and do not reorder the compact menu`() {
        val state = HudMenuState()
        val files = FakeHudApp("files", "Files")
        val reports = FakeHudApp("reports", "Reports")
        val viewer = FakeHudApp("camera-app", "Viewer", launcherPosition = -4)
        val missing = HudMenus.launcherEntries(state, listOf(files, viewer, reports))
        assertEquals(listOf("Chat", "Sitzungen"), missing.take(2).map { it.label })
        assertEquals(
            listOf("Viewer", "HUD-Position", "Einstellungen", "JSOS beenden"),
            missing.takeLast(4).map { it.label },
        )
        assertEquals(
            listOf("Files", "Reports", "Viewer"),
            missing.filter { it.action == HudAction.APP }.map { it.label },
        )
        assertEquals(missing.size, missing.distinctBy { it.action to it.value }.size)

        val workspace = FakeHudApp("coding-app", "Workspace", launcherPosition = 2)
        val notes = FakeHudApp("room", "Notes", launcherPosition = 3)
        val apps = listOf(files, notes, viewer, reports, workspace)
        val compact =
            HudMenus
                .pages(
                    state,
                    apps.map { HudMenuEntry(HudAction.APP, it.label, it.icon, it.id) },
                ).flatten()
        assertEquals(apps.map { it.id }, compact.filter { it.action == HudAction.APP }.map { it.value })
        assertEquals(HudMenus.BOXES, compact.filter { it.action != HudAction.APP }.map { it.action })

        val manyApps = apps + List(40) { FakeHudApp("extra-$it", "Extra $it") }
        val bounded = HudMenus.launcherEntries(state, manyApps)
        assertEquals(HudDocumentLimits.MAX_LAUNCHER_ITEMS, bounded.size)
        assertEquals(bounded.size, bounded.distinctBy { it.action to it.value }.size)
        assertEquals(listOf("Chat", "Sitzungen", "Workspace", "Notes"), bounded.take(4).map { it.label })
        assertEquals(
            listOf("Viewer", "HUD-Position", "Einstellungen", "JSOS beenden"),
            bounded.takeLast(4).map { it.label },
        )
    }

    @Test
    fun `each numbered carousel swipe confirms exactly its next app even with two outstanding inputs`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            val reports = FakeHudApp("reports", "Reports")
            val room = FakeHudApp("room", "Workspace")
            val notes = FakeHudApp("notes", "Notes")
            val files = FakeHudApp("files", "Files")
            val extensions = listOf(reports, room, notes, files)
            appsFlow.value = extensions
            linkedGlasses()
            val home = awaitDocument { doc -> menuOf(doc)?.items?.any { it.label == files.launcherLabel } == true }
            val catalog = menuOf(home)!!.items.map { it.label }
            assertEquals(catalog.size, catalog.toSet().size)
            assertEquals(
                extensions.map { it.launcherLabel },
                catalog.filter { label ->
                    extensions.any {
                        it.launcherLabel ==
                            label
                    }
                },
            )

            var number = 1L
            countedInput(HudInputKinds.NEWER, number)

            fun confirmed() = sent.last { it.input == number }

            fun selected(doc: HudDocument): String = menuOf(doc)!!.let { it.items[it.selected].label }
            assertEquals("Chat", selected(confirmed()))

            for (source in listOf(HudInputSources.RING, HudInputSources.TOUCHPAD)) {
                for (step in listOf(1, -1)) {
                    val kind = if (step > 0) HudInputKinds.NEWER else HudInputKinds.OLDER
                    val visited = mutableListOf<String>()
                    repeat(catalog.size) { i ->
                        val guess = requireNotNull(HudPrediction.swipe(confirmed(), step, null))
                        countedInput(kind, ++number, source = source)
                        val actual = selected(confirmed())
                        assertEquals(catalog[((i + 1) * step).mod(catalog.size)], actual)
                        assertEquals(actual, selected(guess))
                        visited += actual
                    }
                    assertEquals(catalog.toSet(), visited.toSet())
                }

                repeat(
                    catalog.indexOf(room.launcherLabel),
                ) { countedInput(HudInputKinds.NEWER, ++number, source = source) }
                val start = confirmed()
                assertEquals(room.id, glasses.launcherAction()?.value)
                val firstGuess = requireNotNull(HudPrediction.swipe(start, 1, null))
                val secondGuess = requireNotNull(HudPrediction.swipe(firstGuess, 1, null))
                countedInput(HudInputKinds.NEWER, ++number, source = source)
                val firstAck = confirmed()
                countedInput(HudInputKinds.NEWER, ++number, source = source)
                val lastAck = confirmed()
                val delivered = requireNotNull(HudPatch.between(start, firstAck)?.applyTo(start))
                assertEquals(number - 1, delivered.input)
                assertEquals(notes.launcherLabel, selected(delivered))
                val withRemainingSwipe = requireNotNull(HudPrediction.swipe(delivered, 1, null))
                assertEquals(selected(secondGuess), selected(withRemainingSwipe))
                val final = requireNotNull(HudPatch.between(delivered, lastAck)?.applyTo(delivered))
                assertEquals(number, final.input)
                assertEquals(selected(secondGuess), selected(final))
                repeat(menuOf(final)!!.selected) { countedInput(HudInputKinds.OLDER, ++number, source = source) }
                assertEquals("Chat", selected(confirmed()))
            }
        }

    @Test
    fun `chat height is scoped to the normal framed chat including its draft`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID)
            val app = FakeHudApp()
            appsFlow.value = listOf(app)
            linkedGlasses()
            val home = awaitDocument { menuOf(it)?.items?.any { entry -> entry.label == app.launcherLabel } == true }
            assertTrue(!home.view.chatHeightControl)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val chat = awaitDocument { it.view.chatHeightControl }
            assertEquals(HudFocus.Content, glasses.focus)
            dictated.value = HudDictation("Entwurf")
            val draft = awaitDocument { it.revision > chat.revision && stagedOf(it)?.text == "Entwurf" }
            assertTrue(draft.view.chatHeightControl)
            dictated.value = HudDictation()
            glasses.openApp(app.id)
            val extension = awaitDocument { it.revision > draft.revision && texts(it).contains("Hallo aus dem Raum") }
            assertTrue(!extension.view.chatHeightControl)
            glasses.showChat()
            awaitDocument { it.view.chatHeightControl }
            menuInput(HudInputKinds.MENU)
            val apps = awaitDocument { menuOf(it)?.launcher == true }
            assertTrue(!apps.view.chatHeightControl)
        }

    @Test
    fun `Rokid Home opens on a right swipe and keeps every app reachable on repeated turns`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ROKID)
            val app = FakeHudApp()
            appsFlow.value = listOf(app)
            linkedGlasses()

            fun current() = menuOf(sent.last())!!
            val home = awaitDocument { menuOf(it)?.items?.any { entry -> entry.label == app.launcherLabel } == true }
            assertEquals(HudFocus.Home, glasses.focus)
            assertTrue(current().items.any { it.label == "HUD-Position" })
            assertEquals(-1, current().selected)
            assertTrue(!(home.root as Panel).outlined && (home.root as Panel).children.size == 1)
            assertEquals(HudValidation.Valid, home.validate())
            val touch = GestureRecognizer(scope) { gesture -> menuInput(gesture.toInputKind(HudInputSources.TOUCHPAD)) }

            fun swipe(
                from: Float,
                to: Float,
            ) {
                touch.down(from, 100f, 0, rightAdvances = current().launcher)
                touch.up(to, 100f, 120)
            }
            swipe(20f, 220f)
            assertEquals("Chat", current().items[current().selected].label)
            swipe(220f, 20f)
            assertEquals(MenuItem.ACTION_EXIT, current().items[current().selected].actionId)
            val size = current().items.size
            for (step in listOf(1, -1)) {
                repeat(size * 2) {
                    val previous = current().selected
                    menuInput(if (step > 0) HudInputKinds.NEWER else HudInputKinds.OLDER, HudInputSources.RING)
                    assertEquals((previous + step).mod(size), current().selected)
                }
            }
            swipe(20f, 220f)
            val session = client.currentSessionKey.value
            menuInput(HudInputKinds.NEWEST)
            assertEquals(HudFocus.Content, glasses.focus)
            assertEquals(session, client.currentSessionKey.value)
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            assertEquals(listOf("voice"), calls.toList())
            menuInput(HudInputKinds.MENU)
            assertEquals("Chat", current().items[current().selected].label)
            val at = current().items.indexOfFirst { it.label == app.launcherLabel }
            repeat(at) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            assertEquals(app.launcherIcon, current().items[current().selected].icon)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(app, glasses.openApp)
            menuInput(HudInputKinds.NEWER)
            assertEquals("JSOS", current().items.first().label)
            assertTrue(!current().launcher)
            menuInput(HudInputKinds.NEWEST)
            assertNull(glasses.openApp)
            assertTrue(current().launcher)
            assertEquals(at, current().selected)
            menuInput(HudInputKinds.NEWEST)
            menuInput(HudInputKinds.MENU)
            assertEquals(at, current().selected)
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            assertEquals(HudFocus.Home, glasses.focus)
            delay(700)
            assertEquals(HudFocus.Home, glasses.focus)
            display.value = HudDisplay()
            awaitDocument { it.revision > home.revision && it.view.menuStyle == HudMenuStyles.CLASSIC }
            assertEquals(HudFocus.Content, glasses.focus)
            menuInput(HudInputKinds.MENU)
            assertTrue(!current().launcher)
        }

    @Test
    fun `the menu shows only while the wearer is in it, two pages like 2x`() =
        runBlocking<Unit> {
            linkedGlasses()
            assertNull(menuOf(sent.last()))

            // Past the newest entry the swipe goes on into the menu, onto the first box.
            menuInput(HudInputKinds.NEWER)
            val first = awaitDocument { menuOf(it) != null }
            // Both pages travel, so the glasses can move over them; the first is on screen.
            assertEquals(listOf(3, 4, 1), menuOf(first)!!.pages)
            assertEquals(listOf("CAM", "MIC", "AR"), pageOf(first))
            assertEquals(0, menuOf(first)!!.selected)

            // On over the end of page one: page two.
            repeat(3) { menuInput(HudInputKinds.NEWER) }
            val second = awaitDocument { pageOf(it).firstOrNull() == "SIZE" }
            assertEquals(listOf("SIZE", "MORE", "CMD", "SESS"), pageOf(second))
            assertEquals(0, menuOf(second)!!.page().second)

            // Back up over both pages and out: the menu is gone again.
            repeat(4) { menuInput(HudInputKinds.OLDER) }
            awaitDocument { menuOf(it) == null && it.revision > second.revision }
            assertEquals(HudFocus.Content, glasses.focus)

            // A double tap (or the glasses' back key) goes there as well; the ring's double tap back out.
            menuInput(HudInputKinds.MENU)
            val again = awaitDocument { menuOf(it) != null && it.revision > second.revision }
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            awaitDocument { menuOf(it) == null && it.revision > again.revision }
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `local exit cleans up without echoing or choosing a pending approval`() =
        runBlocking<Unit> {
            linkedGlasses()
            waitingApprovals.value =
                listOf(PendingApproval(id = "exit-check", kind = ApprovalKind.EXEC, command = "pwd"))
            awaitDocument { listPanelOf(it)?.alert == true }
            menuInput(HudInputKinds.OLDER)
            awaitDocument {
                listPanelOf(it)?.rows?.any { row -> row.primary == "ALLOW ONCE" && row.selected } == true
            }

            menuInput(HudInputKinds.EXIT)

            assertEquals(listOf("closed"), calls)
            assertEquals(1, waitingApprovals.value.size)
        }

    @Test
    fun `a double tap in the menu asks to close JSOS, a second one does, anything else cancels`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.MENU)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.MENU)
            val asked = awaitDocument { listPanelOf(it)?.title == HudProjection.EXIT_TITLE }
            assertEquals(HudProjection.EXIT_ROW, listPanelOf(asked)!!.rows.single().primary)

            // A swipe cancels: back in the menu on the same box.
            menuInput(HudInputKinds.OLDER)
            awaitDocument { menuOf(it)?.selected == 1 && it.revision > asked.revision }
            assertTrue(calls.none { it == "exit" })

            menuInput(HudInputKinds.MENU)
            awaitDocument { listPanelOf(it)?.title == HudProjection.EXIT_TITLE && it.revision > asked.revision }
            menuInput(HudInputKinds.MENU)
            assertEquals("exit", calls.last())
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `raw touch double tap on MIC does not start voice`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.MENU)
            menuInput(HudInputKinds.NEWER)
            awaitDocument { menuOf(it)?.selected == 1 }

            touchDoubleTap()

            assertEquals(emptyList<String>(), calls.toList())
            assertTrue(glasses.focus is HudFocus.Exit)
            delay(GestureRecognizer.DOUBLE_TAP_MS + 30)
            assertEquals(emptyList<String>(), calls.toList())
        }

    @Test
    fun `raw touch double tap on SEND does not send the draft`() =
        runBlocking<Unit> {
            linkedGlasses()
            dictated.value = HudDictation("Keep this draft")
            awaitDocument { stagedOf(it)?.text == "Keep this draft" }
            glasses.focusSend()
            assertEquals(HudFocus.Input(0), glasses.focus)

            touchDoubleTap()

            assertEquals(emptyList<String>(), calls.toList())
            assertEquals(HudFocus.Content, glasses.focus)
            delay(GestureRecognizer.DOUBLE_TAP_MS + 30)
            assertEquals(emptyList<String>(), calls.toList())
        }

    @Test
    fun `raw touch double tap denies without first allowing the selected action`() =
        runBlocking<Unit> {
            linkedGlasses()
            waitingApprovals.value =
                listOf(PendingApproval(id = "touch-test", kind = ApprovalKind.EXEC, command = "pwd"))
            awaitDocument { listPanelOf(it)?.alert == true }
            menuInput(HudInputKinds.OLDER)
            awaitDocument { listPanelOf(it)?.rows?.any { row -> row.primary == "ALLOW ONCE" && row.selected } == true }

            touchDoubleTap()

            withTimeout(5_000) { while (calls.none { it.startsWith("decide ") }) delay(10) }
            assertEquals(listOf("decide touch-test deny"), calls.toList())
            delay(GestureRecognizer.DOUBLE_TAP_MS + 30)
            assertEquals(listOf("decide touch-test deny"), calls.toList())
        }

    @Test
    fun `raw touch double tap confirms exit without cancelling it first`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.MENU)
            menuInput(HudInputKinds.MENU)
            awaitDocument { listPanelOf(it)?.title == HudProjection.EXIT_TITLE }

            touchDoubleTap()

            assertEquals(listOf("exit"), calls.toList())
            assertEquals(HudFocus.Content, glasses.focus)
            delay(GestureRecognizer.DOUBLE_TAP_MS + 30)
            assertEquals(listOf("exit"), calls.toList())
        }

    @Test
    fun `every document names the last input it answers, also when nothing moved`() =
        runBlocking<Unit> {
            linkedGlasses()
            val before = sent.last()

            // A tap in the conversation at its newest entry changes nothing on screen.
            countedInput(HudInputKinds.NEWEST, n = 7)
            val answer = awaitDocument { it.input == 7L }
            assertEquals(before.root, answer.root)

            countedInput(HudInputKinds.MENU, n = 8)
            val menu = awaitDocument { it.input == 8L }
            assertEquals(0, menuOf(menu)!!.selected)
        }

    @Test
    fun `the boxes do what 2x's boxes do`() =
        runBlocking<Unit> {
            linkedGlasses()

            menuInput(HudInputKinds.MENU)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(listOf("photo"), calls)
            assertTrue("CAM keeps the menu open", glasses.focus is HudFocus.Menu)

            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(listOf("photo", "voice"), calls)
            assertEquals(HudFocus.Content, glasses.focus)

            menuInput(HudInputKinds.MENU)
            repeat(3) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            assertEquals("display SIZE", calls.last())
            assertTrue(glasses.focus is HudFocus.Menu)
        }

    @Test
    fun `direct photo accepts only one ring input for the visible chat and rejects a stale window`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val shown = awaitDocument { it.view.chatTools != null && menuOf(it) == null }
            val target =
                com.jsos.core.protocol
                    .HudPhotoTarget("test-core", shown.view.windowId)

            fun photo(
                n: Long,
                source: String,
                promptTarget: com.jsos.core.protocol.HudPhotoTarget = target,
            ) = menuRouter.handle(
                Envelope(
                    type = SurfaceTypes.HUD_INPUT,
                    seq = 1,
                    body =
                        ProtocolJson.codec.encodeToJsonElement(
                            HudInputBody.serializer(),
                            HudInputBody(HudInputKinds.PHOTO_ANALYSIS, source, n, photoTarget = promptTarget),
                        ),
                ),
            )

            photo(7, HudInputSources.TOUCHPAD)
            photo(7, HudInputSources.RING, target.copy(coreSession = "old-core"))
            assertTrue(calls.isEmpty())
            photo(7, HudInputSources.RING)
            photo(7, HudInputSources.RING)
            assertEquals(listOf("analyze photo"), calls)
            assertEquals(HudFocus.Content, glasses.focus)
            client.switchSession("agent:review:another-chat", loadHistory = false)
            photo(8, HudInputSources.RING)
            assertEquals(listOf("analyze photo"), calls)
        }

    @Test
    fun `the open chat focuses its photo action without entering the launcher or targeting a changed session`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val collapsed = awaitDocument { it.view.chatTools != null && menuOf(it) == null }
            assertEquals(
                ListRow.ACTION_CHAT_PIN,
                collapsed.view.chatTools!!
                    .items
                    .first()
                    .actionId,
            )
            assertEquals(
                MenuItem.ACTION_PHOTO_ANALYSIS,
                collapsed.view.chatTools!!
                    .items[2]
                    .actionId,
            )
            menuInput(HudInputKinds.NEWEST)
            assertTrue(calls.isEmpty())

            menuInput(HudInputKinds.NEWER)
            val focused = menuOf(awaitDocument { menuOf(it)?.items == collapsed.view.chatTools!!.items })!!
            assertFalse(focused.launcher)
            assertEquals(0, focused.selected)
            repeat(2) { menuInput(HudInputKinds.NEWER) }
            assertEquals(HudAction.PHOTO_ANALYSIS, glasses.menuAction()?.action)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(listOf("analyze photo"), calls)
            assertEquals(HudFocus.Content, glasses.focus)

            repeat(3) { menuInput(HudInputKinds.NEWER) }
            assertEquals(HudAction.PHOTO_ANALYSIS, glasses.menuAction()?.action)
            client.switchSession("agent:review:another-chat", loadHistory = false)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(listOf("analyze photo"), calls)
        }

    @Test
    fun `continuous conversation uses normal ring menu selection and focuses STOP during capture`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            val tools = awaitDocument { it.view.chatTools != null && menuOf(it) == null }.view.chatTools!!
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            assertEquals(listOf("voice"), calls)
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            repeat(tools.items.indexOfFirst { it.label == "Keep listening" }) {
                menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            }
            assertEquals(HudAction.CONTINUOUS_LISTEN, glasses.menuAction()?.action)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            dictated.value = HudDictation("Frage", listening = true)
            val listening = awaitDocument { it.view.continuousListening && stagedOf(it)?.listening == true }
            val predicted = HudPrediction.swipe(listening, 1, null)!!
            val predictedMenu = menuOf(predicted)!!
            assertEquals("STOP", predictedMenu.items[predictedMenu.selected].label)
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            val actual = menuOf(awaitDocument { menuOf(it)?.items == predictedMenu.items })!!
            assertEquals(predictedMenu.selected, actual.selected)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertEquals(listOf("voice", "continuous", "continuous"), calls)
            awaitDocument { !it.view.continuousListening }
        }

    @Test
    fun `voice only can open and return through the ring while the running conversation keeps STOP`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.GLANCE, menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true, continuousListening = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            val panel = awaitDocument { it.view.chatTools != null && menuOf(it) == null }
            val key = client.currentSessionKey.value

            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            assertEquals(HudAction.CONTINUOUS_LISTEN, glasses.menuAction()?.action)
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            assertEquals(HudAction.VOICE_VIEW, glasses.menuAction()?.action)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            val head = awaitDocument { it.revision > panel.revision && it.view.voiceOnly }
            assertEquals(panel.view.windowId, head.view.windowId)
            assertTrue(head.view.continuousListening)
            assertFalse(head.view.chatHeightControl)
            assertFalse(head.view.directPhotoOnTap)

            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            assertEquals(HudAction.CONTINUOUS_LISTEN, glasses.menuAction()?.action)
            menuInput(HudInputKinds.OLDER, HudInputSources.RING)
            assertEquals("Show chat panel", glasses.menuAction()?.label)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            val returned = awaitDocument { it.revision > head.revision && !it.view.voiceOnly && menuOf(it) == null }
            assertTrue(returned.view.continuousListening)
            assertEquals(HudLayouts.GLANCE, returned.view.layout)
            assertEquals(panel.view.windowId, returned.view.windowId)
            assertEquals(key, client.currentSessionKey.value)
            assertTrue(calls.isEmpty())
        }

    @Test
    fun `work history opens read only and returns to the selected chat control`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            val bar = awaitDocument { it.view.chatTools != null && menuOf(it) == null }.view.chatTools!!
            repeat(bar.items.size) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            assertEquals(HudAction.WORK_HISTORY, glasses.menuAction()?.action)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            awaitDocument { listPanelOf(it)?.title == "Work history" }
            assertEquals(HudAction.WORK_ITEM, glasses.selectedRow()?.action)
            menuInput(HudInputKinds.MENU, HudInputSources.RING)
            assertEquals(HudAction.WORK_HISTORY, glasses.menuAction()?.action)
            assertTrue(calls.isEmpty())
        }

    @Test
    fun `the ring opens all apps both from the chat tools shortcut and by swiping past the last tool`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            awaitDocument { it.view.chatTools != null && menuOf(it) == null }

            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            val shortcut = menuOf(awaitDocument { menuOf(it)?.launcher == false })!!
            assertEquals(
                listOf(
                    "Anpinnen",
                    "Apps",
                    "Foto analysieren",
                    "Kamera",
                    "Mikrofon",
                    "Keep listening",
                    "Voice only",
                    "Work history",
                ),
                shortcut.items.map {
                    it.label
                },
            )
            assertEquals(ListRow.ACTION_CHAT_PIN, shortcut.items.first().actionId)

            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertTrue(glasses.focus is HudFocus.Apps)
            assertTrue(calls.isEmpty())
            awaitDocument { menuOf(it)?.launcher == true }
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertEquals(HudFocus.Content, glasses.focus)

            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            repeat(shortcut.items.size) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            assertTrue(glasses.focus is HudFocus.Apps)
            assertTrue(calls.isEmpty())
            val full = menuOf(awaitDocument { menuOf(it)?.launcher == true })!!
            assertTrue(full.items.size > shortcut.items.size)
        }

    @Test
    fun `extension chat tools preserve the app and reject a tap for an old room`() =
        runBlocking<Unit> {
            display.value = HudDisplay(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true)
            val app =
                object : ExtensionHudApp by FakeHudApp("photo-room") {
                    override var photoAnalysisContext: Any = "first room" to 0
                }
            appsFlow.value = listOf(app)
            linkedGlasses()
            glasses.openApp(app.id)
            val room = awaitDocument { it.view.chatTools != null && texts(it).contains("Hallo aus dem Raum") }
            assertEquals(
                listOf("Anpinnen", "Apps", "Foto analysieren"),
                room.view.chatTools!!
                    .items
                    .take(3)
                    .map { it.label },
            )
            assertFalse(room.view.directPhotoOnTap)

            repeat(3) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            assertEquals(HudAction.PHOTO_ANALYSIS, glasses.menuAction()?.action)
            app.photoAnalysisContext = "first room" to 2
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertTrue(calls.isEmpty())
            assertEquals(app, glasses.openApp)

            glasses.toContent()
            repeat(3) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertEquals(listOf("analyze photo"), calls)
            assertEquals(app, glasses.openApp)

            repeat(
                room.view.chatTools!!
                    .items.size,
            ) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            assertEquals(HudAction.VOICE_VIEW, glasses.menuAction()?.action)
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            assertEquals(HudAction.APP_BACK, glasses.menuAction()?.action)
            glasses.toContent()
            repeat(2) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertTrue(glasses.focus is HudFocus.Apps)
            assertNull(glasses.openApp)
        }

    @Test
    fun `one tap on photo analysis returns to the chat and invokes only the direct action`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(photoAnalysisAvailable = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER)
            val root = menuOf(awaitDocument { menuOf(it)?.selected == 0 })!!
            val entry = root.items.indexOfFirst { it.actionId == MenuItem.ACTION_PHOTO_ANALYSIS }
            assertTrue(entry > 0)
            assertEquals("camera", root.items[entry - 1].icon)
            repeat(entry) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertEquals(listOf("analyze photo"), calls)
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `Arc launcher routes an explicit metric tap and clears its status from the same list`() =
        runBlocking<Unit> {
            display.value = HudDisplay(menuStyle = HudMenuStyles.ARC)
            menuState.value = HudMenuState(measurementsAvailable = true)
            linkedGlasses()
            awaitDocument { it.view.segmentedLauncher && menuOf(it)?.selected == -1 }
            menuInput(HudInputKinds.NEWER)
            val root = menuOf(awaitDocument { menuOf(it)?.selected == 0 })!!
            val entry = root.items.indexOfFirst { it.label == "Messwerte" }
            assertTrue(entry > 0)
            repeat(entry) { menuInput(HudInputKinds.NEWER, HudInputSources.RING) }
            menuInput(HudInputKinds.NEWEST)
            val picker = listPanelOf(awaitDocument { listPanelOf(it)?.title == "Messwerte" })!!
            assertEquals(
                listOf(
                    "Anzeige aus",
                    "Tempo",
                    "Puls · Watch",
                    "Puls · R08",
                    "SpO₂",
                    "Blutdruck",
                ),
                picker.rows.map {
                    it.primary
                },
            )
            assertTrue(calls.isEmpty())
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val active = awaitDocument { it.view.measurement?.value == "5 km/h" }
            assertEquals("Tempo  5 km/h", listPanelOf(active)!!.rows.single { it.mark == "*" }.primary)
            menuInput(HudInputKinds.OLDER)
            menuInput(HudInputKinds.NEWEST)
            awaitDocument { it.revision > active.revision && it.view.measurement == null }
            assertEquals(listOf("measurement speed", "measurement null"), calls)
        }

    @Test
    fun `notifications picker stays synced with Core and hides on unsupported HUDs`() =
        runBlocking<Unit> {
            menuState.value = HudMenuState(appNoticesEnabled = true)
            linkedGlasses()
            glasses.openList(HudList.OPTIONS)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val options =
                awaitDocument {
                    listPanelOf(it)?.rows?.any { r ->
                        r.primary == "APP-MELDUNGEN" &&
                            r.valueLabel == "ON"
                    } ==
                        true
                }
            val index = listPanelOf(options)!!.rows.indexOfFirst { it.primary == "APP-MELDUNGEN" }
            repeat(index) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val picker = awaitDocument { listPanelOf(it)?.title == "APP-MELDUNGEN" }
            assertEquals("AN", listPanelOf(picker)!!.rows.single { it.mark == "*" }.primary)
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            repeat(2) { menuInput(HudInputKinds.NEWEST, HudInputSources.RING) }
            val off = awaitDocument { listPanelOf(it)?.rows?.any { r -> r.primary == "AUS" && r.mark == "*" } == true }
            assertEquals(listOf("notices false", "notices false"), calls)
            menuState.value = menuState.value.copy(appNoticesEnabled = true)
            awaitDocument {
                it.revision > off.revision &&
                    listPanelOf(it)?.rows?.any { r -> r.primary == "AN" && r.mark == "*" } == true
            }
            menuState.value = menuState.value.copy(appNoticesEnabled = null)
            withTimeout(5_000) { while (glasses.focus !is HudFocus.Menu) delay(5) }
            assertTrue(glasses.rows(HudList.APP_NOTICES).isEmpty())
            assertTrue(glasses.rows(HudList.CHAT_SETTINGS).none { it.action == HudAction.APP_NOTICES })
        }

    @Test
    fun `visual picker sets a fixed value and shows subsequent phone changes even outside a call`() =
        runBlocking<Unit> {
            menuState.value = HudMenuState(talkVisualLabel = "Portrait", talkVisualEnabled = true)
            linkedGlasses()
            menuInput(HudInputKinds.MENU)
            repeat(4) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            awaitDocument { listPanelOf(it)?.title == "OPTIONS" }
            repeat(2) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val options = awaitDocument { listPanelOf(it)?.title == "Voice & audio" }
            val visualIndex =
                listPanelOf(options)!!.rows.indexOfFirst {
                    it.primary == "Portrait" &&
                        it.valueLabel == "ON"
                }
            assertTrue(visualIndex >= 0)
            repeat(visualIndex) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)

            val picker = awaitDocument { listPanelOf(it)?.title == "PORTRAIT" }
            assertEquals("ON", listPanelOf(picker)!!.rows.single { it.selected && it.mark == "*" }.primary)
            menuInput(HudInputKinds.NEWER, HudInputSources.RING)
            repeat(2) { menuInput(HudInputKinds.NEWEST, HudInputSources.RING) }
            val off =
                awaitDocument { doc ->
                    listPanelOf(doc)?.rows?.any { it.primary == "OFF" && it.mark == "*" } ==
                        true
                }
            assertEquals(listOf("visual false", "visual false"), calls)

            menuState.value = menuState.value.copy(talkVisualEnabled = true)
            awaitDocument { doc ->
                doc.revision > off.revision &&
                    listPanelOf(doc)?.rows?.any { it.primary == "ON" && it.mark == "*" } == true
            }
            menuInput(HudInputKinds.OLDER, HudInputSources.RING)
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            assertEquals("visual true", calls.last())
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            awaitDocument { doc ->
                doc.revision > off.revision &&
                    listPanelOf(doc)?.rows?.any { it.primary == "Portrait" && it.valueLabel == "ON" && it.selected } ==
                    true
            }
        }

    @Test
    fun `visual picker drops on capability loss and a reconnected surface shows the saved setting`() =
        runBlocking<Unit> {
            menuState.value = HudMenuState(talkVisualLabel = "Portrait")
            linkedGlasses()
            glasses.openList(HudList.TALK_VISUAL, parent = HudList.AUDIO_SETTINGS)
            val before = awaitDocument { listPanelOf(it)?.title == "PORTRAIT" }
            runtime.hudLink.value = HudLinkState.Off
            menuState.value = HudMenuState(talkVisualEnabled = true)
            withTimeout(5_000) {
                while (glasses.focus !is HudFocus.Menu) delay(5)
            }

            runtime.hudLink.value = HudLinkState.Ready(CarrierKind.HI_ROKID, "core", peerSession = "next")
            awaitDocument { it.revision > before.revision && pageOf(it).contains("MORE") }
            menuInput(HudInputKinds.NEWEST)
            val plain = awaitDocument { it.revision > before.revision && listPanelOf(it)?.title == "OPTIONS" }
            assertTrue(listPanelOf(plain)!!.rows.none { it.primary.contains("PORTRAIT") })
            assertTrue(glasses.rows(HudList.TALK_VISUAL).isEmpty())
            repeat(2) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val audio =
                awaitDocument { doc ->
                    doc.revision > plain.revision &&
                        listPanelOf(doc)?.title == "Voice & audio"
                }
            assertTrue(listPanelOf(audio)!!.rows.none { it.primary == "Portrait" })

            menuState.value = menuState.value.copy(talkVisualLabel = "Portrait")
            awaitDocument { doc ->
                doc.revision > audio.revision &&
                    listPanelOf(doc)?.rows?.any { it.primary == "Portrait" && it.valueLabel == "ON" } == true
            }
            assertTrue(calls.isEmpty())
        }

    @Test
    fun `handoff selects one source and rejects an old confirmation before sending to the visible target`() =
        runBlocking<Unit>(scope.coroutineContext.minusKey(kotlinx.coroutines.Job)) {
            gateway.mainAgentName = "Assist"
            gateway.sessions =
                listOf(FakeGateway.sessionRow("agent:main:main"), FakeGateway.sessionRow("agent:review:main"))
            val app =
                object : ExtensionHudApp {
                    override val id = "share-test"
                    override val label = "Share"
                    override val icon = "chat"
                    override val view = MutableStateFlow(ExtensionHudView("Test source"))
                    override val supportsChatHandoff = true

                    override fun createChatHandoff() =
                        ChatHandoff(
                            client,
                            scope,
                            "Test source",
                            listOf(HandoffChat("a", "Alpha"), HandoffChat("b", "Beta")),
                        ) { chat ->
                            HandoffTranscript(
                                listOf(HandoffMessage("Du", "Selected conversation ${chat.id}")),
                            )
                        }

                    override fun onAction(
                        action: String,
                        value: String,
                    ) = Unit

                    override fun onSend(
                        text: String,
                        photos: List<ByteArray>,
                    ) = false
                }
            appsFlow.value = listOf(app)
            linkedGlasses()
            client.switchSession("agent:review:main")
            glasses.openApp(app.id)
            glasses.openChatHandoff()

            fun scopeOf(doc: HudDocument) =
                com.jsos.core.protocol.HudPromptTarget(
                    "test-core",
                    doc.view.windowId,
                    listPanelOf(doc)!!.rows.indexOfFirst { it.selected },
                )

            val sources = awaitDocument { listPanelOf(it)?.handoff == true }
            assertEquals(listOf("Alpha", "Beta"), listPanelOf(sources)!!.rows.map { it.primary })
            countedInput(HudInputKinds.NEWER, 1, scopeOf(sources))
            val beta = awaitDocument { listPanelOf(it)?.rows?.singleOrNull { row -> row.selected }?.primary == "Beta" }
            countedInput(HudInputKinds.NEWEST, 2, scopeOf(beta))
            val destination = awaitDocument { listPanelOf(it)?.title == "Zielchat wählen" }
            assertEquals(1, listPanelOf(destination)!!.rows.size)
            countedInput(HudInputKinds.NEWEST, 3, scopeOf(destination))
            val review = awaitDocument { listPanelOf(it)?.title == "Vorschau" }
            assertTrue(listPanelOf(review)!!.lines.single().contains("Selected conversation b"))
            assertTrue(listPanelOf(review)!!.lines.single().contains("Ziel:"))
            assertEquals("Ziel ändern", listPanelOf(review)!!.rows.single { it.selected }.primary)
            countedInput(HudInputKinds.NEWEST, 4, scopeOf(destination))
            countedInput(HudInputKinds.NEWER, 5, scopeOf(review))
            val confirm =
                awaitDocument {
                    listPanelOf(it)?.rows?.any { row -> row.primary == "Senden" && row.selected } ==
                        true
                }
            countedInput(HudInputKinds.NEWEST, 6, scopeOf(review))
            assertEquals(confirm.view.windowId, sent.last().view.windowId)
            val queued = generateSequence { gateway.requests.tryReceive().getOrNull() }.toList()
            assertTrue(queued.none { it["method"].toString() == "\"chat.send\"" })

            countedInput(HudInputKinds.NEWEST, 7, scopeOf(confirm))
            val request = gateway.awaitRequest("chat.send")
            assertTrue(request.toString().contains("agent:main:main"))
            assertTrue(request.toString().contains("Selected conversation b"))
            assertTrue(!request.toString().contains("Selected conversation a"))
            countedInput(HudInputKinds.NEWEST, 8, scopeOf(confirm))
            val done = awaitDocument { listPanelOf(it)?.lines?.any { line -> line.contains("gesendet") } == true }
            assertTrue(done.revision > confirm.revision)
            assertEquals("agent:review:main", client.currentSessionKey.value)
            assertEquals(app, glasses.openApp)
            assertTrue(
                generateSequence { gateway.requests.tryReceive().getOrNull() }
                    .none { it["method"].toString() == "\"chat.send\"" },
            )
        }

    @Test
    fun `MORE opens the five settings groups and back restores focus`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.MENU)
            repeat(4) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val options = awaitDocument { listPanelOf(it)?.title == "OPTIONS" }
            val groups = checkNotNull(listPanelOf(options))
            assertTrue(groups.settings)
            assertEquals(
                listOf("DISPLAY", "Chat & notifications", "Voice & audio", "RING TOOLS", "AR TOOLS"),
                groups.rows.map { it.primary },
            )
            assertTrue(groups.rows.all { it.opensSubmenu && it.icon.isNotBlank() })

            menuInput(HudInputKinds.NEWEST)
            val display = awaitDocument { listPanelOf(it)?.title == "DISPLAY" }
            assertEquals("*", listPanelOf(display)!!.rows.first { it.primary == "NORMAL" }.mark)
            menuInput(HudInputKinds.NEWEST)
            assertEquals("display TEXT_NORMAL", calls.last())
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            awaitDocument { listPanelOf(it)?.title == "OPTIONS" && it.revision > display.revision }
            assertEquals(0, (glasses.focus as HudFocus.List).index)
            menuInput(HudInputKinds.MENU)
            awaitDocument { pageOf(it).firstOrNull() == "SIZE" && menuOf(it)?.page()?.second == 1 }

            menuInput(HudInputKinds.NEWEST)
            repeat(2) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            awaitDocument { listPanelOf(it)?.title == "Voice & audio" }
            menuInput(HudInputKinds.NEWEST)
            assertEquals("tts", calls.last())
            menuState.value = menuState.value.copy(speaking = true)
            awaitDocument { doc ->
                listPanelOf(doc)?.rows?.any { it.primary == "Read aloud" && it.valueLabel == "ON" } ==
                    true
            }

            repeat(3) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            assertEquals("dark voice", calls.last())
            val darkOn =
                awaitDocument { doc ->
                    listPanelOf(doc)?.rows?.any { it.primary == "Dark Voice" && it.valueLabel == "ON" } == true
                }
            menuInput(HudInputKinds.NEWEST)
            awaitDocument { doc ->
                doc.revision > darkOn.revision &&
                    listPanelOf(doc)?.rows?.any { it.primary == "Dark Voice" && it.valueLabel == "OFF" } == true
            }
        }

    @Test
    fun `every moved setting still invokes its original callback from its group`() =
        runBlocking<Unit> {
            linkedGlasses()

            fun choose(
                action: HudAction,
                value: String? = null,
            ) {
                val focus = glasses.focus as HudFocus.List
                val index =
                    glasses.rows(focus.list).indexOfFirst {
                        it.action == action &&
                            (value == null || value == it.value)
                    }
                assertTrue("${focus.list} must contain $action", index >= 0)
                val step = if (index >= focus.index) HudInputKinds.NEWER else HudInputKinds.OLDER
                repeat(kotlin.math.abs(index - focus.index)) { menuInput(step, HudInputSources.RING) }
                menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            }
            val actions =
                listOf(
                    Triple(HudList.DISPLAY, HudAction.SIZE, "display SIZE"),
                    Triple(HudList.DISPLAY, HudAction.TEXT_COMPACT, "display TEXT_COMPACT"),
                    Triple(HudList.DISPLAY, HudAction.TEXT_NORMAL, "display TEXT_NORMAL"),
                    Triple(HudList.DISPLAY, HudAction.TEXT_COMFORTABLE, "display TEXT_COMFORTABLE"),
                    Triple(HudList.DISPLAY, HudAction.TEXT_LARGE, "display TEXT_LARGE"),
                    Triple(HudList.CHAT_SETTINGS, HudAction.OWN_MESSAGES, "display OWN_MESSAGES"),
                    Triple(HudList.CHAT_SETTINGS, HudAction.SEND_MODE, "send mode"),
                    Triple(HudList.AUDIO_SETTINGS, HudAction.TTS_SOURCE, "source"),
                    Triple(HudList.AUDIO_SETTINGS, HudAction.TTS_OUT, "tts out"),
                    Triple(HudList.RING, HudAction.RING_PAIR, "ring RING_PAIR"),
                    Triple(HudList.RING, HudAction.RING_TRIPLE, "ring RING_TRIPLE"),
                    Triple(HudList.RING, HudAction.RING_QUADRUPLE, "ring RING_QUADRUPLE"),
                    Triple(HudList.RING, HudAction.RING_FORGET, "ring RING_FORGET"),
                    Triple(HudList.RING, HudAction.RING_SETUP, "ring RING_SETUP"),
                    Triple(HudList.AR, HudAction.AR_PICTURE, "ar AR_PICTURE"),
                    Triple(HudList.AR, HudAction.AR_RECORD_START, "ar AR_RECORD_START"),
                    Triple(HudList.AR, HudAction.AR_RECORD_STOP, "ar AR_RECORD_STOP"),
                )
            for ((list, action, callback) in actions) {
                glasses.openList(list)
                choose(action)
                assertEquals(callback, calls.last())
            }
            assertEquals(actions.map { it.third }, calls)
            glasses.openList(HudList.DISPLAY)
            choose(HudAction.LANGUAGE)
            assertEquals(HudList.LANGUAGE, (glasses.focus as HudFocus.List).list)
            choose(HudAction.SELECT_LANGUAGE, "ar")
            assertEquals("language ar", calls.last())
            menuInput(HudInputKinds.MENU, HudInputSources.RING)
            assertEquals(HudAction.LANGUAGE, glasses.selectedRow()?.action)
        }

    @Test
    fun `CMD sends commands, model, think and fast open their own lists`() =
        runBlocking<Unit> {
            gateway.models = FakeGateway.modelsPayload()
            gateway.sessions =
                listOf(
                    buildJsonObject {
                        put("key", gateway.mainSessionKey)
                        put("modelProvider", "openai")
                        put("model", "gpt-5.5")
                    },
                )
            linkedGlasses()
            client.refreshModels()
            // The catalog offers alternatives; the session read confirms the model in use.
            withTimeout(5_000) {
                while (true) {
                    val rows = glasses.rows(HudList.MODELS)
                    val confirmed = rows.any { it.value == "/model openai/gpt-5.5" && it.mark == "*" }
                    if (confirmed && rows.any { it.label == "Claude Opus 5" }) break
                    delay(10)
                }
            }
            val modelRows = glasses.rows(HudList.MODELS)
            assertEquals("anthropic", modelRows.first { it.label == "Claude Opus 5" }.detail.lowercase())
            val steps =
                modelRows.indexOfFirst { it.label == "Claude Opus 5" } - modelRows.indexOfFirst { it.mark == "*" }

            menuInput(HudInputKinds.MENU)
            repeat(5) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val commands = awaitDocument { listPanelOf(it)?.title == "COMMANDS" }
            assertEquals("/status", listPanelOf(commands)!!.rows.first().primary)
            menuInput(HudInputKinds.NEWEST)
            assertEquals("command /status", calls.last())
            assertEquals(HudFocus.Content, glasses.focus)

            // /model: the gateway's models, the one in use marked; another one is sent as /model.
            menuInput(HudInputKinds.MENU)
            repeat(5) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val models = awaitDocument { listPanelOf(it)?.title == "MODELS" }
            assertEquals("*", listPanelOf(models)!!.rows.first { it.selected }.mark)
            repeat(steps.coerceAtLeast(0)) { menuInput(HudInputKinds.NEWER) }
            repeat((-steps).coerceAtLeast(0)) { menuInput(HudInputKinds.OLDER) }
            menuInput(HudInputKinds.NEWEST)
            assertEquals("command /model anthropic/claude-opus-5", calls.last())

            // /think: 2.x's levels.
            menuInput(HudInputKinds.MENU)
            repeat(5) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            repeat(2) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val think = awaitDocument { listPanelOf(it)?.title == "THINK" }
            assertEquals(listOf("OFF", "MIN", "LOW"), listPanelOf(think)!!.rows.take(3).map { it.primary })
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals("command /think minimal", calls.last())

            menuInput(HudInputKinds.MENU)
            repeat(5) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            repeat(3) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val fast = awaitDocument { listPanelOf(it)?.title == "FAST" }
            assertEquals(
                listOf("DEFAULT", "OFF", "AUTO", "ON", "ULTRAFAST"),
                listPanelOf(fast)!!.rows.map { it.primary },
            )
            repeat(4) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            assertEquals("command /fast ultrafast", calls.last())
        }

    @Test
    fun `SESS lists the picker's sessions without the hidden ones and switches`() =
        runBlocking<Unit> {
            hidden.value = setOf("agent:review:main")
            linkedGlasses(sessions = 3)

            menuInput(HudInputKinds.MENU)
            repeat(6) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val list = awaitDocument { listPanelOf(it)?.title == "SESSIONS" }
            val rows = listPanelOf(list)!!.rows
            assertEquals(listOf("+ NEW"), rows.take(1).map { it.primary })
            assertEquals(4, rows.size)
            assertEquals("SHOW HIDDEN (1)", rows.last().primary)
            assertEquals("*", rows.first { it.selected }.mark)
            assertTrue(rows.none { it.primary.contains("Review", ignoreCase = true) })

            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            withTimeout(5_000) { client.currentSessionKey.first { it == "agent:lab:main" } }
            assertEquals(HudFocus.Content, glasses.focus)

            // "Next session" skips the hidden one too.
            menuInput(HudInputKinds.SESSION_NEXT, HudInputSources.RING)
            withTimeout(5_000) { client.currentSessionKey.first { it == "agent:main:main" } }
        }

    @Test
    fun `selecting new from HUD sessions opens a new chat and the old row reopens its history`() =
        runBlocking<Unit> {
            val previous = gateway.mainSessionKey
            val created = "agent:main:new-chat"
            gateway.historyBySession =
                mapOf(previous to listOf(FakeGateway.historyMessage("assistant", "Original HUD reply", 1)))
            gateway.pluginMethods =
                mapOf(
                    Methods.SESSIONS_CREATE to {
                        gateway.sessions += FakeGateway.sessionRow(created)
                        FakeGateway.PluginAnswer.Ok(buildJsonObject { put("key", created) })
                    },
                )
            onNewHudChat = { scope.launch { client.createSession() } }
            linkedGlasses(sessions = 1)
            // linkedGlasses selects with loadHistory=false. Establish only the initial fixture here.
            client.loadHistory(previous)
            withTimeout(5_000) { client.messages.first { it.singleOrNull()?.content == "Original HUD reply" } }

            glasses.openList(HudList.SESSIONS)
            repeat((glasses.focus as HudFocus.List).index) { menuInput(HudInputKinds.OLDER) }
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)

            gateway.awaitRequest(Methods.SESSIONS_CREATE)
            withTimeout(5_000) { client.currentSessionKey.first { it == created } }
            withTimeout(5_000) { client.messages.first { it.isEmpty() } }
            assertEquals(HudFocus.Content, glasses.focus)

            glasses.openList(HudList.SESSIONS)
            val index = glasses.rows(HudList.SESSIONS).indexOfFirst { it.value == previous }
            assertTrue(index >= 0)
            val focused = (glasses.focus as HudFocus.List).index
            repeat(kotlin.math.abs(index - focused)) {
                menuInput(if (index > focused) HudInputKinds.NEWER else HudInputKinds.OLDER)
            }
            menuInput(HudInputKinds.NEWEST, HudInputSources.RING)
            withTimeout(5_000) { client.messages.first { it.singleOrNull()?.content == "Original HUD reply" } }
            assertEquals(previous, client.currentSessionKey.value)
        }

    @Test
    fun `SESS can restore a hidden chat while keeping a hidden active chat out of the main list`() =
        runBlocking<Unit> {
            val active = gateway.mainSessionKey
            val hiddenChoice = "agent:review:main"
            hidden.value = setOf(active, hiddenChoice)
            linkedGlasses(sessions = 3)

            glasses.openList(HudList.SESSIONS)
            val ordinary = glasses.rows(HudList.SESSIONS)
            assertTrue(ordinary.none { it.value in setOf(active, hiddenChoice) })
            assertEquals("SHOW HIDDEN (2)", ordinary.last().label)
            val selected = (glasses.focus as HudFocus.List).index
            repeat(ordinary.lastIndex - selected) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)
            val concealed = glasses.rows(HudList.HIDDEN_SESSIONS)
            assertEquals(setOf(active, hiddenChoice), concealed.map { it.value }.toSet())
            repeat(concealed.indexOfFirst { it.value == hiddenChoice }) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)

            assertEquals("show session $hiddenChoice", calls.last())
            assertEquals(active, client.currentSessionKey.value)
            assertEquals(HudList.SESSIONS, (glasses.focus as HudFocus.List).list)
            glasses.toContent()
            menuInput(HudInputKinds.SESSION_NEXT, HudInputSources.RING)
            withTimeout(5_000) { client.currentSessionKey.first { it == "agent:lab:main" } }
        }

    @Test
    fun `MODELS restores a hidden model without switching it and preserves the CMD back path`() =
        runBlocking<Unit> {
            val active = "openai/gpt-5.5"
            val hiddenChoice = "anthropic/claude-opus-5"
            hiddenModels.value = setOf(active, hiddenChoice)
            gateway.models = FakeGateway.modelsPayload()
            gateway.sessions =
                listOf(
                    buildJsonObject {
                        put("key", gateway.mainSessionKey)
                        put("modelRef", active)
                    },
                )
            linkedGlasses()
            client.refreshModels()
            withTimeout(5_000) {
                client.modelOptions.first { it.currentRef == active }
                while (glasses.rows(HudList.HIDDEN_MODELS).size < 2) delay(10)
            }

            glasses.openList(HudList.COMMANDS)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(HudList.MODELS, (glasses.focus as HudFocus.List).list)
            assertEquals(listOf("SHOW HIDDEN (2)"), glasses.rows(HudList.MODELS).map { it.label })
            menuInput(HudInputKinds.NEWEST)
            val concealed = glasses.rows(HudList.HIDDEN_MODELS)
            assertEquals(setOf(active, hiddenChoice), concealed.map { it.value }.toSet())
            repeat(concealed.indexOfFirst { it.value == hiddenChoice }) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)

            assertEquals(listOf("show model $hiddenChoice"), calls.toList())
            assertEquals(active, client.modelOptions.value.currentRef)
            assertEquals(HudList.MODELS, (glasses.focus as HudFocus.List).list)
            menuInput(HudInputKinds.BACK)
            assertEquals(HudList.COMMANDS, (glasses.focus as HudFocus.List).list)
        }

    @Test
    fun `SESS can select chats beyond the first HUD document window`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(FakeGateway.sessionRow("agent:main:main", updatedAt = 5)) +
                (1..40).map { number ->
                    FakeGateway.sessionRow("agent:workspace-$number:main", updatedAt = number.toLong())
                }
            linkedGlasses()
            client.refreshSessions()
            withTimeout(5_000) {
                while (glasses.rows(HudList.SESSIONS).size != 42) delay(10)
            }

            glasses.openList(HudList.SESSIONS)
            val all = glasses.rows(HudList.SESSIONS)
            val last = all.last()
            val start = (glasses.focus as HudFocus.List).index
            repeat(all.lastIndex - start) { menuInput(HudInputKinds.NEWER) }
            val end =
                awaitDocument { document ->
                    listPanelOf(document)?.rows?.any { it.selected && it.primary == last.label } == true
                }
            assertEquals(HudDocumentLimits.MAX_LIST_ROWS, listPanelOf(end)!!.rows.size)
            menuInput(HudInputKinds.NEWEST)
            withTimeout(5_000) { client.currentSessionKey.first { it == last.value } }
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `auto dictation skips SEND until a retry or photo is waiting`() =
        runBlocking<Unit> {
            menuState.value = menuState.value.copy(sendAuto = true)
            linkedGlasses()
            dictated.value = HudDictation("partial", listening = true)
            val listening = awaitDocument { stagedOf(it)?.listening == true }
            assertEquals(-1, stagedOf(listening)!!.lastIndex)
            menuInput(HudInputKinds.NEWER)
            val opened = awaitDocument { menuOf(it)?.selected == 0 }
            assertEquals(-1, stagedOf(opened)!!.selected)
            menuInput(HudInputKinds.OLDER)
            assertEquals(HudFocus.Content, glasses.focus)
            menuInput(HudInputKinds.NEWEST)
            assertTrue(calls.isEmpty())
            // The same pending text is restored by both send failure paths.
            dictated.value = HudDictation("retry this")
            val retry = awaitDocument { stagedOf(it)?.text == "retry this" }
            assertTrue(stagedOf(retry)!!.canSend)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(listOf("send photos"), calls.toList())
        }

    @Test
    fun `waiting photos stand in the input row, a tap removes one, SEND sends them`() =
        runBlocking<Unit> {
            linkedGlasses()
            previews.value = listOf("", "")
            val row = awaitDocument { stagedOf(it)?.photos == 2 }
            assertEquals(-1, stagedOf(row)!!.selected)
            assertNull(menuOf(row))

            // Down from the conversation lands on SEND (index 2), not on the menu.
            menuInput(HudInputKinds.NEWER)
            awaitDocument { stagedOf(it)?.selected == 2 }
            menuInput(HudInputKinds.OLDER)
            awaitDocument { stagedOf(it)?.selected == 1 }
            menuInput(HudInputKinds.NEWEST)
            assertEquals("remove 1", calls.last())
            previews.value = listOf("")
            awaitDocument { stagedOf(it)?.photos == 1 }

            // The focus stayed on SEND; on past it into the menu, and forward out of the menu back to the row.
            assertEquals(HudFocus.Input(1), glasses.focus)
            menuInput(HudInputKinds.NEWER)
            val menu = awaitDocument { menuOf(it) != null }
            menuInput(HudInputKinds.OLDER)
            awaitDocument { stagedOf(it)?.selected == 1 && menuOf(it) == null && it.revision > menu.revision }
            menuInput(HudInputKinds.NEWEST)
            assertEquals("send photos", calls.last())
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `dictated text stands in the input row with SEND and CLEAR, listening shows as LISTEN`() =
        runBlocking<Unit> {
            linkedGlasses()
            dictated.value = HudDictation("Was ist das", listening = true)
            val listening = awaitDocument { stagedOf(it)?.listening == true }
            assertEquals("Was ist das", stagedOf(listening)!!.text)
            assertEquals(Pulse.LISTEN, (((listening.root as Panel).children.first()) as TopStrip).pulse)

            // Heard: the wearer lands on SEND (2.x SEND ASK), CLEAR stands after it.
            dictated.value = HudDictation("Was ist das", listening = true, heard = true)
            awaitDocument { ((it.root as Panel).children.first() as TopStrip).pulse == Pulse.HEAR }

            dictated.value = HudDictation("Was ist das?")
            glasses.focusSend(dictated.value)
            val ready = awaitDocument { stagedOf(it)?.selected == 0 && stagedOf(it)?.listening == false }
            assertEquals(1, stagedOf(ready)!!.lastIndex)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals("clear", calls.last())
            menuInput(HudInputKinds.OLDER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals("send photos", calls.last())
        }

    @Test
    fun `at the top the glasses load older history, LOAD shows, the start of the conversation is marked`() =
        runBlocking<Unit> {
            linkedGlasses()
            client.appendLocalMessage(Role.Assistant, "Hallo", voice = false)
            awaitDocument { doc -> (doc.root as Panel).children.any { it is Message } }

            menuInput(HudInputKinds.OLDER)
            val marked =
                awaitDocument { doc ->
                    (doc.root as Panel).children.any { it is TextBlock && it.text == HudProjection.BEGINNING }
                }
            assertEquals(Pulse.READY, ((marked.root as Panel).children.first() as TopStrip).pulse)
            assertTrue(sent.any { ((it.root as? Panel)?.children?.firstOrNull() as? TopStrip)?.pulse == Pulse.LOAD })
        }

    @Test
    fun `a finished reply shows DONE on the glasses for a moment`() =
        runBlocking<Unit> {
            linkedGlasses()
            assertTrue(client.sendMessage("Wie spaet?"))
            gateway.awaitRequest(Methods.CHAT_SEND)
            gateway.pushChatEvent("run-1", "final", "Halb zwei.")

            awaitDocument { ((it.root as Panel).children.first() as TopStrip).pulse == Pulse.DONE }
        }

    @Test
    fun `the ring's double tap talks in the conversation and goes back elsewhere`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            assertEquals(listOf("voice"), calls)

            menuInput(HudInputKinds.MENU)
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            assertEquals(HudFocus.Content, glasses.focus)
            assertEquals(listOf("voice"), calls)
        }

    @Test
    fun `an open menu closes by itself after a quiet while`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.MENU)
            val opened = awaitDocument { menuOf(it) != null }
            awaitDocument { menuOf(it) == null && it.revision > opened.revision }
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `a single tap on the marked EXIT box closes without voice or sending`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.MENU)
            val opened = awaitDocument { menuOf(it) != null }
            val menu = menuOf(opened)!!
            assertEquals("EXIT", menu.items.last().label)
            assertEquals(MenuItem.ACTION_EXIT, menu.items.last().actionId)
            assertTrue(menu.items.dropLast(1).all { it.actionId.isEmpty() })

            repeat(menu.items.lastIndex) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)

            assertEquals(listOf("exit"), calls)
            assertEquals(HudFocus.Content, glasses.focus)
        }

    @Test
    fun `a full extension view retains all eleven actions and a working final EXIT`() =
        runBlocking<Unit> {
            val app = FakeHudApp()
            app.view.value =
                app.view.value.copy(menu = List(11) { ExtensionHudBox("action$it", "ACTION $it", "list") })
            appsFlow.value = listOf(app)
            linkedGlasses()
            glasses.openApp(app.id)
            menuInput(HudInputKinds.MENU)
            val opened = awaitDocument { menuOf(it)?.items?.size == 13 }
            val menu = menuOf(opened)!!
            assertEquals(listOf(5, 5, 3), menu.pages)
            assertEquals(listOf("JSOS") + List(11) { "ACTION $it" }, menu.items.dropLast(1).map { it.label })
            assertEquals(MenuItem.ACTION_EXIT, menu.items.last().actionId)
            assertEquals(HudValidation.Valid, opened.validate())

            repeat(menu.items.lastIndex) { menuInput(HudInputKinds.NEWER) }
            menuInput(HudInputKinds.NEWEST)

            assertEquals(listOf("exit"), calls)
            assertTrue(app.actions.isEmpty())
        }

    @Test
    fun `an extension box labelled EXIT remains its own action without the exit marker`() =
        runBlocking<Unit> {
            val app = FakeHudApp()
            app.view.value = app.view.value.copy(menu = listOf(ExtensionHudBox("continue", "EXIT", "list")))
            appsFlow.value = listOf(app)
            linkedGlasses()
            glasses.openApp(app.id)
            menuInput(HudInputKinds.MENU)
            val opened =
                awaitDocument { menuOf(it)?.items?.map { item -> item.label } == listOf("JSOS", "EXIT", "EXIT") }
            assertEquals("", menuOf(opened)!!.items[1].actionId)
            assertEquals(MenuItem.ACTION_EXIT, menuOf(opened)!!.items.last().actionId)

            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)

            assertTrue(calls.isEmpty())
            assertEquals(listOf("continue"), app.actions)
        }

    /** An extension's glasses view, as a private build adds one (2.x BOX). */
    private class FakeHudApp(
        override val id: String = "room",
        override val launcherLabel: String = "Test Room",
        override val launcherPosition: Int? = null,
    ) : ExtensionHudApp {
        override val replyContext: Any get() = "current-room"
        override val launcherIcon = "brain"
        override val label = "BOX"
        override val icon = "list"
        override val view =
            MutableStateFlow(
                ExtensionHudView(
                    title = "ROOM",
                    entries = listOf(ExtensionHudEntry("Lab", "Hallo aus dem Raum")),
                    menu =
                        listOf(
                            ExtensionHudBox("agents", "AGENTS", "list"),
                            ExtensionHudBox("stop", "STOP", "stop"),
                            ExtensionHudBox(ExtensionHudBox.MIC, ""),
                        ),
                    lists =
                        mapOf(
                            "agents" to
                                ExtensionHudList(
                                    "AGENTS",
                                    listOf(
                                        ExtensionHudRow("toggle", "LAB", mark = "*", value = "lab", stays = true),
                                        ExtensionHudRow("toggle", "REVIEW", value = "review", stays = true),
                                    ),
                                ),
                        ),
                ),
            )
        val actions = CopyOnWriteArrayList<String>()

        override fun onAction(
            action: String,
            value: String,
        ) {
            actions += "$action $value".trim()
        }

        override fun onSend(
            text: String,
            photos: List<ByteArray>,
        ): Boolean {
            actions += "send $text"
            return true
        }
    }

    @Test
    fun `an extension's view has its box, shows its entries, its menu and lists, JSOS goes back`() =
        runBlocking<Unit> {
            val app = FakeHudApp()
            appsFlow.value = listOf(app)
            linkedGlasses()

            // 2.x's private menu: CAM, the views, MIC on page one; AR and the rest on page two.
            menuInput(HudInputKinds.MENU)
            val menu = awaitDocument { menuOf(it) != null }
            assertEquals(listOf("CAM", "BOX", "MIC"), pageOf(menu))
            assertEquals(listOf(3, 5, 1), menuOf(menu)!!.pages)

            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val opened = awaitDocument { texts(it).contains("Hallo aus dem Raum") }
            assertTrue(meta(opened), meta(opened).contains("ROOM"))
            assertEquals(HudFocus.Content, glasses.focus)

            // Its menu: JSOS first, then its boxes; MIC is Core's own.
            menuInput(HudInputKinds.MENU)
            val own = awaitDocument { pageOf(it).firstOrNull() == "JSOS" }
            assertEquals(listOf("JSOS", "AGENTS", "STOP", "MIC", "EXIT"), pageOf(own))

            // AGENTS opens its list; a switch row stays open.
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            val list = awaitDocument { listPanelOf(it)?.title == "AGENTS" }
            assertEquals(listOf("LAB", "REVIEW"), listPanelOf(list)!!.rows.map { it.primary })
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals(listOf("toggle review"), app.actions)
            assertTrue(glasses.focus is HudFocus.List)

            // Back onto AGENTS; STOP goes to the view.
            menuInput(HudInputKinds.BACK, HudInputSources.RING)
            assertEquals(HudFocus.Menu(1), glasses.focus)
            menuInput(HudInputKinds.NEWER)
            menuInput(HudInputKinds.NEWEST)
            assertEquals("stop", app.actions.last())

            // JSOS: the conversation again, on the view's box.
            menuInput(HudInputKinds.OLDER)
            menuInput(HudInputKinds.OLDER)
            menuInput(HudInputKinds.NEWEST)
            assertNull(glasses.openApp)
            assertEquals(HudFocus.Menu(1), glasses.focus)
            awaitDocument { pageOf(it) == listOf("CAM", "BOX", "MIC") && it.revision > own.revision }
        }

    @Test
    fun `without a menu the double tap still walks the sessions, as on the watch`() =
        runBlocking<Unit> {
            gateway.sessions =
                listOf(
                    FakeGateway.sessionRow("agent:main:main", updatedAt = 5),
                    FakeGateway.sessionRow("agent:review:main", updatedAt = 10),
                )
            projection.start()
            runtime.saveSettings(GatewaySettings.forGateway(gateway))
            runtime.connect()
            withTimeout(5_000) { client.connectionState.first { it is ConnectionState.Connected } }
            client.refreshSessions()
            withTimeout(5_000) { client.sessions.first { it.size == 2 } }
            client.switchSession("agent:main:main", loadHistory = false)

            input(HudInputKinds.MENU)

            withTimeout(5_000) { client.currentSessionKey.first { it == "agent:review:main" } }
            assertEquals(HudFocus.Content, projection.focus)
        }

    @Test
    fun staleMissingAndForeignPromptGesturesCannotReachAnotherDecision() =
        runBlocking<Unit> {
            linkedGlasses()
            waitingApprovals.value = listOf(PendingApproval(id = "a", kind = ApprovalKind.EXEC, command = "first"))
            val first = awaitDocument { listPanelOf(it)?.alert == true }
            val onA = checkNotNull(target(first))
            waitingApprovals.value = listOf(PendingApproval(id = "b", kind = ApprovalKind.EXEC, command = "second"))
            countedInput(HudInputKinds.NEWEST, 1, onA) // The next state may not even have been published.
            val next = awaitDocument { listPanelOf(it)?.alert == true && it.view.windowId != first.view.windowId }
            val onB = checkNotNull(target(next))
            countedInput(HudInputKinds.NEWEST, 2, onA)
            countedInput(HudInputKinds.NEWEST, 3, null)
            countedInput(HudInputKinds.NEWEST, 4, onB.copy(coreSession = "old"))
            countedInput(HudInputKinds.NEWEST, 5, onB.copy(row = onB.row + 1))
            delay(40)
            assertTrue(calls.none { it.startsWith("decide ") })
            // A replaced payload under the same opaque request id also needs fresh consent.
            waitingApprovals.value = listOf(PendingApproval(id = "b", kind = ApprovalKind.EXEC, command = "updated"))
            val edited = awaitDocument { listPanelOf(it)?.alert == true && it.view.windowId > next.view.windowId }
            countedInput(HudInputKinds.NEWEST, 6, onB)
            countedInput(HudInputKinds.NEWEST, 7, target(edited))
            withTimeout(5_000) { while (calls.none { it.startsWith("decide b ") }) delay(10) }
            waitingApprovals.value = emptyList()
            countedInput(HudInputKinds.BACK, 7, onB)
            assertTrue("voice" !in calls)
        }

    @Test
    fun doubleTapFromPreviousQuestionStepCannotSubmitTheNextStep() =
        runBlocking<Unit> {
            linkedGlasses()
            val item =
                com.jsos.core.openclaw.QuestionItem(
                    "one",
                    "First",
                    "First?",
                    listOf(
                        com.jsos.core.openclaw
                            .QuestionOption("A"),
                    ),
                )
            waitingQuestions.value =
                listOf(
                    com.jsos.core.openclaw.PendingQuestion(
                        "q",
                        listOf(item, item.copy(questionId = "two")),
                        expiresAtMs =
                            System.currentTimeMillis() + 60000,
                    ),
                )
            val first = awaitDocument { listPanelOf(it)?.question == true }
            val onFirst = checkNotNull(target(first))
            countedInput(HudInputKinds.MENU, 1, onFirst)
            val second = awaitDocument { listPanelOf(it)?.question == true && it.view.windowId != first.view.windowId }
            countedInput(HudInputKinds.MENU, 2, onFirst)
            delay(40)
            assertTrue(calls.none { it.startsWith("answer ") })
            countedInput(HudInputKinds.MENU, 3, target(second))
            withTimeout(5_000) { while ("answer q" !in calls) delay(10) }
        }

    @Test
    fun `an approval card stands over the menu and takes the gestures until it goes`() =
        runBlocking<Unit> {
            linkedGlasses()
            menuInput(HudInputKinds.NEWER)
            awaitDocument { menuOf(it) != null }

            waitingApprovals.value = listOf(PendingApproval(id = "e1", kind = ApprovalKind.EXEC, command = "ls"))
            val card = awaitDocument { listPanelOf(it)?.alert == true }
            assertEquals("EXEC APPROVAL", listPanelOf(card)!!.title)
            assertNull(menuOf(card))

            // A swipe moves on the card, answered with the input's number; the menu does not move.
            countedInput(HudInputKinds.OLDER, 21)
            val moved = awaitDocument { it.input == 21L }
            assertEquals("ALLOW ONCE", listPanelOf(moved)!!.rows.single { it.selected }.primary)
            countedInput(HudInputKinds.NEWEST, 22)
            withTimeout(5_000) { while ("decide e1 allow-once" !in calls) delay(10) }
            // A hold is no talking while the card is up.
            countedInput(HudInputKinds.VOICE, 23)
            assertTrue("voice" !in calls)

            // Gone with the gateway's event: the glasses are back where they were (the idle menu closed meanwhile).
            waitingApprovals.value = emptyList()
            val after = awaitDocument { listPanelOf(it) == null && it.revision > moved.revision }
            assertTrue((after.root as Panel).children.first() is TopStrip)
        }
}
