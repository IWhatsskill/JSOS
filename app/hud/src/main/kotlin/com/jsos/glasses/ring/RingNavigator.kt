package com.jsos.glasses.ring

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.graphics.Rect
import android.media.AudioManager
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jsos.glasses.HudBrightness
import com.jsos.transport.rokid.hud.RokidScenes
import kotlin.math.abs

/**
 * What the ring does in Rokid's own apps (JSOS 2.x `R08AccessibilityNavigator`): on the home screen
 * the launcher navigator moves the app carousel; elsewhere the ring walks the focus through the
 * clickable nodes, scrolls where the focus cannot move, taps the focused node and goes back with a
 * double tap. Rokid's volume and brightness pages take the swipes as steps, the camera page takes a
 * tap as the shutter, the music page and the home screen toggle playback of the phone's music.
 */
internal class RingNavigator(
    private val service: AccessibilityService,
    private val log: (String) -> Unit,
) {
    private val gestures = RingGestureDispatcher(service, log)
    private val launcher = RokidLauncherNavigator(service, gestures, log)
    private var mediaBrowser: MediaBrowser? = null
    private var mediaBrowserConnecting = false
    private var mediaController: MediaController? = null
    private var playbackState: Int? = null
    private var musicPageTapStartState: Int? = null
    private var currentPackage = ""
    private var currentClass = ""

    fun setCurrentWindow(
        packageName: String,
        className: String,
    ) {
        currentPackage = packageName
        currentClass = className
        if (isMusicPageActive()) ensureMediaController()
    }

    fun moveForward() = move(forward = true)

    fun moveBackward() = move(forward = false)

    private fun move(forward: Boolean) {
        if (launcher.isActive()) {
            launcher.move(forward)
            return
        }
        if (handleSettingPage(if (forward) 1 else -1)) return
        if (moveFocus(forward)) return
        if (scroll(forward)) return
        gestures.verticalSwipe(forward)
    }

    fun activate() {
        if (activateCameraShutter()) return
        if (isMusicPageActive() && toggleMusicPagePlayback()) return
        if (launcher.isActive() && !launcher.hasVisibleAppCarousel() && toggleBluetoothPlayback()) return
        if (launcher.isActive() && launcher.activateCenter()) return
        var current = findCurrentFocus()
        if (current == null) {
            current = collectCandidates().firstOrNull()?.also { focusNode(it) }
        }
        val clickable =
            findUp(current) {
                (it.isClickable || it.supports(AccessibilityNodeInfo.ACTION_CLICK)) &&
                    it.isEnabled
            }
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            log("ring clicked focused node")
            return
        }
        tapNodeOrCenter(current, longPress = false)
    }

    fun back() {
        if (!service.performGlobalAction(
                AccessibilityService.GLOBAL_ACTION_BACK,
            )
        ) {
            gestures.horizontalSwipe(forward = false)
        }
    }

    /** The app in front, from the active window. */
    fun activePackage(): String? = service.rootInActiveWindow?.packageName?.toString()

    fun isLauncherActive(): Boolean = launcher.isActive()

    fun isMusicPageActive(): Boolean = currentPackage == LAUNCHER_PACKAGE && currentClass == MUSIC_PAGE_CLASS

    /**
     * Rokid's own assistant dialog, not JS AIUI which shares the dialog class; the root view ids
     * tell them apart.
     */
    fun isNativeAssistantDialogActive(): Boolean {
        if (currentPackage != ASSISTSERVER_PACKAGE || currentClass != AI_ASSISTANT_DIALOG_CLASS) return false
        val root = service.rootInActiveWindow ?: return false
        if (root.packageName?.toString() != ASSISTSERVER_PACKAGE) return false
        val jsAiui =
            root.findAccessibilityNodeInfosByViewId(JS_AIUI_ROOT_VIEW_ID).any {
                it.isVisibleToUser &&
                    it.isEnabled
            }
        if (jsAiui) return false
        return root.findAccessibilityNodeInfosByViewId(NATIVE_ASSISTANT_ROOT_VIEW_ID).any {
            it.isVisibleToUser &&
                it.isEnabled
        }
    }

    fun noteMusicPagePlayPauseKeyDown() {
        ensureMediaController()
        musicPageTapStartState = currentPlaybackState()
    }

    fun release() {
        mediaController?.unregisterCallback(controllerCallback)
        mediaController = null
        playbackState = null
        mediaBrowser?.let { browser ->
            if (browser.isConnected || mediaBrowserConnecting) runCatching { browser.disconnect() }
        }
        mediaBrowser = null
        mediaBrowserConnecting = false
    }

    private fun isCameraPageActive(): Boolean {
        if (currentPackage != ASSISTSERVER_PACKAGE) return false
        if (currentClass == CAMERA_PAGE_CLASS) return true
        val root = service.rootInActiveWindow ?: return false
        if (root.packageName?.toString() != ASSISTSERVER_PACKAGE) return false
        return CAMERA_PAGE_VIEW_IDS.any { id ->
            root.findAccessibilityNodeInfosByViewId(id).any {
                it.isVisibleToUser &&
                    it.isEnabled
            }
        }
    }

    private fun activateCameraShutter(): Boolean {
        if (!isCameraPageActive()) return false
        RokidSceneSender.send(service, RokidScenes.Scene(RokidScenes.TAKE_PICTURE, open = true), log)
        return true
    }

    private fun handleSettingPage(delta: Int): Boolean {
        if (currentPackage != LAUNCHER_PACKAGE) return false
        return when {
            currentClass.endsWith(".page.volume.SettingVolumeActivity") -> {
                adjustVolume(delta)
                true
            }
            currentClass.endsWith(".page.brightness.SettingBrightnessActivity") -> {
                adjustBrightness(delta)
                true
            }
            else -> false
        }
    }

    /**
     * On the music page the ring's tap also reaches the player itself; compare the state at key
     * down with the state now and only send what is still missing (2.x behaviour).
     */
    private fun toggleMusicPagePlayback(): Boolean {
        ensureMediaController()
        val start = musicPageTapStartState
        musicPageTapStartState = null
        val now = currentPlaybackState()
        val controls = mediaController?.transportControls ?: return mediaKeyFallback(start)
        when {
            isPlaying(start) && isPlaying(now) -> controls.pause()
            isPlaying(start) != isPlaying(now) -> Unit
            else -> controls.play()
        }
        log("ring music page start=${stateName(start)} now=${stateName(now)}")
        return true
    }

    private fun toggleBluetoothPlayback(): Boolean {
        ensureMediaController()
        val now = currentPlaybackState()
        val controls = mediaController?.transportControls ?: return mediaKeyFallback(now)
        if (isPlaying(now)) controls.pause() else controls.play()
        log("ring media toggle from ${stateName(now)}")
        return true
    }

    private fun mediaKeyFallback(state: Int?): Boolean {
        val audio = service.getSystemService(AudioManager::class.java) ?: return false
        val keyCode = if (isPlaying(state)) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        val down = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(down, down, KeyEvent.ACTION_DOWN, keyCode, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0))
        log("ring media key fallback ${KeyEvent.keyCodeToString(keyCode)}")
        return true
    }

    private fun currentPlaybackState(): Int? {
        mediaController?.playbackState?.state?.let {
            playbackState = it
            return it
        }
        return playbackState
    }

    /** The phone's music arrives over Bluetooth AVRCP; its browser service gives the controls. */
    private fun ensureMediaController() {
        val existing = mediaBrowser
        if (existing != null) {
            if (!existing.isConnected && !mediaBrowserConnecting) connectBrowser(existing)
            return
        }
        val browser =
            MediaBrowser(
                service,
                ComponentName(BLUETOOTH_MEDIA_PACKAGE, BLUETOOTH_MEDIA_BROWSER_CLASS),
                connectionCallback,
                null,
            )
        mediaBrowser = browser
        connectBrowser(browser)
    }

    private fun connectBrowser(browser: MediaBrowser) {
        mediaBrowserConnecting = true
        runCatching { browser.connect() }.onFailure {
            mediaBrowserConnecting = false
            log("ring bluetooth media connect failed")
        }
    }

    private val connectionCallback =
        object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                mediaBrowserConnecting = false
                val token = mediaBrowser?.sessionToken ?: return
                mediaController?.unregisterCallback(controllerCallback)
                mediaController =
                    MediaController(service, token).also {
                        it.registerCallback(controllerCallback)
                        playbackState = it.playbackState?.state
                    }
            }

            override fun onConnectionSuspended() = dropController()

            override fun onConnectionFailed() = dropController()
        }

    private fun dropController() {
        mediaBrowserConnecting = false
        mediaController?.unregisterCallback(controllerCallback)
        mediaController = null
    }

    private val controllerCallback =
        object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                playbackState = state?.state
            }
        }

    private fun isPlaying(state: Int?): Boolean =
        state == PlaybackState.STATE_PLAYING ||
            state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_FAST_FORWARDING ||
            state == PlaybackState.STATE_REWINDING

    private fun stateName(state: Int?): String =
        when (state) {
            PlaybackState.STATE_PLAYING -> "playing"
            PlaybackState.STATE_PAUSED -> "paused"
            PlaybackState.STATE_STOPPED -> "stopped"
            PlaybackState.STATE_BUFFERING -> "buffering"
            null -> "unknown"
            else -> state.toString()
        }

    private fun adjustVolume(delta: Int) {
        val audio = service.getSystemService(AudioManager::class.java) ?: return
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val next =
            (current + delta).coerceIn(
                audio.getStreamMinVolume(AudioManager.STREAM_MUSIC),
                audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            )
        if (next != current) audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
    }

    private fun adjustBrightness(delta: Int) {
        if (HudBrightness.adjust(service, null, delta) == null) log("ring brightness not written")
    }

    private fun moveFocus(forward: Boolean): Boolean {
        val nodes = collectCandidates()
        if (nodes.isEmpty()) return false
        val current = findCurrentFocus()
        val index = indexOf(nodes, current)
        if (index < 0) return focusNode(if (forward) nodes.first() else nodes.last())
        val next = index + if (forward) 1 else -1
        if (next in nodes.indices) return focusNode(nodes[next])
        if (scrollUpFrom(current, forward)) return true
        return focusNode(if (forward) nodes.first() else nodes.last())
    }

    private fun focusNode(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        service.rootInActiveWindow
            ?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
            ?.performAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
        val input = node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val accessibility = node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        return input || accessibility
    }

    private fun collectCandidates(): List<AccessibilityNodeInfo> {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        collectCandidates(service.rootInActiveWindow, nodes, TraversalBudget())
        return nodes.sortedWith(ReadingOrder)
    }

    private fun collectCandidates(
        node: AccessibilityNodeInfo?,
        out: MutableList<AccessibilityNodeInfo>,
        budget: TraversalBudget,
    ) {
        if (node == null || budget.exhausted()) return
        budget.visit()
        if (isCandidate(node)) out += node
        for (index in 0 until node.childCount) collectCandidates(node.getChild(index), out, budget)
    }

    private fun isCandidate(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser || !node.isEnabled) return false
        val rect = Rect().also(node::getBoundsInScreen)
        if (rect.width() < MIN_NODE_SIZE || rect.height() < MIN_NODE_SIZE) return false
        val metrics = service.resources.displayMetrics
        val clickable = node.isClickable || node.supports(AccessibilityNodeInfo.ACTION_CLICK)
        val huge = rect.width() > metrics.widthPixels * 0.95f && rect.height() > metrics.heightPixels * 0.85f
        if (huge && !clickable) return false
        if (clickable) return true
        if (node.isScrollable || isContainer(node)) return false
        if (hasActionableDescendant(node, TraversalBudget())) return false
        return node.isFocusable || node.supports(AccessibilityNodeInfo.ACTION_FOCUS)
    }

    private fun findCurrentFocus(): AccessibilityNodeInfo? {
        val root = service.rootInActiveWindow ?: return null
        return root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
    }

    private fun indexOf(
        nodes: List<AccessibilityNodeInfo>,
        current: AccessibilityNodeInfo?,
    ): Int {
        if (current == null) return -1
        val rect = Rect().also(current::getBoundsInScreen)
        return nodes.indexOfFirst { candidate ->
            Rect().also(candidate::getBoundsInScreen) == rect &&
                candidate.text?.toString() == current.text?.toString() &&
                candidate.contentDescription?.toString() == current.contentDescription?.toString()
        }
    }

    private fun scroll(forward: Boolean): Boolean =
        scrollUpFrom(findCurrentFocus(), forward) || scrollTree(service.rootInActiveWindow, forward, TraversalBudget())

    private fun scrollUpFrom(
        node: AccessibilityNodeInfo?,
        forward: Boolean,
    ): Boolean = findUp(node) { it.scroll(forward) } != null

    private fun findUp(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        var cursor = node
        while (cursor != null) {
            if (predicate(cursor)) return cursor
            cursor = cursor.parent
        }
        return null
    }

    private fun tapNodeOrCenter(
        node: AccessibilityNodeInfo?,
        longPress: Boolean,
    ) {
        val bounds = Rect()
        node?.getBoundsInScreen(bounds)
        val metrics = service.resources.displayMetrics
        val x = if (bounds.isEmpty) metrics.widthPixels / 2f else bounds.centerX().toFloat()
        val y = if (bounds.isEmpty) metrics.heightPixels / 2f else bounds.centerY().toFloat()
        if (longPress) gestures.longPress(x, y) else gestures.tap(x, y)
    }

    private fun isContainer(node: AccessibilityNodeInfo): Boolean {
        val name = node.className?.toString() ?: return false
        return CONTAINER_CLASSES.any { name.contains(it) }
    }

    private fun hasActionableDescendant(
        node: AccessibilityNodeInfo?,
        budget: TraversalBudget,
    ): Boolean {
        if (node == null || budget.exhausted()) return false
        budget.visit()
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (child.isVisibleToUser &&
                child.isEnabled &&
                (child.isClickable || child.supports(AccessibilityNodeInfo.ACTION_CLICK))
            ) {
                return true
            }
            if (hasActionableDescendant(child, budget)) return true
        }
        return false
    }

    /** Top to bottom (rows within 18 px count as one), then left to right, smaller first. */
    private object ReadingOrder : Comparator<AccessibilityNodeInfo> {
        override fun compare(
            left: AccessibilityNodeInfo,
            right: AccessibilityNodeInfo,
        ): Int {
            val a = Rect().also(left::getBoundsInScreen)
            val b = Rect().also(right::getBoundsInScreen)
            val top = a.top - b.top
            if (abs(top) > 18) return top
            if (a.left != b.left) return a.left - b.left
            if (a.height() != b.height()) return a.height() - b.height()
            return a.width() - b.width()
        }
    }

    private companion object {
        const val LAUNCHER_PACKAGE = "com.rokid.os.sprite.launcher"
        const val MUSIC_PAGE_CLASS = "com.rokid.os.sprite.launcher.page.music.MusicPageActivity"
        const val ASSISTSERVER_PACKAGE = "com.rokid.os.sprite.assistserver"
        const val AI_ASSISTANT_DIALOG_CLASS = "com.rokid.sprite.bluetooth.dialog.AiAssistantDialog"
        const val NATIVE_ASSISTANT_ROOT_VIEW_ID = "com.rokid.os.sprite.assistserver:id/id_fl_ai"
        const val JS_AIUI_ROOT_VIEW_ID = "com.rokid.os.sprite.assistserver:id/id_fl_jsui"
        const val CAMERA_PAGE_CLASS = "com.rokid.os.sprite.assist.media.page.CameraActivity"
        val CAMERA_PAGE_VIEW_IDS =
            listOf(
                "com.rokid.os.sprite.assistserver:id/preview_content_lay",
                "com.rokid.os.sprite.assistserver:id/preview_texture_view",
            )
        const val BLUETOOTH_MEDIA_PACKAGE = "com.android.bluetooth"
        const val BLUETOOTH_MEDIA_BROWSER_CLASS = "com.android.bluetooth.avrcpcontroller.BluetoothMediaBrowserService"
        val CONTAINER_CLASSES = listOf("RecyclerView", "GridView", "ListView", "ViewPager", "ScrollView")
        const val MIN_NODE_SIZE = 6
    }
}
