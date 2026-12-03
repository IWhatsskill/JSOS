package com.jsos.core.openclaw

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionNamesTest {
    @Test
    fun `a side session of a main session is not that main session`() {
        assertEquals("Main · Heartbeat", SessionNames.stableDisplayName("agent:main:main:heartbeat"))
        assertEquals("Review · Heartbeat", SessionNames.stableDisplayName("agent:review:main:heartbeat"))
        assertEquals(
            "Main · Openclaw Main",
            SessionNames.stableDisplayName("agent:main:main:openclaw-main-autoupdate-smoke"),
        )
        assertEquals("Main", SessionNames.stableDisplayName("agent:main:main"))
        assertEquals("Review", SessionNames.stableDisplayName("agent:review:main"))
    }

    @Test
    fun `the picker includes main and side conversations across origins`() {
        assertTrue(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:main:main")))
        assertTrue(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:review:main")))
        assertTrue(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:main:main:project-review")))
        assertTrue(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:helper:slack:channel:demo")))
        assertTrue(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:helper:web:project-review")))
        assertFalse(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:main:main:heartbeat")))
        assertFalse(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:main:cron:daily-check")))
        assertFalse(SessionNames.shouldShowInPicker(SessionInfo(key = "opaque-row", kind = "subagent")))
        assertFalse(
            SessionNames.shouldShowInPicker(SessionInfo(key = "agent:main:main:openclaw-main-autoupdate-smoke")),
        )
    }

    @Test
    fun `maps routing keys to stable labels`() {
        assertEquals("Main", SessionNames.stableDisplayName("agent:main:main", "Main"))
        assertEquals("Build Helper", SessionNames.stableDisplayName("agent:build-helper:main", "Build Helper"))
        assertEquals("Main", SessionNames.stableDisplayName("agent:main:discord:channel:sample-main", "DC-Main"))
        assertEquals(
            "WhatsApp",
            SessionNames.stableDisplayName("agent:main:whatsapp:direct:sample-contact", "private title"),
        )
        assertEquals("Telegram", SessionNames.stableDisplayName("agent:main:telegram:chat:42"))
    }

    @Test
    fun `derives readable labels from agent ids and discord channels`() {
        assertEquals(
            "Build-Helper",
            SessionNames.stableDisplayName("agent:build-helper:discord:channel:x", "discord:server#build-helper"),
        )
        assertEquals("Custom-Helper", SessionNames.stableDisplayName("agent:custom-helper:main"))
        assertEquals(
            "Discord · Claude",
            SessionNames.stableDisplayName("agent:discord-claude:discord:channel:anything"),
        )
        assertEquals(
            "Research-Assistant",
            SessionNames.stableDisplayName(
                "row-1",
                displayName = "discord:srv#research-assistant",
                agentId = "research-assistant",
                origin = "discord",
            ),
        )
        assertEquals("Codex-CLI", SessionNames.stableDisplayName("agent:codex-cli:main"))
    }

    @Test
    fun `never shows phone numbers or raw keys in the picker`() {
        val phone = SessionInfo(key = "agent:main:whatsapp:direct:+491234567", displayName = "+49 123 4567")
        assertEquals("WhatsApp", phone.name)
        assertTrue(SessionNames.shouldShowInPicker(phone))

        val rawDiscord =
            SessionInfo(
                key = "discord:guild:channel",
                displayName = "discord:guild#",
                deliveryContext =
                    buildJsonObject {
                        put("channelId", "1")
                    },
            )
        assertEquals("Discord", rawDiscord.name)
        assertTrue(SessionNames.shouldShowInPicker(rawDiscord))
        val opaque = SessionInfo(key = "e912fcd3-1030-4641-8ed2-2a9eb6d44433")
        assertEquals("Session", opaque.name)
        assertTrue(SessionNames.shouldShowInPicker(opaque))
        assertEquals("Session", opaque.copy(key = opaque.key.uppercase()).name)
        assertEquals(
            "Main · Projektplanung",
            SessionNames.stableDisplayName("agent:main:main:project", derivedTitle = "Projektplanung"),
        )

        val web = SessionInfo(key = "agent:research-lab:main")
        assertTrue(SessionNames.shouldShowInPicker(web))
    }

    @Test
    fun `another agent's main session is that agent, generic names carry the agent`() {
        assertEquals("Review", SessionNames.stableDisplayName("agent:review:main", derivedTitle = "main"))
        assertEquals("Review", SessionNames.stableDisplayName("agent:review:main", label = "Main"))
        assertEquals("Discord · Review", SessionNames.stableDisplayName("agent:review:discord:channel:123456789012"))
        assertEquals("Discord", SessionNames.stableDisplayName("agent:main:discord:channel:123456789012", "Discord"))
        assertEquals("Telegram · Review", SessionNames.stableDisplayName("agent:review:telegram:default:direct:1"))
    }

    @Test
    fun `raw channel ids never become labels`() {
        assertEquals(
            "General",
            SessionNames.stableDisplayName(
                "agent:main:discord:channel:1234567890123456789",
                displayName = "1234567890123456789 #general",
            ),
        )
        assertEquals(
            "Discord",
            SessionNames.stableDisplayName(
                "agent:main:discord:channel:1234567890123456789",
                displayName = "1234567890123456789",
                label = "Discord",
            ),
        )
        assertEquals(
            "Planning · Review",
            SessionNames.stableDisplayName("agent:review:discord:channel:1234567890123456789", "\uD83E\uDD9E-planning"),
        )
        val idOnly =
            SessionInfo(key = "agent:main:discord:channel:1234567890123456789", displayName = "1234567890123456789")
        assertEquals("Discord", idOnly.name)
        assertTrue(SessionNames.shouldShowInPicker(idOnly))
        assertTrue(SessionNames.shouldShowInPicker(SessionInfo(key = "agent:main:telegram:default:direct:42")))
    }

    @Test
    fun `sort key puts main and messengers first`() {
        val sorted = listOf("Research", "Telegram", "Main", "WhatsApp", "Build").sortedBy { SessionNames.sortKey(it) }
        assertEquals(listOf("Main", "WhatsApp", "Telegram", "Build", "Research"), sorted)
    }
}
