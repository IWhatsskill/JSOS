package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.Base64

enum class ChatQueueMode(val wire: String) {
    FollowUp("followup"),
    Steer("steer"),
}

internal fun chatSendParams(
    sessionKey: String,
    requestId: String,
    text: String,
    images: List<ImageAttachment>,
    filePrefix: String,
    agentId: String? = null,
    queueMode: ChatQueueMode? = null,
): JsonObject = buildJsonObject {
    put("sessionKey", sessionKey)
    agentId?.trim()?.takeIf { it.isNotBlank() }?.let { put("agentId", it) }
    put("idempotencyKey", requestId)
    put("message", text)
    queueMode?.let { put("queueMode", it.wire) }
    if (images.isNotEmpty()) putJsonArray("attachments") {
        images.forEachIndexed { index, image ->
            val mime = detectImageMimeType(image.base64)
            val extension = if (mime == "image/webp") "webp" else "jpg"
            add(buildJsonObject {
                put("type", "image")
                put("mimeType", mime)
                put("fileName", image.fileName ?: "$filePrefix-${index + 1}.$extension")
                put("content", image.base64)
            })
        }
    }
}

private fun detectImageMimeType(base64: String): String =
    runCatching {
        val bytes = Base64.getDecoder().decode(base64.take(16))
        when {
            bytes.size >= 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
            bytes.size >= 4 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() -> "image/webp"
            bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "image/png"
            else -> "image/webp"
        }
    }.getOrDefault("image/webp")
