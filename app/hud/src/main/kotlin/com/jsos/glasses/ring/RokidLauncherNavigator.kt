package com.jsos.glasses.ring

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.GestureResultCallback
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * On Rokid's home screen each ring swipe moves the carousel one step in input order.
 * Other launcher pages scroll, and a tap opens the app nearest the carousel's centre.
 */
internal class RokidLauncherNavigator(
    private val service: AccessibilityService,
    private val gestures: RingGestureDispatcher,
    private val log: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val swipes = NativeLauncherSwipes()
    private val drainSwipes = Runnable(::drainQueue)
    private var swipeWindow: NativeRingWindow? = null
    private var swipeTimeout: Runnable? = null
    private var nextSwipeAt = 0L

    fun isActive(): Boolean = findAppCarousel()?.isVisibleToUser == true || findViewPager() != null

    fun hasVisibleAppCarousel(): Boolean = findAppCarousel()?.isVisibleToUser == true

    fun move(forward: Boolean) {
        val root = service.rootInActiveWindow
        val carousel = findAppCarousel(root)
        val window = root?.nativeRingWindow()
        if (carousel?.isVisibleToUser == true && window != null) {
            if (swipeWindow != window) {
                cancelSwipes()
                swipeWindow = window
            }
            swipes.enqueue(forward)
            drainQueue()
            return
        }
        cancelSwipes()
        if (!findViewPager(root).scroll(forward) && !scrollTree(root, forward, TraversalBudget())) {
            log("ring launcher page did not scroll forward=$forward")
        }
    }

    fun activateCenter(): Boolean = pressCenter(longPress = false)

    fun longPressCenter(): Boolean = pressCenter(longPress = true)

    private fun pressCenter(longPress: Boolean): Boolean {
        val carousel = findAppCarousel()
        if (carousel != null && carousel.isVisibleToUser && pressCenterNode(carousel, longPress)) return true
        val target =
            findClickableNearestCenter(service.rootInActiveWindow) ?: findFocusedClickable(service.rootInActiveWindow)
        if (target == null) {
            val metrics = service.resources.displayMetrics
            val x = metrics.widthPixels / 2f
            val y = metrics.heightPixels * 0.32f
            if (longPress) gestures.longPress(x, y) else gestures.tap(x, y)
            return true
        }
        val action = if (longPress) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (target.performAction(action)) return true
        val rect = Rect().also(target::getBoundsInScreen)
        if (rect.isEmpty) return false
        if (longPress) {
            gestures.longPress(rect.centerX().toFloat(), rect.centerY().toFloat())
        } else {
            gestures.tap(rect.centerX().toFloat(), rect.centerY().toFloat())
        }
        return true
    }

    private fun pressCenterNode(
        carousel: AccessibilityNodeInfo,
        longPress: Boolean,
    ): Boolean {
        val target = findClickableNearestCenter(carousel)
        val action = if (longPress) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (target != null) {
            if (target.performAction(action)) {
                log("ring launcher app activated long=$longPress")
                return true
            }
            val rect = Rect().also(target::getBoundsInScreen)
            if (!rect.isEmpty) {
                if (longPress) {
                    gestures.longPress(rect.centerX().toFloat(), rect.centerY().toFloat())
                } else {
                    gestures.tap(rect.centerX().toFloat(), rect.centerY().toFloat())
                }
                return true
            }
        }
        val bounds = Rect().also(carousel::getBoundsInScreen)
        if (bounds.isEmpty) return false
        if (longPress) {
            gestures.longPress(bounds.centerX().toFloat(), bounds.centerY().toFloat())
        } else {
            gestures.tap(bounds.centerX().toFloat(), bounds.centerY().toFloat())
        }
        return true
    }

    private fun findAppCarousel(root: AccessibilityNodeInfo? = service.rootInActiveWindow): AccessibilityNodeInfo? =
        findByViewId(root, APP_RECYCLER_ID, TraversalBudget())

    private fun findViewPager(root: AccessibilityNodeInfo? = service.rootInActiveWindow): AccessibilityNodeInfo? =
        findByViewId(root, VIEWPAGER_ID, TraversalBudget())?.takeIf { it.isVisibleToUser }

    private fun findByViewId(
        node: AccessibilityNodeInfo?,
        viewId: String,
        budget: TraversalBudget,
    ): AccessibilityNodeInfo? {
        if (node == null || budget.exhausted()) return null
        budget.visit()
        if (node.viewIdResourceName == viewId) return node
        for (index in 0 until node.childCount) {
            if (budget.exhausted()) break
            findByViewId(node.getChild(index), viewId, budget)?.let { return it }
        }
        return null
    }

    private fun findFocusedClickable(
        node: AccessibilityNodeInfo?,
        budget: TraversalBudget = TraversalBudget(),
    ): AccessibilityNodeInfo? {
        if (node == null || budget.exhausted()) return null
        budget.visit()
        if ((node.isAccessibilityFocused || node.isFocused) && node.isClickable && node.isEnabled &&
            node.isVisibleToUser
        ) return node
        for (index in 0 until node.childCount) {
            if (budget.exhausted()) break
            findFocusedClickable(node.getChild(index), budget)?.let { return it }
        }
        return null
    }

    private fun findClickableNearestCenter(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        collectAppIcons(root, nodes, TraversalBudget())
        val metrics = service.resources.displayMetrics
        val centerX = metrics.widthPixels / 2f
        return nodes.minByOrNull { node ->
            val rect = Rect().also(node::getBoundsInScreen)
            abs(rect.centerX() - centerX) + abs(rect.centerY() - metrics.heightPixels * 0.31f) * 0.4f
        }
    }

    /** App icons sit in the carousel band: centre 135-270 px down, 55-130 px wide and high. */
    private fun collectAppIcons(
        node: AccessibilityNodeInfo?,
        out: MutableList<AccessibilityNodeInfo>,
        budget: TraversalBudget,
    ) {
        if (node == null || budget.exhausted()) return
        budget.visit()
        val rect = Rect().also(node::getBoundsInScreen)
        val inBand = rect.centerY() in 135..270
        val iconLike = rect.width() in 55..130 && rect.height() in 55..130
        if (inBand && iconLike && node.isVisibleToUser && node.isClickable && node.isEnabled) out += node
        for (index in 0 until node.childCount) collectAppIcons(node.getChild(index), out, budget)
    }

    fun cancelSwipes() {
        handler.removeCallbacks(drainSwipes)
        swipeTimeout?.let(handler::removeCallbacks)
        swipeTimeout = null
        swipeWindow = null
        nextSwipeAt = 0L
        swipes.clear()
    }

    private fun drainQueue() {
        handler.removeCallbacks(drainSwipes)
        if (!swipes.hasPending) return
        if (nextSwipeAt > SystemClock.uptimeMillis()) {
            handler.postAtTime(drainSwipes, nextSwipeAt)
            return
        }
        val step = swipes.start() ?: return
        val root = service.rootInActiveWindow
        val carousel = findAppCarousel(root)
        if (swipeWindow == null || root?.nativeRingWindow() != swipeWindow || carousel?.isVisibleToUser != true) {
            cancelSwipes()
            return
        }
        val timeout = Runnable { finishStep(step) }
        swipeTimeout = timeout
        handler.postDelayed(timeout, STEP_DURATION_MS + STEP_SAFETY_MS)
        val submitted = dispatchSwipe(carousel, step.forward, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = finishStep(step)

            override fun onCancelled(gestureDescription: GestureDescription?) = finishStep(step)
        })
        if (!submitted) finishStep(step)
    }

    private fun finishStep(step: NativeLauncherSwipes.Step) {
        if (!swipes.finish(step)) return
        swipeTimeout?.let(handler::removeCallbacks)
        swipeTimeout = null
        nextSwipeAt = SystemClock.uptimeMillis() + STEP_QUEUE_GAP_MS
        if (swipes.hasPending) handler.postAtTime(drainSwipes, nextSwipeAt)
    }

    private fun dispatchSwipe(
        carousel: AccessibilityNodeInfo,
        forward: Boolean,
        callback: GestureResultCallback,
    ): Boolean {
        val metrics = service.resources.displayMetrics
        val bounds = Rect().also(carousel::getBoundsInScreen)
        val y = if (bounds.isEmpty) metrics.heightPixels * 0.31f else bounds.centerY().toFloat()
        val left = if (bounds.isEmpty) metrics.widthPixels * 0.08f else bounds.left.toFloat()
        val right = if (bounds.isEmpty) metrics.widthPixels * 0.92f else bounds.right.toFloat()
        val width = right - left
        val centerX = (left + right) * 0.5f
        val singleStep = max(metrics.widthPixels * 0.18f, width * STEP_FRACTION)
        val distance = min(width * 0.88f, singleStep)
        val startX = if (forward) centerX + distance * 0.5f else centerX - distance * 0.5f
        val endX = if (forward) centerX - distance * 0.5f else centerX + distance * 0.5f
        val path =
            Path().apply {
                moveTo(startX, y)
                lineTo(endX, y)
            }
        val gesture =
            GestureDescription
                .Builder()
                .addStroke(
                    GestureDescription.StrokeDescription(path, 0, STEP_DURATION_MS),
                ).build()
        val submitted = service.dispatchGesture(gesture, callback, null)
        log("ring launcher swipe forward=$forward submitted=$submitted")
        return submitted
    }

    private companion object {
        const val APP_RECYCLER_ID = "com.rokid.os.sprite.launcher:id/app_recycler"
        const val VIEWPAGER_ID = "com.rokid.os.sprite.launcher:id/viewpager"
        const val STEP_FRACTION = 0.27f
        const val STEP_DURATION_MS = 220L
        const val STEP_QUEUE_GAP_MS = 45L
        const val STEP_SAFETY_MS = 420L
    }
}
