package com.jsos.transport.rokid

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.rokid.sprite.aiapp.externalapp.IGlassAppCallback
import com.rokid.sprite.aiapp.externalapp.IMediaStreamService
import java.io.File
import com.jsos.core.protocol.HudMediaCarrier
import com.jsos.core.protocol.HudMediaProtocol
import com.jsos.core.protocol.LinkCarrier
import com.rokid.cxr.Caps
import com.rokid.cxr.link.CXRLink
import com.rokid.cxr.link.callbacks.ICXRLinkCbk
import com.rokid.cxr.link.callbacks.ICustomCmdCbk
import com.rokid.cxr.link.callbacks.IGlassAppCbk
import com.rokid.cxr.link.callbacks.IImageStreamCbk
import com.rokid.cxr.link.utils.CxrDefs

/**
 * Link through the Hi Rokid app (Rokid client-l, CXR-L), as JSOS 2.x runs it: a `CUSTOMAPP`
 * session for the HUD package, the media stream service of the global Hi Rokid app bound with
 * the token from its authorization screen, ready when both the service and the glasses report
 * connected. Frames travel as `["command", json]` on the `terminal` custom command; the glasses
 * answer on `command`. Hi Rokid keeps its own assistant: [CxrLinkAiEventGuard] stops the vendor
 * callback from ending it on every AI key press.
 */
