package com.jsos.extension.hud

import android.content.Context

/** Optional camera implementation discovered through ServiceLoader in a HUD build. */
interface HudCameraProvider {
    fun create(
        context: Context,
        listener: HudCameraListener,
    ): HudCameraSession
}

/** The HUD calls these methods on the main thread and closes the session when ownership ends. */
interface HudCameraSession : AutoCloseable {
    fun start(fast: Boolean)

    fun requestFrame(request: HudCameraRequest)
}

data class HudCameraRequest(
    val requestId: Int,
    val detail: Boolean,
    val preferBinary: Boolean,
)

/** The capture time uses the camera's clock. The age is measured on the HUD. */
data class HudCameraFrame(
    val jpeg: ByteArray,
    val sceneRevision: Int,
    val captureTimeNs: Long,
    val ageAtSendMs: Long,
    val detail: Boolean,
    val upright: Boolean,
    /** True only when this image passed the local realtime capture fence for this frame request. */
    val capturedAfterRequest: Boolean = false,
)

/** Callbacks are delivered on the main thread. A null frame marks a failed request. */
interface HudCameraListener {
    fun onReady()

    fun onSceneChanged(
        revision: Int,
        stable: Boolean,
    )

    fun onFrame(
        requestId: Int,
        frame: HudCameraFrame?,
    )

    fun onFailure()
}
