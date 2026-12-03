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
 * The ring on Rokid's home screen (JSOS 2.x `R08LauncherNavigator`): the app carousel moves by
 * swipe gestures queued in bursts, other launcher pages scroll, a tap opens the app nearest the
 * centre of the carousel band.
 */
internal class RokidLauncherNavigator(
    private val service: AccessibilityService,
    private val gestures: RingGestureDispatcher,
    private val log: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var queuedSteps = 0
    private var queuedForward = true
    private var stepInFlight = false
    private var stepReleaseAt = 0L

    fun isActive(): Boolean = findAppCarousel()?.isVisibleToUser == true || findViewPager() != null

    fun hasVisibleAppCarousel(): Boolean = findAppCarousel()?.isVisibleToUser == true

    fun move(forward: Boolean) {
        val carousel = findAppCarousel()
        if (carousel != null && carousel.isVisibleToUser) {
            enqueueSwipes(forward, 1)
            return
        }
        if (!findViewPager().scroll(forward) && !scrollTree(service.rootInActiveWindow, forward, TraversalBudget())) {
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

    private fun findAppCarousel(): AccessibilityNodeInfo? =
        findByViewId(service.rootInActiveWindow, APP_RECYCLER_ID, TraversalBudget())

    private fun findViewPager(): AccessibilityNodeInfo? =
        findByViewId(service.rootInActiveWindow, VIEWPAGER_ID, TraversalBudget())

    private fun findByViewId(
        node: AccessibilityNodeInfo?,
        viewId: String,
        budget: TraversalBudget,
    ): AccessibilityNodeInfo? {
        if (node == null || budget.exhausted()) return null
        budget.visit()
        if (node.viewIdResourceName == viewId) return node
        for (index in 0 until node.childCount) {
            findByViewId(node.getChild(index), viewId, budget)?.let { return it }
        }
        return null
    }

    private fun findFocusedClickable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isFocused && node.isClickable && node.isEnabled) return node
        for (index in 0 until node.childCount) {
            findFocusedClickable(node.getChild(index))?.let { return it }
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

    private fun enqueueSwipes(
        forward: Boolean,
        steps: Int,
    ) {
        if (stepInFlight && queuedForward != forward) queuedSteps = 0
        queuedForward = forward
        queuedSteps = min(MAX_QUEUED_STEPS, queuedSteps + steps.coerceIn(1, MAX_QUEUED_STEPS))
        drainQueue()
    }

    private fun drainQueue() {
        if (stepInFlight || queuedSteps <= 0) return
        val carousel = findAppCarousel()
        if (carousel == null || !carousel.isVisibleToUser) {
            queuedSteps = 0
            return
        }
        val forward = queuedForward
        val burst = min(MAX_BURST_STEPS, queuedSteps)
        queuedSteps -= burst
        stepInFlight = true
        stepReleaseAt = SystemClock.uptimeMillis() + stepDuration(burst) + STEP_QUEUE_GAP_MS
        val submitted =
            dispatchSwipe(
                carousel,
                forward,
                burst,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) = finishStep()

                    override fun onCancelled(gestureDescription: GestureDescription?) = finishStep()
                },
            )
        if (!submitted) {
            stepInFlight = false
            stepReleaseAt = 0L
            queuedSteps = 0
        } else {
            handler.postDelayed(::finishStep, stepDuration(burst) + STEP_SAFETY_MS)
        }
    }

    private fun finishStep() {
        if (!stepInFlight) return
        val waitMs = stepReleaseAt - SystemClock.uptimeMillis()
        if (waitMs > 0L) {
            handler.postDelayed(::finishStep, waitMs)
            return
        }
        stepInFlight = false
        stepReleaseAt = 0L
        if (queuedSteps > 0) handler.postDelayed(::drainQueue, STEP_QUEUE_GAP_MS)
    }

    private fun dispatchSwipe(
        carousel: AccessibilityNodeInfo,
        forward: Boolean,
        steps: Int,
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
        val distance = min(width * 0.88f, singleStep * max(1, steps))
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
                    GestureDescription.StrokeDescription(path, 0, stepDuration(steps)),
                ).build()
        val submitted = service.dispatchGesture(gesture, callback, null)
        log("ring launcher swipe forward=$forward steps=$steps submitted=$submitted")
        return submitted
    }

    private fun stepDuration(steps: Int): Long = if (steps <= 1) STEP_DURATION_MS else BOOST_DURATION_MS

    private companion object {
        const val APP_RECYCLER_ID = "com.rokid.os.sprite.launcher:id/app_recycler"
        const val VIEWPAGER_ID = "com.rokid.os.sprite.launcher:id/viewpager"
        const val STEP_FRACTION = 0.27f
        const val STEP_DURATION_MS = 220L
        const val BOOST_DURATION_MS = 260L
        const val STEP_QUEUE_GAP_MS = 45L
        const val STEP_SAFETY_MS = 420L
        const val MAX_BURST_STEPS = 3
        const val MAX_QUEUED_STEPS = 6
    }
}
