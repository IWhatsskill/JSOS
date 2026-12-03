package com.jsos.core.openclaw

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class TalkStateTest {
    @Test
    fun `only a call under way counts as running, a failed one does not`() {
        val running =
            listOf(TalkState.Idle, TalkState.Connecting, TalkState.Listening, TalkState.Speaking, TalkState.Error("x"))
                .map { it.isRunning }
        assertEquals(listOf(false, true, true, true, false), running)
    }
}
