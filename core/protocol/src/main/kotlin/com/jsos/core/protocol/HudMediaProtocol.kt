package com.jsos.core.protocol

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

/**
 * Optional media path on the existing glasses carrier. The link's document, input and hello
 * messages still use [LinkCarrier]. The sender reports the result of the underlying send,
 * not whether the peer received it. Listener calls may come from any thread.
 */
interface HudMediaCarrier {
    fun setHudMediaListener(listener: ((String, ByteArray?) -> Unit)?) = Unit

    suspend fun sendHudMedia(
        text: String,
        binary: ByteArray?,
    ): Boolean = false
}

@Serializable
sealed interface HudMediaCommand {
    val streamId: String

    @Serializable
    @SerialName("start")
    data class Start(
        override val streamId: String,
        val fast: Boolean,
    ) : HudMediaCommand

    @Serializable
    @SerialName("frame")
    data class Frame(
        override val streamId: String,
        val requestId: Int,
        val detail: Boolean,
        val preferBinary: Boolean,
    ) : HudMediaCommand

    @Serializable
    @SerialName("dark")
    data class Dark(
        override val streamId: String,
        val dark: Boolean,
    ) : HudMediaCommand

    @Serializable
    @SerialName("stop")
    data class Stop(
        override val streamId: String,
    ) : HudMediaCommand
}

@Serializable
data class HudMediaStatus(
    val streamId: String,
    val state: HudMediaState,
    val requestId: Int = 0,
    val sceneRevision: Int = 0,
    val stable: Boolean = false,
)

@Serializable
enum class HudMediaState {
    @SerialName("started")
    STARTED,

    @SerialName("stopped")
    STOPPED,

    @SerialName("scene")
    SCENE,

    @SerialName("frame_failed")
    FRAME_FAILED,

    @SerialName("permission_denied")
    PERMISSION_DENIED,

    @SerialName("unavailable")
    UNAVAILABLE,
}

data class HudMediaMetadata(
    val streamId: String,
    val requestId: Int,
    val sceneRevision: Int,
    val captureTimeNs: Long,
    val ageAtSendMs: Long,
    val detail: Boolean,
    val upright: Boolean,
    /** HUD camera verified capture after the fence of this exact request on its local realtime clock. */
    val capturedAfterRequest: Boolean = false,
)

data class HudMediaFrame(
    val metadata: HudMediaMetadata,
    val jpeg: ByteArray,
)

data class HudMediaWire(
    val text: String,
    val binary: ByteArray?,
)

sealed interface HudMediaPacket {
    data class ProbeAck(
        val streamId: String,
    ) : HudMediaPacket

    data class Part(
        val metadata: HudMediaMetadata,
        val index: Int,
        val total: Int,
        val binary: Boolean,
        val bytes: ByteArray,
    ) : HudMediaPacket
}

/**
 * A media packet travels directly over CXR beside the normal V2 control stream. In binary mode the
 * JPEG slice is a second Caps field. Text mode carries Base64 once, without LinkFramer wrapping it
 * again. Only the small probe request, camera commands, and statuses use a regular [Envelope].
 */
object HudMediaProtocol {
    const val PROBE_REQUEST = "hud.media.probe"
    const val CAMERA_COMMAND = "hud.media.camera.command"
    const val CAMERA_STATUS = "hud.media.camera.status"
    const val MAX_BINARY_PART_BYTES = 2_400
    const val MAX_FRAME_BYTES = 192_000

    private const val TEXT_PART_BYTES = 1_800
    private const val MAX_WIRE_CHARS = 3_072
    private const val MAX_CAPTURE_AGE_MS = 30_000L
    private const val PREFIX = "jsos.hud.media/1:"
    private const val PROBE_ACK = "probe"
    private const val FRAME_PART = "part"
    private val streamPattern = Regex("[A-Za-z0-9_-]{1,64}")

    @Serializable
    private data class Header(
        val kind: String,
        val streamId: String,
        val binary: Boolean,
        val requestId: Int = 0,
        val sceneRevision: Int = 0,
        val captureTimeNs: Long = 0,
        val ageAtSendMs: Long = 0,
        val detail: Boolean = false,
        val upright: Boolean = false,
        val index: Int = 0,
        val total: Int = 0,
        val data: String? = null,
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        @SerialName("ar") val capturedAfterRequest: Boolean = false,
    )

