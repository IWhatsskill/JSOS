package com.jsos.core.hud.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HudPatchTest {
    @Test fun voiceOnlyChangesTheViewWithoutReplacingTheConversationOrAudioTurn() {
        val content = Panel(listOf(TopStrip(Pulse.LIVE, ""), Message("Agent", "Keep this reply.")), outlined = false)
        val chat = HudDocument(1, content, HudView(layout = HudLayouts.ROKID_CHAT, windowId = 8,
            speakerTurn = 12L, companion = HudCompanionPhase.SPEAKING))
        assertTrue("voiceOnly" !in HudDocumentJson.encode(chat))
        assertTrue(!HudDocumentJson.decode(HudDocumentJson.encode(chat)).view.voiceOnly)
        val focused = chat.copy(revision = 2L, view = chat.view.copy(voiceOnly = true))
        assertEquals(focused, HudDocumentJson.decode(HudDocumentJson.encode(focused)))
        assertEquals(focused, requireNotNull(HudPatch.between(chat, focused)).applyTo(chat))
        assertEquals(chat.windowKey, focused.windowKey)
        assertTrue(!focused.isPinnableChat() && !focused.offersDirectChatPhoto())
        val restored = chat.copy(revision = 3L)
        assertEquals(restored, requireNotNull(HudPatch.between(focused, restored)).applyTo(focused))
    }

    @Test fun activeChatHeaderRoundTripsAndClearsWhenAbsent() {
        val old = HudDocument(1, Panel(emptyList()))
        assertTrue("chatHeader" !in HudDocumentJson.encode(old))
        assertNull(HudDocumentJson.decode(HudDocumentJson.encode(old)).view.chatHeader)

        for (header in listOf(HudChatHeader("ASSIST", "gpt-6.2-sol", "high"), HudChatHeader(thinking = "off"))) {
            val chat = old.copy(revision = 2L, view = HudView(chatHeader = header))
            assertEquals(chat, HudDocumentJson.decode(HudDocumentJson.encode(chat)))
            assertEquals(chat, requireNotNull(HudPatch.between(old, chat)).applyTo(old))
            val closed = old.copy(revision = 3L)
            assertEquals(closed, requireNotNull(HudPatch.between(chat, closed)).applyTo(chat))
        }
    }

    @Test fun playbackMeterIsOptionalAndCannotReuseTheInputMeter() {
        val old = HudDocument(1, Panel(emptyList()))
        assertTrue("speakerTurn" !in HudDocumentJson.encode(old))
        assertEquals(0L, HudDocumentJson.decode(HudDocumentJson.encode(old)).view.speakerTurn)
        val view = HudView(speakerTurn = 12L, companion = HudCompanionPhase.SPEAKING)
        val active = old.copy(revision = 2L, view = view)
        assertIs<HudValidation.Valid>(active.validate())
        assertEquals(active, HudDocumentJson.decode(HudDocumentJson.encode(active)))
        assertEquals(active, requireNotNull(HudPatch.between(old, active)).applyTo(old))
        val stopped = old.copy(revision = 3L)
        assertEquals(stopped, requireNotNull(HudPatch.between(active, stopped)).applyTo(active))
        listOf(view.copy(microphoneTurn = 6L), view.copy(companion = null), view.copy(speakerTurn = -1L)).forEach {
            assertIs<HudValidation.Invalid>(active.copy(view = it).validate())
        }
    }

    @Test fun companionStateRoundTripsOnlyWhenKnownAndClearsWithTheView() {
        val old = HudDocument(1, Panel(emptyList()))
        assertTrue("companion" !in HudDocumentJson.encode(old))
        assertNull(HudDocumentJson.decode(HudDocumentJson.encode(old)).view.companion)
        for (phase in HudCompanionPhase.entries) {
            val active = old.copy(revision = 2, view = HudView(companion = phase))
            assertEquals(active, HudDocumentJson.decode(HudDocumentJson.encode(active)))
            assertEquals(active, requireNotNull(HudPatch.between(old, active)).applyTo(old))
            val closed = old.copy(revision = 3)
            assertEquals(closed, requireNotNull(HudPatch.between(active, closed)).applyTo(active))
        }
    }

    @Test fun microphoneHasOnlyATurnEdgeOnTheDocumentWire() {
        val idle = HudDocument(1, Panel(emptyList()))
        assertTrue("microphoneTurn" !in HudDocumentJson.encode(idle))
        val active = idle.copy(revision = 2, view = HudView(microphoneTurn = 4))
        assertEquals(active, HudDocumentJson.decode(HudDocumentJson.encode(active)))
        val ended = idle.copy(revision = 3)
        assertEquals(ended, requireNotNull(HudPatch.between(active, ended)).applyTo(active))
        assertIs<HudValidation.Invalid>(idle.copy(view = HudView(microphoneTurn = -1)).validate())
    }

    @Test
    fun chatHeightMarkerIsOptionalAndClearsWithTheNextView() {
        val old = HudDocument(1, Panel(emptyList()))
        assertTrue("chatHeightControl" !in HudDocumentJson.encode(old))
        assertTrue(!HudDocumentJson.decode(HudDocumentJson.encode(old)).view.chatHeightControl)
        val chat = old.copy(revision = 2, view = old.view.copy(chatHeightControl = true))
        val menu = old.copy(revision = 3)
        assertEquals(chat, HudDocumentJson.decode(HudDocumentJson.encode(chat)))
        assertEquals(chat, requireNotNull(HudPatch.between(old, chat)).applyTo(old))
        assertEquals(menu, requireNotNull(HudPatch.between(chat, menu)).applyTo(chat))
    }

    @Test
    fun segmentedRailAndSingleReadingRoundTripAndOlderDocumentsOmitThem() {
        val old = HudDocument(1, Panel(emptyList(), outlined = false))
        val active = old.copy(revision = 2, view = HudView(menuStyle = HudMenuStyles.ROKID, segmentedLauncher = true,
            measurement = HudMeasurement("Tempo", "5 km/h", "Pixel · GPS")))
        val wire = HudDocumentJson.encode(old)
        assertTrue("segmentedLauncher" !in wire && "measurement" !in wire)
        assertEquals(old, HudDocumentJson.decode(wire))
        assertEquals(active, HudDocumentJson.decode(HudDocumentJson.encode(active)))
        assertEquals(active, requireNotNull(HudPatch.between(old, active)).applyTo(old))
        assertEquals(HudValidation.Valid, active.validate())
        assertTrue(active.copy(view = active.view.copy(measurement = HudMeasurement("", "5", ""))).validate() is HudValidation.Invalid)
    }

    @Test
    fun navigationPrimaryClauseIsOptionalAndBounded() {
        val codec = HudDocumentJson.codec
        val oldJson = """{"instruction":"Rechts, danach links","maneuver":"right","nextManeuver":"left"}"""
        val old = codec.decodeFromString(HudNavigation.serializer(), oldJson)
        assertNull(old.primaryInstruction)
        assertTrue("primaryInstruction" !in codec.encodeToString(HudNavigation.serializer(), old))
        for (value in listOf("null", "\"\"")) {
            val wire = oldJson.dropLast(1) + ""","primaryInstruction":""" + value + "}"
            assertTrue(codec.decodeFromString(HudNavigation.serializer(), wire).primaryInstruction.isNullOrEmpty())
        }
        val step = old.copy(primaryInstruction = "Rechts")
        val doc = HudDocument(1, Panel(emptyList()), HudView(navigation = step))
        assertEquals(doc, HudDocumentJson.decode(HudDocumentJson.encode(doc)))
        assertIs<HudValidation.Invalid>(doc.copy(view = doc.view.copy(navigation = step.copy(primaryInstruction = "x".repeat(121)))).validate())
    }

    @Test
    fun activeRouteWithoutManeuverSurvivesTheWireAndClearsAtEnd() {
        val idle = HudDocument(1, Panel(emptyList()))
        val routing = idle.copy(revision = 2, view = HudView(navigationActive = true))
        val ended = routing.copy(revision = 3, view = HudView())
        assertFalse(idle.view.hasActiveNavigation)
        assertTrue(HudDocumentJson.decode(HudDocumentJson.encode(routing)).view.hasActiveNavigation)
        assertEquals(routing, requireNotNull(HudPatch.between(idle, routing)).applyTo(idle))
        assertEquals(ended, requireNotNull(HudPatch.between(routing, ended)).applyTo(routing))
        assertTrue(HudView(navigation = HudNavigation("Rechts", "right")).hasActiveNavigation)
    }

    @Test
    fun statusSurvivesPatchAndClearsAtRouteEnd() {
        val root = Panel(listOf(TextBlock("Home")), outlined = false)
        val idle = HudDocument(1, root)
        val weather = HudWeather(-3, 73, true, cachedObservedAt = 1_800_000_000L)
        val active = idle.copy(revision = 2, view = HudView(weather = weather, weatherEnabled = true, navigation = HudNavigation("In 120 m rechts abbiegen, danach links", "right", "120 m", "left")))
        val ended = active.copy(revision = 3, view = active.view.copy(navigation = null))
        for ((from, to) in listOf(idle to active, active to ended, ended to idle.copy(revision = 4))) {
            val patch = requireNotNull(HudPatch.between(from, to))
            assertEquals(to, HudPatchJson.decode(HudPatchJson.encode(patch)).applyTo(from))
            assertEquals(to, HudDocumentJson.decode(HudDocumentJson.encode(to)))
        }
    }

    @Test
    fun `live surface ownership changes require a full document in both directions`() {
        val content = Panel(listOf(TopStrip(Pulse.LIVE, "test")), outlined = false)
        val chat = HudDocument(1, content)
        val live = HudDocument(2, content.copy(talkVisual = true))
        assertNull(HudPatch.between(chat, live))
        assertNull(HudPatch.between(live, chat.copy(revision = 3)))
    }

    @Test
    fun `reading ownership survives serialization and child patches while an owner switch travels whole`() {
        val content = Panel(listOf(TextBlock("reply")), outlined = false, talkVisual = true)
        val live = HudDocument(1, content)
        val legacy = HudDocumentJson.encode(live)
        assertTrue("readingVisual" !in legacy)
        assertEquals(live, HudDocumentJson.decode(legacy))

        val reading = HudDocument(2, content.copy(readingVisual = true))
        assertEquals(reading, HudDocumentJson.decode(HudDocumentJson.encode(reading)))
        assertNull(HudPatch.between(live, reading))
        assertNull(HudPatch.between(reading, live.copy(revision = 3)))
        roundTrip(reading, HudDocument(3, content.copy(children = listOf(TextBlock("next")), readingVisual = true)))
    }

    @Test
    fun `legacy documents omit layout and a view-only patch carries the selected layout`() {
        val chat = HudDocument(1, Panel(listOf(TextBlock("reply")), outlined = false))
        val encoded = HudDocumentJson.encode(chat)
        assertTrue("layout" !in encoded)
        assertEquals(HudLayouts.CLASSIC, HudDocumentJson.decode(encoded).view.layout)
        for (id in listOf(HudLayouts.FOCUS, HudLayouts.DIALOG, HudLayouts.GLANCE, HudLayouts.ROKID_CHAT, "future")) {
            val changed = chat.copy(revision = 2, view = HudView(layout = id))
            val restored = HudDocumentJson.decode(HudDocumentJson.encode(changed))
            assertEquals(changed, restored)
            roundTrip(chat, changed)
        }
        assertEquals(HudLayouts.CLASSIC, HudLayouts.normalize("future"))
    }

    @Test
    fun `Rokid menu survives full documents and patches independently of chat layout`() {
        val content = Panel(listOf(MenuBar(listOf(MenuItem("Chat", "chat")))), outlined = false)
        val classic = HudDocument(1, content, view = HudView(layout = HudLayouts.ROKID_CHAT))
        val legacy = HudDocumentJson.encode(classic)
        assertTrue("menuStyle" !in legacy && "launcher" !in legacy)
        assertEquals(HudMenuStyles.CLASSIC, HudDocumentJson.decode(legacy).view.menuStyle)

        val items = List(HudDocumentLimits.MAX_LAUNCHER_ITEMS) { MenuItem("App $it") }
        val home = classic.copy(
            revision = 2,
            view = classic.view.copy(menuStyle = HudMenuStyles.ROKID),
            root = content.copy(children = listOf(MenuBar(items, launcher = true))),
        )
        val apps = home.copy(revision = 3, root = content.copy(children = listOf(MenuBar(items, items.lastIndex, launcher = true))))
        for (page in listOf(home, apps)) {
            assertIs<HudValidation.Valid>(page.validate())
            assertEquals(page, HudDocumentJson.decode(HudDocumentJson.encode(page)))
        }
        roundTrip(classic, home)
        roundTrip(home, apps)
        roundTrip(apps, classic.copy(revision = 4))
        assertIs<HudValidation.Invalid>(HudDocument(4, MenuBar(items, items.size, launcher = true)).validate())
        assertIs<HudValidation.Invalid>(HudDocument(4, MenuBar(items + items.first(), launcher = true)).validate())
    }

    @Test
    fun `window identity follows local navigation and agrees with patched confirmations`() {
        val chat = doc(1, strip).copy(view = HudView(windowId = 12L))
        val legacy = chat.copy(view = HudView())
        assertEquals("", HudDocumentJson.decode(HudDocumentJson.encode(legacy)).windowKey)
        assertTrue("windowId" !in HudDocumentJson.encode(legacy))
        assertEquals("content:12", chat.windowKey)

        val bar = MenuBar(listOf(MenuItem("Camera"), MenuItem("Tools")), selected = 0)
        val guessed = HudPrediction.toggle(chat, bar)!!
        assertEquals("menu:12", guessed.windowKey)
        val next = HudPrediction.swipe(guessed, 1, bar)!!
        assertEquals(guessed.windowKey, next.windowKey)
        val confirmed = next.copy(revision = 2, input = 2)
        assertEquals(next.windowKey, roundTrip(chat, confirmed).applyTo(chat)!!.windowKey)
        assertEquals(chat.windowKey, HudPrediction.back(confirmed)!!.windowKey)
        val home = doc(3, bar.copy(launcher = true, selected = -1)).copy(view = HudView(windowId = 13L))
        val apps = HudPrediction.swipe(home, 1, null)!!
        assertEquals("home", home.windowKey)
        assertEquals("apps", apps.windowKey)
        assertEquals(apps.windowKey, HudPrediction.swipe(apps, 1, null)!!.windowKey)

        val list = doc(4, ListPanel("Options", listOf(ListRow("One", selected = true), ListRow("Two"))))
            .copy(view = HudView(windowId = 14L))
        assertEquals(list.windowKey, HudPrediction.swipe(list, 1, null)!!.windowKey)
        val sameTitle = list.copy(revision = 5, view = HudView(windowId = 15L))
        assertEquals("list:15", roundTrip(list, sameTitle).applyTo(list)!!.windowKey)
    }

    private val strip = TopStrip(Pulse.READY, "[OK] | MAIN | 12:00")
    private val entries = List(6) { Message("MAIN", "Antwort $it ".repeat(40), MessageKind.OLDER) }

    private fun doc(
        revision: Long,
        vararg nodes: HudNode,
    ) = HudDocument(revision, Panel(outlined = false, children = listOf(*nodes)))

    private fun roundTrip(
        old: HudDocument,
        new: HudDocument,
    ): HudPatch {
        val patch = HudPatchJson.decode(HudPatchJson.encode(HudPatch.between(old, new)!!))
        assertEquals(new, patch.applyTo(old))
        return patch
    }

    @Test
    fun `a streamed reply, a new message and older ones in front travel as their change`() {
        val before = doc(1, strip, *entries.toTypedArray())

        // The reply being written grows: only it travels.
        val grown = doc(2, strip, *entries.dropLast(1).toTypedArray(), entries.last().copy(text = "neu"))
        val streamed = roundTrip(before, grown)
        assertEquals(1, streamed.parts.count { it is HudPatchPart.Put })

        // A new message: the oldest leaves, the others are copied.
        val next = Message("YOU", "Frage", MessageKind.RECENT, own = true)
        val shifted = roundTrip(before, doc(3, strip, *entries.drop(1).toTypedArray(), next))
        assertEquals(listOf(HudPatchPart.Copy(0, 1), HudPatchPart.Copy(2, 5), HudPatchPart.Put(next)), shifted.parts)

        // Older entries in front, the menu below: both are new, the rest is copied.
        val older = Message("MAIN", "Frueher", MessageKind.OLDER)
        val menu = MenuBar(listOf(MenuItem("CAM")), selected = 0)
        roundTrip(before, doc(4, strip, older, *entries.toTypedArray(), menu))

        // Much shorter than the whole document.
        assertTrue(HudPatchJson.encode(shifted).length * 5 < HudDocumentJson.encode(before).length)
    }

    @Test
    fun `a patch needs the document it was made from`() {
        val before = doc(1, strip, entries.first())
        val patch = HudPatch.between(before, doc(2, strip, entries.last()))!!
        assertNull(patch.applyTo(doc(7, strip, entries.first())))
        assertNull(HudPatch(3, 1, listOf(HudPatchPart.Copy(0, 5))).applyTo(before), "copies past the end")
        assertNull(HudPatch.between(before, HudDocument(2, TextBlock("x"))))
        assertIs<HudValidation.Valid>(patch.applyTo(before)!!.validate())
    }
}
