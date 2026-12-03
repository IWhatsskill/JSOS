package com.jsos.design.watch.render

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.Message
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.TopStrip
import com.jsos.design.watch.components.WatchCaption
import com.jsos.design.watch.components.WatchScaffold
import com.jsos.design.watch.components.WatchStatus
import com.jsos.design.watch.components.WatchTitle
import com.jsos.design.watch.screens.WatchTone

/**
 * Renders Core's conversation document on the round watch face. It is the same document the
 * glasses get, read for a screen the size of a coin: the session and the pulse at the top, the
 * newest answer below it, and whatever came before as one quiet line.
 */
@Composable
fun WatchDocumentView(document: HudDocument) {
    val nodes = flatten(document.root)
    val strip = nodes.filterIsInstance<TopStrip>().firstOrNull()
    val messages = nodes.filterIsInstance<Message>()
    WatchScaffold {
        WatchTitle(strip?.let { session(it.meta) } ?: "JSOS")
        WatchStatus(label = strip?.pulse?.label() ?: "…", tone = strip?.pulse.tone())
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            messages.takeLast(MAX_LINES).forEach { WatchCaption("${it.label}: ${it.text}") }
        }
    }
}

private const val MAX_LINES = 2

private fun flatten(node: HudNode): List<HudNode> =
    when (node) {
        is Panel -> node.children.flatMap(::flatten)
        else -> listOf(node)
    }

/** The meta line reads "[OK] | SESSION | 21:11"; only the session fits on the watch. */
private fun session(meta: String): String = meta.split('|').getOrNull(1)?.trim() ?: meta

private fun Pulse.label(): String =
    when (this) {
        Pulse.READY -> "READY"
        Pulse.THINK -> "THINK"
        Pulse.LIVE -> "LIVE"
        Pulse.LISTEN -> "LISTEN"
        Pulse.DONE -> "DONE"
        Pulse.ERROR -> "OFFLINE"
        Pulse.LOAD -> "LOAD"
        Pulse.WAKE -> "WAKE"
        Pulse.HEAR -> "HEAR"
    }

private fun Pulse?.tone(): WatchTone =
    when (this) {
        Pulse.READY, Pulse.DONE -> WatchTone.Ok
        Pulse.THINK, Pulse.LOAD -> WatchTone.Busy
        Pulse.LIVE, Pulse.LISTEN, Pulse.WAKE, Pulse.HEAR -> WatchTone.Live
        Pulse.ERROR -> WatchTone.Error
        null -> WatchTone.Off
    }
