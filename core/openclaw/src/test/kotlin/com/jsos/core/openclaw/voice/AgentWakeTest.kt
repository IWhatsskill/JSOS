package com.jsos.core.openclaw.voice

import com.jsos.core.openclaw.SessionInfo
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AgentWakeTest {
    private val main = SessionInfo(key = "agent:main:main")
    private val review = SessionInfo(key = "agent:review:main")
    private val discord = SessionInfo(key = "agent:review:discord:channel:1", label = "Discord")
    private val sessions = listOf(main, review, discord)

    @Test
    fun `a leading agent name routes the rest of the sentence`() {
        val decision = AgentWake.route("Review, wie spät ist es?", sessions, null)

        assertEquals(AgentWake.Action.SendToAgent, decision.action)
        assertEquals(review, decision.session)
        assertEquals("wie spät ist es?", decision.message)
    }

    @Test
    fun `a lone name only switches and the next sentence continues there`() {
        val switch = AgentWake.route("Main", sessions, null)
        assertEquals(AgentWake.Action.SwitchOnly, switch.action)
        assertEquals(main, switch.session)

        val follow = AgentWake.route("mach weiter", sessions, main.key)
        assertEquals(AgentWake.Action.ContinueActive, follow.action)
        assertEquals("mach weiter", follow.message)
    }

    @Test
    fun `fuzzy names, generic names with an agent suffix, sleep and stop words`() {
        assertEquals(AgentWake.Action.SendToAgent, AgentWake.route("Review sag hallo", sessions, null).action)
        assertEquals(discord, AgentWake.route("Discord · Review hallo", sessions, null).session)
        assertEquals(AgentWake.Action.Sleep, AgentWake.route("Ruhe", sessions, main.key).action)
        assertEquals(AgentWake.Action.ClearActive, AgentWake.route("stopp", sessions, main.key).action)
        assertEquals(AgentWake.Action.Empty, AgentWake.route(" ", sessions, null).action)
    }

    @Test
    fun `text without a name and without an active session is a no match`() {
        val decision = AgentWake.route("wie spät ist es", sessions, null)
assertEquals(AgentWake.Action.NoMatch, AgentWake.route("Mein Zug kommt", sessions, null).action)

        assertEquals(AgentWake.Action.NoMatch, decision.action)
        assertNull(decision.session)
        assertEquals("wie spät ist es", decision.message)
    }
}
