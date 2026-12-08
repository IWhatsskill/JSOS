package com.jsos.glasses.ring

import android.view.accessibility.AccessibilityNodeInfo

internal data class NativeRingWindow(val id: Int, val packageName: String) {
    companion object {
        fun from(id: Int, packageName: String?): NativeRingWindow? =
            packageName?.takeIf { it.isNotBlank() && id >= 0 }?.let { NativeRingWindow(id, it) }
    }
}

internal fun AccessibilityNodeInfo.nativeRingWindow(): NativeRingWindow? =
    NativeRingWindow.from(windowId, packageName?.toString())

/** A delayed gesture belongs to the window where its first key was pressed. */
internal class NativeRingInput {
    private val pages = linkedMapOf<NativeRingWindow, String>()
    private var active: NativeRingWindow? = null
    private var sequence: NativeRingWindow? = null

    val activePage: String get() = active?.let(pages::get).orEmpty()

    fun notePage(window: NativeRingWindow, className: String) {
        pages.remove(window)
        pages[window] = className
        if (pages.size > 12) pages.remove(pages.keys.first())
    }

    fun updateWindow(window: NativeRingWindow?): Boolean {
        if (active == window) return false
        active = window
        cancelSequence()
        return true
    }

    fun beginSequence() {
        sequence = active
    }

    fun cancelSequence() {
        sequence = null
    }

    fun mayDispatch(window: NativeRingWindow?): Boolean =
        window != null && window == active && window == sequence

    fun reset() {
        pages.clear()
        active = null
        cancelSequence()
    }
}
