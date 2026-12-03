package com.jsos.phone.hud

import com.jsos.core.hud.document.ViewPosition
import com.jsos.core.hud.document.ViewSize
import com.jsos.core.openclaw.ModelOptions
import com.jsos.core.protocol.RingStatus
import com.jsos.core.protocol.RingTapAction
import com.jsos.core.hud.document.validate
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class HudMenusTest {
    @Test
    fun `existing pages keep their order and EXIT follows on its own page`() {
        val state = HudMenuState()
        assertEquals(listOf("CAM", "MIC", "AR"), HudMenus.PAGES[0].map { HudMenus.box(it, state).label })
        assertEquals(listOf("SIZE", "MORE", "CMD", "SESS"), HudMenus.PAGES[1].map { HudMenus.box(it, state).label })
        assertEquals(HudMenus.PAGES[1] to 0, HudMenus.page(3))
        assertEquals(HudMenus.PAGES[0] to 2, HudMenus.page(2))
        assertEquals(listOf("EXIT"), HudMenus.PAGES[2].map { HudMenus.box(it, state).label })
        assertEquals(HudMenus.PAGES[2] to 0, HudMenus.page(7))
        assertEquals("END", HudMenus.box(HudAction.MIC, state.copy(talking = true)).label)
    }

    @Test
    fun `the conversation with extension boxes still ends in EXIT`() {
        val pages =
            HudMenus.pages(
                HudMenuState(),
                listOf(HudMenuEntry(HudAction.APP, "TOOLS", "list", "tools")),
            )

        assertEquals(listOf("CAM", "TOOLS", "MIC"), pages[0].map { it.label })
        assertEquals(listOf("AR", "SIZE", "MORE", "CMD", "SESS"), pages[1].map { it.label })
        assertEquals(listOf("EXIT"), pages[2].map { it.label })
        assertEquals(1, pages.flatten().count { it.action == HudAction.EXIT })
        assertEquals(true, pages.all { it.size <= HudMenus.APP_PAGE })
    }

    @Test
    fun `four extension boxes fit without displacing MIC or EXIT`() {
        val apps = listOf("BOX", "CODX", "GEM", "VISION").map {
            HudMenuEntry(HudAction.APP, it, "list", it.lowercase())
        }
        val pages = HudMenus.pages(HudMenuState(), apps).map { page -> page.map { it.label } }

        assertEquals(
            listOf(
                listOf("CAM", "BOX", "CODX", "GEM", "MIC"),
                listOf("VISION", "AR", "SIZE", "MORE", "CMD"),
                listOf("SESS"),
                listOf("EXIT"),
            ),
            pages,
        )
    }

    @Test
    fun `the metrics box preserves the classic pages for all previously fitting extensions`() {
        val apps = (1..5).map { HudMenuEntry(HudAction.APP, "App$it", "apps", "app$it") }
        val old = HudMenus.pages(HudMenuState(), apps)
        val new = HudMenus.pages(HudMenuState(measurementsAvailable = true), apps)
        assertEquals(old.flatten(), new.flatten().filterNot { it.action == HudAction.MEASUREMENTS })
        assertTrue(new.all { it.size <= HudMenus.APP_PAGE })
        val bar = com.jsos.core.hud.document.MenuBar(new.flatten().map { com.jsos.core.hud.document.MenuItem(it.label, it.icon) },
            selected = 0, pages = new.map { it.size })
        assertEquals(com.jsos.core.hud.document.HudValidation.Valid, com.jsos.core.hud.document.HudDocument(1, bar).validate())
    }

    @Test
    fun `the lists carry 2x's rows, marks follow the state`() {
        val state =
            HudMenuState(
                speaking = true,
                display = HudDisplay(ViewSize.LARGE, ViewPosition.MID, showOwn = false),
                arRecording = true,
                ring = RingChoice(RingTapAction.AR_REC, RingTapAction.NONE),
                voice = "OpenAI",
                sendAuto = true,
                ttsOut = "PHONE",
            )
        assertEquals(
            listOf(
                "AR TOOLS",
                "DISPLAY",
                "RING TOOLS",
                "TTS ON",
                "SRC OPENAI",
                "OUT PHONE",
                "SEND AUTO",
                "DARK VOICE OFF",
            ),
            HudMenus.rows(HudList.OPTIONS, state).map { it.label },
        )
        val display = HudMenus.rows(HudList.DISPLAY, state)
        assertEquals("*", display.first { it.label == "LARGE" }.mark)
        assertEquals("YOU OFF", display.last().label)
        assertEquals("*", HudMenus.rows(HudList.AR, state).first { it.label == "AR REC" }.mark)
        assertEquals(
            listOf("PAIR", "TAP 3 AR REC", "TAP 4 NONE", "FORGET", "ACCESS"),
            HudMenus.rows(HudList.RING, state).map { it.label },
        )
        assertEquals(17, HudMenus.rows(HudList.COMMANDS, state).size)
        assertEquals("/think adaptive", HudMenus.rows(HudList.THINK, state).first { it.label == "AUTO" }.value)
    }

    @Test
    fun `dark HUD voice option follows the Core setting`() {
        assertEquals(
            HudRow(HudAction.DARK_HUD_VOICE, "DARK VOICE OFF"),
            HudMenus.rows(HudList.OPTIONS, HudMenuState()).last(),
        )
        assertEquals(
            HudRow(HudAction.DARK_HUD_VOICE, "DARK VOICE ON", mark = "*"),
            HudMenus.rows(HudList.OPTIONS, HudMenuState(darkHudVoice = true)).last(),
        )
    }

    @Test
    fun `thinking uses the gateway list and both mode pickers mark only confirmed values`() {
        val model =
            ModelOptions(
                options = emptyList(),
                currentLabel = "Test",
                currentRef = null,
                thinkingLevel = "high",
                fastMode = "off",
                thinkingLevels = listOf("low", "high", "high"),
            )
        val think = HudMenus.rows(HudList.THINK, HudMenuState(), model)
        assertEquals(listOf("/think low", "/think high", "/think default"), think.map { it.value })
        assertEquals("/think high", think.single { it.mark == "*" }.value)
        val fast = HudMenus.rows(HudList.FAST, HudMenuState(), model)
        assertEquals(
            listOf("/fast default", "/fast off", "/fast auto", "/fast on", "/fast ultrafast"),
            fast.map { it.value },
        )
        assertEquals("/fast off", fast.single { it.mark == "*" }.value)
        val ultrafast = HudMenus.rows(HudList.FAST, HudMenuState(), model.copy(fastMode = "ultrafast"))
        assertEquals("/fast ultrafast", ultrafast.single { it.mark == "*" }.value)
        val unconfirmed = HudMenus.rows(HudList.FAST, HudMenuState())
        assertEquals(listOf("", "", "", "", ""), unconfirmed.map { it.mark })
    }

    @Test
    fun `RING TOOLS starts with what the glasses say about the ring`() {
        val connected = HudMenus.rows(HudList.RING, HudMenuState(ringStatus = RingStatus.CONNECTED))
        assertEquals("R08 CONNECTED", connected.first().label)
        assertEquals("*", connected.first().mark)
        assertEquals("BRIDGE OFF", HudMenus.rows(HudList.RING, HudMenuState(ringStatus = RingStatus.OFF)).first().label)
        assertEquals("PAIR", HudMenus.rows(HudList.RING, HudMenuState()).first().label)
    }

    @Test
    fun `display choices cycle like 2x`() {
        val bottom = HudDisplay().nextPosition()
        assertEquals(ViewPosition.BOTTOM, bottom.position)
        assertEquals(ViewPosition.MID, bottom.nextPosition().position)
        assertEquals(ViewPosition.FULL, bottom.nextPosition().nextPosition().position)
        assertEquals(ViewSize.COMFORTABLE, HudDisplay().nextSize().size)
    }

    @Test
    fun `sessions age in 2x's words`() {
        val now = 10L * 24 * 3_600_000
        assertEquals("now", HudMenus.relativeTime(now - 30_000, now))
        assertEquals("5m ago", HudMenus.relativeTime(now - 5 * 60_000, now))
        assertEquals("3h ago", HudMenus.relativeTime(now - 3 * 3_600_000, now))
        assertEquals("yesterday", HudMenus.relativeTime(now - 26 * 3_600_000, now))
        assertEquals("4d ago", HudMenus.relativeTime(now - 4 * 24 * 3_600_000, now))
    }
}
