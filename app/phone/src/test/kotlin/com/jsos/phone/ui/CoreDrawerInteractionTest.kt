package com.jsos.phone.ui

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.openclaw.FakeGateway
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.phone.JsosCoreApp
import com.jsos.phone.core.GatewaySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercises the production drawer through horizontal touch input rather than its menu button. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class CoreDrawerInteractionTest {
    @get:Rule
    val compose = createComposeRule()

    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = testClient(scope)

    @After
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    @Test
    fun allHudLayoutsCanBeSelectedThroughAppearanceWhileTheGlassesAreOffline() {
        val runtime = TestRuntime(client)
        compose.setContent { JsosPhoneTheme { JsosCoreApp(runtime) } }
        compose.onNodeWithContentDescription("Open sidebar").performClick()
        compose.onNodeWithTag("drawer-settings").performClick()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Current layout").assertIsDisplayed()

        val sheetOption = hasAnyAncestor(hasScrollToIndexAction())
        val layouts =
            listOf(
                "focus" to "Focus",
                "dialog" to "Conversation",
                "glance" to "Open view",
                "rokid_chat" to "Rokid Chat",
                "classic" to "Current layout",
            )
        for ((id, label) in layouts) {
            compose.onNodeWithText("HUD layout").performScrollTo().performClick()
            compose.onNode(sheetOption and hasText(label)).performClick()
            compose.onNodeWithText(label).assertIsDisplayed()
            assertEquals(id, runtime.hud.hudLayout.value)
            compose.onNodeWithText("Absolutely").assertIsDisplayed()
        }
        compose.onNodeWithText("Color theme").performClick()
        compose.onNode(sheetOption and hasText("Polarlicht")).performClick()
        compose.onNodeWithText("Polarlicht").assertIsDisplayed()
        compose.onNodeWithText("Current layout").assertIsDisplayed()
        assertEquals("classic", runtime.hud.hudLayout.value)
    }

    @Test
    fun menuStyleCanSwitchInBothDirectionsIndependentlyOfRokidChatOffline() {
        val runtime = TestRuntime(client)
        runtime.hud.setHudLayout("rokid_chat")
        compose.setContent { JsosPhoneTheme { JsosCoreApp(runtime) } }
        compose.onNodeWithContentDescription("Open sidebar").performClick()
        compose.onNodeWithTag("drawer-settings").performClick()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        val isOption = hasAnyAncestor(hasScrollToIndexAction())
        for ((id, label) in listOf("rokid" to "Rokid", "jarvis" to "Arc", "classic" to "Classic")) {
            compose.onNodeWithText("Menu style").performScrollTo().performClick()
            compose.onNode(isOption and hasText(label)).performClick()
            compose.onNodeWithText(label).assertIsDisplayed()
            assertEquals(id, runtime.hud.hudMenuStyle.value)
            assertEquals("rokid_chat", runtime.hud.hudLayout.value)
        }
    }

    @Test
    fun horizontalSwipesOpenAndCloseDrawerAndChatModelPickerUsesTheRealRoute() {
        val runtime = TestRuntime(client)
        runtime.saveSettings(GatewaySettings.forGateway(gateway))
        runtime.connect()
        compose.setContent { JsosPhoneTheme { JsosCoreApp(runtime) } }
        compose.waitUntil(5_000) { client.currentSessionKey.value == gateway.mainSessionKey }
        compose.onNodeWithContentDescription("Session").assertIsDisplayed()

        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.06f, height * 0.43f), Offset(width * 0.83f, height * 0.43f), 320L)
        }
        compose.onNodeWithText("New session").assertIsDisplayed()
        compose.onNodeWithTag("core-drawer-list").performScrollToNode(hasText("Voice"))
        val inDrawer = hasAnyAncestor(hasTestTag("core-drawer-list"))
        compose.onNode(hasText("Settings") and inDrawer).assertDoesNotExist()
        compose.onNode(hasText("Settings") and inDrawer).assertDoesNotExist()
        compose.onNode(hasText("Alle Einstellungen") and inDrawer).assertDoesNotExist()
        compose.onNode(hasText("Rokid HUD · Offline") and hasClickAction()).assertDoesNotExist()

        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.78f, height * 0.43f), Offset(width * 0.05f, height * 0.43f), 320L)
        }
        compose.onNodeWithText("New session").assertDoesNotExist()
        compose.onNodeWithContentDescription("Open sidebar").performClick()
        compose.onNodeWithTag("drawer-settings").performClick()
        compose.onNodeWithText("Appearance").assertExists()
        compose.onNodeWithContentDescription("Open sidebar").performClick()
        compose.onNodeWithTag("core-drawer-list").performScrollToNode(hasText("Chat"))
        compose.onNodeWithText("Chat").performClick()

        compose.onNodeWithContentDescription("Model").performClick()
        compose.onNodeWithText("Choose model").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Choose model").assertDoesNotExist()
        compose.onNodeWithContentDescription("Session").assertIsDisplayed()
        assertEquals(gateway.mainSessionKey, client.currentSessionKey.value)
    }
}
