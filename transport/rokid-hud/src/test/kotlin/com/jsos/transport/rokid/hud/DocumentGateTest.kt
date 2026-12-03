package com.jsos.transport.rokid.hud

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentGateTest {
    private val gate = DocumentGate()

    @Test
    fun `newer revisions render, late frames are dropped, a fresh Core starts over`() {
        gate.onPeer("core-1")
        assertTrue(gate.accept(1))
        assertTrue(gate.accept(2))
        assertTrue(gate.accept(2))
        assertFalse(gate.accept(1))

        // Same peer session again: nothing changes.
        gate.onPeer("core-1")
        assertFalse(gate.accept(1))

        // Core restarted and greets with a new session; its first document counts again.
        gate.onPeer("core-2")
        assertTrue(gate.accept(1))
        assertFalse(gate.accept(0))
    }
}
