package com.jsos.phone.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.jsos.phone.data.SidebarSections
import kotlinx.coroutines.isActive

internal enum class SidebarKind { Section, Session, Page, Tool, Status, More, Empty }
internal enum class DropZone { Before, Inside, After }

internal data class DrawerRow(
    val kind: SidebarKind,
    val id: String,
    val label: String,
    val section: String = "",
) {
    val key = "${kind.name}:$id"
    val movable: Boolean get() = kind in setOf(SidebarKind.Section, SidebarKind.Session, SidebarKind.Page, SidebarKind.Tool)
}

internal data class SidebarDrop(val source: DrawerRow, val target: DrawerRow, val zone: DropZone)
private data class MovingRow(val source: DrawerRow, val y: Float, val drop: SidebarDrop?)

internal fun sidebarDrop(source: DrawerRow, target: DrawerRow, fraction: Float): SidebarDrop? {
    if (source.key == target.key) return null
    val zone = when {
        source.kind == SidebarKind.Session && target.kind == SidebarKind.Section ->
            if (target.id in setOf(SidebarSections.PINNED, SidebarSections.RECENT) || target.id.startsWith("group:")) DropZone.Inside else return null
        source.kind != target.kind || !source.movable -> return null
        source.kind == SidebarKind.Session && fraction in 0.28f..0.72f -> DropZone.Inside
        fraction < 0.5f -> DropZone.Before
        else -> DropZone.After
    }
    return SidebarDrop(source, target, zone)
}

internal data class SidebarGesture(val modifier: Modifier, val source: String?, val drop: SidebarDrop?)

/** The list owns the pointer so dragging continues if auto-scroll recycles the original row. */
@Composable
internal fun sidebarGesture(
    list: LazyListState,
    entries: List<DrawerRow>,
    enabled: Boolean,
    filter: String,
    onDrag: (Boolean) -> Unit,
    onDrop: (SidebarDrop) -> Unit,
): SidebarGesture {
    val latest by rememberUpdatedState(remember(entries) { entries.associateBy { it.key } })
    val commit by rememberUpdatedState(onDrop)
    val dragging by rememberUpdatedState(onDrag)
    var moving by remember(list) { mutableStateOf<MovingRow?>(null) }
    val edge = with(LocalDensity.current) { 50.dp.toPx() }
    val maxSpeed = with(LocalDensity.current) { 820.dp.toPx() }

    fun hit(y: Float) = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
    fun position(source: DrawerRow, y: Float): MovingRow {
        val item = hit(y)
        val entry = item?.let { latest[it.key] }
        val drop = if (item != null && item.size > 0 && entry != null) {
            sidebarDrop(source, entry, (y - item.offset) / item.size)
        } else null
        return MovingRow(source, y, drop)
    }

    fun velocity(y: Float): Float {
        val h = list.layoutInfo.viewportSize.height
        return when {
            y < edge && list.canScrollBackward -> ((y - edge) / edge).coerceIn(-1f, 0f)
            y > h - edge && list.canScrollForward -> ((y - (h - edge)) / edge).coerceIn(0f, 1f)
            else -> 0f
        }
    }
    val direction = moving?.let { velocity(it.y).compareTo(0f) } ?: 0
    LaunchedEffect(moving?.source?.key, direction) {
        if (direction == 0) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            val row = moving ?: break
            val speed = velocity(row.y)
            val dt = ((now - last) / 1_000_000_000f).coerceAtMost(.05f)
            if (speed == 0f || list.scrollBy(maxSpeed * speed * dt) == 0f) break
            if (moving === row) moving = position(row.source, row.y)
            last = now
        }
    }

    val modifier = if (!enabled) Modifier else Modifier.pointerInput(list, filter) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val initial = latest
            val source = hit(down.position.y)?.let { initial[it.key] }?.takeIf { it.movable } ?: return@awaitEachGesture
            val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            held.consume()
            dragging(true)
            try {
                moving = position(source, held.position.y)
                // Intercept only after the hold. A normal finger scroll still belongs to the list.
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull { it.id == held.id } ?: break
                    if (event.changes.size != 1 || change.isConsumed || latest !== initial) break
                    val next = position(source, change.position.y)
                    change.consume()
                    moving = next
                    if (!change.pressed) {
                        next.drop?.let { drop ->
                            val rows = latest
                            if (rows === initial) commit(drop.copy(source = rows.getValue(source.key), target = rows.getValue(drop.target.key)))
                        }
                        break
                    }
                }
            } finally {
                moving = null
                dragging(false)
            }
        }
    }
    return SidebarGesture(modifier, moving?.source?.key, moving?.drop)
}

