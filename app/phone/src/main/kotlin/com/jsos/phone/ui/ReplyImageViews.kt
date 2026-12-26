package com.jsos.phone.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.ReplyImage
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.phone.R
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

/** Decode only a sampled raster, never an arbitrary full-size image or active document. */
internal fun replyBitmap(bytes: ByteArray, maxEdge: Int): Bitmap? {
    if (maxEdge !in 1..2048 || bytes.isEmpty()) return null
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    val width = opts.outWidth
    val height = opts.outHeight
    if (width !in 1..16384 || height !in 1..16384 || width.toLong() * height > 64_000_000L ||
        opts.outMimeType !in setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif")
    ) return null
    var sample = 1
    while (maxOf(width, height) / sample > maxEdge) sample *= 2
    opts.inJustDecodeBounds = false
    opts.inSampleSize = sample
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

internal fun replyThumbnail(bytes: ByteArray): String? {
    return encodePreview(bytes, 160) ?: encodePreview(bytes, 96)
}

private fun encodePreview(bytes: ByteArray, edge: Int): String? {
    val bitmap = replyBitmap(bytes, edge) ?: return null
    return try {
        val out = ByteArrayOutputStream()
        for (quality in listOf(68, 42, 25)) {
            out.reset()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) && out.size() in 1..4095) {
                return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }
        null
    } finally {
        bitmap.recycle()
    }
}

private data class VisibleImages(
    val gateway: String,
    val session: String,
    val stamp: String,
    val rows: List<Pair<String, List<ReplyImage>>>,
)

/** Thumbnails are scoped to one selection and bounded well below the HUD document limit. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun replyThumbnails(client: OpenClawClient, connected: Flow<Boolean>): Flow<Map<String, List<String>>> =
    combine(connected, client.currentSessionKey, client.messages, client.connectionState) { linked, session, messages, state ->
        val gateway = client.currentGatewayFingerprint
        if (!linked || session == null || gateway == null || state !is com.jsos.core.openclaw.ConnectionState.Connected) {
            null
        } else {
            val rows = messages.asReversed().asSequence().filter { it.images.isNotEmpty() }.take(3)
                .map { it.id to it.images }.toList()
            VisibleImages(gateway, session, client.selectionStamp, rows)
        }
    }.distinctUntilChanged().transformLatest { selection ->
        emit(emptyMap<String, List<String>>())
        if (selection == null) return@transformLatest
        val previews = mutableMapOf<String, List<String>>()
        var budget = 22_000
        for ((id, images) in selection.rows) {
            val shown = mutableListOf<String>()
            for (image in images) {
                if (budget <= 0 || client.selectionStamp != selection.stamp) return@transformLatest
                val bytes = client.loadReplyImage(selection.gateway, selection.session, selection.stamp, id, image) ?: continue
                val preview = withContext(Dispatchers.Default) { replyThumbnail(bytes) } ?: continue
                if (preview.length > budget) continue
                if (client.selectionStamp != selection.stamp) return@transformLatest
                budget -= preview.length
                shown += preview
                previews[id] = shown.toList()
                emit(previews.toMap())
            }
            if (shown.isEmpty() && client.selectionStamp == selection.stamp) {
                // Absent means pending. Empty means the current reply has no usable preview.
                previews[id] = emptyList()
                emit(previews.toMap())
            }
        }
    }

@Composable
internal fun ReplyImageStrip(client: OpenClawClient, gateway: String, session: String, messageId: String) {
    val rows by client.messages.collectAsStateWithLifecycle()
    val current by client.currentSessionKey.collectAsStateWithLifecycle()
    val connection by client.connectionState.collectAsStateWithLifecycle()
    if (current != session || gateway != client.currentGatewayFingerprint) return
    val sources = rows.firstOrNull { it.id == messageId }?.images.orEmpty()
    val stamp = client.selectionStamp
    key(stamp, gateway, session, messageId, sources, connection) {
        Column(Modifier.fillMaxWidth()) {
            sources.forEachIndexed { index, image ->
                key(index) {
                    ReplyImageTile(index + 1) { size ->
                        client.loadReplyImage(gateway, session, stamp, messageId, image)?.let { bytes ->
                            withContext(Dispatchers.Default) { replyBitmap(bytes, size) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReplyImageTile(number: Int, load: suspend (Int) -> Bitmap?) {
    var open by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    val caption = uiString(R.string.reply_picture, number)
    val colors = JsosPhoneTheme.colors
    LaunchedEffect(attempt) {
        loading = true
        preview = load(720)
        loading = false
    }
    val picture = preview
    when {
        picture != null -> Image(
            bitmap = picture.asImageBitmap(),
            contentDescription = caption,
            contentScale = ContentScale.Fit,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                .fillMaxWidth().heightIn(min = 60.dp, max = 270.dp)
                .clip(RoundedCornerShape(14.dp)).background(colors.card)
                .clickable(role = Role.Button) { open = true },
        )
        loading -> Text(uiString(R.string.reply_picture_loading), color = colors.mutedStrong, modifier = Modifier.padding(12.dp))
        else -> TextButton(onClick = { attempt++ }) { Text(uiString(R.string.reply_picture_retry)) }
    }
    if (open && picture != null) {
        var full by remember { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(Unit) { full = load(2048) }
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Image(
                    (full ?: picture).asImageBitmap(),
                    caption,
                    Modifier.fillMaxSize().clickable { open = false },
                    contentScale = ContentScale.Fit,
                )
                TextButton(
                    onClick = { open = false },
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(18.dp)),
                ) {
                    Text(uiString(R.string.reply_picture_close), color = Color.White)
                }
            }
        }
    }
}
