package com.jsos.glasses

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudLayouts
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.Pulse
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.hud.document.TopStrip
import com.jsos.core.protocol.Gesture
import com.jsos.design.hud.render.ChatHeightMode
import com.jsos.design.hud.render.ChatPanelSize

/** The local height editor belongs to one visibly rendered normal chat on one Core connection. */
internal data class ChatHeightTarget(val peer: String, val window: Long)

internal fun HudDocument.chatHeightTarget(peer: String?): ChatHeightTarget? {
    if (peer.isNullOrEmpty() || !view.chatHeightControl || view.windowId <= 0 ||
        !HudLayouts.isRokidConversation(view.layout)) return null
    val panel = root as? Panel ?: return null
    val top = panel.children.firstOrNull() as? TopStrip ?: return null
    if (panel.outlined || panel.children.any { it is MenuBar || it is ListPanel || it is StagedInput } ||
        top.pulse == Pulse.HEAR || top.pulse == Pulse.LISTEN || top.pulse == Pulse.LIVE) return null
    return ChatHeightTarget(peer, view.windowId)
}

internal class ChatHeightEditor(
    initial: ChatPanelSize,
    private val save: (ChatPanelSize) -> Unit,
) {
    private var target: ChatHeightTarget? = null
    private var confirmed = initial
    var size by mutableStateOf(initial)
        private set
    var mode by mutableStateOf(ChatHeightMode.CHAT)
        private set

    fun show(next: ChatHeightTarget?) {
        if (target == next) return
        cancel()
        target = next
    }

    /** Abandon any unfinished adjustment, including when another surface takes the foreground. */
    fun cancel() {
        size = confirmed
        mode = ChatHeightMode.CHAT
    }

    fun ring(gesture: Gesture, startedOn: ChatHeightTarget?, atEnd: Boolean): Boolean {
        if (target == null || startedOn != target) return false
        when (mode) {
            ChatHeightMode.CHAT -> {
                if (gesture != Gesture.SWIPE_BACKWARD || !atEnd) return false
                mode = ChatHeightMode.FOCUSED
            }
            ChatHeightMode.FOCUSED -> when (gesture) {
                Gesture.TAP -> mode = ChatHeightMode.EDITING
                Gesture.SWIPE_FORWARD -> cancel()
                else -> { cancel(); return false } // Continue into Apps/input, or run the usual voice action.
            }
            ChatHeightMode.EDITING -> when (gesture) {
                Gesture.SWIPE_FORWARD -> step(1)
                Gesture.SWIPE_BACKWARD -> step(-1)
                Gesture.TAP -> {
                    if (confirmed != size) {
                        save(size)
                        confirmed = size
                    }
                    mode = ChatHeightMode.CHAT
                }
                Gesture.DOUBLE_TAP -> cancel()
                else -> { cancel(); return false }
            }
        }
        return true
    }

    private fun step(delta: Int) {
        val steps = ChatPanelSize.entries
        size = steps[(size.ordinal + delta).coerceIn(0, steps.lastIndex)]
    }
}
