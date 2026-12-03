package com.jsos.design.phone.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.phone.CoreAppearance
import com.jsos.design.phone.PhoneColorWorld
import com.jsos.design.phone.sample.Samples
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class AppearanceSelectionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun freshInstallStartsInAbsolutelyAndKeepsExplicitPolarlichtAfterRestart() {
        val scenario = compose.activityRule.scenario
        val firstActivity = compose.activity
        val prefs = firstActivity.getSharedPreferences("jsos_appearance", Context.MODE_PRIVATE)
        org.junit.Assert.assertFalse(prefs.contains("color_world"))
        scenario.onActivity { activity -> showSettings(activity) }
        openAppearance()
        compose.onNodeWithText("Absolutely").assertIsDisplayed()
        // Reading the default does not manufacture an explicit selection.
        org.junit.Assert.assertFalse(prefs.contains("color_world"))
        compose.onNodeWithText("Farbstimmung").performClick()
        val sheetList = hasAnyAncestor(hasScrollToIndexAction())
        listOf("Polarlicht", "Aprikose", "Kobalt", "Absolutely").forEach { label ->
            compose.onNode(sheetList and hasText(label)).assertIsDisplayed()
        }
        compose.onNode(sheetList and hasText("Polarlicht")).performClick()
        compose.onNodeWithText("Polarlicht").assertIsDisplayed()
        assertEquals(PhoneColorWorld.Aurora.id, prefs.getString("color_world", null))

        scenario.recreate()
        scenario.onActivity { activity ->
            assertNotSame(firstActivity, activity)
            showSettings(activity)
        }
        compose.onNodeWithText("Darstellung").assertIsDisplayed()
        compose.onNodeWithText("Farbstimmung").assertIsDisplayed()
        compose.onNodeWithText("Polarlicht").assertIsDisplayed()
    }

    @Test
    fun storedApricotFromOlderCoreOverridesNewDefault() {
        val scenario = compose.activityRule.scenario
        val prefs = compose.activity.getSharedPreferences("jsos_appearance", Context.MODE_PRIVATE)
        prefs.edit().putString("color_world", "apricot").commit()
        scenario.onActivity { activity -> showSettings(activity) }
        openAppearance()
        compose.onNodeWithText("Aprikose").assertIsDisplayed()
        assertEquals("apricot", prefs.getString("color_world", null))
    }

    private fun showSettings(activity: ComponentActivity) {
        activity.setContentView(
            ComposeView(activity).apply {
                setContent { CoreAppearance(activity.window) { SettingsScreen(Samples.settings) } }
            },
        )
    }

    private fun openAppearance() {
        compose.onNodeWithText("Darstellung").performScrollTo().performClick()
    }
}