class HiRokidCarrier(
    context: Context,
    private val token: String,
    private val hudPackage: String,
    private val hudActivity: String,
    private val onKey: (GlassesKey) -> Unit = {},
    private val log: (String) -> Unit = {},
) : LinkCarrier,
    GlassesApps,
    GlassesCamera,
    CarrierFailurePolicy,
    HudMediaCarrier {
    override val name: String = "hi-rokid"
    override var retryableFailure: Boolean = false
        private set

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var listener: LinkCarrier.Listener? = null
    @Volatile private var hudMediaListener: ((String, ByteArray?) -> Unit)? = null

    override fun setHudMediaListener(listener: ((String, ByteArray?) -> Unit)?) {
        hudMediaListener = listener
    }

    private var link: CXRLink? = null
    private var serviceUp = false
    private var glassesUp = false
    private var ready = false
    private var pendingInstall: ((Boolean) -> Unit)? = null
    private var pendingPhoto: ((ByteArray?, String?) -> Unit)? = null

    override fun start(listener: LinkCarrier.Listener) {
        retryableFailure = false
        this.listener = listener
        if (token.isBlank()) {
            listener.onFailure("Hi Rokid authorization missing")
            return
        }
        val candidate = CXRLink(appContext)
        candidate.setCXRLinkCbk(
            object : ICXRLinkCbk {
                override fun onCXRLConnected(connected: Boolean) {
                    main.post {
                        if (link !== candidate) return@post
                        if (connected && !CxrLinkAiEventGuard.install(candidate, log)) {
                            fail("Hi Rokid assistant ownership could not be protected")
                            return@post
                        }
                        serviceUp = connected
                        publish()
                    }
                }

                override fun onGlassBtConnected(connected: Boolean) {
                    main.post {
                        if (link !== candidate) return@post
                        glassesUp = connected
                        publish()
                    }
                }

                override fun onGlassAiAssistStart() {
                    main.post { if (link === candidate) onKey(GlassesKey.AI_KEY_DOWN) }
                }

                override fun onGlassAiAssistStop() {
                    main.post { if (link === candidate) onKey(GlassesKey.AI_EXIT) }
                }
            },
        )
        candidate.setCXRCustomCmdCbk(
            object : ICustomCmdCbk {
                override fun onCustomCmdResult(
                    channel: String?,
                    data: ByteArray?,
                ) {
                    val command = decode(channel, data) ?: return
                    if (link !== candidate) return
                    if (command.media) {
                        hudMediaListener?.invoke(command.text, command.binary)
                    } else {
                        this@HiRokidCarrier.listener?.onFrame(command.text)
                    }
                }
            },
        )
        link = candidate
        if (!candidate.configCXRSession(CxrDefs.CXRSession(CxrDefs.CXRSessionType.CUSTOMAPP, hudPackage))) {
            fail("Hi Rokid CUSTOMAPP session refused")
            return
        }
        // The client ignores an image callback while the session is still NONE, so register it
        // only after CUSTOMAPP is configured (JSOS 2.x learned this the hard way).
        candidate.setCXRImageCbk(
            object : IImageStreamCbk {
                override fun onImageReceived(data: ByteArray?) {
                    main.post {
                        if (link !== candidate) return@post
                        if (data == null || data.isEmpty()) {
                            finishPhoto(null, "the glasses sent an empty photo")
                        } else {
                            finishPhoto(data, null)
                        }
                    }
                }

                override fun onImageError(
                    errorCode: Int,
                    message: String?,
                ) {
                    main.post { if (link === candidate) finishPhoto(null, "the camera failed ($errorCode)") }
                }
            },
        )
        if (!bindService(candidate)) {
            fail("Hi Rokid service bind failed; open Hi Rokid and reconnect the glasses", retryable = true)
            return
        }
        main.postDelayed(
            { if (link === candidate && !ready) fail("Hi Rokid link timed out", retryable = true) },
            CONNECT_TIMEOUT_MS,
        )
    }

    private fun publish() {
        val now = serviceUp && glassesUp
        if (now && !ready) {
            ready = true
            log("hi-rokid: link ready")
            listener?.onUp()
        } else if (!now && ready) {
            ready = false
            finishInstall(false)
            listener?.onDown(if (!glassesUp) "glasses disconnected" else "Hi Rokid service gone")
        }
    }

    override fun isHudInstalled(onResult: (Boolean) -> Unit) {
        val active = link ?: return onResult(false)
        runCatching { active.appIsInstalled(appCallback(query = onResult)) }
            .onFailure { onResult(false) }
    }

    /**
     * The client asks for an **activity** name, not a package: the package is the one configured
     * for the CUSTOMAPP session (checked in the vendor code before anything is sent). Passing the
     * package here is silently refused.
     */
    override fun startHud(onResult: (Boolean) -> Unit) {
        val active = link ?: return onResult(false)
        log("hi-rokid: starting $hudActivity on the glasses")
        runCatching { active.appStart(hudActivity, appCallback(open = onResult)) }
            .onFailure { onResult(false) }
    }

    override fun installHud(
        apkPath: String,
        onResult: (Boolean) -> Unit,
    ) {
        val active = link?.takeIf { ready } ?: return onResult(false)
        // client-l keeps one mutable callback for app queries, launches and installs. Bind our own
        // Binder callback to this upload so a late reply cannot be delivered to a later attempt.
        finishInstall(false)
        pendingInstall = onResult
        val callback = object : IGlassAppCallback.Stub() {
            override fun onInstallAppResult(success: Boolean) {
                main.post { if (link === active && pendingInstall === onResult) finishInstall(success) }
            }
            override fun onUnInstallAppResult(success: Boolean) = Unit
            override fun onOpenAppResult(success: Boolean) = Unit
            override fun onStopAppResult(success: Boolean) = Unit
            override fun onQueryAppResult(name: String?, installed: Boolean) = Unit
        }
        runCatching {
            val service = checkNotNull(findField(active, IMediaStreamService::class.java).get(active) as? IMediaStreamService)
            val apk = File(apkPath)
            ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                service.uploadAndInstallApk(apk.name, fd, callback)
            }
        }.onFailure {
            log("hi-rokid: upload refused (${it.javaClass.simpleName})")
            if (pendingInstall === onResult) finishInstall(false)
        }
    }

    private fun finishInstall(ok: Boolean) {
        val result = pendingInstall ?: return
        pendingInstall = null
        result(ok)
    }

    /** One vendor callback shape for every app action; only the asked-for result is passed on. */
    private fun appCallback(
        open: ((Boolean) -> Unit)? = null,
        query: ((Boolean) -> Unit)? = null,
    ) = object : IGlassAppCbk {
        override fun onInstallAppResult(success: Boolean) = Unit

        override fun onUnInstallAppResult(success: Boolean) = Unit

        override fun onOpenAppResult(success: Boolean) {
            main.post { open?.invoke(success) }
        }

        override fun onStopAppResult(success: Boolean) = Unit

        override fun onGlassAppResume(resumed: Boolean) = Unit

        override fun onQueryAppResult(installed: Boolean) {
            main.post { query?.invoke(installed) }
        }
    }

    override fun takePhoto(
        width: Int,
        height: Int,
        quality: Int,
        onResult: (ByteArray?, String?) -> Unit,
    ) {
        val active = link ?: return onResult(null, "the glasses link is down")
        if (!ready) return onResult(null, "the glasses link is down")
        if (pendingPhoto != null) return onResult(null, "a photo is already being taken")
        pendingPhoto = onResult
        val started =
            runCatching { active.takePhoto(width, height, quality) }
                .getOrDefault(false)
        if (!started) {
            finishPhoto(null, "the glasses refused to take a photo")
            return
        }
        log("hi-rokid: photo requested")
        main.postDelayed({ finishPhoto(null, "the photo timed out") }, GlassesCamera.TIMEOUT_MS)
    }

    private fun finishPhoto(
        bytes: ByteArray?,
        error: String?,
    ) {
        val waiting = pendingPhoto ?: return
        pendingPhoto = null
        if (bytes != null) log("hi-rokid: photo received, ${bytes.size / 1024} KiB") else log("hi-rokid: photo failed")
        waiting(bytes, error)
    }

    override fun sendFrame(text: String): Boolean {
        val active = link ?: return false
        if (!ready) return false
        return runCatching {
            val payload =
                Caps().apply {
                    write(ROUTE)
                    write(text)
                }
            val result = active.sendCustomCmd(CHANNEL_OUT, payload.serialize())
            result != null && result >= 0
        }.getOrElse {
            log("hi-rokid: send failed (${it.javaClass.simpleName})")
            false
        }
    }

    override fun stop() {
        listener = null
        hudMediaListener = null
        release()
    }

    private fun fail(
        message: String,
        retryable: Boolean = false,
    ) {
        retryableFailure = retryable
        log("hi-rokid: $message")
        release()
        listener?.onFailure(message)
    }

    private fun release() {
        finishInstall(false)
        finishPhoto(null, "the glasses link is down")
        val active = link ?: return
        link = null
        ready = false
        serviceUp = false
        glassesUp = false
        CxrLinkAiEventGuard.uninstall(active, log)
        runCatching { active.disconnect() }
    }

    private data class IncomingCommand(
        val text: String,
        val media: Boolean = false,
        val binary: ByteArray? = null,
    )

    private fun decode(
        channel: String?,
        data: ByteArray?,
    ): IncomingCommand? {
        if (channel != CHANNEL_IN || data == null || data.isEmpty()) return null
        return runCatching {
            val caps = Caps.fromBytes(data)
            if (caps.size() == 0) return@runCatching null
            val header = runCatching { caps.at(0).string }.getOrNull()
            if (header != null && HudMediaProtocol.isMedia(header)) {
                return@runCatching IncomingCommand(header, media = true, binary = caps.readHudMediaPart())
            }
            (0 until caps.size()).firstNotNullOfOrNull {
                runCatching { caps.at(it).string }.getOrNull()?.takeIf { s -> s.isNotBlank() }
            }?.let { IncomingCommand(it) }
        }.getOrNull()
    }

    /**
     * The client binds the Chinese Hi Rokid by itself; the global app needs the token and our
     * package as extras, so the bind is done here with the client's own ServiceConnection.
     */
    private fun bindService(candidate: CXRLink): Boolean =
        runCatching {
            val connection = findField(candidate, ServiceConnection::class.java).get(candidate) as ServiceConnection
            val intent =
                Intent(MEDIA_SERVICE_ACTION)
                    .setPackage(GLOBAL_APP)
                    .putExtra(EXTRA_TOKEN, token)
                    .putExtra(EXTRA_PACKAGE, appContext.packageName)
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)

    companion object {
        const val GLOBAL_APP = "com.rokid.sprite.global.aiapp"
        const val AUTH_ACTIVITY = "com.rokid.sprite.aiapp.externalapp.auth.AuthorizationActivity"
        private const val MEDIA_SERVICE_ACTION = "com.rokid.sprite.aiapp.externalapp.MEDIA_STREAM_SERVICE"
        private const val EXTRA_TOKEN = "auth_token"
        private const val EXTRA_PACKAGE = "auth_package"
        private const val CHANNEL_OUT = "terminal"
        private const val CHANNEL_IN = "command"
        private const val ROUTE = "command"
        private const val CONNECT_TIMEOUT_MS = 25_000L

        /** The authorization screen of the global Hi Rokid app; its result carries the token. */
        fun authorizationIntent(): Intent = Intent().setComponent(ComponentName(GLOBAL_APP, AUTH_ACTIVITY))

        internal fun findField(
            instance: Any,
            type: Class<*>,
        ): java.lang.reflect.Field {
            var current: Class<*>? = instance.javaClass
            while (current != null) {
                current.declaredFields.firstOrNull { type.isAssignableFrom(it.type) }?.let {
                    it.isAccessible = true
                    return it
                }
                current = current.superclass
            }
            error("CXR-L field of type ${type.simpleName} not found")
        }
    }
}

/** Copy the checked slice before returning from a vendor-owned callback. */
internal fun Caps.readHudMediaPart(): ByteArray? =
    runCatching {
        if (size() != 2) return@runCatching null
        val field = at(1)
        if (field.type() != Caps.Value.TYPE_BINARY) return@runCatching null
        val binary = field.getBinary()
        val bytes = binary.data
        val offset = binary.offset
        val length = binary.length
        if (length !in 1..HudMediaProtocol.MAX_BINARY_PART_BYTES || offset < 0 || offset > bytes.size - length) {
            return@runCatching null
        }
        bytes.copyOfRange(offset, offset + length)
    }.getOrNull()
