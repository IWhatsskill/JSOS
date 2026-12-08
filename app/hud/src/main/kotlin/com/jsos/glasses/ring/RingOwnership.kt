package com.jsos.glasses.ring

import android.content.Context
import android.database.ContentObserver
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import com.jsos.core.protocol.RingStatus
import com.jsos.design.localization.UiResources
import com.jsos.glasses.HudPrefs
import com.jsos.glasses.R

internal enum class RingOwner { V2, REGULAR, UNKNOWN }

/** One enabled JSOS service owns the ring across the everyday and preview installations. */
internal object RingOwnershipPolicy {
    private const val FAMILY = "com.jsos.glasses"
    private const val REGULAR_SERVICE = "$FAMILY.input.JsosRingAccessibilityService"
    private const val V2_SERVICE = "$FAMILY.ring.RingAccessibilityService"
    private const val EVERYDAY = "$FAMILY.v2"
    private const val PREVIEW = "$FAMILY.v2test"

    fun owner(
        services: String?,
        accessibilityEnabled: Boolean,
        ownPackage: String,
    ): RingOwner {
        if (!accessibilityEnabled) return RingOwner.V2
        val enabled = services.orEmpty().split(':').mapNotNull { entry ->
            val component = entry.trim()
            val pkg = component.substringBefore('/')
            val service = component.substringAfter('/', "")
            val className = if (service.startsWith(".")) pkg + service else service
            when {
                pkg == FAMILY && className == REGULAR_SERVICE -> FAMILY
                (pkg == EVERYDAY || pkg == PREVIEW) && className == V2_SERVICE -> pkg
                else -> null
            }
        }
        // Keep legacy precedence for users who still run it. An enabled service wins over another
        // package's fallback controller. Between two enabled V2 builds, the everyday service wins.
        val active = listOf(FAMILY, EVERYDAY, PREVIEW).firstOrNull { it in enabled }
        return if (active == null || active == ownPackage) RingOwner.V2 else RingOwner.REGULAR
    }

    fun isJsosHud(packageName: String?): Boolean = packageName == FAMILY || packageName?.startsWith("$FAMILY.") == true

    fun mayControlRing(owner: RingOwner): Boolean = owner == RingOwner.V2

    fun mayUseFallback(
        owner: RingOwner,
        ownServiceEnabled: Boolean,
    ): Boolean = mayControlRing(owner) && !ownServiceEnabled

    fun handlesGlobalInput(
        owner: RingOwner,
        foregroundPackage: String?,
    ): Boolean = mayControlRing(owner) && !isJsosHud(foregroundPackage)
}

/** A controller is stopped before a different owner can take over. */
internal class RingOwnerHandoff(
    private val start: () -> Unit,
    private val stop: () -> Unit,
    private val changed: (RingOwner) -> Unit,
) {
    var owner: RingOwner = RingOwner.UNKNOWN
        private set

    private var controllerMayBeRunning = false

    fun update(next: RingOwner) {
        if (next == owner) return
        if (controllerMayBeRunning) {
            owner = RingOwner.UNKNOWN
            try {
                stop()
                controllerMayBeRunning = false
            } catch (_: Exception) {
                changed(RingOwner.UNKNOWN)
                return
            }
        }
        owner = next
        if (next == RingOwner.V2) {
            controllerMayBeRunning = true
            try {
                start()
            } catch (_: Exception) {
                owner = RingOwner.UNKNOWN
                runCatching { stop() }.onSuccess { controllerMayBeRunning = false }
                changed(RingOwner.UNKNOWN)
                return
            }
        }
        changed(next)
    }
}

internal fun currentRingOwner(context: Context): RingOwner =
    runCatching {
        val resolver = context.contentResolver
        RingOwnershipPolicy.owner(
            Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1,
            context.packageName,
        )
    }.getOrDefault(RingOwner.UNKNOWN)

/** A configured accessibility service alone does not mean a physical ring is connected. */
internal fun ringInputStatus(context: Context): String {
    val present =
        runCatching {
            val inputs = context.getSystemService(InputManager::class.java) ?: return@runCatching false
            inputs.inputDeviceIds.any { id ->
                inputs
                    .getInputDevice(id)
                    ?.name
                    ?.uppercase()
                    ?.contains("R08") == true
            }
        }.getOrDefault(false)
    return if (present) RingStatus.CONNECTED else RingStatus.SEARCHING
}

internal fun showRingOwner(
    context: Context,
    owner: RingOwner,
) {
    val message =
        when (owner) {
            RingOwner.REGULAR -> R.string.hud_local_ring_regular
            RingOwner.UNKNOWN -> R.string.hud_local_ring_unknown
            RingOwner.V2 -> return
        }
    val strings = UiResources(context, HudPrefs.uiLanguage(context))
    Toast.makeText(context, strings.text(message), Toast.LENGTH_LONG).show()
}

/** Observes ownership without changing either app's accessibility setting. */
internal class RingOwnershipMonitor(
    context: Context,
    private val changed: (RingOwner) -> Unit,
) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private var registered = false
    var owner: RingOwner = RingOwner.UNKNOWN
        private set

    private val observer =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh(force = true)
        }

    fun start() {
        if (registered) return
        try {
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                false,
                observer,
            )
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED),
                false,
                observer,
            )
            registered = true
            refresh(force = true)
        } catch (_: Exception) {
            runCatching { resolver.unregisterContentObserver(observer) }
            registered = false
            owner = RingOwner.UNKNOWN
            changed(owner)
        }
    }

    fun refresh(force: Boolean = false) {
        val next = if (registered) currentRingOwner(app) else RingOwner.UNKNOWN
        if (!force && next == owner) return
        owner = next
        changed(next)
    }

    fun stop() {
        if (registered) resolver.unregisterContentObserver(observer)
        registered = false
    }
}
