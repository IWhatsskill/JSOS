package com.jsos.core.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class HudMediaProtocolTest {
    @Test
    fun probeRequiresAnExactFullSizeBinaryEcho() {
        val request = HudMediaProtocol.probeRequest("test-stream")
        assertEquals("test-stream", HudMediaProtocol.readProbeRequest(request))
        assertNull(HudMediaProtocol.probeRequest("invalid stream"))
        val reply = checkNotNull(HudMediaProtocol.probeReply("test-stream"))
        val bytes = checkNotNull(reply.binary)
        assertEquals(HudMediaProtocol.MAX_BINARY_PART_BYTES, bytes.size)
        val ack = assertIs<HudMediaPacket.ProbeAck>(HudMediaProtocol.decode(reply.text, bytes))
        assertEquals("test-stream", ack.streamId)
        assertNull(HudMediaProtocol.decode(reply.text, null))
        bytes[0] = -1
        assertNull(HudMediaProtocol.decode(reply.text, bytes))
    }

    @Test
    fun samePhotoUsesFewerBinaryPacketsAndAssemblesOutOfOrder() {
        val frame = photo(1)
        val binary = checkNotNull(HudMediaProtocol.frameParts(frame, binary = true))
        val text = checkNotNull(HudMediaProtocol.frameParts(frame, binary = false))
        assertEquals(14, binary.size)
        assertEquals(18, text.size)
        for (packets in listOf(binary, text)) {
            val assembler = HudMediaAssembler()
            val actual = packets.reversed().mapNotNull { assembler.accept(part(it)) }.single()
            assertEquals(frame.metadata, actual.metadata)
            assertContentEquals(frame.jpeg, actual.jpeg)
            assertNull(assembler.accept(part(packets.first())))
        }
    }

    @Test
    fun requestCaptureProofIsOptionalAndSurvivesBothWireForms() {
        val old = photo(1)
        for (binary in listOf(true, false)) {
            val legacy = checkNotNull(HudMediaProtocol.frameParts(old, binary))
            assertEquals(false, legacy.first().text.contains("\"ar\""))
            assertEquals(old.metadata, part(legacy.first()).metadata)

            val verified = old.copy(metadata = old.metadata.copy(capturedAfterRequest = true))
            val parts = checkNotNull(HudMediaProtocol.frameParts(verified, binary))
            val assembler = HudMediaAssembler()
            val assembled = parts.asReversed().mapNotNull { assembler.accept(part(it)) }.single()
            assertEquals(verified.metadata, assembled.metadata)
            assertContentEquals(verified.jpeg, assembled.jpeg)
            // Omitting the optional key yields exactly the previous reader's payload and JPEG.
            assertEquals(legacy.first().text, parts.first().text.replace(",\"ar\":true", ""))
        }
    }

    @Test
    fun newerRequestDiscardsOlderPartialFrame() {
        val assembler = HudMediaAssembler()
        val older = checkNotNull(HudMediaProtocol.frameParts(photo(1), binary = true)).map(::part)
        val newer = checkNotNull(HudMediaProtocol.frameParts(photo(2), binary = true)).map(::part)
        assertNull(assembler.accept(older.first()))
        assertNull(assembler.accept(newer.first()))
        older.drop(1).forEach { assertNull(assembler.accept(it)) }
        assertEquals(2, newer.drop(1).mapNotNull(assembler::accept).single().metadata.requestId)
    }

    @Test
    fun textFallbackReplacesIncompleteBinaryAttempt() {
        val frame = photo(1)
        val binary = checkNotNull(HudMediaProtocol.frameParts(frame, binary = true)).map(::part)
        val text = checkNotNull(HudMediaProtocol.frameParts(frame, binary = false)).map(::part)
        val assembler = HudMediaAssembler()
        assertNull(assembler.accept(binary.first()))
        val differentCapture = frame.metadata.copy(captureTimeNs = frame.metadata.captureTimeNs + 1)
        text.forEach { assertNull(assembler.accept(it.copy(metadata = differentCapture))) }
        assertNull(assembler.accept(text.first()))
        binary.drop(1).forEach { assertNull(assembler.accept(it)) }
        assertContentEquals(frame.jpeg, text.drop(1).mapNotNull(assembler::accept).single().jpeg)
    }

    @Test
    fun malformedAndOversizedInputsAreIgnored() {
        val wire = checkNotNull(HudMediaProtocol.frameParts(photo(1), binary = true)).first()
        assertNull(HudMediaProtocol.decode(wire.text, ByteArray(HudMediaProtocol.MAX_BINARY_PART_BYTES + 1)))
        assertNull(HudMediaProtocol.decode(wire.text + "x".repeat(3_000), wire.binary))
        assertNull(HudMediaProtocol.decode("ordinary HUD document", null))
        val oversized = photo(1).copy(jpeg = ByteArray(HudMediaProtocol.MAX_FRAME_BYTES + 1))
        assertNull(HudMediaProtocol.frameParts(oversized, binary = false))
    }

    private fun photo(requestId: Int): HudMediaFrame =
        HudMediaFrame(
            HudMediaMetadata("test-stream", requestId, 4, 300L, 70L, detail = false, upright = true),
            ByteArray(32_000) { (it % 251).toByte() },
        )

    private fun part(wire: HudMediaWire): HudMediaPacket.Part =
        assertIs<HudMediaPacket.Part>(HudMediaProtocol.decode(wire.text, wire.binary))

    @Test
    fun `small camera commands round trip with stable discriminators`() {
        val commands =
            listOf(
                HudMediaCommand.Start("stream-1", fast = true) to "start",
                HudMediaCommand.Frame("stream-1", 2, detail = true, preferBinary = false) to "frame",
                HudMediaCommand.Dark("stream-1", dark = true) to "dark",
                HudMediaCommand.Stop("stream-1") to "stop",
            )
        for ((command, type) in commands) {
            val body = checkNotNull(HudMediaProtocol.encodeCommand(command)) as JsonObject
            assertEquals(JsonPrimitive(type), body["type"])
            assertEquals(command, HudMediaProtocol.readCommand(body))
        }
    }

    @Test
    fun `camera commands reject invalid stream IDs and missing request membership data`() {
        val wrongStream = HudMediaCommand.Start("bad stream", fast = true)
        val wrongFrame = HudMediaCommand.Frame("stream-1", 0, detail = false, preferBinary = true)
        for (invalid in listOf(wrongStream, wrongFrame)) {
            assertNull(HudMediaProtocol.encodeCommand(invalid))
            val body = ProtocolJson.codec.encodeToJsonElement(HudMediaCommand.serializer(), invalid)
            assertNull(HudMediaProtocol.readCommand(body))
        }
        assertNull(HudMediaProtocol.readCommand(JsonPrimitive("stop")))
    }

    @Test
    fun `camera statuses preserve scene and frame failure and reject invalid combinations`() {
        val scene = HudMediaStatus("stream-1", HudMediaState.SCENE, sceneRevision = 5, stable = true)
        val failure = HudMediaStatus("stream-1", HudMediaState.FRAME_FAILED, requestId = 6, sceneRevision = 5)
        for (status in listOf(scene, failure)) {
            val body = checkNotNull(HudMediaProtocol.encodeStatus(status))
            assertEquals(status, HudMediaProtocol.readStatus(body))
        }
        val invalidStatuses =
            listOf(scene.copy(requestId = 1), scene.copy(sceneRevision = -1), failure.copy(requestId = 0))
        for (invalid in invalidStatuses) {
            assertNull(HudMediaProtocol.encodeStatus(invalid))
            val body = ProtocolJson.codec.encodeToJsonElement(HudMediaStatus.serializer(), invalid)
            assertNull(HudMediaProtocol.readStatus(body))
        }
    }
}
