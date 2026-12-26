package com.jsos.phone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.ProvideUiLanguage
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.screens.SessionChoice
import com.jsos.phone.data.SidebarLayout
import com.jsos.phone.data.SidebarSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-mdpi")
class SidebarOrganizerTest {
    @get:Rule val compose = createComposeRule()
    private val current = mutableStateOf(SidebarLayout())
    private var navigations = 0
    private var dragCount = 0
    private var held = false

    private fun start(
        edit: Boolean = true,
        count: Int = 3,
    ) {
        val sessions = listOf("Alpha", "Beta", "Gamma") + (4..count).map { "Chat $it" }
        compose.setContent {
            ProvideUiLanguage("de") {
                JsosPhoneTheme {
                    Box(Modifier.fillMaxSize()) {
                        SidebarOrganizer(
                            current.value,
                            sessions.map { SessionChoice(it, it) },
                            "",
                            edit,
                            true,
                            pages =
                                listOf(
                                    SidebarLink("deck", "Deck", JsosIcons.List),
                                    SidebarLink("voice", "Voice", JsosIcons.Voice),
                                ),
                            tools =
                                listOf(
                                    SidebarLink("first", "Fotos", JsosIcons.Camera),
                                    SidebarLink("second", "Diktat", JsosIcons.Mic),
                                ),
                            hudStatus = "HUD offline",
                            update = { current.value = it(current.value) },
                            onDrag = {
                                held =
                                    it
                                ; if (it) dragCount++
                            },
                            openSession = { navigations++ },
                            openPage = { navigations++ },
                            openTool = { navigations++ },
                            header = {},
                        )
                    }
                }
            }
        }
    }

    private fun drag(
        from: String,
        to: String,
        deltaY: Float = 0f,
    ) {
        val list = compose.onNodeWithTag("core-drawer-list")
        if (!compose.onNodeWithText(from).isDisplayed()) list.performScrollToNode(hasText(from))
        if (!compose.onNodeWithText(to).isDisplayed()) list.performScrollToNode(hasText(to))
        val root = list.fetchSemanticsNode().boundsInRoot
        val source = compose.onNodeWithText(from).fetchSemanticsNode().boundsInRoot
        val dest = compose.onNodeWithText(to).fetchSemanticsNode().boundsInRoot
        val start = Offset(source.left - root.left + 5, source.center.y - root.top)
        val end = Offset(dest.left - root.left + 5, dest.center.y - root.top + deltaY)
        list.performTouchInput {
            down(start)
            advanceEventTime(750)
            moveTo((start + end) / 2f, delayMillis = 30)
            moveTo(end, delayMillis = 30)
            up()
        }
        compose.waitForIdle()
        assertTrue("Long press never acquired the drag from $from to $to", dragCount > 0)
    }

    @Test fun droppingOnAChatNamesTheGroupAndCancelMakesNoChanges() {
        start(edit = false)
        drag("Alpha", "Beta")
        compose.onNodeWithText("Neue Gruppe").assertIsDisplayed()
        compose.onNodeWithText("Abbrechen").performClick()
        compose.runOnIdle {
            assertTrue(current.value.groups.isEmpty())
            assertEquals(0, navigations)
        }
        drag("Alpha", "Beta")
        compose.onNode(hasSetTextAction()).performTextInput("Werkstatt")
        compose.onNodeWithText("Speichern").performClick()
        compose.runOnIdle {
            assertEquals(
                "Werkstatt",
                current.value.groups
                    .single()
                    .name,
            )
            assertEquals(
                setOf("Alpha", "Beta"),
                current.value.groups
                    .single()
                    .sessionKeys
                    .toSet(),
            )
            assertEquals(0, navigations)
        }
        drag("Gamma", "Werkstatt")
        compose.runOnIdle {
            assertTrue(
                "Gamma" in
                    current.value.groups
                        .single()
                        .sessionKeys,
            )
        }
        drag("Alpha", "Zuletzt")
        compose.runOnIdle {
            assertFalse(
                "Alpha" in
                    current.value.groups
                        .single()
                        .sessionKeys,
            )
        }
        compose.onNodeWithText("Alpha").performClick()
        compose.runOnIdle { assertEquals(1, navigations) }
    }

