package com.jsos.phone.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.ViewCompactTextSize
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.phone.hud.HudDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HudDisplayStoreTest {
    @Test
    fun workModeSurvivesReopeningAndInvalidSettingsAreSafe() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = HudDisplayStore(context)
        val before = store.display.copy(showOwn = false, position = ViewPosition.BOTTOM)
        assertEquals(com.jsos.core.hud.document.HudWorkMode.BRIEF, before.workMode)
        for (mode in com.jsos.core.hud.document.HudWorkMode.entries) {
            val next = before.copy(workMode = mode)
            store.display = next
            assertEquals(next, HudDisplayStore(context).display)
        }
        prefs.edit().putString("work_mode", "future-mode").commit()
        assertEquals(before, store.display)
    }

    @Test
    fun onlyAMissingSizeDefaultsToCompactAndSavedSizesArePreservedAtEveryHeight() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val fresh = HudDisplayStore(context).display
        assertEquals(ViewSize.COMPACT, fresh.size)
        assertEquals(ViewPosition.FULL, fresh.position)
        assertFalse(prefs.contains("size"))
        assertFalse(prefs.contains("position"))

        for (height in ViewPosition.entries) {
            prefs.edit().putString("position", height.name).remove("size").commit()
            val withoutSize = HudDisplayStore(context).display
            assertEquals(ViewSize.COMPACT, withoutSize.size)
            assertEquals(height, withoutSize.position)
            assertFalse(prefs.contains("size"))
            for (size in ViewSize.entries) {
                val chosen = withoutSize.copy(size = size)
                HudDisplayStore(context).display = chosen
                assertEquals(chosen, HudDisplayStore(context).display)
            }
        }
    }

    @Test
    fun compactTextRefinementsSurviveReopeningAndClearWhenSelectingNormal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = HudDisplayStore(context)
        val initial = store.display.copy(position = ViewPosition.MID)
        for (size in ViewCompactTextSize.entries) {
            val choice = initial.withTextSize(ViewSize.COMPACT, size)
            store.display = choice
            assertEquals(choice, HudDisplayStore(context).display)
        }
        store.display = store.display.withTextSize(ViewSize.NORMAL)
        assertEquals(initial.withTextSize(ViewSize.NORMAL), HudDisplayStore(context).display)
    }

    @Test
    fun eachMissingGlassesChoiceDefaultsToRokidAndStoredClassicSurvivesUpgrade() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
        val rokid = HudDisplay(size = ViewSize.COMPACT, layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID)
        prefs.edit().clear().commit()

        assertEquals(rokid, HudDisplayStore(context).display)
        assertFalse(prefs.contains("layout"))
        assertFalse(prefs.contains("menu_style"))
        prefs.edit().putString("layout", HudLayouts.CLASSIC).commit()
        assertEquals(rokid.copy(layout = HudLayouts.CLASSIC), HudDisplayStore(context).display)
        prefs.edit().putString("menu_style", HudMenuStyles.CLASSIC).commit()
        assertEquals(rokid.copy(layout = HudLayouts.CLASSIC, menuStyle = HudMenuStyles.CLASSIC), HudDisplayStore(context).display)
        prefs.edit().remove("layout").commit()
        assertEquals(rokid.copy(menuStyle = HudMenuStyles.CLASSIC), HudDisplayStore(context).display)
    }

    @Test
    fun menuAndChatChoicesAreIndependentAndKnownAfterRestart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
        val old = HudDisplay(ViewSize.LARGE, ViewPosition.BOTTOM, false, HudLayouts.ROKID_CHAT)
        prefs.edit().clear().commit()
        val store = HudDisplayStore(context)
        store.display = old
        prefs.edit().remove("menu_style").commit()
        assertEquals(old.copy(menuStyle = HudMenuStyles.ROKID), store.display)
        prefs.edit().putString("menu_style", "future_launcher").commit()
        assertEquals(old, store.display)
        store.display = old.copy(menuStyle = HudMenuStyles.ROKID)
        assertEquals(old.copy(menuStyle = HudMenuStyles.ROKID), HudDisplayStore(context).display)
        store.display = store.display.copy(layout = HudLayouts.FOCUS)
        assertEquals(HudMenuStyles.ROKID, HudDisplayStore(context).display.menuStyle)
        store.display = store.display.copy(menuStyle = HudMenuStyles.CLASSIC)
        assertEquals(old.copy(layout = HudLayouts.FOCUS), HudDisplayStore(context).display)
    }

    @Test
    fun legacyAndUnknownValuesKeepTheExistingLayoutAndEachChoiceSurvivesReopening() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("size", "LARGE").putString("position", "BOTTOM")
            .putBoolean("show_own", false).putBoolean("talk_visual_enabled", false).commit()
        val store = HudDisplayStore(context)
        val before = HudDisplay(ViewSize.LARGE, ViewPosition.BOTTOM, showOwn = false)
        assertEquals(before.copy(layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID), store.display)
        prefs.edit().putString("layout", "future").commit()
        assertEquals(before.copy(menuStyle = HudMenuStyles.ROKID), store.display)
        for (id in listOf(HudLayouts.FOCUS, HudLayouts.DIALOG, HudLayouts.GLANCE, HudLayouts.ROKID_CHAT, HudLayouts.CLASSIC)) {
            store.display = before.copy(layout = id)
            val reopened = HudDisplayStore(context)
            assertEquals(before.copy(layout = id), reopened.display)
            assertFalse(reopened.talkVisualEnabled)
        }
    }
}
