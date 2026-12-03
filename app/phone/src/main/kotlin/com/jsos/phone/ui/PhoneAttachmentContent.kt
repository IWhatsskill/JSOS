package com.jsos.phone.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Base64
import androidx.core.graphics.scale
import com.jsos.core.openclaw.ImageAttachment
import com.jsos.phone.core.StagedPhoto
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

internal object PhoneAttachmentContent {
    private const val TEXT_LIMIT = 64 * 1024
    private const val PHOTO_LIMIT = 16 * 1024 * 1024

    private fun readBounded(input: InputStream, limit: Int): ByteArray = input.use {
        val out = ByteArrayOutputStream()
        val block = ByteArray(8192)
        while (true) {
            val count = it.read(block)
            if (count < 0) break
            require(out.size() + count <= limit) { "Die ausgewählte Datei ist zu groß." }
            out.write(block, 0, count)
        }
        out.toByteArray()
    }

    fun readText(input: InputStream): String {
        val bytes = readBounded(input, TEXT_LIMIT)
        require(bytes.none { it == 0.toByte() }) { "Bitte eine UTF-8-Textdatei auswählen." }
        return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            .also { require(it.isNotBlank()) { "Die Textdatei ist leer." } }
    }

    fun readPhoto(input: InputStream): StagedPhoto {
        val bytes = readBounded(input, PHOTO_LIMIT)
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = minOf(1.0, 1600.0 / max(w, h))
            decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        try {
            val jpeg = encodeJpeg(bitmap, 84)
            val scale = 64.0 / max(bitmap.width, bitmap.height)
            val thumb = bitmap.scale((bitmap.width * scale).roundToInt().coerceAtLeast(1), (bitmap.height * scale).roundToInt().coerceAtLeast(1))
            val preview = try { encodeJpeg(thumb, 65) } finally { if (thumb !== bitmap) thumb.recycle() }
            return StagedPhoto(ImageAttachment(jpeg, "phone-photo.jpg"), preview)
        } finally {
            bitmap.recycle()
        }
    }

    private fun encodeJpeg(bitmap: Bitmap, quality: Int): String {
        val out = ByteArrayOutputStream()
        require(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "Das Foto konnte nicht vorbereitet werden." }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
