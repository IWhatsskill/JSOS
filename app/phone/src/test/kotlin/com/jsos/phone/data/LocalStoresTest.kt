package com.jsos.phone.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.HudMenuStyles
import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.protocol.RingTapAction
import com.jsos.phone.hud.HudDisplay
import com.jsos.phone.hud.RingChoice
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The plain local choices: hidden sessions and the glasses display survive a restart. */
@RunWith(AndroidJUnit4::class)
class LocalStoresTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clear() {
        listOf("jsos_sessions", "jsos_hud").forEach {
            context
                .getSharedPreferences(it, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        }
    }

    @Test
    fun `hidden sessions are kept`() {
        assertEquals(emptySet<String>(), SessionVisibilityStore(context).hidden)
        SessionVisibilityStore(context).hidden = setOf("agent:research:main")
        assertEquals(setOf("agent:research:main"), SessionVisibilityStore(context).hidden)
    }

    @Test
    fun `the glasses display is kept, and an unknown stored value falls back`() {
        assertEquals(HudDisplay(size = ViewSize.COMPACT, layout = HudLayouts.ROKID_CHAT, menuStyle = HudMenuStyles.ROKID), HudDisplayStore(context).display)
        val chosen = HudDisplay(ViewSize.LARGE, ViewPosition.BOTTOM, showOwn = false)
        HudDisplayStore(context).display = chosen
        assertEquals(chosen, HudDisplayStore(context).display)

        context
            .getSharedPreferences("jsos_hud", Context.MODE_PRIVATE)
            .edit()
            .putString("size", "HUGE")
            .commit()
        assertEquals(ViewSize.NORMAL, HudDisplayStore(context).display.size)
    }

    @Test
    fun `the ring's tap actions are kept`() {
        val initialDisplay = HudDisplayStore(context).display
        assertEquals(RingChoice(), RingChoiceStore(context).choice)
        RingChoiceStore(context).choice = RingChoice(RingTapAction.AR_PIC, RingTapAction.NONE)
        assertEquals(RingChoice(RingTapAction.AR_PIC, RingTapAction.NONE), RingChoiceStore(context).choice)
        assertEquals(initialDisplay, HudDisplayStore(context).display)
    }
}
