package com.jsos.transport.rokid

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jsos.core.protocol.HudMediaCarrier
import com.jsos.core.protocol.HudMediaProtocol
import com.jsos.core.protocol.LinkCarrier
import com.rokid.cxr.Caps
import com.rokid.cxr.client.extend.CxrApi
import com.rokid.cxr.client.extend.callbacks.BluetoothStatusCallback
import com.rokid.cxr.client.extend.callbacks.PhotoResultCallback
import com.rokid.cxr.client.extend.listeners.AiEventListener
import com.rokid.cxr.client.extend.listeners.CustomCmdListener
import com.rokid.cxr.client.utils.ValueUtil

/**
 * Direct link through Rokid client-m, the JSOS 2.x flow kept as proven on the glasses:
 * `initBluetooth` with a scanned device yields the socket UUID and MAC (saved for reconnects),
 * `connectBluetooth` runs the SN check; the first attempt sends a placeholder, the SDK answers
 * `SN_CHECK_FAILED` with the serial number already loaded, so the real payload is built from it
 * and the connect is retried once. Reconnect attempts alternate the two entry points, as 2.x did.
 * Frames go out as one string in a Caps on the `terminal` command; the glasses answer on
 * `command`. Identifiers never reach the log.
 */
class CxrMCarrier(
    private val context: Context,
    private val credentials: RokidCredentials,
    private val store: GlassesStore,
    private val pairing: DirectPairing,
    private val attempt: Int,
    private val onKey: (GlassesKey) -> Unit = {},
    private val log: (String) -> Unit = {},
) : LinkCarrier,
    GlassesDisplay,
    GlassesCamera,
    HudMediaCarrier {
    override val name: String = "cxr-m"

    private val main = Handler(Looper.getMainLooper())
    private val api: CxrApi = CxrApi.getInstance()
    private var listener: LinkCarrier.Listener? = null
    @Volatile private var hudMediaListener: ((String, ByteArray?) -> Unit)? = null

    override fun setHudMediaListener(listener: ((String, ByteArray?) -> Unit)?) {
        hudMediaListener = listener
    }

    private var pendingConnect = false
    private var snRetried = false
    private var active = false

    private val bluetooth =
        object : BluetoothStatusCallback {
            override fun onConnectionInfo(
                socketUuid: String?,
                macAddress: String?,
                rokidAccount: String?,
                deviceType: Int,
            ) {
                if (socketUuid.isNullOrEmpty() || macAddress.isNullOrEmpty()) return
                store.savedGlasses = SavedGlasses(socketUuid, macAddress)
                if (pendingConnect) {
                    pendingConnect = false
                    connect(socketUuid, macAddress)
                }
            }

            override fun onConnected() {
                log("cxr-m: bluetooth connected")
                active = true
                listener?.onUp()
            }

            override fun onInActiveConnected(
                socketUuid: String?,
                macAddress: String?,
            ) = Unit

            override fun onDisconnected() {
                log("cxr-m: bluetooth disconnected")
                active = false
                listener?.onDown("bluetooth disconnected")
            }

            override fun onFailed(errorCode: ValueUtil.CxrBluetoothErrorCode?) {
                active = false
                pendingConnect = false
                if (errorCode == ValueUtil.CxrBluetoothErrorCode.SN_CHECK_FAILED && !snRetried && recoverSn()) return
                listener?.onFailure("bluetooth ${errorCode?.name ?: "failed"}")
            }
        }

    override fun start(listener: LinkCarrier.Listener) {
        this.listener = listener
        if (!credentials.isConfigured) {
            listener.onFailure("Rokid credentials missing")
            return
        }
        api.updateRokidAccount(credentials.accessKey)
        api.setCustomCmdListener(
            object : CustomCmdListener {
                override fun onCustomCmd(
                    cmd: String?,
                    caps: Caps?,
                ) {
                    if (cmd != CHANNEL_IN || caps == null || caps.size() == 0) return
                    val text = runCatching { caps.at(0).string }.getOrNull() ?: return
                    if (HudMediaProtocol.isMedia(text)) {
                        hudMediaListener?.invoke(text, caps.readHudMediaPart())
                    } else {
                        this@CxrMCarrier.listener?.onFrame(text)
                    }
                }
            },
        )
        api.setAiEventListener(
            object : AiEventListener {
                override fun onAiKeyDown() = onKey(GlassesKey.AI_KEY_DOWN)

                override fun onAiKeyUp() = onKey(GlassesKey.AI_KEY_UP)

                override fun onAiExit() = onKey(GlassesKey.AI_EXIT)
            },
        )
        runCatching {
            when (pairing) {
                is DirectPairing.Discovered -> initWith(pairing.handle as BluetoothDevice)
                is DirectPairing.Saved ->
                    if (attempt % 2 == 1) {
                        // Odd attempts take the full path again (the glasses app may have restarted).
                        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                        initWith(
                            checkNotNull(
                                adapter,
                            ) { "no bluetooth adapter" }.getRemoteDevice(pairing.glasses.macAddress),
                        )
                    } else {
                        connect(pairing.glasses.socketUuid, pairing.glasses.macAddress)
                    }
            }
        }.onFailure {
            log("cxr-m: start failed (${it.javaClass.simpleName})")
            listener.onFailure("bluetooth start failed")
        }
    }

    private fun initWith(device: BluetoothDevice) {
        pendingConnect = true
        api.initBluetooth(context, device, bluetooth)
    }

    private fun connect(
        socketUuid: String,
        macAddress: String,
    ) {
        val payload = store.snPayload ?: SnVerification.placeholder()
        log(
            "cxr-m: connecting (attempt $attempt, sn payload ${if (store.snPayload != null) "cached" else "placeholder"})",
        )
        api.connectBluetooth(context, socketUuid, macAddress, CLIENT_NAME, bluetooth, payload, credentials.clientSecret)
    }

    /** SN_CHECK_FAILED: read the serial the SDK already holds, build the payload, connect again. */
    private fun recoverSn(): Boolean {
        val saved = store.savedGlasses ?: return false
        val serial = readSerialNumber() ?: return false
        val payload =
            runCatching { SnVerification.payload(serial, credentials.clientSecret) }.getOrNull() ?: return false
        store.snPayload = payload
        snRetried = true
        log("cxr-m: sn payload built, reconnecting")
        connect(saved.socketUuid, saved.macAddress)
        return true
    }

    /** The SDK keeps the GlassInfo (with the serial) in a private field, filled before the check. */
    private fun readSerialNumber(): String? =
        runCatching {
            val field = api.javaClass.getDeclaredField(GLASS_INFO_FIELD).apply { isAccessible = true }
            val info = field.get(api) ?: return null
            info.javaClass.getMethod("getDeviceId").invoke(info) as? String
        }.onFailure { log("cxr-m: serial not readable (${it.javaClass.simpleName})") }.getOrNull()

    /**
     * Lights the micro-LED and restarts its 30 s idle timer, the JSOS 2.x wake path. Calling it
     * again while the display is already on is effectively free.
     */
    override fun wakeDisplay(): Boolean {
        if (!active) return false
        val brightness = store.glassBrightness.coerceIn(GlassesDisplay.MIN_BRIGHTNESS, GlassesDisplay.MAX_BRIGHTNESS)
        return runCatching {
            api.setGlassBrightness(brightness)
            api.setScreenOffTimeout(GlassesDisplay.SCREEN_OFF_TIMEOUT_S)
            true
        }.getOrElse {
            log("cxr-m: display wake failed (${it.javaClass.simpleName})")
            false
        }
    }

    override fun takePhoto(
        width: Int,
        height: Int,
        quality: Int,
        onResult: (ByteArray?, String?) -> Unit,
    ) {
        if (!active) return onResult(null, "the glasses link is down")
        val status =
            runCatching {
                api.takeGlassPhoto(
                    width,
                    height,
                    quality,
                    object : PhotoResultCallback {
                        override fun onPhotoResult(
                            status: ValueUtil.CxrStatus?,
                            photo: ByteArray?,
                        ) {
                            main.post {
                                if (photo == null || photo.isEmpty()) {
                                    onResult(null, "the camera failed (${status?.name ?: "unknown"})")
                                } else {
                                    log("cxr-m: photo received, ${photo.size / 1024} KiB")
                                    onResult(photo, null)
                                }
                            }
                        }
                    },
                )
            }.getOrNull()
        if (status == null) onResult(null, "the glasses refused to take a photo")
    }

    override fun sendFrame(text: String): Boolean {
        if (!active) return false
        val status = runCatching { api.sendCustomCmd(CHANNEL_OUT, Caps().apply { write(text) }) }.getOrNull()
        return status?.name == SEND_OK
    }

    override fun stop() {
        listener = null
        hudMediaListener = null
        active = false
        main.post {
            runCatching {
                api.setCustomCmdListener(null)
                api.setAiEventListener(null)
                api.deinitBluetooth()
            }
        }
    }

    private companion object {
        const val CLIENT_NAME = "JSOS Core"
        const val CHANNEL_OUT = "terminal"
        const val CHANNEL_IN = "command"
        const val GLASS_INFO_FIELD = "I"
        const val SEND_OK = "REQUEST_SUCCEED"
    }
}
