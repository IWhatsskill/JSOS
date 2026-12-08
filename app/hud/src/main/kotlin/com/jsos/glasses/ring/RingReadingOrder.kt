package com.jsos.glasses.ring

internal data class RingFocusBounds(val left: Int, val top: Int, val width: Int, val height: Int)

/** Group each row against its first item, then visit its controls from left to right. */
internal fun <T> ringReadingOrder(items: List<T>, boundsOf: (T) -> RingFocusBounds): List<T> {
    val positions = items.map { it to boundsOf(it) }.sortedBy { it.second.top }
    val withinRow = compareBy<Pair<T, RingFocusBounds>> { it.second.left }
        .thenBy { it.second.height }.thenBy { it.second.width }
    return buildList {
        var start = 0
        while (start < positions.size) {
            val rowTop = positions[start].second.top
            var end = start + 1
            while (end < positions.size && positions[end].second.top - rowTop <= 18) end++
            positions.subList(start, end).sortedWith(withinRow).forEach { add(it.first) }
            start = end
        }
    }
}
