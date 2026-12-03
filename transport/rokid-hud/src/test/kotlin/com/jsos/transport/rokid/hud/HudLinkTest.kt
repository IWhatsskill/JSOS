package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.Envelope
import com.jsos.core.protocol.Gesture
import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.HudInputKinds
import com.jsos.core.protocol.HudInputSources
import com.jsos.core.protocol.HudMediaCarrier
import com.jsos.core.protocol.HudMediaCommand
import com.jsos.core.protocol.HudMediaFrame
import com.jsos.core.protocol.HudMediaMetadata
import com.jsos.core.protocol.HudMediaProtocol
import com.jsos.core.protocol.HudMediaState
import com.jsos.core.protocol.HudMediaStatus
import com.jsos.core.protocol.HudMediaWire
import com.jsos.core.protocol.LinkCarrier
import com.jsos.core.protocol.LinkState
import com.jsos.core.protocol.LinkTypes
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.SurfaceTypes
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudLinkTest {
    private class FakeCarrier : LinkCarrier, HudMediaCarrier {
        override val name = "fake"
        var listener: LinkCarrier.Listener? = null
        val sent = mutableListOf<String>()
        val media = mutableListOf<HudMediaWire>()
        var binarySendsLeft: Int? = null

        override fun start(listener: LinkCarrier.Listener) {
            this.listener = listener
            listener.onUp()
        }

        override fun stop() {
            listener = null
        }

        override fun sendFrame(text: String): Boolean {
            sent += text
            return true
        }

        override suspend fun sendHudMedia(
            text: String,
            binary: ByteArray?,
        ): Boolean {
            media += HudMediaWire(text, binary)
            val sendsLeft = binarySendsLeft
            if (binary == null || sendsLeft == null) return true
            if (sendsLeft == 0) return false
            binarySendsLeft = sendsLeft - 1
            return true
        }

        fun greet(session: String) {
            val hello = HelloBody("core", "3.0.0-dev", session = session)
            fromCore(LinkTypes.HELLO, 1, ProtocolJson.codec.encodeToJsonElement(HelloBody.serializer(), hello))
        }

        fun probe(
            seq: Long,
            streamId: String,
        ) {
            fromCore(HudMediaProtocol.PROBE_REQUEST, seq, checkNotNull(HudMediaProtocol.probeRequest(streamId)))
        }

        fun fromCore(
            type: String,
            seq: Long,
            body: kotlinx.serialization.json.JsonElement,
        ) = listener?.onFrame(ProtocolJson.encode(Envelope(type = type, seq = seq, body = body)))
    }

    @Test
    fun `greets Core, receives documents and sends input`() =
        runTest {
            val carrier = FakeCarrier()
            val link = HudLink("3.0.0-dev", backgroundScope, { carrier })
            val documents = mutableListOf<Envelope>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { link.documents.collect { documents += it } }

            link.start()
            advanceTimeBy(1)
            assertTrue(carrier.sent.single().contains(LinkTypes.HELLO))
            val hello = HelloBody("core", "3.0.0-dev", session = "core-1")
            carrier.fromCore(LinkTypes.HELLO, 1, ProtocolJson.codec.encodeToJsonElement(HelloBody.serializer(), hello))
            advanceTimeBy(1)
            assertEquals(LinkState.Ready("fake", hello), link.state.value)

            carrier.fromCore(SurfaceTypes.HUD_DOCUMENT, 2, buildJsonObject { put("revision", JsonPrimitive(7)) })
            carrier.fromCore("something.else", 3, buildJsonObject {})
            advanceTimeBy(1)
            assertEquals(1, documents.size)
            assertEquals(
                7,
                documents
                    .single()
                    .body.jsonObject["revision"]
                    ?.jsonPrimitive
                    ?.content
                    ?.toInt(),
            )

            assertTrue(link.sendGesture(Gesture.TAP))
            val input = ProtocolJson.decode(carrier.sent.last())
            assertEquals(SurfaceTypes.HUD_INPUT, input.type)
            assertEquals(
                HudInputKinds.NEWEST,
                input.body.jsonObject["kind"]
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals(
                HudInputSources.TOUCHPAD,
                input.body.jsonObject["source"]
                    ?.jsonPrimitive
                    ?.content,
            )

            assertTrue(link.sendGesture(Gesture.SWIPE_FORWARD, HudInputSources.RING))
            val ring = ProtocolJson.decode(carrier.sent.last())
            assertEquals(
                HudInputKinds.OLDER,
                ring.body.jsonObject["kind"]
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals(
                HudInputSources.RING,
                ring.body.jsonObject["source"]
                    ?.jsonPrimitive
                    ?.content,
            )

            link.stop()
            assertEquals(LinkState.Idle, link.state.value)
        }

    @Test
    fun `answers one probe and allows binary only for the matching ready Core and stream`() =
        runTest {
            val carrier = FakeCarrier()
            val link = HudLink("3.0.0-dev", backgroundScope, { carrier })
            link.start()
            advanceTimeBy(1)
            carrier.probe(1, "stream-1")
            advanceTimeBy(1)
            assertTrue(carrier.media.isEmpty())

            carrier.greet("core-1")
            advanceTimeBy(1)
            carrier.probe(2, "stream-1")
            carrier.probe(3, "stream-1")
            advanceTimeBy(1)
            assertTrue(carrier.media.single().binary != null)

            carrier.media.clear()
            assertTrue(link.sendHudMediaFrame(sampleFrame("stream-1"), preferBinary = true))
            assertTrue(carrier.media.isNotEmpty())
            assertTrue(carrier.media.all { it.binary != null })

            carrier.media.clear()
            assertTrue(link.sendHudMediaFrame(sampleFrame("stream-2"), preferBinary = true))
            assertTrue(carrier.media.isNotEmpty())
            assertTrue(carrier.media.all { it.binary == null })

            carrier.greet("core-2")
            advanceTimeBy(1)
            carrier.media.clear()
            assertTrue(link.sendHudMediaFrame(sampleFrame("stream-1"), preferBinary = true))
            assertTrue(carrier.media.isNotEmpty())
            assertTrue(carrier.media.all { it.binary == null })

            link.stop()
            assertFalse(link.sendHudMediaFrame(sampleFrame("stream-1"), preferBinary = true))
        }

    @Test
    fun `restarts in text when native binary send fails and keeps the stream on text`() =
        runTest {
            val carrier = FakeCarrier()
            val link = HudLink("3.0.0-dev", backgroundScope, { carrier })
            link.start()
            advanceTimeBy(1)
            carrier.greet("core-1")
            advanceTimeBy(1)
            carrier.probe(2, "stream-1")
            advanceTimeBy(1)

            carrier.media.clear()
            carrier.binarySendsLeft = 1
            val frame = sampleFrame("stream-1")
            assertTrue(link.sendHudMediaFrame(frame, preferBinary = true))
            assertEquals(2, carrier.media.count { it.binary != null })
            assertEquals(
                HudMediaProtocol.frameParts(frame, binary = false)?.map { it.text },
                carrier.media.filter { it.binary == null }.map { it.text },
            )

            carrier.media.clear()
            assertTrue(link.sendHudMediaFrame(sampleFrame("stream-1", requestId = 2), preferBinary = true))
            assertTrue(carrier.media.isNotEmpty())
            assertTrue(carrier.media.all { it.binary == null })
            link.stop()
        }

    @Test
    fun `camera commands and replies are bound to the Ready peer`() =
        runTest {
            val carrier = FakeCarrier()
            val link = HudLink("3.0.0-dev", backgroundScope, { carrier })
            val commands = mutableListOf<ReadyHudCameraCommand>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                link.cameraCommands.collect { commands += it }
            }
            link.start()
            advanceTimeBy(1)
            carrier.greet("core-1")
            val start = HudMediaCommand.Start("stream-1", fast = true)
            carrier.fromCore(
                HudMediaProtocol.CAMERA_COMMAND,
                4,
                checkNotNull(HudMediaProtocol.encodeCommand(start)),
            )
            advanceTimeBy(1)
            val first = link.state.value as LinkState.Ready
            assertEquals(ReadyHudCameraCommand(first, 4, start), commands.single())
            assertTrue(commands.single().ready === first)

            val status = HudMediaStatus("stream-1", HudMediaState.STARTED)
            assertTrue(link.sendCameraStatus(first, status))
            val outgoing = ProtocolJson.decode(carrier.sent.last())
            assertEquals(HudMediaProtocol.CAMERA_STATUS, outgoing.type)
            assertEquals(status, HudMediaProtocol.readStatus(outgoing.body))

            carrier.greet("core-2")
            advanceTimeBy(1)
            assertFalse(link.sendCameraStatus(first, status))
            assertFalse(link.sendHudMediaFrame(sampleFrame("stream-1"), preferBinary = false, expectedReady = first))
            link.stop()
        }

    private fun sampleFrame(
        streamId: String,
        requestId: Int = 1,
    ): HudMediaFrame =
        HudMediaFrame(
            metadata =
                HudMediaMetadata(
                    streamId = streamId,
                    requestId = requestId,
                    sceneRevision = 1,
                    captureTimeNs = 42L,
                    ageAtSendMs = 0L,
                    detail = false,
                    upright = true,
                ),
            jpeg = ByteArray(6_000) { (it % 251).toByte() },
        )
}