    fun isMedia(text: String): Boolean = text.startsWith(PREFIX)

    fun probeRequest(streamId: String): JsonElement? =
        JsonPrimitive(streamId).takeIf { streamPattern.matches(streamId) }

    fun readProbeRequest(body: JsonElement?): String? =
        (body as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(streamPattern::matches)

    fun encodeCommand(command: HudMediaCommand): JsonElement? =
        command.takeIf(::validCommand)?.let {
            ProtocolJson.codec.encodeToJsonElement(HudMediaCommand.serializer(), it)
        }

    fun readCommand(body: JsonElement?): HudMediaCommand? =
        body?.let {
            runCatching { ProtocolJson.codec.decodeFromJsonElement(HudMediaCommand.serializer(), it) }
                .getOrNull()
                ?.takeIf(::validCommand)
        }

    fun encodeStatus(status: HudMediaStatus): JsonElement? =
        status.takeIf(::validStatus)?.let {
            ProtocolJson.codec.encodeToJsonElement(HudMediaStatus.serializer(), it)
        }

    fun readStatus(body: JsonElement?): HudMediaStatus? =
        body?.let {
            runCatching { ProtocolJson.codec.decodeFromJsonElement(HudMediaStatus.serializer(), it) }
                .getOrNull()
                ?.takeIf(::validStatus)
        }

    private fun validCommand(command: HudMediaCommand): Boolean =
        streamPattern.matches(command.streamId) && (command !is HudMediaCommand.Frame || command.requestId > 0)

    private fun validStatus(status: HudMediaStatus): Boolean =
        streamPattern.matches(status.streamId) && status.sceneRevision >= 0 &&
            if (status.state == HudMediaState.FRAME_FAILED) status.requestId > 0 else status.requestId == 0

    fun probeReply(streamId: String): HudMediaWire? {
        if (!streamPattern.matches(streamId)) return null

        return HudMediaWire(
            PREFIX + ProtocolJson.codec.encodeToString(Header.serializer(), Header(PROBE_ACK, streamId, binary = true)),
            probePayload(),
        )
    }

    fun frameParts(
        frame: HudMediaFrame,
        binary: Boolean,
    ): List<HudMediaWire>? {
        if (!validMetadata(frame.metadata) || frame.jpeg.size !in 1..MAX_FRAME_BYTES) return null
        val partSize = partBytes(binary)
        val total = (frame.jpeg.size + partSize - 1) / partSize
        val meta = frame.metadata

        return List(total) { index ->
            val offset = index * partSize
            val bytes = frame.jpeg.copyOfRange(offset, minOf(offset + partSize, frame.jpeg.size))
            val header =
                Header(
                    kind = FRAME_PART,
                    streamId = meta.streamId,
                    binary = binary,
                    requestId = meta.requestId,
                    sceneRevision = meta.sceneRevision,
                    captureTimeNs = meta.captureTimeNs,
                    ageAtSendMs = meta.ageAtSendMs,
                    capturedAfterRequest = meta.capturedAfterRequest,
                    detail = meta.detail,
                    upright = meta.upright,
                    index = index,
                    total = total,
                    data = if (binary) null else Base64.getEncoder().encodeToString(bytes),
                )
            HudMediaWire(
                PREFIX + ProtocolJson.codec.encodeToString(Header.serializer(), header),
                if (binary) bytes else null,
            )
        }
    }

    fun decode(
        text: String,
        binary: ByteArray?,
    ): HudMediaPacket? {
        if (!isMedia(text) || text.length > MAX_WIRE_CHARS) return null
        if (binary != null && binary.size !in 1..MAX_BINARY_PART_BYTES) return null
        val header =
            runCatching {
                ProtocolJson.codec.decodeFromString(Header.serializer(), text.substring(PREFIX.length))
            }.getOrNull() ?: return null
        if (!streamPattern.matches(header.streamId)) return null

        return when (header.kind) {
            PROBE_ACK -> {
                if (!header.binary || header.data != null || binary == null) return null
                if (!binary.contentEquals(probePayload())) return null
                HudMediaPacket.ProbeAck(header.streamId)
            }

            FRAME_PART -> decodePart(header, binary)
            else -> null
        }
    }

    private fun decodePart(
        header: Header,
        binary: ByteArray?,
    ): HudMediaPacket.Part? {
        val bytes =
            if (header.binary) {
                if (header.data != null) return null
                binary ?: return null
            } else {
                if (binary != null) return null
                val data = header.data ?: return null
                if (data.length !in 1..MAX_BINARY_PART_BYTES) return null
                runCatching { Base64.getDecoder().decode(data) }.getOrNull() ?: return null
            }
        val metadata =
            HudMediaMetadata(
                header.streamId,
                header.requestId,
                header.sceneRevision,
                header.captureTimeNs,
                header.ageAtSendMs,
                header.detail,
                header.upright,
                capturedAfterRequest = header.capturedAfterRequest,
            )
        return HudMediaPacket.Part(metadata, header.index, header.total, header.binary, bytes)
            .takeIf(::validPart)
    }

    internal fun validPart(part: HudMediaPacket.Part): Boolean {
        if (!validMetadata(part.metadata)) return false
        val limit = partBytes(part.binary)
        val maxParts = (MAX_FRAME_BYTES + limit - 1) / limit
        if (part.total !in 1..maxParts || part.index !in 0 until part.total) return false
        if (part.bytes.size !in 1..limit) return false
        if (part.index != part.total - 1) return part.bytes.size == limit
        return (part.total - 1) * limit + part.bytes.size <= MAX_FRAME_BYTES
    }

    private fun validMetadata(metadata: HudMediaMetadata): Boolean =
        streamPattern.matches(metadata.streamId) && metadata.requestId > 0 &&
            metadata.sceneRevision >= 0 && metadata.captureTimeNs > 0 &&
            metadata.ageAtSendMs in 0L..MAX_CAPTURE_AGE_MS

    private fun partBytes(binary: Boolean): Int = if (binary) MAX_BINARY_PART_BYTES else TEXT_PART_BYTES

    private fun probePayload(): ByteArray = ByteArray(MAX_BINARY_PART_BYTES) { (it % 251).toByte() }
}

/** One frame in flight per stream. A newer request drops the old frame; late parts cannot revive it. */
class HudMediaAssembler {
    private class Pending(
        val metadata: HudMediaMetadata,
        val binary: Boolean,
        val parts: Array<ByteArray?>,
        var remaining: Int,
    )

