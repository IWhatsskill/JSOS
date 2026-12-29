package com.jsos.phone.hud

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudDocumentLimits
import com.jsos.core.hud.document.HudValidation
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.validate

/**
 * Keep a complete reply in smaller wire blocks so the glasses can scroll it normally.
 * Leave room in the document for its headers, other recent messages, and UTF-8 encoding.
 */
internal fun splitLongHudReply(text: String): List<String> {
    val limit = HudDocumentLimits.MAX_TEXT_CHARS
    if (text.length <= limit) return listOf(text)
    val ceiling = text.length
    return buildList {
        var offset = 0
        while (offset < ceiling) {
            var end = minOf(ceiling, offset + limit - 1)
            if (end < ceiling) {
                val boundary = text.lastIndexOfAny(charArrayOf('\n', ' '), end - 1)
                if (boundary > offset + limit / 2) end = boundary + 1
                if (text[end - 1].isHighSurrogate()) end--
            }
            add(text.substring(offset, end))
            offset = end
        }
    }
}

internal data class ReplyWindow(val document: HudDocument, val page: Int, val older: Boolean)

/** Page zero ends at the newest character. Older windows have no overlap.
 * Validate the encoded document, including navigation, controls and UTF-8 bytes.
 */
internal fun HudDocument.replyWindow(requested: Int, validation: HudValidation = validate()): ReplyWindow {
    val panel = root as? Panel ?: return ReplyWindow(this, 0, false)
    val rows = panel.children.filterIsInstance<Message>()
    val full = ReplyWindow(this, 0, false)
    if (rows.size < 2 || validation == HudValidation.Valid) return full

    fun window(from: Int, end: Int, page: Int): HudDocument {
        var index = 0
        val visible = panel.children.filter {
            when (it) {
                is Message -> index++ in from until end
                is com.jsos.core.hud.document.TextBlock -> from == 0 || it.emphasis != com.jsos.core.hud.document.Emphasis.MUTED
                else -> true
            }
        }
        return copy(root = panel.copy(children = visible),
            view = if (page == 0) view else view.copy(focusLatestReply = false, historyDepth = view.historyDepth + page))
    }

    var page = 0
    var end = rows.size
    while (end > 0) {
        var low = (end - HudDocumentLimits.MAX_NODES).coerceAtLeast(0)
        var high = end
        while (low < high) {
            val mid = (low + high) / 2
            if (window(mid, end, page).validate() == HudValidation.Valid) high = mid else low = mid + 1
        }
        // An invalid control or oversized attachment must still fail validation at delivery.
        if (low == end) return full
        if (page >= requested || low == 0) return ReplyWindow(window(low, end, page), page, low > 0)
        end = low
        page++
    }
    return full
}
