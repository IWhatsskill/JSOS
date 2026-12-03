package com.jsos.glasses

import com.jsos.core.hud.document.HudDocument
import com.jsos.core.hud.document.HudNode
import com.jsos.core.hud.document.ListPanel
import com.jsos.core.hud.document.MenuBar
import com.jsos.core.hud.document.Panel
import com.jsos.core.hud.document.StagedInput
import com.jsos.core.protocol.HudTalkFrame
import com.jsos.core.protocol.HudTalkReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Main-thread owner. Re-arm an earlier deadline only; incoming audio never queues rendering jobs. */
internal class HudTalkDisplay(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
) {
    private val receiver = HudTalkReceiver()
    private val _frames = MutableStateFlow<HudTalkFrame?>(null)
    val frames = _frames.asStateFlow()
    private var lastAt = 0L
    private var scheduled = Long.MAX_VALUE
    private var timer: Job? = null

    fun bind(core: String, hud: String) {
        receiver.bind(core, hud)
        update(clock())
    }

    fun accept(frame: HudTalkFrame) {
        val now = clock()
        if (!receiver.accept(frame, now)) return
        lastAt = now
        update(now)
    }

    fun refresh() {
        val now = clock()
        receiver.expire(now)
        update(now)
    }

    private fun update(now: Long) {
        val frame = receiver.current
        _frames.value = frame
        if (frame == null) {
            timer?.cancel()
            timer = null
            scheduled = Long.MAX_VALUE
            return
        }
        val timeout = if (frame.speaking) HudTalkReceiver.MOUTH_TIMEOUT_MS else HudTalkReceiver.PRESENT_TIMEOUT_MS
        val due = lastAt + timeout
        if (scheduled <= due) return
        timer?.cancel()
        scheduled = due
        timer = scope.launch {
            delay((due - now).coerceAtLeast(1L))
            scheduled = Long.MAX_VALUE
            timer = null
            refresh()
        }
    }
}

/** The document here already includes pending local navigation predictions. */
internal fun mayShowTalkVisual(document: HudDocument?, resumed: Boolean, dark: Boolean, camera: Boolean, wake: Boolean): Boolean {
    if (!resumed || dark || camera) return false
    val root = document?.root as? Panel ?: return false
    return root.talkVisual && (!wake || root.readingVisual) && !root.blocksTalkVisual()
}

private fun HudNode.blocksTalkVisual(): Boolean = when (this) {
    // Includes alert cards (approval/question) as well as picker rows, even in a nested panel.
    is ListPanel, is StagedInput -> true
    is MenuBar -> selected >= 0
    is Panel -> children.any { it.blocksTalkVisual() }
    else -> false
}
