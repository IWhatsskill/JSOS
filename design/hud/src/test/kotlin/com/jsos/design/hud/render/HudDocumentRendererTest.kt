package com.jsos.design.hud.render

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.jsos.core.hud.document.HudChatHeader
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudView
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.ListRow
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.MenuItem
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.MessageKind
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.hud.document.ViewCompactTextSize
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.design.hud.JsosHudTheme
import com.jsos.design.hud.components.HudScaffold
import com.jsos.design.hud.hudMonoPreview
import com.jsos.design.hud.sample.HudSamples
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w480dp-h640dp-mdpi")
class HudDocumentRendererTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h640dp-mdpi")
    fun workSymbolSheet() {
        compose.setContent {
            JsosHudTheme {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    androidx.compose.foundation.layout.Column(
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp),
                    ) {
                        com.jsos.core.hud.document.HudWork.entries.forEach { kind ->
                            WorkSymbol(kind, if (kind.name == "WORK") " 0:42" else "", still = true)
                        }
                    }
                }
            }
        }
        compose.onAllNodesWithTag("rokid-chat-thinking").assertCountEquals(6)
        saveFrame("six-symbols")
    }

    private fun saveFrame(name: String) {
        val dir = System.getenv("JSOS_ACTIVITY_PREVIEW") ?: return
        java.io.File(dir, "$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h640dp-mdpi")
    fun workModesChangeOnlyTheWaitingCue() {
        val mode = mutableStateOf(com.jsos.core.hud.document.HudWorkMode.OFF)
        compose.setContent {
            val view = HudView(
                layout = HudLayouts.ROKID_CHAT,
                work = com.jsos.core.hud.document.HudWork.READ,
                awaitingReply = true,
                workMode = mode.value,
                workCount = 3,
            )
            val root = Panel(listOf(
                TopStrip(Pulse.THINK, "Agent"),
                Message("Me", "Test", MessageKind.RECENT, own = true),
                Message("Agent", "…", MessageKind.STREAMING),
            ), outlined = false)
            JsosHudTheme { HudDocumentScreen(HudDocument(1, root, view), battery = 91) }
        }
        compose.onNodeWithTag("rokid-chat-thinking").assertDoesNotExist()
        for (next in com.jsos.core.hud.document.HudWorkMode.entries.drop(1)) {
            compose.runOnIdle { mode.value = next }
            compose.onNodeWithTag("hud-work-READ").assertIsDisplayed()
            val reading = compose.onNodeWithText("Reading", substring = true)
            if (next == com.jsos.core.hud.document.HudWorkMode.ICON) reading.assertDoesNotExist() else reading.assertIsDisplayed()
            val count = compose.onNodeWithText("×3", substring = true)
            if (next == com.jsos.core.hud.document.HudWorkMode.DETAIL) count.assertIsDisplayed() else count.assertDoesNotExist()
            saveFrame("work-mode-${next.name}")
        }
    }

    @Test
    fun pictureOnlyRepliesRenderWithoutAWaitMarkerInBothChatLayouts() {
        val image = android.graphics.Bitmap.createBitmap(120, 80, android.graphics.Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.WHITE)
        val data = java.io.ByteArrayOutputStream().also {
            image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, it)
        }.toByteArray()
        val preview = android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP)
        val layout = mutableStateOf(HudLayouts.ROKID_CHAT)
        compose.setContent {
            val root = Panel(listOf(
                TopStrip(Pulse.READY, "Agent"),
                Message("Agent", "", MessageKind.RECENT, thumbnails = listOf(preview)),
            ), outlined = false)
            JsosHudTheme { HudDocumentScreen(HudDocument(1, root, HudView(layout = layout.value)), battery = 91) }
        }
        for (next in listOf(HudLayouts.ROKID_CHAT, HudLayouts.GLANCE)) {
            compose.runOnIdle { layout.value = next }
            compose.onNodeWithTag("hud-reply-image").assertIsDisplayed()
            compose.onNodeWithTag("rokid-chat-thinking").assertDoesNotExist()
            saveFrame("reply-image-$next")
        }
    }

    @Test
    fun waitCueInAllLayoutsAndBothProtocolGenerations() {
        val layout = mutableStateOf(HudLayouts.CLASSIC)
        val modern = mutableStateOf(false)
        val done = mutableStateOf(false)
        compose.setContent {
            val current = if (modern.value && !done.value) com.jsos.core.hud.document.HudWork.SEARCH else null
            val doc = HudDocument(1, Panel(listOf(
                TopStrip(if (done.value) Pulse.READY else Pulse.THINK, "Agent"),
                Message("Me", "Where is my note?", MessageKind.RECENT, own = true),
                Message("Agent", if (done.value) "Found it." else "…", MessageKind.STREAMING),
            ), outlined = false), HudView(
                layout = layout.value, work = current, awaitingReply = current?.let { true },
            ))
            JsosHudTheme { HudDocumentScreen(doc, battery = 91) }
        }
        for (next in listOf(HudLayouts.CLASSIC, HudLayouts.FOCUS, HudLayouts.DIALOG, HudLayouts.GLANCE, HudLayouts.ROKID_CHAT)) {
            compose.runOnIdle { layout.value = next; modern.value = false; done.value = false }
            compose.onNodeWithTag("hud-thinking-bulb").assertIsDisplayed()
            compose.runOnIdle { done.value = true }
            compose.onNodeWithTag("rokid-chat-thinking").assertDoesNotExist()
            compose.runOnIdle { modern.value = true; done.value = false }
            compose.onNodeWithTag("hud-work-SEARCH").assertIsDisplayed()
            val image = compose.onRoot().captureToImage()
            assertTrue(image.width > 0 && image.height > 0)
            saveFrame("layout-$next")
            compose.runOnIdle { done.value = true }
            compose.onNodeWithTag("rokid-chat-thinking").assertDoesNotExist()
        }
    }

    @Test
    fun rendersEveryNodeAndTone() {
        compose.setContent {
            JsosHudTheme {
                Box(modifier = Modifier.hudMonoPreview()) {
                    HudScaffold(guide = true) { HudDocumentView(HudSamples.document) }
                }
            }
        }

        listOf(
            "READY",
            "LIVE",
            "HUD 34%",
            "RETRY",
            "GATEWAY",
            "Rendered from a HudDocument, revision 7.",
            "Muted line for metadata.",
        ).forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun rendersConversationDocument() {
        val document =
            HudDocument(
                revision = 12,
                root =
                    Panel(
                        outlined = false,
                        children =
                            listOf(
                                TopStrip(Pulse.THINK, "[OK] | REVIEW | 21:11"),
                                Message("REVIEW", "Session reset. Ready when you are.", MessageKind.OLDER),
                                Message(
                                    "YOU",
                                    "What is on my calendar tomorrow morning?",
                                    MessageKind.OLDER,
                                    own = true,
                                ),
                                Message(
                                    "REVIEW",
                                    "Two things tomorrow morning:\n- 09:30 dentist",
                                    MessageKind.STREAMING,
                                ),
                            ),
                    ),
            )
        compose.setContent {
            JsosHudTheme {
                Box(modifier = Modifier.hudMonoPreview()) {
                    HudScaffold(guide = true) { HudDocumentView(document) }
                }
            }
        }

        listOf("THINK", "[OK] | REVIEW | 21:11", "YOU", "- 09:30 dentist").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        compose.onAllNodesWithText("REVIEW").assertCountEquals(2)
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun readingFaceAloneReplacesTheChatAndWakeLabelUntilPlaybackEnds() {
        val reply = "The answer is ready."
        val wakeLabel = "New reply"
        val faceTag = "reading-face"
        val reading = mutableStateOf(false)
        val wake = mutableStateOf(false)
        val document = HudDocument(
            revision = 1,
            root = Panel(listOf(TopStrip(Pulse.READY, "Chat"), Message("Agent", reply, MessageKind.RECENT))),
        )
        compose.setContent {
            HudDocumentScreen(
                document = document,
                woke = wake.value,
                wakeLabel = wakeLabel.takeIf { wake.value },
                contentOverride = if (reading.value) {
                    { Box(Modifier.fillMaxSize().background(Color.White).testTag(faceTag)) }
                } else null,
            )
        }

        compose.onNodeWithText(reply).assertIsDisplayed()
        compose.onNodeWithText("READY").assertIsDisplayed()
        compose.onNodeWithTag(faceTag).assertDoesNotExist()

        compose.runOnIdle {
            reading.value = true
            wake.value = true
        }
        compose.onNodeWithTag(faceTag).assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .assertCountEquals(0)

        // The notice is still active, so both it and the same conversation return after playback.
        compose.runOnIdle { reading.value = false }
        compose.onNodeWithTag(faceTag).assertDoesNotExist()
        compose.onNodeWithText(reply).assertIsDisplayed()
        compose.onNodeWithText("WAKE").assertIsDisplayed()
        compose.onNodeWithText(wakeLabel).assertIsDisplayed()
    }

    @Test
    fun traditionalLayoutChangesKeepTheConversationAndControls() {
        val pick = mutableStateOf(HudLayouts.FOCUS)
        val root = Panel(
            listOf(
                TopStrip(Pulse.READY, "CONNECTED"),
                Message("YOU", "First question", own = true),
                Message("Agent", "First answer"),
                Message("YOU", "Which part next?", own = true),
                Message("Agent", "Test the ring.", MessageKind.RECENT),
                StagedInput(photos = 0, text = "Draft"),
                MenuBar(listOf(MenuItem("SIZE", "size")), selected = 0),
            ),
            outlined = false,
        )
        compose.setContent {
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = pick.value)))
        }

        fun answerTop(layout: String): Float {
            compose.runOnIdle { pick.value = layout }
            compose.onNodeWithText("READY").assertIsDisplayed()
            compose.onNodeWithText("SIZE").assertIsDisplayed()
            compose.onNodeWithText("Draft").assertIsDisplayed()
            compose.onNodeWithText("First question").assertExists()
            val answer = compose.onNodeWithText("Test the ring.")
            answer.assertIsDisplayed()
            return answer.fetchSemanticsNode().boundsInRoot.top
        }
        answerTop(HudLayouts.FOCUS)
        compose.onNodeWithText("Which part next?").assertIsDisplayed()
        answerTop(HudLayouts.DIALOG)
        compose.onNodeWithText("First answer").assertIsDisplayed()
        val classicY = answerTop(HudLayouts.CLASSIC)
        assertEquals(classicY, answerTop("future-layout"), 1f)
    }

    @Test
    fun compactRailShowsPinFirstAndPhotoOnSelectionInBothChatLayouts() {
        val mode = mutableStateOf(HudLayouts.ROKID_CHAT)
        val focused = mutableStateOf<Int?>(null)
        val tools = MenuBar(listOf(
            MenuItem("Pin", "pin", actionId = ListRow.ACTION_CHAT_PIN),
            MenuItem("Apps", "apps"),
            MenuItem("Photo analysis", "photo-analysis", actionId = MenuItem.ACTION_PHOTO_ANALYSIS),
            MenuItem("Camera", "camera"), MenuItem("Microphone", "mic"),
        ), selected = 0)
        compose.setContent {
            val children = listOf(TopStrip(Pulse.READY, "CONNECTED"), Message("Agent", "A short answer.")) +
                listOfNotNull(focused.value?.let { tools.copy(selected = it) })
            val document = HudDocument(1, Panel(children, outlined = false),
                HudView(layout = mode.value, menuStyle = com.jsos.core.hud.document.HudMenuStyles.ROKID, chatTools = tools))
            HudDocumentScreen(document, battery = 91, chatPanelSize = ChatPanelSize.LARGE)
        }
        fun bounds() = listOf("rokid-chat-frame", "rokid-chat-control-slot", "hud-battery-icon")
            .map { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        for (layout in listOf(HudLayouts.ROKID_CHAT, HudLayouts.GLANCE)) {
            compose.runOnIdle { mode.value = layout; focused.value = null }
            compose.onNodeWithTag("rokid-chat-tools").assertDoesNotExist()
            compose.onNodeWithText("Photo analysis").assertDoesNotExist()
            val anchored = bounds()
            compose.runOnIdle { focused.value = 0 }
            compose.onNodeWithTag("rokid-chat-tools").assertIsDisplayed()
            compose.onNodeWithText("Pin").assertIsDisplayed()
            compose.runOnIdle { focused.value = 2 }
            compose.onNodeWithText("Photo analysis").assertIsDisplayed()
            assertEquals(anchored, bounds())
        }
    }

    @Test
    fun focusedAnswerPreservesGrowingParagraphsAndKeepsHistoryAndPromptsReachable() {
        val scroll = HudConversationScroll()
        val mode = mutableStateOf(HudLayouts.ROKID_CHAT)
        val count = mutableStateOf(1)
        val prompt = mutableStateOf<ListPanel?>(null)
        val samples = listOf("First short paragraph.", "Second short paragraph.", "Third short paragraph.")
        compose.setContent {
            val content = prompt.value?.let { listOf(it) } ?: listOf(
                TopStrip(Pulse.THINK, "CONNECTED"),
                Message("Agent", "Earlier answer."),
                Message("YOU", "What is new?", own = true),
                Message("Agent", samples.take(count.value).joinToString("\n\n"), MessageKind.STREAMING),
            )
            val view = HudView(layout = mode.value, focusLatestReply = true,
                chatHeader = HudChatHeader("Agent", "example-model", "low"))
            HudDocumentScreen(HudDocument(1, Panel(content, outlined = false), view), scroll = scroll)
        }

        for ((layout, modeLabel) in listOf(HudLayouts.ROKID_CHAT to "Framed", HudLayouts.GLANCE to "Clear view")) {
            compose.runOnIdle { mode.value = layout; count.value = 1; scroll.followOnOpen() }
            compose.onNodeWithText(modeLabel).assertDoesNotExist()
            compose.onNodeWithText("Agent").assertIsDisplayed()
            compose.onNodeWithText("example-model").assertIsDisplayed()
            compose.onNodeWithText("low").assertIsDisplayed()
            compose.onNodeWithText("Earlier answer.").assertDoesNotExist()
            val first = compose.onNodeWithText(samples.first()).assertIsDisplayed()
            val initialTop = first.fetchSemanticsNode().boundsInRoot.top
            compose.runOnIdle { count.value = 2 }
            compose.onNodeWithText(samples[1]).assertIsDisplayed()
            compose.runOnIdle { count.value = 3 }
            val bounds = samples.map { compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
            assertEquals(initialTop, bounds.first().top, 0f)
            assertTrue(bounds.zipWithNext().all { (before, after) -> after.top - before.bottom >= 5f })

            compose.runOnIdle { scroll.openHistory() }
            compose.onNodeWithText("History").assertDoesNotExist()
            compose.onNodeWithText("Earlier answer.").assertIsDisplayed()
            compose.runOnIdle { scroll.followOnOpen() }
            compose.onNodeWithText(modeLabel).assertDoesNotExist()
            compose.onNodeWithText("Earlier answer.").assertDoesNotExist()
        }
        compose.runOnIdle { prompt.value = ListPanel("Approval", listOf(ListRow("Allow once", selected = true))) }
        compose.onNodeWithText("Allow once").assertIsDisplayed()
        compose.onNodeWithText(samples.first()).assertDoesNotExist()
        compose.runOnIdle { prompt.value = ListPanel("Which option?", listOf(ListRow("Option A", selected = true)), question = true) }
        compose.onNodeWithText("Option A").assertIsDisplayed()
        compose.onNodeWithText(samples.first()).assertDoesNotExist()
    }

    @Test
    fun freeChatRemovesOnlyTheOutlineFromTheSharedConversation() {
        val pick = mutableStateOf(HudLayouts.ROKID_CHAT)
        val root = Panel(listOf(TopStrip(Pulse.READY, "CONNECTED"),
            Message("YOU", "Was siehst du?", own = true), Message("Agent", "Ein Messgerät.")), outlined = false)
        val view = HudView(chatHeightControl = true)
        compose.setContent {
            HudDocumentScreen(HudDocument(1, root, view.copy(layout = pick.value)), battery = 91,
                chatPinned = false, chatHeightMode = ChatHeightMode.FOCUSED)
        }

        val tags = listOf("rokid-chat-frame", "rokid-chat-badge", "rokid-card-footer", "hud-clock", "hud-battery-icon")
        fun bounds() = tags.map { compose.onNodeWithTag(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        fun edgeLight() = compose.onNodeWithTag("rokid-chat-frame").captureToImage().asAndroidBitmap().let { image ->
            listOf(android.graphics.Color.green(image.getPixel(image.width / 2, 0)),
                android.graphics.Color.green(image.getPixel(0, image.height / 2)))
        }
        val original = bounds()
        assertTrue(edgeLight().all { it >= 170 })
        compose.runOnIdle { pick.value = HudLayouts.GLANCE }
        assertEquals(original, bounds())
        assertEquals(listOf(0, 0), edgeLight())
        compose.onNodeWithText("Was siehst du?").assertIsDisplayed()
        compose.onNodeWithText("Ein Messgerät.").assertIsDisplayed()
        compose.onNodeWithText("Pin").assertIsDisplayed()
        assertTrue(HudDocument(1, root, view.copy(layout = HudLayouts.GLANCE)).offersChatPin())
        compose.onNodeWithTag("rokid-chat-scrollbar").assertDoesNotExist()
    }

    @Test
    fun freeChatShowsTheRightScrollThumbOnlyAroundRingScrolling() {
        val scroll = HudConversationScroll()
        val answer = mutableStateOf("Kurze Antwort.")
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            val document = HudDocument(1, Panel(listOf(TopStrip(Pulse.READY, "CONNECTED"),
                Message("Agent", answer.value)), outlined = false), HudView(layout = HudLayouts.GLANCE))
            HudDocumentScreen(document, scroll = scroll)
        }
        compose.runOnIdle {
            assertEquals(0, scroll.state.maxValue)
            scope.launch { assertTrue(!scroll.older()) }
        }
        val scrollbar = compose.onNodeWithTag("rokid-chat-scrollbar")
        scrollbar.assertDoesNotExist()

        compose.runOnIdle { answer.value = (1..55).joinToString("\n") { "Zeile $it" } }
        compose.runOnIdle { assertTrue(scroll.atEnd && scroll.state.maxValue > scroll.state.viewportSize) }
        scrollbar.assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { scope.launch { scroll.older() } }
        compose.mainClock.advanceTimeBy(32L)
        val thumb = scrollbar.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val frame = compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot
        assertTrue("The indicator is narrow and inside the right edge", thumb.width <= 3f && thumb.left > frame.right - 10f)
        val pixels = scrollbar.captureToImage().asAndroidBitmap()
        assertTrue("At least one actual pixel belongs to the scroll marker",
            (0 until pixels.height).any { android.graphics.Color.green(pixels.getPixel(pixels.width / 2, it)) >= 120 })

        compose.mainClock.advanceTimeBy(160L)
        scrollbar.assertIsDisplayed()
        compose.mainClock.advanceTimeBy(720L)
        scrollbar.assertDoesNotExist()
        compose.runOnIdle { assertTrue(!scroll.ringMoving && !scroll.atEnd) }
    }

    @Test
    fun focusKeepsAGroupQuestionOnceInItsChronologicalPosition() {
        val root = Panel(
            listOf(
                TopStrip(Pulse.READY, "CONNECTED"),
                Message("YOU", "Ask both agents", own = true),
                Message("A", "First agent reply"),
                Message("B", "Second agent reply", MessageKind.RECENT),
            ),
            outlined = false,
        )
        compose.setContent {
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = HudLayouts.FOCUS)))
        }
        compose.onAllNodesWithText("Ask both agents").assertCountEquals(1)
        compose.onAllNodesWithText("First agent reply").assertCountEquals(1)
        compose.onNodeWithText("Second agent reply").assertIsDisplayed()
    }

    @Test
    fun changingHistoryBlocksEntersAtTheAdjacentEdge() {
        val scroll = HudConversationScroll()
        val depth = mutableStateOf(1)
        scroll.openHistory()
        compose.setContent {
            val words = (1..55).joinToString("\n") { "Block ${depth.value} line $it" }
            val root = Panel(listOf(TopStrip(Pulse.READY, "CONNECTED"), Message("Agent", words)), outlined = false)
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = HudLayouts.ROKID_CHAT,
                historyDepth = depth.value)), scroll = scroll)
        }
        compose.runOnIdle {
            assertTrue(scroll.state.maxValue > scroll.viewport)
            scroll.changeHistoryPage(1, 2)
            depth.value = 2
        }
        compose.runOnIdle {
            assertTrue(scroll.atEnd)
            scroll.changeHistoryPage(2, 1)
            depth.value = 1
        }
        compose.runOnIdle {
            assertTrue(scroll.atTop)
            scroll.changeHistoryPage(1, 0)
            depth.value = 0
        }
        compose.runOnIdle { assertTrue(scroll.atEnd && !scroll.historyOpen) }
    }

    @Test
    fun theRingCanScrollAWholeLongReplyAndReturnToItsStreamingTailInEveryStyle() {
        val pick = mutableStateOf(HudLayouts.FOCUS)
        val scroll = HudConversationScroll()
        val position = mutableStateOf(ViewPosition.FULL)
        lateinit var scope: CoroutineScope
        val words = (1..80).joinToString("\n") { "Response line $it" }
        val root = Panel(listOf(TopStrip(Pulse.THINK, "CONNECTED"), Message("Agent", words, MessageKind.STREAMING)), outlined = false)
        compose.setContent {
            scope = rememberCoroutineScope()
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = pick.value, position = position.value)), scroll = scroll)
        }
        for ((layout, where) in listOf(
            HudLayouts.FOCUS to ViewPosition.FULL,
            HudLayouts.DIALOG to ViewPosition.MID,
            HudLayouts.GLANCE to ViewPosition.BOTTOM,
            HudLayouts.FOCUS to ViewPosition.BOTTOM,
        )) {
            compose.runOnIdle { pick.value = layout; position.value = where }
            compose.waitForIdle()
            val visibleText = if (HudLayouts.isRokidConversation(layout)) words else words + "█"
            compose.onNodeWithText(visibleText).assertExists()
            val before = compose.runOnIdle {
                assertTrue(scroll.atEnd)
                assertTrue(scroll.viewport > 0 && scroll.state.maxValue > scroll.viewport)
                scroll.state.value
            }
            compose.runOnIdle { scope.launch { scroll.older() } }
            compose.waitForIdle()
            compose.runOnIdle {
                assertTrue("The same ring path must reach older lines in $layout", scroll.state.value < before)
                scope.launch { scroll.toEnd() }
            }
            compose.waitForIdle()
            compose.runOnIdle { assertTrue(scroll.atEnd) }
        }
    }

    @Test
    fun confirmedRokidCardWithTwoTurnsShowsTheRealFooterAndNoConversationHeader() {
        val root = Panel(
            listOf(
                TopStrip(Pulse.READY, "TTS  [OK] | Model | Session | 14:16"),
                Message("YOU", "Was liegt auf dem Tisch?", own = true),
                Message("Agent", "Ein Brillenetui."),
                Message("YOU", "Und was liegt daneben?", own = true),
                Message("Agent", "Daneben liegt der Ring. Auf der anderen Seite steht ein Glas Wasser.", MessageKind.RECENT),
            ),
            outlined = false,
        )
        compose.setContent {
            // The test window has 480 x 640 physical pixels. Use the actual glasses' density
            // for the protected top band; HudFit then switches to the independent canvas density.
            androidx.compose.runtime.CompositionLocalProvider(
                LocalRokidClock provides java.time.Clock.fixed(java.time.Instant.EPOCH, java.time.ZoneOffset.UTC),
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1.5f),
            ) {
                HudDocumentScreen(HudDocument(1, root, view = HudView(layout = HudLayouts.ROKID_CHAT)), battery = 95)
            }
        }
        compose.onNodeWithText("READY").assertDoesNotExist()
        compose.onNodeWithText("TTS  [OK] | Model | Session | 14:16").assertDoesNotExist()
        compose.onNodeWithText("YOU").assertDoesNotExist()
        compose.onNodeWithText("Agent").assertDoesNotExist()
        compose.onNodeWithText("Was liegt auf dem Tisch?").assertIsDisplayed()
        compose.onNodeWithText("Ein Brillenetui.").assertIsDisplayed()
        compose.onNodeWithText("Und was liegt daneben?").assertIsDisplayed()
        compose.onNodeWithText("Daneben liegt der Ring. Auf der anderen Seite steht ein Glas Wasser.").assertIsDisplayed()
        val frame = compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot
        val badge = compose.onNodeWithTag("rokid-chat-badge").fetchSemanticsNode().boundsInRoot
        val footer = compose.onNodeWithTag("rokid-card-footer").fetchSemanticsNode().boundsInRoot
        assertEquals(frame.center.x, badge.center.x, 2f)
        assertEquals(frame.bottom, badge.center.y, 3f)
        assertTrue("The controls must be below the face", footer.top >= badge.bottom - 1f)
        compose.onNodeWithTag("rokid-chat-control-slot").assertIsDisplayed()
        compose.onNodeWithTag("rokid-gesture-hints").assertDoesNotExist()
        compose.onNodeWithText("Scroll").assertDoesNotExist()
        compose.onNodeWithText("Chat height").assertDoesNotExist()
        compose.onNodeWithText("Pin").assertDoesNotExist()
        compose.onNodeWithTag("hud-clock").assertIsDisplayed()
        compose.onNodeWithText("95").assertIsDisplayed()
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun rokidChatKeepsOneFixedFrameAndFollowsTheGrowingReplyUntilTheRingScrollsBack() {
        val scroll = HudConversationScroll()
        val answer = mutableStateOf("First line")
        val final = mutableStateOf(false)
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            val root = Panel(
                listOf(
                    TopStrip(Pulse.READY, "CONNECTED"),
                    Message("YOU", "Question", own = true),
                    Message("Agent", answer.value, if (final.value) MessageKind.RECENT else MessageKind.STREAMING),
                    MenuBar(listOf(MenuItem("SIZE", "size")), selected = 0),
                ),
                outlined = false,
            )
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = HudLayouts.ROKID_CHAT)), scroll = scroll)
        }
        compose.onNodeWithTag("rokid-chat-frame").assertIsDisplayed()
        val shortFrame = compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot
        // HudFit may scale the reference canvas to the available Android test window.
        assertTrue(shortFrame.height > 0 && shortFrame.height < shortFrame.width)
        compose.runOnIdle { assertEquals(0, scroll.state.maxValue) }
        compose.onNodeWithText("READY").assertDoesNotExist()
        val menu = compose.onNodeWithText("SIZE").fetchSemanticsNode().boundsInRoot
        val lines = (1..80).joinToString("\n") { "Reply line $it" }
        compose.runOnIdle { answer.value = lines }
        compose.waitForIdle()
        compose.onAllNodesWithText("Agent").assertCountEquals(0)
        val frame = compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot
        assertEquals(shortFrame.top, frame.top, 1f)
        assertTrue(frame.height >= shortFrame.height)
        compose.onNodeWithText("READY").assertDoesNotExist()
        assertEquals(menu, compose.onNodeWithText("SIZE").fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            assertTrue(scroll.atEnd)
            assertTrue(scroll.viewport > 0 && scroll.state.maxValue > scroll.viewport)
            scope.launch { scroll.older() }
        }
        compose.waitForIdle()
        compose.onAllNodesWithText(lines).assertCountEquals(1)
        val historical = compose.runOnIdle { scroll.state.value.also { assertTrue(!scroll.atEnd) } }
        compose.runOnIdle { answer.value += "\nA later line" }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(historical, scroll.state.value)
            scope.launch { scroll.toEnd() }
        }
        compose.waitForIdle()
        compose.runOnIdle { final.value = true }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(scroll.atEnd) }
        compose.onAllNodesWithText("Agent").assertCountEquals(0)
        assertEquals(frame, compose.onNodeWithTag("rokid-chat-frame").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun rokidChatInterpolatesSmallStreamingGrowthOnDisplayFrames() {
        val scroll = HudConversationScroll()
        val words = mutableStateOf((1..80).joinToString("\n") { "Line $it" })
        compose.setContent {
            val root = Panel(
                listOf(TopStrip(Pulse.READY, "CONNECTED"), Message("Agent", words.value, MessageKind.STREAMING)),
                outlined = false,
            )
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = HudLayouts.ROKID_CHAT)), scroll = scroll)
        }
        compose.waitForIdle()
        val start = compose.runOnIdle {
            assertTrue(scroll.atEnd)
            scroll.state.value
        }
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { words.value += "\nA new line" }
            var intermediate = false
            repeat(32) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                compose.runOnUiThread {
                    val y = scroll.state.value
                    val end = scroll.state.maxValue
                    if (y > start && y < end) intermediate = true
                }
            }
            compose.runOnUiThread {
                assertTrue("A new line must pass through an intermediate scroll position", intermediate)
                assertTrue(scroll.state.value > start && scroll.atEnd)
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun rokidChatKeepsTheNamesWhenDifferentAgentsReply() {
        val root = Panel(
            listOf(
                TopStrip(Pulse.READY, "CONNECTED"),
                Message("YOU", "Ask both agents", own = true),
                Message("One", "First answer"),
                Message("Two", "Second answer"),
            ),
            outlined = false,
        )
        compose.setContent {
            HudDocumentScreen(HudDocument(1, root, view = HudView(layout = HudLayouts.ROKID_CHAT)))
        }
        compose.onNodeWithTag("rokid-chat-frame").assertIsDisplayed()
        compose.onNodeWithText("One").assertIsDisplayed()
        compose.onNodeWithText("Two").assertIsDisplayed()
        compose.onAllNodesWithText("Ask both agents").assertCountEquals(1)
        compose.onAllNodesWithText("First answer").assertCountEquals(1)
        compose.onAllNodesWithText("Second answer").assertCountEquals(1)
    }

    /** The document Core sends with the menu open (2.x's first page), the latest entry above it. */
    @Test
    fun rendersMenuDocument() {
        val document =
            HudDocument(
                revision = 13,
                root =
                    Panel(
                        outlined = false,
                        children =
                            listOf(
                                TopStrip(Pulse.READY, "[OK] | GPT-5.5 | REVIEW | 21:12"),
                                Message("REVIEW", "Morgen bleibt es trocken, 18 Grad.", MessageKind.RECENT),
                                MenuBar(
                                    listOf(
                                        MenuItem("CAM", "camera"),
                                        MenuItem("MIC", "mic"),
                                        MenuItem("AR", "hud"),
                                    ),
                                    selected = 1,
                                ),
                            ),
                    ),
            )
        compose.setContent {
            JsosHudTheme {
                Box(modifier = Modifier.hudMonoPreview()) {
                    HudScaffold(guide = true) { HudDocumentView(document) }
                }
            }
        }

        listOf("CAM", "MIC", "AR").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onRoot().captureRoboImage()
    }

    /** A list Core sends from a menu box: 2.x's overlay alone, the marked row and the chosen one. */
    @Test
    fun rendersQuietHours() {
        val duration = ListPanel(
            title = "Do not disturb",
            rows = listOf(
                ListRow("Off", mark = "*"),
                ListRow("30 minutes"),
                ListRow("1 hour", selected = true),
                ListRow("2 hours"),
                ListRow("Until turned off"),
            ),
            settings = true,
            hint = "SWIPE SELECT  TAP OK  2XTAP BACK",
        )
        val document = HudDocument(1, Panel(listOf(duration), outlined = false), view = com.jsos.core.hud.document.HudView(menuStyle = com.jsos.core.hud.document.HudMenuStyles.ROKID))
        compose.setContent {
            JsosHudTheme {
                val zone = java.time.ZoneId.systemDefault()
                val exampleTime = java.time.LocalDateTime.of(2026, 1, 1, 9, 15).atZone(zone).toInstant()
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalRokidClock provides java.time.Clock.fixed(exampleTime, zone),
                    LocalHudBattery provides 87,
                ) {
                    Box(modifier = Modifier.hudMonoPreview()) {
                        HudScaffold(guide = false) { HudDocumentView(document) }
                    }
                }
            }
        }
        compose.onNodeWithText("Do not disturb").assertIsDisplayed()
        compose.onNodeWithText("1 hour").assertIsDisplayed()
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun rendersSessionListDocument() {
        val document =
            HudDocument(
                revision = 14,
                root =
                    Panel(
                        outlined = false,
                        children =
                            listOf(
                                ListPanel(
                                    title = "SESSIONS",
                                    rows =
                                        listOf(
                                            ListRow("Main", "now", mark = "*"),
                                            ListRow("Review", "5m ago", selected = true, mark = "!"),
                                            ListRow("Discord · Research", "yesterday"),
                                        ),
                                    hint = "SWIPE SELECT  TAP OK  2XTAP BACK",
                                ),
                            ),
                    ),
            )
        compose.setContent {
            JsosHudTheme {
                Box(modifier = Modifier.hudMonoPreview()) {
                    HudScaffold(guide = true) { HudDocumentView(document) }
                }
            }
        }

        listOf("SESSIONS", "Review", "5m ago", "Discord · Research", "2XTAP BACK").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        compose.onRoot().captureRoboImage()
    }

    /** 2.x's approval card: what the agent wants to run above ALLOW ONCE and DENY. */
    @Test
    fun rendersApprovalCard() {
        compose.setContent {
            JsosHudTheme {
                Box(modifier = Modifier.hudMonoPreview()) {
                    HudScaffold(guide = true) { HudDocumentView(HudSamples.approvalCard) }
                }
            }
        }

        listOf("EXEC APPROVAL", "git push origin main", "CWD /work/demo", "ALLOW ONCE", "DENY", "2xTAP deny").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        compose.onRoot().captureRoboImage()
    }

    /** 2.x's question card: the question above its answers and OTHER. */
    @Test
    fun rendersQuestionCard() {
        compose.setContent {
            JsosHudTheme {
                Box(modifier = Modifier.hudMonoPreview()) {
                    HudScaffold(guide = true) { HudDocumentView(HudSamples.questionCard) }
                }
            }
        }

        listOf("COLOUR 1/2", "Which colour should the HUD use?", "Green", "Like the sky", "OTHER").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        compose.onRoot().captureRoboImage()
    }

    /** Photos from the glasses wait in the input row, SEND chosen, until the wearer sends or removes them. */
    @Test
    fun rendersStagedPhotoDocument() {
        val document =
            HudDocument(
                revision = 15,
                root =
                    Panel(
                        outlined = false,
                        children =
                            listOf(
                                TopStrip(Pulse.READY, "[OK] | REVIEW | 21:13"),
                                Message("REVIEW", "Morgen bleibt es trocken, 18 Grad.", MessageKind.OLDER),
                                StagedInput(photos = 2, selected = 2),
                            ),
                    ),
            )
        compose.setContent {
            JsosHudTheme {
                Box(modifier = Modifier.hudMonoPreview()) {
                    HudScaffold(guide = true) { HudDocumentView(document) }
                }
            }
        }

        compose.onNodeWithText("SEND").assertIsDisplayed()
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun smallerChatTextKeepsCompactLineSpacingInFrameAndClearView() {
        val message = "Die Route ist bereit.\nIn 140 Metern links abbiegen."
        val layout = mutableStateOf(HudLayouts.ROKID_CHAT)
        val size = mutableStateOf<ViewCompactTextSize?>(null)
        val root = Panel(outlined = false, children = listOf(TopStrip(Pulse.READY, "ASSIST"), Message("ASSIST", message)))
        compose.setContent {
            HudDocumentScreen(HudDocument(1, root, HudView(
                size = ViewSize.COMPACT, layout = layout.value, compactTextSize = size.value,
            )))
        }

        fun readLayout(): TextLayoutResult {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(message).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(results)
            }
            return results.single()
        }

        for (mode in listOf(HudLayouts.ROKID_CHAT, HudLayouts.GLANCE)) {
            compose.runOnIdle {
                layout.value = mode
                size.value = null
            }
            val compact = readLayout()
            assertEquals(2, compact.lineCount)
            for (choice in ViewCompactTextSize.entries) {
                compose.runOnIdle { size.value = choice }
                val measured = readLayout()
                assertEquals(2, measured.lineCount)
                assertEquals(compact.layoutInput.style.fontSize.value * choice.scale, measured.layoutInput.style.fontSize.value, .01f)
                assertEquals(compact.layoutInput.style.lineHeight, measured.layoutInput.style.lineHeight)
                assertEquals(
                    compact.getLineBaseline(1) - compact.getLineBaseline(0),
                    measured.getLineBaseline(1) - measured.getLineBaseline(0),
                    1f,
                )
            }
        }
    }

    private fun conversationAt(view: HudView) =
        HudDocument(
            revision = 16,
            root =
                Panel(
                    outlined = false,
                    children =
                        listOf(
                            TopStrip(Pulse.READY, "[OK] | REVIEW | 21:14"),
                            Message(
                                "REVIEW",
                                "Morgen bleibt es trocken, 18 Grad und leichter Wind aus West.",
                                MessageKind.OLDER,
                            ),
                        ),
                ),
            view = view,
        )

    /** 2.x "Bottom": the lower half of the display, here with the largest reading size. */
    @Test
    fun rendersLargeTextInTheBottomHalf() {
        compose.setContent {
            Box(modifier = Modifier.hudMonoPreview()) {
                HudDocumentScreen(conversationAt(HudView(ViewSize.LARGE, ViewPosition.BOTTOM)), guide = true)
            }
        }
        compose.onNodeWithText("READY").assertIsDisplayed()
        compose.onRoot().captureRoboImage()
    }

    /** 2.x "Mid": the upper 66 % below the ghost band, here with the compact reading size. */
    @Test
    fun rendersCompactTextInTheMiddle() {
        compose.setContent {
            Box(modifier = Modifier.hudMonoPreview()) {
                HudDocumentScreen(conversationAt(HudView(ViewSize.COMPACT, ViewPosition.MID)), guide = true)
            }
        }
        compose.onNodeWithText("READY").assertIsDisplayed()
        compose.onRoot().captureRoboImage()
    }
}
