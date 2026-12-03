package com.jsos.phone.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.core.graphics.get
import com.jsos.core.openclaw.OpenClawClient
import java.nio.ByteBuffer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject

internal data class BrowserPicture(val bitmap: Bitmap, val width: Int, val height: Int, val url: String)

/** Sample the small area actually touched. Animation elsewhere does not invalidate a tap. */
internal fun BrowserPicture.stillShowsTap(next: BrowserPicture?, x: Int, y: Int): Boolean {
    if (next == null || next.url != url || next.width != width || next.height != height ||
        next.bitmap.width != bitmap.width || next.bitmap.height != bitmap.height
    ) return false
    if (next.bitmap === bitmap) return true
    val bx = (x.toLong() * bitmap.width / width).toInt()
    val by = (y.toLong() * bitmap.height / height).toInt()
    for (dx in -8..8 step 4) {
        for (dy in -8..8 step 4) {
            val px = (bx + dx).coerceIn(0, bitmap.width - 1)
            val py = (by + dy).coerceIn(0, bitmap.height - 1)
            val a = bitmap[px, py]
            val b = next.bitmap[px, py]
            for (shift in 0..16 step 8) {
                if (kotlin.math.abs(((a ushr shift) and 255) - ((b ushr shift) and 255)) > 12) return false
            }
        }
    }
    return true
}

/** OpenClaw screencast frames carry a big-endian JSON header length followed by metadata and JPEG. */
internal fun browserPictures(client: OpenClawClient, gateway: String, session: String, ticket: BrowserTicket): Flow<BrowserPicture> =
    callbackFlow {
        val listener = object : WebSocketListener() {
            private var ready = false
            private var last = 0L

            override fun onMessage(webSocket: WebSocket, text: String) {
                val valid = runCatching {
                    val meta = JSONObject(text)
                    when (meta.optString("type")) {
                        "ready" -> {
                            ready = meta.getString("targetId") == ticket.target
                            ready
                        }
                        "meta" -> ready
                        else -> false
                    }
                }.getOrDefault(false)
                if (!valid) close(IllegalStateException("Bildstream nicht verfügbar."))
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (!ready || bytes.size !in 6..4_194_304) return
                if (client.currentGatewayFingerprint != gateway || client.currentSessionKey.value != session) {
                    close()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (now - last < 120) return
                val frame = runCatching {
                    val data = bytes.toByteArray()
                    val length = ByteBuffer.wrap(data, 0, 4).int
                    require(length in 1..16_384 && length < data.size - 4)
                    val header = JSONObject(String(data, 4, length, Charsets.UTF_8))
                    val width = header.getInt("cssWidth")
                    val height = header.getInt("cssHeight")
                    require(width in 1..32_768 && height in 1..32_768)
                    val start = length + 4
                    val count = data.size - start
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(data, start, count, options)
                    require(options.outWidth in 1..2400 && options.outHeight in 1..2400)
                    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(data, start, count))
                    BrowserPicture(bitmap, width, height, header.getString("url"))
                }.getOrNull() ?: return
                last = now
                trySend(frame)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
                close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { close() }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(IllegalStateException("Bildstream unterbrochen."))
            }
        }
        val ws = client.openBrowserStream(gateway, session, ticket.path, listener)
        if (ws == null) close(IllegalStateException("Browserverbindung abgelaufen."))
        awaitClose { ws?.cancel() }
    }.conflate()
