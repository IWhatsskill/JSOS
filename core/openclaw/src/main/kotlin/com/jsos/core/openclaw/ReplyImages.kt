package com.jsos.core.openclaw

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val MAX_BYTES = 6 * 1024 * 1024
private const val MAX_ENCODED = (MAX_BYTES / 3) * 4
private const val MAX_IMAGES = 4
private val formats = setOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif", "image/avif")

/** Never include binary data or private artifact identifiers in diagnostic strings. */
@ConsistentCopyVisibility
data class ReplyImage internal constructor(internal val data: String?, internal val artifactId: String?) {
    override fun toString(): String = "ReplyImage"
}

// An absolute image directive can survive alongside the gateway's projected attachment.
// Keep the original text for history identity, updates, and queue reconciliation.
private val imageDirective = Regex(
    """ {0,3}MEDIA:[ \t]*(?:file://)?/(?!/)[^\r\n:<>?#]+[.](?:png|jpe?g|webp|gif|avif)[ \t]*""",
    RegexOption.IGNORE_CASE,
)
private val partialDirective = Regex(""" {0,3}MEDIA:[ \t]*(?:file://)?/(?!/)[^\r\n:<>?#]*""", RegexOption.IGNORE_CASE)
private val codeFence = Regex("""^ {0,3}([`]{3,}|~{3,})""")

/** Speech passes no fallback. A missing attachment gets a localized note only on screen. */
fun ChatMessage.presentedText(missing: String = "", streaming: Boolean = false): String {
    if (role != Role.Assistant || !content.contains("MEDIA:", ignoreCase = true)) return content
    val lines = content.lines()
    val shown = ArrayList<String>(lines.size)
    var fence = ""
    var hidden = false
    var imageIndex = 0
    var noted = false
    var afterImage = false
    for ((index, line) in lines.withIndex()) {
        val marker = codeFence.find(line)?.groupValues?.get(1)
        if (marker != null) {
            if (fence.isEmpty()) {
                fence = marker
            } else if (marker.startsWith(fence) && line.trim() == marker) {
                fence = ""
            }
        }
        if (fence.isEmpty() && (imageDirective.matches(line) ||
                (streaming && index == lines.lastIndex && partialDirective.matches(line)))
        ) {
            hidden = true
            if (imageIndex >= images.size && !streaming && missing.isNotBlank() && !noted) {
                shown.add(missing)
                noted = true
                afterImage = false
            } else {
                afterImage = true
            }
            imageIndex++
            continue
        }
        if (afterImage && line.isBlank() && shown.lastOrNull().isNullOrBlank()) continue
        afterImage = false
        shown.add(line)
    }
    if (!hidden) return content
    if (afterImage) while (shown.lastOrNull()?.isBlank() == true) shown.removeAt(shown.lastIndex)
    return shown.joinToString("\n")
}

private fun String.isImageType(): Boolean = substringBefore(';').trim().lowercase() in formats

private fun imageBlock(part: JsonObject): ReplyImage? {
    val type = part.string("type")?.lowercase()
    if (type !in setOf("image", "image_url", "input_image", "output_image")) return null
    val source = part.objectOrNull("source")
    val mime = part.string("mimeType") ?: part.string("mime_type") ?: source.string("media_type") ?: source.string("mimeType")
    if (mime != null && !mime.isImageType()) return null
    val id = part.string("artifactId")?.takeIf { it.length <= 512 && it.none(Char::isISOControl) }
    val raw = part.string("data") ?: part.string("base64") ?: source.string("data")
        ?: part.objectOrNull("image_url").string("url") ?: part.string("image_url") ?: part.string("url")
    if (raw != null && raw.length <= MAX_ENCODED + 80) {
        val data = when {
            raw.startsWith("data:", ignoreCase = true) -> {
                val header = raw.substringBefore(',')
                if (!header.endsWith(";base64", true) || !header.drop(5).isImageType()) null else raw.substringAfter(',', "")
            }
            part["data"] != null || part["base64"] != null || source?.get("data") != null -> raw
            else -> null
        }
        if (!data.isNullOrBlank() && data.length <= MAX_ENCODED && !data.contains("://")) return ReplyImage(data, null)
    }
    return id?.let { ReplyImage(null, it) }
}

internal fun replyImages(message: JsonObject?): List<ReplyImage> {
    if (message == null || message.string("role")?.let { it != "assistant" } == true) return emptyList()
    val content = message["content"]
    val blocks = when (content) {
        is JsonArray -> content.asSequence().filterIsInstance<JsonObject>()
        is JsonObject -> sequenceOf(content)
        else -> emptySequence()
    }
    return (blocks + message.arrayOrNull("attachments").orEmpty().asSequence().filterIsInstance<JsonObject>())
        .mapNotNull(::imageBlock).distinct().take(MAX_IMAGES).toList()
}

