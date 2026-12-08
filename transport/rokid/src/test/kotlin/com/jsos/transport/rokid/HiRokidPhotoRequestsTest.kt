package com.jsos.transport.rokid

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiRokidPhotoRequestsTest {
    @Test
    fun `a completed request removes its watchdog and an already queued timeout cannot affect its successor`() {
        val fixture = Fixture()
        val first = fixture.take()
        val staleTimeout = fixture.timers.single()
        fixture.receive(byteArrayOf(1))
        assertTrue(fixture.timers.isEmpty())
        assertArrayEquals(byteArrayOf(1), first.single().bytes)

        val second = fixture.take()
        val currentTimeout = fixture.timers.single()
        staleTimeout.run()
        assertTrue(second.isEmpty())
        assertEquals(setOf(currentTimeout), fixture.timers)
        fixture.receive(byteArrayOf(2))
        assertArrayEquals(byteArrayOf(2), second.single().bytes)
        assertTrue(fixture.timers.isEmpty())
    }

    @Test
    fun `a timed-out result is discarded before another request can use the same link`() {
        val fixture = Fixture()
        val first = fixture.take()
        fixture.timers.single().run()
        assertEquals("the photo timed out", first.single().error)
        assertTrue(fixture.timers.isEmpty())

        val blocked = fixture.take()
        assertTrue(blocked.single().error.orEmpty().contains("previous photo"))
        assertEquals(1, fixture.sent)
        fixture.receive(byteArrayOf(1))
        assertEquals(1, first.size)

        val second = fixture.take()
        fixture.receive(byteArrayOf(2))
        assertEquals(2, fixture.sent)
        assertArrayEquals(byteArrayOf(2), second.single().bytes)
    }

    @Test
    fun `brief disconnection cancels the caller and drains even a late error`() {
        val fixture = Fixture()
        val first = fixture.take()
        val staleTimeout = fixture.timers.single()
        fixture.requests.linkDown()
        assertEquals("the glasses link is down", first.single().error)
        assertTrue(fixture.timers.isEmpty())
        assertEquals(1, fixture.sent)
        assertTrue(fixture.take().single().error.orEmpty().contains("previous photo"))

        fixture.requests.receive(null, "old camera error")
        val second = fixture.take()
        staleTimeout.run()
        assertTrue(second.isEmpty())
        fixture.receive(byteArrayOf(2))
        assertArrayEquals(byteArrayOf(2), second.single().bytes)
        assertEquals(1, first.size)
    }

    @Test
    fun `a replaced link releases its caller at once and needs no late callback to start again`() {
        val fixture = Fixture()
        val first = fixture.take()
        val staleTimeout = fixture.timers.single()
        fixture.requests.linkReplaced()
        assertEquals("the glasses link is down", first.single().error)
        assertTrue(fixture.timers.isEmpty())

        val second = fixture.take()
        staleTimeout.run()
        assertTrue(second.isEmpty())
        fixture.receive(byteArrayOf(2))
        assertArrayEquals(byteArrayOf(2), second.single().bytes)

        val timedOut = fixture.take()
        fixture.timers.single().run()
        assertEquals("the photo timed out", timedOut.single().error)
        fixture.requests.linkReplaced()
        val afterReconnect = fixture.take()
        fixture.receive(byteArrayOf(4))
        assertArrayEquals(byteArrayOf(4), afterReconnect.single().bytes)
    }

    @Test
    fun `retaking during a live request does not replace it and a refusal leaves no watchdog`() {
        val fixture = Fixture()
        val first = fixture.take()
        val concurrent = fixture.take()
        assertEquals("a photo is already being taken", concurrent.single().error)
        assertEquals(1, fixture.sent)
        fixture.receive(byteArrayOf(1))
        assertArrayEquals(byteArrayOf(1), first.single().bytes)

        val refused = fixture.take(accepted = false)
        assertEquals("the glasses refused to take a photo", refused.single().error)
        assertTrue(fixture.timers.isEmpty())
        val next = fixture.take()
        assertFalse(fixture.timers.isEmpty())
        fixture.receive(byteArrayOf(3))
        assertArrayEquals(byteArrayOf(3), next.single().bytes)
    }

    private data class Result(val bytes: ByteArray?, val error: String?)

    private class Fixture {
        val timers = linkedSetOf<Runnable>()
        var sent = 0
            private set
        val requests = HiRokidPhotoRequests(scheduleTimeout = { timers += it }, cancelTimeout = { timers -= it })

        fun take(accepted: Boolean = true): List<Result> {
            val result = mutableListOf<Result>()
            requests.take({ bytes, error -> result += Result(bytes, error) }) {
                sent++
                accepted
            }
            return result
        }

        fun receive(bytes: ByteArray) = requests.receive(bytes, null)
    }
}
