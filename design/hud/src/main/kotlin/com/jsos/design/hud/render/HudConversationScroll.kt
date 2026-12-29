package com.jsos.design.hud.render

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The conversation's scroll on the glasses. The wearer moves it with swipes right here, without
 * asking the phone (JSOS 2.x scrolled the HUD itself); only at the ends does a swipe go on to
 * Core. It follows the newest entry until the wearer scrolls back, and again once they are at the
 * end. The HUD app keeps one and hands it to [HudDocumentScreen].
 */
@Stable
class HudConversationScroll {
    internal val state = ScrollState(0)

    /** Height of the conversation on screen, from the last layout. */
    internal var viewport = 0

    /** True while the newest entry is to be kept in view. */
    internal var following = true

    /** Set when older entries were put in front, so the text being read stays where it is. */
    internal var prepended = false

    var historyOpen by mutableStateOf(false)
        private set

    /** Enter the loaded history when the wearer scrolls past the top of the focused reply. */
    fun openHistory() {
        if (historyOpen) return
        historyOpen = true
        following = false
        prepended = false
    }

    internal var pageChange by mutableStateOf(0)
        private set
    internal var startAtTop = false
        private set

    /** Disjoint pages meet at their edges. Adding lines to the same page keeps the current anchor. */
    fun changeHistoryPage(previous: Int, next: Int) {
        if (previous == next) return
        if (next == 0) {
            followOnOpen()
            pageChange++
            return
        }
        if (previous == 0 && next == 1 && historyOpen) return
        historyOpen = true
        following = next > previous
        startAtTop = !following
        prepended = false
        pageChange++
    }

    /** Where the running swipes are headed; several quick ones add up. */
    private var target by mutableStateOf<Int?>(null)
    internal val ringMoving: Boolean get() = target != null

    private val position: Int get() = target ?: state.value

    val atTop: Boolean get() = position <= 0

    val atEnd: Boolean get() = position >= state.maxValue

    /** Back by most of a screen, so the last lines stay in view; false at the top already. */
    suspend fun older(): Boolean {
        if (atTop) return false
        following = false
        go(position - step())
        return true
    }

    /** On by most of a screen; false at the end already. */
    suspend fun newer(): Boolean {
        if (atEnd) {
            following = true
            return false
        }
        go(position + step())
        if (atEnd) following = true
        return true
    }

    /** The next conversation opened from the launcher starts at its newest entry. */
    fun followOnOpen() {
        startAtTop = false
        historyOpen = false
        following = true
        prepended = false
    }

    /** To the newest entry, following it again. */
    suspend fun toEnd() {
        following = true
        go(state.maxValue)
    }

    private fun step(): Int = (viewport * STEP).toInt().coerceAtLeast(1)

    private suspend fun go(to: Int) {
        val next = to.coerceIn(0, state.maxValue)
        target = next
        try {
            state.animateScrollTo(next, tween(SCROLL_MS))
        } finally {
            if (target == next) target = null
        }
    }

    private companion object {
        /** Share of the screen one swipe moves. */
        const val STEP = 0.7f
        const val SCROLL_MS = 120
    }
}
