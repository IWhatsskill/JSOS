package com.jsos.phone.ui

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.FakeGateway
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.phone.JsosCoreApp
import com.jsos.phone.core.GatewaySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Deck session controls and the Chat sheet use the same gateway-backed route. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class HomeSessionPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = testClient(scope)
    private val runtime = TestRuntime(client)

    @Before
    fun startCore() {
        gateway.sessions =
            listOf(
                FakeGateway.sessionRow(MAIN_SESSION),
                FakeGateway.sessionRow(RESEARCH_SESSION, displayName = "Research"),
            )
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        // The socket runs on a real dispatcher. Prime its roster before starting the Compose clock.
        runBlocking(Dispatchers.IO) {
            withTimeout(10_000) {
                client.connectionState.first { it is ConnectionState.Connected }
                assertEquals(MAIN_SESSION, client.currentSessionKey.value)
                assertEquals(setOf(MAIN_SESSION, RESEARCH_SESSION), client.refreshSessions().map { it.key }.toSet())
            }
        }
        compose.setContent { JsosPhoneTheme { JsosCoreApp(runtime) } }
        compose.onNodeWithContentDescription("Session").assertIsDisplayed()
        compose.onNodeWithContentDescription("Chat actions").performClick()
        compose.onNodeWithText("Control room").performClick()
        compose.onNodeWithText("Control room").assertIsDisplayed()
    }

    @After
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    @Test
    fun deckSessionChipSwitchesTheRealSessionAndStaysOnHome() {
        openHomeSessions()
        compose
            .onNodeWithText("Research")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.waitUntil(5_000) { client.currentSessionKey.value == RESEARCH_SESSION }

        compose.onNode(hasText("Research") and hasText("Open chat")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Control room").performScrollTo().assertIsDisplayed()
        assertEquals(RESEARCH_SESSION, client.currentSessionKey.value)
    }

    @Test
    fun selectingTheCurrentSessionKeepsTheDeckAndItsChatTarget() {
        openHomeSessions()
        compose.onNode(hasText("Main") and hasClickAction() and !hasText("Open chat")).performScrollTo().performClick()

        compose.onNode(hasText("Main") and hasText("Open chat")).performScrollTo().assertIsDisplayed()
        assertEquals(MAIN_SESSION, client.currentSessionKey.value)
    }

    @Test
    fun chatPickerKeepsHideShowAndTheSessionRouteWithinItsAgent() {
        compose.onNodeWithText("Open chat").performClick()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithText("Choose Session").assertIsDisplayed()
        compose.onNodeWithContentDescription("Hide Research").performClick()
        compose.onNodeWithText("Show hidden items").assertIsDisplayed()
        compose.onNodeWithText("Research").assertDoesNotExist()
        assertEquals(MAIN_SESSION, client.currentSessionKey.value)

        compose.onNodeWithText("Show hidden items").performClick()
        compose.onNodeWithText("Hide hidden items").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show Research").performClick()
        compose.onNodeWithContentDescription("Hide Research").assertIsDisplayed()
        compose.onNodeWithText("Research").performClick()

        compose.waitUntil(5_000) { client.currentSessionKey.value == RESEARCH_SESSION }
        compose.onNodeWithText("Choose Session").assertDoesNotExist()
        compose.onNode(hasContentDescription("Session") and hasText("Research")).assertIsDisplayed()
    }

    private fun openHomeSessions() {
        compose.onNodeWithText("Controls & status").performScrollTo().performClick()
        // The chips scroll horizontally inside the vertically scrolling Deck.
        // Bring the entire strip into the viewport before tapping an individual chip.
        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> scroll(0f, 20_000f) }
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Research").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val MAIN_SESSION = "agent:main:main"
        const val RESEARCH_SESSION = "agent:main:research"
    }
}