internal fun decodeReplyImage(data: String): ByteArray? {
    if (data.isEmpty() || data.length > MAX_ENCODED) return null
    return try {
        Base64.getDecoder().decode(data).takeIf { it.isNotEmpty() && it.size <= MAX_BYTES }
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Only an outgoing media ticket issued by the selected gateway can trigger HTTP. */
internal fun replyTicketUrl(socketUrl: String, ticket: String): String? {
    if (ticket.length > 8192) return null
    val uri = runCatching { URI(ticket) }.getOrNull() ?: return null
    val path = uri.rawPath ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null || uri.rawFragment != null ||
        !path.startsWith("/api/chat/media/outgoing/") || path != uri.normalize().rawPath ||
        Regex("""(?i)%2e|%2f|%5c|%25""").containsMatchIn(path)
    ) return null
    val keys = uri.rawQuery?.split('&')?.filter { it.substringBefore('=') == "mediaTicket" } ?: return null
    if (keys.singleOrNull()?.substringAfter('=', "")?.isNotBlank() != true) return null
    val endpoint = runCatching { URI(socketUrl) }.getOrNull() ?: return null
    if (endpoint.host == null || endpoint.rawUserInfo != null || endpoint.scheme !in setOf("ws", "wss")) return null
    return GatewayUrl.originUrl(socketUrl) + endpoint.rawPath.orEmpty().trimEnd('/') + ticket
}

private suspend fun Call.imageBytes(): ByteArray? = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

        override fun onResponse(call: Call, response: Response) {
            val result = runCatching {
                response.use {
                    val body = it.body
                    if (!it.isSuccessful || it.header("Content-Type")?.isImageType() != true ||
                        body.contentLength() > MAX_BYTES
                    ) return@use null
                    val input = body.byteStream()
                    val buffer = ByteArray(16384)
                    val output = ByteArrayOutputStream()
                    while (continuation.isActive) {
                        val count = input.read(buffer)
                        if (count == -1) return@use output.toByteArray().takeIf { bytes -> bytes.isNotEmpty() }
                        if (output.size() + count > MAX_BYTES) return@use null
                        output.write(buffer, 0, count)
                    }
                    null
                }
            }.getOrNull()
            continuation.resume(result)
        }
    })
}

/** Only a small, in-memory cache for repeated phone/HUD reads of the same selected message. */
internal class ReplyImageLoader(
    http: OkHttpClient,
    private val headers: (String) -> Map<String, String>,
) {
    private val transport by lazy {
        http.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(15, TimeUnit.SECONDS).build()
    }
    private val serial = Mutex()
    private val recent = linkedMapOf<Pair<String, String>, ByteArray>()
    private var selection: String? = null

    suspend fun load(
        client: OpenClawClient,
        gateway: String,
        session: String,
        stamp: String,
        socketUrl: String,
        messageId: String,
        image: ReplyImage,
        agent: String?,
    ): ByteArray? = withContext(Dispatchers.IO) {
        fun current(): Boolean = client.currentGatewayFingerprint == gateway && client.currentSessionKey.value == session &&
            client.selectionStamp == stamp && client.messages.value.any { it.id == messageId && image in it.images }
        if (!current()) return@withContext null
        image.data?.let { return@withContext decodeReplyImage(it)?.takeIf { current() } }
        val id = image.artifactId ?: return@withContext null
        serial.withLock {
            if (!current()) return@withLock null
            if (stamp != selection) {
                recent.clear()
                selection = stamp
            }
            val key = messageId to id
            recent[key]?.let { return@withLock it }
            val bytes = try {
                val result = client.requestForSession(gateway, session, "artifacts.download", buildJsonObject {
                    put("sessionKey", session)
                    put("artifactId", id)
                    agent?.let { put("agentId", it) }
                }, 15_000)
                val payload = result?.takeIf { it.ok && current() }?.payload ?: return@withLock null
                val artifact = payload.objectOrNull("artifact")
                if (artifact != null && (artifact.string("type") != "image" ||
                        artifact.string("id")?.let { it != id } == true ||
                        artifact.string("mimeType")?.isImageType() == false)
                ) return@withLock null
                val encoded = payload.string("data")
                if (encoded != null) {
                    decodeReplyImage(encoded)
                } else {
                    val url = replyTicketUrl(socketUrl, payload.string("url") ?: return@withLock null) ?: return@withLock null
                    val request = Request.Builder().url(url).header("Accept", "image/*")
                    headers(GatewayUrl.originUrl(socketUrl)).forEach { (name, value) -> request.header(name, value) }
                    if (!current()) return@withLock null
                    transport.newCall(request.build()).imageBytes()
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (bytes == null || !current()) return@withLock null
            while (recent.isNotEmpty() && (recent.size >= MAX_IMAGES || recent.values.sumOf { it.size } + bytes.size > MAX_BYTES)) {
                recent.remove(recent.keys.first())
            }
            recent[key] = bytes
            bytes
        }
    }
}
