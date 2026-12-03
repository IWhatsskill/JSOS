package com.jsos.core.protocol

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LinkFramingTest {
    private val sequencer = Sequencer()
    private var ids = 0
    private val framer = LinkFramer(sequencer, chunkId = { "id${++ids}" })
    private var now = 1_000L
    private val assembler = LinkAssembler(clock = { now })

    private fun envelope(chars: Int) =
        framer.envelope("hud.document", buildJsonObject { put("text", JsonPrimitive("x".repeat(chars))) })

    @Test
    fun `wear can deliver a normal Unicode chat snapshot as a single frame`() {
        val framer = LinkFramer(Sequencer())
        val original = framer.envelope("watch.state", kotlinx.serialization.json.JsonPrimitive("Brille ☀".repeat(1_000)))
        val frame = assertIs<LinkFramer.Framed.Frames>(framer.frame(original, 80 * 1024)).frames.single()
        assertEquals(original, assertIs<LinkAssembler.Result.Complete>(LinkAssembler().accept(frame)).envelope)
        assertTrue(assertIs<LinkFramer.Framed.Frames>(framer.frame(original)).frames.size > 1)
    }

    @Test
    fun `a small envelope travels as one frame`() {
        val original = envelope(40)

        val framed = assertIs<LinkFramer.Framed.Frames>(framer.frame(original))

        assertEquals(1, framed.frames.size)
        assertEquals(LinkAssembler.Result.Complete(original), assembler.accept(framed.frames.single()))
    }

    @Test
    fun `a large envelope is chunked under the frame limit and put back together`() {
        val original = envelope(5_000)

        val framed = assertIs<LinkFramer.Framed.Frames>(framer.frame(original))

        assertTrue(framed.frames.size > 10, "chunks: ${framed.frames.size}")
        framed.frames.forEach { assertTrue(it.length <= LinkLimits.MAX_DIRECT_CHARS, "frame ${it.length} chars") }
        val results = framed.frames.map(assembler::accept)
        assertTrue(results.dropLast(1).all { it == LinkAssembler.Result.Partial })
        assertEquals(LinkAssembler.Result.Complete(original, chunked = true), results.last())
        assertEquals(0, assembler.pendingCount)
    }

    @Test
    fun `chunks may arrive out of order and duplicated`() {
        val original = envelope(2_000)
        val frames = assertIs<LinkFramer.Framed.Frames>(framer.frame(original)).frames

        val shuffled = frames.reversed() + frames.first()
        val results = shuffled.map(assembler::accept)

        assertEquals(LinkAssembler.Result.Complete(original, chunked = true), results[frames.lastIndex])
        // The stray duplicate after completion opens a new partial message and nothing else.
        assertEquals(LinkAssembler.Result.Partial, results.last())
    }

    @Test
    fun `the worst case chunk frame still fits`() {
        val wide =
            LinkFramer(Sequencer(start = 9_999_999_999_999L), chunkId = { "a".repeat(LinkLimits.MAX_CHUNK_ID_CHARS) })

        val framed = assertIs<LinkFramer.Framed.Frames>(wide.frame(envelope(3_000)))

        framed.frames.forEach { assertTrue(it.length <= LinkLimits.MAX_DIRECT_CHARS, "frame ${it.length} chars") }
    }

    @Test
    fun `an oversized message is refused before it is chunked`() {
        val result = framer.frame(envelope(LinkLimits.MAX_MESSAGE_BYTES + 1))

        assertIs<LinkFramer.Framed.Oversized>(result)
    }

    @Test
    fun `a stale partial message is dropped after the timeout`() {
        val frames = assertIs<LinkFramer.Framed.Frames>(framer.frame(envelope(2_000))).frames
        assembler.accept(frames.first())
        assertEquals(1, assembler.pendingCount)

        now += LinkLimits.CHUNK_TIMEOUT_MS + 1
        val late = assembler.accept(frames[1])

        assertEquals(LinkAssembler.Result.Partial, late)
        assertEquals(1, assembler.pendingCount)
        // The first chunk is gone, so the message can no longer complete without it.
        frames.drop(2).forEach(assembler::accept)
        assertEquals(1, assembler.pendingCount)
    }

    @Test
    fun `too many partial messages evict the oldest`() {
        repeat(LinkLimits.MAX_PENDING_MESSAGES + 1) {
            val frames = assertIs<LinkFramer.Framed.Frames>(framer.frame(envelope(1_000))).frames
            assembler.accept(frames.first())
        }

        assertEquals(LinkLimits.MAX_PENDING_MESSAGES, assembler.pendingCount)
    }

    @Test
    fun `garbage, foreign majors and malformed chunks are rejected`() {
        assertIs<LinkAssembler.Result.Rejected>(assembler.accept("not json"))
        // A foreign major is parsed; the session refuses it on the hello.
        assertIs<LinkAssembler.Result.Complete>(
            assembler.accept("""{"v":{"major":2,"minor":9},"type":"terminal","seq":1,"body":{}}"""),
        )
        assertIs<LinkAssembler.Result.Rejected>(
            assembler.accept("""{"v":{"major":3,"minor":0},"type":"link.chunk","seq":1,"body":{"id":"x"}}"""),
        )
        assertIs<LinkAssembler.Result.Rejected>(
            assembler.accept(
                """{"v":{"major":3,"minor":0},"type":"link.chunk","seq":1,"body":{"id":"x","index":5,"total":2,"data":"aa"}}""",
            ),
        )
        assertEquals(0, assembler.pendingCount)
    }

    @Test
    fun `hello accepts the same major only`() {
        val core = HelloBody(surface = "core", app = "3.0.0-dev")

        assertTrue(core.accepts(HelloBody("hud", "3.1.0", ProtocolVersion(3, 4))))
        assertEquals(false, core.accepts(HelloBody("hud", "2.0.15", ProtocolVersion(2, 0))))
        assertEquals(
            core,
            ProtocolJson.codec.decodeFromString(HelloBody.serializer(), """{"surface":"core","app":"3.0.0-dev"}"""),
        )
    }
}
