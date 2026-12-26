package com.jsos.glasses

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jsos.core.protocol.DarkAction
import com.jsos.core.protocol.DarkChoice
import com.jsos.core.protocol.DarkControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class DarkCarousel(private val scope: CoroutineScope, private val now: () -> Long = SystemClock::elapsedRealtime) {
    var focus by mutableStateOf<DarkAction?>(null)
        private set
    private var expires = 0L
    private var timer: Job? = null

    fun swipe(forward: Boolean) {
        val options = DarkAction.entries
        val current = focus?.takeIf { now() < expires }
        focus = if (current == null) DarkAction.LIGHT else {
            options[(current.ordinal + if (forward) 1 else options.size - 1) % options.size]
        }
        expires = now() + 5_000L
        timer?.cancel()
        timer = scope.launch { delay(5_000L); close() }
    }

    fun tap(state: DarkControls?, light: () -> Unit): DarkChoice? {
        val action = focus?.takeIf { now() < expires }
        close()
        if (action == null) return null
        if (action == DarkAction.LIGHT) {
            light()
            return null
        }
        return state?.let { DarkChoice(it.token, action).takeIf(it::permits) }
    }

    fun close() {
        focus = null
        timer?.cancel()
        timer = null
    }
}

internal fun darkMicrophoneVisible(state: DarkControls?): Boolean = state?.mic == true

@Composable
internal fun DarkMenu(
    focus: DarkAction?,
    state: DarkControls?,
    text: (Int) -> String,
) {
    Box(Modifier.fillMaxSize()) {
        if (darkMicrophoneVisible(state)) {
            Canvas(Modifier.fillMaxSize()) { drawCircle(Color.Green, 3.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width - 18.dp.toPx(), 20.dp.toPx())) }
        }
        if (focus != null) {
            val label = when (focus) {
                DarkAction.LIGHT -> R.string.dark_light
                DarkAction.LISTEN -> R.string.dark_listen
                DarkAction.READ -> R.string.dark_read
                DarkAction.STOP -> R.string.dark_stop
                DarkAction.QUIET -> R.string.dark_quiet
            }
            val status = when {
                focus == DarkAction.LIGHT -> ""
                state == null -> text(R.string.dark_offline)
                focus == DarkAction.STOP -> text(if (state.stopping) R.string.dark_active else R.string.dark_idle)
                else -> {
                    val enabled = when (focus) {
                        DarkAction.LISTEN -> state.listening
                        DarkAction.READ -> state.reading
                        else -> state.quiet
                    }
                    text(if (enabled) R.string.dark_on else R.string.dark_off)
                }
            }
            val ink = if (state == null && focus != DarkAction.LIGHT) Color(0xff00b900) else Color.Green
            Text("‹   " + text(label) + "   ›", Modifier.align(Alignment.Center).padding(horizontal = 12.dp), color = ink, fontSize = 21.sp)
            if (status.isNotEmpty()) Text(status, Modifier.align(Alignment.Center).padding(top = 80.dp), color = ink, fontSize = 16.sp)
        }
    }
}
