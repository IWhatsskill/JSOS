package com.jsos.phone.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.FakeGateway
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.extension.phone.ExtensionScreen
import com.jsos.phone.JsosCoreApp
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.core.GatewaySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Home controls must reach the production routes, not just invoke standalone design callbacks. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class HomeNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = testClient(scope)
    private val runtime = TestRuntime(client)

    @Before
    fun connect() {
        gateway.sessions =
            listOf(
                FakeGateway.sessionRow(MAIN_SESSION),
                FakeGateway.sessionRow(RESEARCH_SESSION),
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
    }

    @After
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    @Test
    fun hudTileOpensTheExistingSettingsControls() {
        showHome()

        compose.onNodeWithText("HUD Link").performScrollTo().performClick()

        compose.onAllNodesWithText("HUD Link")[0].assertIsDisplayed()
        compose.onNodeWithText("Control room").assertDoesNotExist()
        assertEquals(0, runtime.hud.scans)
        assertEquals(0, runtime.hud.reconnects)
        assertEquals(0, runtime.hud.disconnects)
    }

    @Test
    fun cameraFromTheChatMenuStagesWithoutSending() {
        showHome()

        compose.onNodeWithText("All tools").assertDoesNotExist()
        compose.onNodeWithText("Open chat").performClick()
        compose.onNodeWithContentDescription("Chat tools").performClick()
        compose.onNodeWithText("Photo with the glasses").performClick()

        compose.onNodeWithContentDescription("Session").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, runtime.hud.photos)
            assertEquals(MAIN_SESSION, client.currentSessionKey.value)
        }
        while (true) {
            val request = gateway.requests.tryReceive().getOrNull() ?: break
            assertNotEquals("chat.send", request["method"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun publicHomeShowsOnlyImplementedBuiltInTiles() {
        showHome()

        compose.onAllNodes(hasText("Watch") and hasClickAction()).assertCountEquals(0)
        compose.onAllNodes(hasText("Codex") and hasClickAction()).assertCountEquals(0)
        compose.onNodeWithText("Open chat").performClick()
        compose.onNodeWithContentDescription("Session").assertIsDisplayed()
    }

    @Test
    fun extensionHasOneDrawerEntryAndNoStatusShortcut() {
        showHome(listOf(screen("sample.codex", "Codex", "Extension content")))

        compose.onNodeWithText("Codex").assertDoesNotExist()
        compose.onNodeWithContentDescription("Open sidebar").performClick()
        compose.onAllNodes(hasText("Codex") and hasClickAction()).assertCountEquals(1)
        compose.onNodeWithText("Codex").performClick()
        compose.onNodeWithText("Extension content").assertIsDisplayed()
    }

    @Test
    fun equallyNamedExtensionEntriesKeepTheirOwnRoutes() {
        showHome(
            listOf(
                screen("sample.first", "Example tool", "First extension"),
                screen("sample.second", "Example tool", "Second extension"),
            ),
        )

        compose.onNodeWithContentDescription("Open sidebar").performClick()
        compose.onAllNodesWithText("Example tool")[0].performClick()
        compose.onNodeWithText("First extension").assertIsDisplayed()
        compose.onNodeWithText("Close extension").performClick()
        compose.onNodeWithText("Control room").assertIsDisplayed()

        compose.onNodeWithContentDescription("Open sidebar").performClick()
        compose.onAllNodesWithText("Example tool")[1].performClick()
        compose.onNodeWithText("Second extension").assertIsDisplayed()
        compose.onNodeWithText("First extension").assertDoesNotExist()
    }

    private fun showHome(screens: List<ExtensionScreen> = emptyList()) {
        val appRuntime =
            object : CoreRuntime by runtime {
                override val extensionScreens = screens
            }
        compose.setContent { JsosPhoneTheme { JsosCoreApp(appRuntime) } }
        compose.onNodeWithContentDescription("Session").assertIsDisplayed()
        compose.onNodeWithContentDescription("Chat actions").performClick()
        compose.onNodeWithText("Control room").performClick()
        compose.onNodeWithText("Control room").assertIsDisplayed()
    }

    private fun screen(
        id: String,
        label: String,
        marker: String,
    ): ExtensionScreen {
        val icon =
            ImageVector.Builder(
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
        return ExtensionScreen(id, label, icon.build()) { navigation ->
            Column {
                Text(marker)
                Button(onClick = navigation.close) { Text("Close extension") }
            }
        }
    }

    private companion object {
        const val MAIN_SESSION = "agent:main:main"
        const val RESEARCH_SESSION = "agent:research:main"
    }
}
