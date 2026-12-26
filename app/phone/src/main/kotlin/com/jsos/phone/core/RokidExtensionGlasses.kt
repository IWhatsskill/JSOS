package com.jsos.phone.core

import com.jsos.extension.phone.ExtensionCameraMedia
import com.jsos.extension.phone.ExtensionGlasses
import com.jsos.transport.rokid.GlassesLinkManager
import com.jsos.transport.rokid.HudLinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Public extension hooks backed by Core's one live glasses connection. */
internal class RokidExtensionGlasses(
    private val connection: () -> GlassesLinkManager,
    scope: CoroutineScope,
    private val onTarget: ((String, String, Any) -> Unit)? = null,
    private val onIncomingReply: (String) -> Unit,
) : ExtensionGlasses {
    // Binding an extension during Core construction must not start the glasses link.
    override val linked by lazy {
        connection().state.map { it is HudLinkState.Ready }.stateIn(scope, SharingStarted.Eagerly, false)
    }
    override val cameraMedia: ExtensionCameraMedia by lazy { CameraMedia(connection()) }
    override fun incomingReply(displayName: String) = onIncomingReply(displayName)

    override fun incomingReply(displayName: String, appId: String, conversation: Any) =
        onTarget?.invoke(displayName, appId, conversation) ?: onIncomingReply(displayName)

    override fun takePhoto(width: Int, height: Int, quality: Int, onResult: (ByteArray?, String?) -> Unit) {
        val camera = connection().camera ?: return onResult(null, "the glasses are not linked")
        camera.takePhoto(width, height, quality, onResult)
    }

    private class CameraMedia(private val link: GlassesLinkManager) : ExtensionCameraMedia {
        override val readyStream = link.hudMediaReadyStream
        override val status = link.hudMediaStatus
        override val frames = link.hudMediaFrames
        override val binaryReady = link.hudMediaBinaryReady

        override fun start(streamId: String, fast: Boolean) = link.startHudMedia(streamId, fast)
        override fun requestFrame(streamId: String, requestId: Int, detail: Boolean) = link.requestHudMediaFrame(streamId, requestId, detail)
        override fun setDark(streamId: String, dark: Boolean) = link.setHudMediaDark(streamId, dark)
        override fun stop(streamId: String) = link.stopHudMedia(streamId)
        override fun fallBackToText(streamId: String, throughRequestId: Int?) = link.fallBackHudMediaToText(streamId, throughRequestId)
    }
}
