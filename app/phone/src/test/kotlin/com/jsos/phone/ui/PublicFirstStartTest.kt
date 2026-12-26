package com.jsos.phone.ui

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.FakeGateway
import com.jsos.core.openclaw.Methods
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.phone.JsosCoreApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Start with empty Core settings and use the real form, session picker and composer, over loopback. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class PublicFirstStartTest {
    @get:Rule val compose = createComposeRule()

    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = testClient(scope)

    @After fun close() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    @Test fun ownGatewayAndFirstAnswerThroughTheVisiblePublicApp() {
        val key = "agent:main:webchat:setup-test"
        gateway.sessions =
            listOf(
                FakeGateway.sessionRow(gateway.mainSessionKey, "Home", agentId = "main"),
                FakeGateway.sessionRow(key, "Erststart-Probe", agentId = "main"),
            )
        val target = gateway.start()
        val runtime = TestRuntime(client)
        assertTrue(
            runtime.settings.value.host
                .isEmpty() &&
                runtime.settings.value.token
                    .isEmpty(),
        )
        compose.setContent { JsosPhoneTheme { JsosCoreApp(runtime) } }
        compose.onNodeWithText("Set up gateway").performScrollTo().performClick()
        val fields = compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        fields[0].performTextReplacement(target.host)
        fields[1].performTextReplacement(target.token)
        compose.onNodeWithText("Save and connect").performScrollTo().performClick()
        compose.waitUntil(8_000) { client.connectionState.value is ConnectionState.Connected }
        assertEquals(target.host, runtime.settings.value.host)
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Open chat").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithText("Erststart-Probe").performScrollTo().performClick()
        compose.waitUntil(5_000) { client.currentSessionKey.value == key }
        val text = "Öffentlicher Erststart"
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
        compose.onNodeWithContentDescription("Send").performClick()
        val params = runBlocking { gateway.awaitRequest(Methods.CHAT_SEND) }.getValue("params").jsonObject
        assertEquals(key, params.getValue("sessionKey").jsonPrimitive.content)
        assertEquals(text, params.getValue("message").jsonPrimitive.content)
        val reply = "Erste Antwort aus dem Test-Gateway"
        gateway.pushChatEvent("run-1", "delta", reply, sessionKey = key)
        gateway.pushChatEvent("run-1", "final", reply, sessionKey = key)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(reply).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(reply).assertIsDisplayed()
    }
}
