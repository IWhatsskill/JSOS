package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.LinkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LinkLossTest {
    private val ready = LinkState.Ready("cxr-s", HelloBody(surface = "core", app = "3.0.0-dev"))

    @Test
    fun `a short gap keeps the picture, a long one drops it, ready brings it back`() =
        runTest {
            val link = MutableStateFlow<LinkState>(ready)
            val seen = mutableListOf<Boolean>()
            val job = launch { link.lostAfter(graceMs = 5_000).collect { seen += it } }
            runCurrent()
            assertEquals(listOf(false), seen)

            // A reconnect that walks through several states within the grace time: nothing lost.
            link.value = LinkState.Down("cxr-s", "bridge dropped")
            advanceTimeBy(2_000)
            link.value = LinkState.Handshaking("cxr-s")
            advanceTimeBy(2_000)
            link.value = ready
            runCurrent()
            assertEquals(listOf(false, false), seen)

            // Down for longer than the grace time, counted from the drop, not from the last state.
            link.value = LinkState.Down("cxr-s", null)
            advanceTimeBy(3_000)
            link.value = LinkState.Handshaking("cxr-s")
            advanceTimeBy(2_001)
            assertEquals(listOf(false, false, true), seen)

            link.value = ready
            runCurrent()
            assertEquals(listOf(false, false, true, false), seen)
            job.cancel()
        }
}
