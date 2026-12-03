package com.jsos.glasses.ring

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/**
 * A walk over the accessibility tree has to stay quick on the glasses: at most 90 nodes and 55 ms
 * per walk (JSOS 2.x values), so a slow app never stalls the ring.
 */
internal class TraversalBudget {
    private val deadline = SystemClock.uptimeMillis() + TREE_BUDGET_MS
    private var visited = 0

    fun visit() {
        visited++
    }

    fun exhausted(): Boolean = visited >= MAX_TRAVERSED_NODES || SystemClock.uptimeMillis() > deadline

    private companion object {
        const val MAX_TRAVERSED_NODES = 90
        const val TREE_BUDGET_MS = 55L
    }
}

internal fun AccessibilityNodeInfo?.supports(actionId: Int): Boolean =
    this?.actionList?.any { it.id == actionId } == true

/** Scrolls [node] forward or back when it takes that action. */
internal fun AccessibilityNodeInfo?.scroll(forward: Boolean): Boolean {
    val node = this ?: return false
    val action =
        if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
    return (node.isScrollable || node.supports(action)) && node.performAction(action)
}

/** The first node in the tree below [node] that scrolls. */
internal fun scrollTree(
    node: AccessibilityNodeInfo?,
    forward: Boolean,
    budget: TraversalBudget,
): Boolean {
    if (node == null || budget.exhausted()) return false
    budget.visit()
    if (node.scroll(forward)) return true
    for (index in 0 until node.childCount) {
        if (scrollTree(node.getChild(index), forward, budget)) return true
    }
    return false
}
