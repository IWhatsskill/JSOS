package com.jsos.design.hud.render

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h427dp-hdpi")
class HudAppNoticeGeometryTest {
    @get:Rule val compose = createComposeRule()

    private val chatText = "Der Testchat ist geöffnet."
    private val directions = HudNavigation("In 120 m rechts, danach links", "right", "120 m", "left")
    private val menu = MenuBar(listOf(MenuItem("Sprechen", "mic"), MenuItem("Chat", "chat"), MenuItem("Menü", "more")), 1)
    private val document = HudDocument(1, Panel(listOf(TopStrip(Pulse.READY, "Core"), Message("Agent", chatText)), outlined = false),
        HudView(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID,
            weatherEnabled = true, weather = HudWeather(-3, 73, true)))
    private val doc = mutableStateOf(document)
    private val notice = mutableStateOf<String?>(null)
    private val chatSize = mutableStateOf(ChatPanelSize.STANDARD)
    private val heightMode = mutableStateOf(ChatHeightMode.CHAT)
    private val override = mutableStateOf(false)
    private val preview = "Der Testentwurf ist bereit."

    private fun render() {
        val clock = Clock.fixed(Instant.parse("2026-01-02T10:08:00Z"), ZoneOffset.UTC)
        compose.setContent {
            CompositionLocalProvider(LocalRokidClock provides clock) {
                val text = notice.value
                HudDocumentScreen(doc.value, battery = 100, batteryMark = HudBatteryMark.FULL_PLUGGED,
                    chatPanelSize = chatSize.value, chatHeightMode = heightMode.value,
                    appNotice = if (text == null) null else { { HudAppNoticeCard("Laborpost", "Neue Nachricht", text) } },
                    contentOverride = if (override.value) { { Box(Modifier.fillMaxSize().testTag("face")) } } else null)
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    private fun textBounds(text: String) = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    private fun image(tag: String) = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()

    private fun assertHeader(frame: Rect) {
        compose.onAllNodesWithTag("hud-app-notice").assertCountEquals(1)
        compose.onAllNodesWithTag("hud-navigation").assertCountEquals(1)
        val card = bounds("hud-app-notice")
        val nav = bounds("hud-navigation")
        assertTrue("Header enters ghost band: $card, $nav", minOf(card.top, nav.top) >= 123f)
        assertTrue("Header elements collide: $card, $nav", nav.left - card.right >= 11f)
        assertTrue("Header above chat needs 12px: $card, $frame", frame.top - maxOf(card.bottom, nav.bottom) >= 11f)
        assertEquals(frame.left, card.left, 1f)
        assertEquals(frame.right, nav.right, 1f)
        assertEquals(card.center.y, nav.center.y, 1f)
        val primary = bounds("hud-arrow-right")
        val distance = textBounds("120 m")
        val next = bounds("hud-arrow-left")
        assertTrue(primary.width >= 35f && primary.right <= distance.left)
        assertTrue(next.top >= distance.bottom && next.height >= 15f && next.height < primary.height / 2)
        assertEquals(distance.right, next.right, 1f)
        assertTrue(textBounds("Laborpost").right <= textBounds("Neue Nachricht").left)
    }

    /** Count the actual green rows, including the translucent antialiasing visible through the optics. */
    private fun brightRows(bitmap: Bitmap, rect: Rect): IntRange {
        val x0 = rect.left.roundToInt().coerceIn(0, bitmap.width - 1)
        val x1 = rect.right.roundToInt().coerceIn(x0 + 1, bitmap.width)
        val rows = (rect.top.roundToInt() until rect.bottom.roundToInt()).filter { y ->
            (x0 until x1).any { x -> Color.green(bitmap.getPixel(x, y)) > 26 }
        }
        assertTrue("No ink in $rect", rows.isNotEmpty())
        return rows.first()..rows.last()
    }

    private fun saveScreenshot(name: String) {
        val dir = System.getenv("JSOS_HUD_PREVIEW_DIR") ?: return
        File(dir, name).outputStream().use { out ->
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun routeNoticeAndOpenMenuKeepTheirOwnSpaceInEveryPosition() {
        render()
        for (area in ViewPosition.entries) {
            for (menuOpen in listOf(false, true)) {
                val root = document.root as Panel
                val parts = if (menuOpen) root.children + menu else root.children
                val layout = document.copy(root = root.copy(children = parts), view = document.view.copy(position = area))
                compose.runOnIdle { doc.value = layout; notice.value = null }
                val anchors = listOf("rokid-chat-frame", "rokid-chat-badge", "hud-clock", "hud-weather", "hud-battery-icon",
                    if (menuOpen) "rokid-icons" else "rokid-chat-control-slot")
                val base = anchors.associateWith(::bounds)
                val transcript = textBounds(chatText)
                val frame = base.getValue("rokid-chat-frame")
                if (area == ViewPosition.FULL) assertTrue("FULL moved away from its upper reading position: $frame", frame.top <= 192f)
                val face = base.getValue("rokid-chat-badge")
                val controls = base.getValue(anchors.last())
                assertEquals(frame.left, controls.left, 1f)
                assertEquals(frame.right, controls.right, 1f)
                assertEquals(frame.center.x, face.center.x, 1f)
                // The normal chat retains the original slot, starting 3 px above its former visible text.
                val minimumGap = if (menuOpen) 1f else 8f
                assertTrue("Footer touches chat face in $area: $controls $face", controls.top - face.bottom >= minimumGap)
                val footer = bounds("rokid-card-footer")
                assertEquals(frame.left, footer.left, 1f)
                assertEquals(frame.right, footer.right, 1f)
                assertEquals(frame.left, base.getValue("hud-clock").left, 1f)
                val battery = base.getValue("hud-battery-icon")
                assertEquals(frame.right, bounds("hud-battery-level").right, 1f)
                assertEquals(2f, textBounds("100").left - battery.right, 1f)
                if (menuOpen) {
                    assertEquals(frame.center.x, textBounds("Chat").center.x, 1f)
                    assertTrue(bounds("rokid-selected").bottom < footer.top)
                } else {
                    compose.onNodeWithTag("rokid-gesture-hints").assertDoesNotExist()
                    assertEquals(47f, controls.height, 0f)
                }
                fun assertStable() {
                    assertEquals(base, anchors.associateWith(::bounds))
                    assertEquals(transcript, textBounds(chatText))
                }
                compose.runOnIdle { doc.value = layout.copy(view = layout.view.copy(navigation = directions)) }
                assertStable()
                val navBefore = image("hud-navigation")
                if (area == ViewPosition.MID && menuOpen) saveScreenshot("hud-aligned-base.png")
                for (text in listOf("", preview)) {
                    compose.runOnIdle { notice.value = text }
                    assertHeader(frame)
                    assertStable()
                    assertTrue(navBefore.sameAs(image("hud-navigation")))
                    if (text.isEmpty()) compose.onNodeWithText(preview).assertDoesNotExist()
                    else {
                        val summary = textBounds(preview)
                        assertTrue(summary.top >= textBounds("Neue Nachricht").bottom - 1f)
                        assertTrue(summary.bottom <= bounds("hud-app-notice").bottom)
                        if (area == ViewPosition.MID) {
                            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
                            val headerEnd = maxOf(brightRows(bitmap, bounds("hud-app-notice")).last, brightRows(bitmap, bounds("hud-navigation")).last)
                            val gapBefore = brightRows(bitmap, frame).first - headerEnd - 1
                            assertTrue("Visible header must clear the chat: $gapBefore", gapBefore >= 12)
                            if (menuOpen) {
                                val gapAfter = brightRows(bitmap, controls).first - brightRows(bitmap, face).last - 1
                                assertTrue("Lit gaps differ before/after chat: $gapBefore/$gapAfter",
                                    gapAfter > 0 && abs(gapBefore - (gapAfter + 10)) <= 5)
                            }
                            saveScreenshot(if (menuOpen) "hud-aligned.png" else "hud-aligned-chat.png")
                        }
                    }
                }
                compose.runOnIdle { doc.value = layout }
                compose.onNodeWithTag("hud-navigation").assertDoesNotExist()
                assertStable()
                compose.runOnIdle { notice.value = null }
                compose.onNodeWithTag("hud-app-notice").assertDoesNotExist()
                assertStable()
            }
        }
    }

    @Test
    fun longChatHeaderCoexistsWithNavigationAndYieldsToNotifications() {
        render()
        val agent = "Agent for Project Delivery and Repeated System Checks"
        val model = "Organization/provider-with-a-long-model-identifier-and-a-version-suffix"
        for (area in ViewPosition.entries) {
            val before = document.copy(view = document.view.copy(position = area, navigation = directions))
            compose.runOnIdle { doc.value = before; notice.value = null }
            val anchors = listOf("hud-navigation", "rokid-chat-frame", "rokid-chat-badge", "hud-clock", "hud-battery-icon")
            val original = anchors.associateWith(::bounds)
            compose.onNodeWithTag("hud-chat-header").assertDoesNotExist()
            val active = before.copy(view = before.view.copy(chatHeader = HudChatHeader(agent, model, "XHIGH")))
            compose.runOnIdle { doc.value = active }
            val header = bounds("hud-chat-header")
            assertEquals(original.getValue("rokid-chat-frame").left, header.left, 1f)
            assertTrue("$area: header must fit the fixed top-left cell",
                header.height <= 40f && header.right < original.getValue("hud-navigation").left &&
                    header.bottom < original.getValue("rokid-chat-frame").top)
            val agentText = textBounds(agent)
            val modelText = textBounds(model)
            val thinking = textBounds("xhigh")
            val effort = bounds("hud-chat-effort")
            assertTrue(agentText.height > modelText.height && agentText.bottom <= effort.top)
            assertTrue(modelText.right < effort.left && thinking.right < effort.right && effort.right <= header.right)
            assertTrue("The effort value must retain its visible width", thinking.width >= 24f)
            val marker = image("hud-chat-effort")
            assertTrue("Effort has a bright thin outline", Color.green(marker.getPixel(marker.width / 2, 0)) >= 165)
            assertEquals("Effort has an unlit interior around the label", 0, Color.green(marker.getPixel(2, marker.height / 2)))
            compose.onNodeWithText("THINK XHIGH").assertDoesNotExist()
            assertEquals(original, anchors.associateWith(::bounds))

            compose.runOnIdle { notice.value = preview }
            compose.onNodeWithTag("hud-chat-header").assertDoesNotExist()
            compose.onNodeWithText("xhigh").assertDoesNotExist()
            bounds("hud-app-notice")
            assertEquals(original, anchors.associateWith(::bounds))

            compose.runOnIdle { notice.value = null }
            assertEquals(header, bounds("hud-chat-header"))
            compose.runOnIdle {
                doc.value = before.copy(view = before.view.copy(chatHeader = HudChatHeader(thinking = "off")))
            }
            textBounds("off")
            compose.onNodeWithText(agent).assertDoesNotExist()
            compose.onNodeWithText(model).assertDoesNotExist()
            assertEquals(original, anchors.associateWith(::bounds))
        }
    }

    @Test
    fun fineChatOutlineKeepsOnePixelEdgesAndAnAttachedCompanion() {
        render()
        for (area in ViewPosition.entries) {
            for (preset in ChatPanelSize.entries) {
                val view = document.view.copy(position = area, size = ViewSize.COMPACT,
                    navigation = directions, chatHeightControl = true)
                compose.runOnIdle {
                    doc.value = document.copy(view = view)
                    notice.value = preview
                    chatSize.value = preset
                }
                val frame = bounds("rokid-chat-frame")
                val badge = bounds("rokid-chat-badge")
                val navigation = bounds("hud-navigation")
                val notification = bounds("hud-app-notice")
                val bitmap = image("rokid-chat-frame")
                val middleX = bitmap.width / 2
                val middleY = bitmap.height / 2
                assertTrue("$area/$preset top outline", Color.green(bitmap.getPixel(middleX, 0)) >= 170)
                assertTrue("$area/$preset left outline", Color.green(bitmap.getPixel(0, middleY)) >= 170)
                assertEquals("Frame should have an unlit rounded corner", 0, Color.green(bitmap.getPixel(0, 0)))
                assertEquals("Top edge is one pixel wide", 0, Color.green(bitmap.getPixel(middleX, 1)))
                assertEquals("Side edge is one pixel wide", 0, Color.green(bitmap.getPixel(1, middleY)))
                assertEquals(frame.center.x, badge.center.x, 1f)
                assertTrue("$area/$preset face stays on the lower frame edge", frame.bottom in badge.top..badge.bottom)

                // Navigation and notice are centered in the fixed 40-pixel header.
                val headerBottom = navigation.center.y + 20f
                val freeAboveFrame = frame.top - headerBottom
                assertTrue("$area/$preset must keep the header outside the chat", freeAboveFrame >= 0f)
                if (System.getenv("JSOS_HUD_PRINT_MENU_GEOMETRY") == "1") {
                    val visibleGap = frame.top - maxOf(navigation.bottom, notification.bottom)
                    val middleWidth = navigation.left - notification.right
                    println("chat-headroom $area/$preset: headerBottom=$headerBottom frameTop=${frame.top} " +
                        "free=$freeAboveFrame visibleGap=$visibleGap middleWidth=$middleWidth")
                }

                compose.runOnIdle { doc.value = document.copy(view = view.copy(navigation = null)); notice.value = null }
                assertEquals(frame, bounds("rokid-chat-frame"))
                assertEquals(badge, bounds("rokid-chat-badge"))
            }
        }
    }

    @Test
    fun repositionsEveryChatHeightWithoutMovingNavigationOrControls() {
        render()
        val fullSizes = mutableMapOf<ChatPanelSize, Float>()
        val tops = mutableMapOf<Pair<ViewPosition, ChatPanelSize>, Float>()
        for (area in ViewPosition.entries) {
            compose.runOnIdle {
                doc.value = document.copy(view = document.view.copy(position = area, size = ViewSize.COMPACT,
                    navigation = directions, chatHeightControl = true))
                notice.value = preview
                chatSize.value = ChatPanelSize.STANDARD
                heightMode.value = ChatHeightMode.CHAT
            }
            val standard = bounds("rokid-chat-frame")
            val anchors = listOf("hud-navigation", "hud-app-notice", "hud-clock", "hud-battery-icon", "rokid-chat-control-slot")
            val before = anchors.associateWith(::bounds)
            val restingFace = bounds("rokid-chat-badge")
            compose.onNodeWithTag("rokid-gesture-hints").assertDoesNotExist()
            compose.onNodeWithText("Weiter: Chathöhe").assertDoesNotExist()
            compose.runOnIdle { heightMode.value = ChatHeightMode.FOCUSED }
            compose.onNodeWithText("Scroll").assertIsDisplayed()
            compose.onNodeWithText("Chat height").assertIsDisplayed()
            compose.onNodeWithText("Tap to adjust").assertIsDisplayed()
            compose.onNodeWithText("Next: Apps").assertIsDisplayed()
            assertEquals(standard, bounds("rokid-chat-frame"))
            assertEquals(restingFace, bounds("rokid-chat-badge"))
            assertEquals(before, anchors.associateWith(::bounds))
            compose.runOnIdle { heightMode.value = ChatHeightMode.EDITING }
            val heights = ChatPanelSize.entries.map { preset ->
                compose.runOnIdle { chatSize.value = preset }
                val frame = bounds("rokid-chat-frame")
                val face = bounds("rokid-chat-badge")
                val hints = bounds("rokid-gesture-hints")
                assertHeader(frame)
                assertEquals(before, anchors.associateWith(::bounds))
                assertEquals(frame.center.x, face.center.x, 1f)
                assertTrue("Face enters edit controls: $face, $hints", face.bottom < hints.top)
                assertTrue(hints.bottom < bounds("hud-clock").top)
                val name = when (preset) {
                    ChatPanelSize.SMALL -> "Small"
                    ChatPanelSize.STANDARD -> "Standard"
                    ChatPanelSize.LARGE -> "Large"
                }
                compose.onNodeWithText("Chat height · $name").assertIsDisplayed()
                compose.onNodeWithText("Tap to save").assertIsDisplayed()
                if (area == ViewPosition.FULL) fullSizes[preset] = frame.height
                assertEquals("$area/$preset preserves the full frame height",
                    fullSizes.getValue(preset), frame.height, 0f)
                tops[area to preset] = frame.top
                saveScreenshot("chat-height-${area.name}-${preset.name}.png")
                frame.height
            }
            assertTrue("$area: $heights", heights[1] - heights[0] >= 12f)
            assertTrue("$area: $heights", heights[2] - heights[1] >= 10f)
            assertEquals(standard.height, heights[1], 0f)
            if (area == ViewPosition.FULL) {
                // Both sizes are bounded by the raised status row. LARGE recovers six pixels
                // from the footer reserve and six from the lower gap.
                assertTrue("FULL large must gain at least 12 px with the raised status row: $heights",
                    heights.last() - standard.height >= 12f)
            }
            compose.runOnIdle { heightMode.value = ChatHeightMode.CHAT }
            compose.onNodeWithTag("rokid-gesture-hints").assertDoesNotExist()
            assertEquals(heights.last(), bounds("rokid-chat-frame").height, 0f)
            assertEquals(before, anchors.associateWith(::bounds))
        }

        for (preset in ChatPanelSize.entries) {
            val upper = tops.getValue(ViewPosition.FULL to preset)
            val middle = tops.getValue(ViewPosition.MID to preset)
            val lower = tops.getValue(ViewPosition.BOTTOM to preset)
            assertTrue("$preset stays within the available range: $upper/$middle/$lower", upper <= middle && middle <= lower)
            assertEquals("$preset MID is centered between its limits", (upper + lower) / 2f, middle, 1f)
            if (preset == ChatPanelSize.SMALL) assertTrue("Small can use its available travel", upper < middle && middle < lower)
        }

        // Old Core documents and other surfaces have no resize affordance or saved-size override.
        compose.runOnIdle { doc.value = document; heightMode.value = ChatHeightMode.EDITING }
        compose.onNodeWithText("Tap to save").assertDoesNotExist()
        compose.onNodeWithText("Weiter: Chathöhe").assertDoesNotExist()
    }

    @Test
    fun longDistanceKeepsBothDirectionArrowsAndLongTitleInsideTheirHeaderCells() {
        render()
        compose.runOnIdle {
            doc.value = document.copy(view = document.view.copy(position = ViewPosition.MID,
                navigation = directions.copy(distance = "12345678901234567 km")))
            notice.value = "Ein deutlich längerer Beispieltext, der innerhalb der Meldung enden muss."
        }
        val left = bounds("hud-app-notice")
        val nav = bounds("hud-navigation")
        val next = bounds("hud-arrow-left")
        assertTrue(nav.left - left.right >= 11f)
        assertTrue(bounds("hud-arrow-right").width >= 35f)
        assertTrue("Second turn was squeezed away: $next", next.width >= 16f && next.right <= nav.right)
        assertTrue(textBounds(notice.value!!).right <= left.right)
    }

    @Test
    fun changesOfManeuverOrMissingDistanceNeverLeaveThePreviousCueOnScreen() {
        render()
        fun show(step: HudNavigation?) = compose.runOnIdle {
            doc.value = document.copy(view = document.view.copy(position = ViewPosition.MID, navigation = step))
        }

        show(directions)
        val chat = bounds("rokid-chat-frame")
        val next = bounds("hud-arrow-left")
        assertTrue(textBounds("120 m").bottom <= next.top)

        show(HudNavigation("In 80 m geradeaus", "straight", "80 m"))
        assertTrue(bounds("hud-arrow-straight").right <= textBounds("80 m").left)
        compose.onNodeWithTag("hud-arrow-left").assertDoesNotExist()
        compose.onNodeWithTag("hud-arrow-right").assertDoesNotExist()
        compose.onNodeWithText("Then").assertDoesNotExist()
        assertEquals(chat, bounds("rokid-chat-frame"))

        show(HudNavigation("Links abbiegen", "left"))
        assertTrue(bounds("hud-arrow-left").right <= textBounds("Links abbiegen").left)
        compose.onNodeWithText("80 m").assertDoesNotExist()

        show(HudNavigation("Im Kreisverkehr die zweite Ausfahrt nehmen", "unknown"))
        compose.onNodeWithText("Im Kreisverkehr die zweite Ausfahrt nehmen").assertIsDisplayed()
        compose.onNodeWithTag("hud-arrow-left").assertDoesNotExist()
        compose.onNodeWithText("Then").assertDoesNotExist()

        show(null)
        compose.onNodeWithTag("hud-navigation").assertDoesNotExist()
        assertEquals(chat, bounds("rokid-chat-frame"))
    }

    @Test
    fun mainStreetAndNextArrowStaySeparateWithoutDistance() {
        render()
        val words = "Rechts in die Teststraße, danach links abbiegen"
        val step = HudNavigation(words, "right", nextManeuver = "left", primaryInstruction = "Rechts in die Teststraße")
        for (clause in listOf(step.primaryInstruction, null, "")) {
            compose.runOnIdle {
                doc.value = document.copy(view = document.view.copy(navigation = step.copy(primaryInstruction = clause)))
            }
            val main = textBounds(clause.orEmpty().ifBlank { "Rechts" })
            assertTrue(main.bottom <= bounds("hud-arrow-left").top)
            compose.onNodeWithText("Then").assertIsDisplayed()
            compose.onNodeWithText(words).assertDoesNotExist()
            compose.onNodeWithContentDescription(words).assertIsDisplayed()
        }
    }

    @Test
    fun classicChatLauncherAndListsKeepOneHeaderAndProtectedSurfacesStayClear() {
        render()
        val regular = document.view.copy(position = ViewPosition.MID, layout = HudLayouts.CLASSIC, navigation = directions)
        val list = ListPanel("Werkzeuge", listOf(ListRow("Einstellungen", selected = true)))
        for ((content, marker) in listOf(
            document.root to chatText,
            Panel(listOf(menu.copy(launcher = true)), outlined = false) to "Chat",
            Panel(listOf(list), outlined = false) to "Einstellungen",
        )) {
            compose.runOnIdle { doc.value = document.copy(root = content, view = regular); notice.value = null }
            val before = textBounds(marker)
            compose.runOnIdle { notice.value = preview }
            assertEquals(before, textBounds(marker))
            compose.onAllNodesWithTag("hud-navigation").assertCountEquals(1)
            assertTrue(before.top >= bounds("hud-app-notice").bottom)
            assertTrue(!bounds("hud-navigation").overlaps(bounds("hud-app-notice")))
        }
        compose.runOnIdle { doc.value = document.copy(root = Panel(listOf(list.copy(alert = true)), outlined = false), view = regular) }
        compose.onNodeWithTag("hud-app-notice").assertDoesNotExist()
        compose.onNodeWithTag("hud-navigation").assertDoesNotExist()
        compose.runOnIdle { doc.value = document; override.value = true }
        compose.onNodeWithTag("face").assertIsDisplayed()
        compose.onNodeWithTag("hud-app-notice").assertDoesNotExist()
    }
}