    private var pending: Pending? = null
    private var streamId: String? = null
    private var closedRequest = 0

    fun clear() {
        pending = null
        streamId = null
        closedRequest = 0
    }

    /** The link owner serializes calls and clears the assembler when the current peer changes. */
    fun accept(part: HudMediaPacket.Part): HudMediaFrame? {
        if (!HudMediaProtocol.validPart(part)) return null
        val meta = part.metadata
        if (streamId != null && streamId != meta.streamId || meta.requestId <= closedRequest) return null
        val existing = pending
        if (existing != null && meta.requestId < existing.metadata.requestId) return null
        if (existing != null && meta.requestId == existing.metadata.requestId && existing.metadata != meta) return null

        val current =
            when {
                existing == null || meta.requestId > existing.metadata.requestId -> start(part)
                // A failed binary send can restart the same frame as text without mixing attempts.
                existing.binary && !part.binary -> start(part)
                existing.binary != part.binary || existing.parts.size != part.total -> return null
                else -> existing
            }
        val previous = current.parts[part.index]
        if (previous != null) {
            if (!previous.contentEquals(part.bytes)) {
                closedRequest = meta.requestId
                pending = null
            }
            return null
        }
        current.parts[part.index] = part.bytes.copyOf()
        current.remaining--
        if (current.remaining != 0) return null

        val size = current.parts.sumOf { it?.size ?: 0 }
        closedRequest = meta.requestId
        pending = null
        if (size !in 1..HudMediaProtocol.MAX_FRAME_BYTES) return null
        val jpeg = ByteArray(size)
        var offset = 0
        for (chunk in current.parts) {
            val bytes = checkNotNull(chunk)
            bytes.copyInto(jpeg, destinationOffset = offset)
            offset += bytes.size
        }
        return HudMediaFrame(meta, jpeg)
    }

    private fun start(part: HudMediaPacket.Part): Pending {
        streamId = part.metadata.streamId
        return Pending(part.metadata, part.binary, arrayOfNulls(part.total), part.total).also { pending = it }
    }
}
