package com.jsos.transport.rokid.hud

import android.os.Handler
import android.os.Looper
import com.jsos.core.protocol.HudMediaCarrier
import com.jsos.core.protocol.LinkCarrier
import com.rokid.cxr.CXRServiceBridge
import com.rokid.cxr.Caps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Glasses side of the link through the CXR-S service bridge, as JSOS 2.x runs it: subscribe to
 * the phone's `terminal` messages, answer on `command`, and call the bridge only from the thread
 * that created it (the main thread), because sends from elsewhere fail silently. The system
 * service owns the Bluetooth link and does not replay `onConnected` for a link that already
 * exists, so the carrier reports itself up right away and lets the hello handshake find the
 * phone; a real `onDisconnected` still takes it down. Stopping never disconnects the CXR device:
 * only the phone can bring that link back. The native layer keeps global state per process, and
 * a second bridge in the same process cannot send (`-3`; JSOS 2.x killed the process on every
 * destroy because of it), so one bridge is created per process and reused.
 */
class CxrSCarrier(
    private val log: (String) -> Unit = {},
) : LinkCarrier, HudMediaCarrier {
    override val name: String = "cxr-s"

    private val main = Handler(Looper.getMainLooper())
    private var bridge: CXRServiceBridge? = null
    private var listener: LinkCarrier.Listener? = null

    override fun start(listener: LinkCarrier.Listener) {
        this.listener = listener
        main.post {
            val existing = sharedBridge
            if (existing != null) {
                // Same process, second start: the first bridge keeps its subscription and listeners.
                bridge = existing
                current = this
                log("cxr-s: reusing the process bridge")
                listener.onUp()
                return@post
            }
            val created = CXRServiceBridge()
            sharedBridge = created
            current = this
            bridge = created
            created.setStatusListener(
                object : CXRServiceBridge.StatusListener {
                    override fun onConnected(
                        name: String?,
                        mac: String?,
                        deviceType: Int,
                    ) {
                        log("cxr-s: phone connected")
                        current?.listener?.onUp()
                    }

                    override fun onDisconnected() {
                        log("cxr-s: phone disconnected")
                        current?.listener?.onDown("phone disconnected")
                    }

                    override fun onConnecting(
                        name: String?,
                        mac: String?,
                        deviceType: Int,
                    ) = Unit

                    override fun onARTCStatus(
                        latency: Float,
                        connected: Boolean,
                    ) {
                        if (connected) current?.listener?.onUp()
                    }

                    override fun onRokidAccountChanged(account: String?) = Unit
                },
            )
            val result =
                created.subscribe(
                    CHANNEL_IN,
                    object : CXRServiceBridge.MsgCallback {
                        override fun onReceive(
                            name: String?,
                            caps: Caps?,
                            data: ByteArray?,
                        ) {
                            val text = decode(caps, data) ?: return
                            current?.listener?.onFrame(text)
                        }
                    },
                )
            log("cxr-s: subscribed to $CHANNEL_IN (result $result)")
            listener.onUp()
        }
    }

    /** Direct CXR-M sends `[json]`, Hi Rokid `["command", json]`, some paths raw bytes. */
    private fun decode(
        caps: Caps?,
        data: ByteArray?,
    ): String? {
        if (data != null && data.isNotEmpty()) return String(data, Charsets.UTF_8).takeIf { it.isNotBlank() }
        if (caps == null || caps.size() == 0) return null
        val values = (0 until caps.size()).mapNotNull { runCatching { caps.at(it).string }.getOrNull() }
        val payload = if (values.size >= 2 && values[0] == ROUTE) values[1] else values.firstOrNull()
        return payload?.takeIf { it.isNotBlank() }
    }

    override fun sendFrame(text: String): Boolean {
        val active = bridge ?: return false
        main.post {
            val result = runCatching { active.sendMessage(CHANNEL_OUT, Caps().apply { write(text) }) }.getOrDefault(-1)
            if (result != 0) log("cxr-s: send failed ($result)")
        }
        return true
    }

    override suspend fun sendHudMedia(
        text: String,
        binary: ByteArray?,
    ): Boolean =
        withContext(Dispatchers.Main.immediate) {
            val active = bridge ?: return@withContext false
            if (current !== this@CxrSCarrier || listener == null) return@withContext false
            val result =
                runCatching {
                    val args = Caps()
                    args.write(text)
                    if (binary != null) args.write(binary, 0, binary.size)
                    active.sendMessage(CHANNEL_OUT, args)
                }.getOrDefault(-1)
            if (result != 0) log("cxr-s: media send failed ($result)")
            result == 0
        }

    override fun stop() {
        listener = null
        main.post {
            bridge = null
            if (current === this) current = null
        }
    }

    private companion object {
        const val CHANNEL_IN = "terminal"
        const val CHANNEL_OUT = "command"
        const val ROUTE = "command"

        /** The one bridge of this process and the carrier its callbacks currently feed. */
        var sharedBridge: CXRServiceBridge? = null
        var current: CxrSCarrier? = null
    }
}