    @Test fun changedMembershipDuringTheHoldCancelsTheOldDrop() {
        start()
        val list = compose.onNodeWithTag("core-drawer-list")
        val box = list.fetchSemanticsNode().boundsInRoot
        val source =
            compose
                .onNodeWithText("Alpha")
                .fetchSemanticsNode()
                .boundsInRoot.center - box.topLeft
        val target =
            compose
                .onNodeWithText("Beta")
                .fetchSemanticsNode()
                .boundsInRoot.center - box.topLeft
        compose.mainClock.autoAdvance = false
        list.performTouchInput { down(source) }
        compose.mainClock.advanceTimeBy(800)
        list.performTouchInput { moveTo(target, 30) }
        compose.mainClock.advanceTimeBy(32)
        assertTrue("The held pointer must be owned", held)
        compose.runOnUiThread { current.value = current.value.createGroupFrom("Gamma", "Beta", "Neuer Stand") }
        compose.mainClock.advanceTimeBy(32)
        list.performTouchInput {
            moveBy(Offset(0f, 1f))
            up()
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Neue Gruppe").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("Neuer Stand"), current.value.groups.map { it.name }) }
    }

    @Test fun heldChatCanReachAnotherChatBeyondTheOriginalViewport() {
        start(count = 40)
        val list = compose.onNodeWithTag("core-drawer-list")
        val box = list.fetchSemanticsNode().boundsInRoot
        val source =
            compose
                .onNodeWithText("Alpha")
                .fetchSemanticsNode()
                .boundsInRoot.center - box.topLeft
        compose.mainClock.autoAdvance = false
        list.performTouchInput { down(source) }
        compose.mainClock.advanceTimeBy(800)
        list.performTouchInput { moveTo(Offset(source.x, box.height - 6f), 30) }
        compose.mainClock.advanceTimeBy(1_500)
        assertTrue("The list lost the held pointer while scrolling; starts=$dragCount", held)
        // Return from the edge and let layout settle before choosing the precise target row.
        list.performTouchInput { moveTo(Offset(source.x, box.height / 2f), 1) }
        compose.mainClock.advanceTimeBy(64)
        val farther =
            compose
                .onAllNodes(hasText("Chat ", substring = true))
                .fetchSemanticsNodes()
                .first { node ->
                    val y = node.boundsInRoot.center.y - box.top
                    val label =
                        node.config
                            .getOrNull(
                                androidx.compose.ui.semantics.SemanticsProperties.Text,
                            )?.firstOrNull()
                            ?.text
                    (label?.removePrefix("Chat ")?.toIntOrNull() ?: 0) >= 15 && y in 65f..(box.height - 65f)
                }
        val spot = farther.boundsInRoot.center - box.topLeft
        list.performTouchInput { moveTo(spot, 30) }
        compose.mainClock.advanceTimeBy(32)
        assertTrue("Pointer lost after moving to $spot", held)
        val targets =
            compose
                .onAllNodes(
                    SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.StateDescription),
                    useUnmergedTree = true,
                ).fetchSemanticsNodes()
        assertTrue(
            "No group target at $spot: ${targets.map {
                it.config.getOrNull(
                    androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                ) to it.boundsInRoot
            }}",
            targets.any {
                it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription) ==
                    "Zusammen gruppieren"
            },
        )
        list.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Neue Gruppe").assertIsDisplayed()
    }

    @Test fun marginsReorderChatsWithoutOpeningNamingAndSectionsCanBePinnedAndMoved() {
        start()
        drag("Alpha", "Beta", 15f)
        compose.runOnIdle { assertEquals(listOf("Beta", "Alpha", "Gamma"), current.value.ungroupedOrder) }
        compose.onNodeWithText("Neue Gruppe").assertDoesNotExist()
        drag("Zuletzt", "Erweiterungen", -16f)
        compose.runOnIdle {
            assertTrue(
                current.value.sectionOrder.indexOf(SidebarSections.RECENT) <
                    current.value.sectionOrder.indexOf(SidebarSections.TOOLS),
            )
        }
        drag("Voice", "Deck", -14f)
        compose.runOnIdle { assertEquals(listOf("voice", "deck"), current.value.pageOrder) }
        drag("Diktat", "Fotos", -14f)
        compose.runOnIdle { assertEquals(listOf("second", "first"), current.value.toolOrder) }
        compose.onNodeWithTag("core-drawer-list").performScrollToNode(hasText("Navigation"))
        compose.onNodeWithContentDescription("Navigation ordnen").performClick()
        compose.onNodeWithText("Anheften").performClick()
        compose.runOnIdle { assertTrue(SidebarSections.PAGES in current.value.pinnedSections) }
        compose.onNodeWithTag("core-drawer-list").performScrollToNode(hasText("Navigation"))
        compose.onNodeWithContentDescription("Navigation ordnen").performClick()
        compose.onNodeWithText("Anheften lösen").performClick()
        compose.runOnIdle { assertFalse(SidebarSections.PAGES in current.value.pinnedSections) }
    }
}
