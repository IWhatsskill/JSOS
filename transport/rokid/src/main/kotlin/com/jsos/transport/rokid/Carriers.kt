package com.jsos.transport.rokid

import com.jsos.core.protocol.LinkCarrier

/** The two ways Core reaches the glasses; both carry the same V2 link protocol. */
enum class CarrierKind(
    val label: String,
) {
    /** Rokid client-m: Core owns the Bluetooth link itself (BLE pairing, SN verification). */
    DIRECT("CXR-M direct"),

    /** Rokid client-l: Core talks through the Hi Rokid app, which owns the glasses link. */
    HI_ROKID("Hi Rokid"),
}

/** What the direct carrier needs to come back without a new BLE scan. */
data class SavedGlasses(
    val socketUuid: String,
    val macAddress: String,
)

sealed interface DirectPairing {
    /** A device from the BLE scan; [handle] is the platform `BluetoothDevice`. */
    data class Discovered(
        val handle: Any,
    ) : DirectPairing

    data class Saved(
        val glasses: SavedGlasses,
    ) : DirectPairing
}

/** Rokid developer credentials for the direct path; the app stores them encrypted. */
interface RokidCredentials {
    val accessKey: String
    val clientSecret: String

    val isConfigured: Boolean get() = accessKey.isNotBlank() && clientSecret.isNotBlank()
}

/** Pairing state the direct carrier keeps between runs (identifiers, never logged). */
interface GlassesStore {
    var savedGlasses: SavedGlasses?
    var snPayload: ByteArray?
    var preferredCarrier: CarrierKind?

    /** Display brightness the wearer chose, 0..15 as the CXR SDK counts it. */
    var glassBrightness: Int
}

class InMemoryGlassesStore : GlassesStore {
    override var savedGlasses: SavedGlasses? = null
    override var snPayload: ByteArray? = null
    override var preferredCarrier: CarrierKind? = null
    override var glassBrightness: Int = GlassesDisplay.DEFAULT_BRIGHTNESS
}

/**
 * A carrier that can light the glasses display from the phone. Only the direct CXR-M link can:
 * the SDK sets the brightness and the screen-off timeout of the micro-LED, which Android's power
 * manager on the glasses does not control (JSOS 2.x `WakeSignalManager`). The Hi Rokid client
 * (CXR-L) has no such call, so over Hi Rokid the glasses app wakes itself.
 */
interface GlassesDisplay {
    /** Lights the display and restarts its idle timer; false when the link is not up. */
    fun wakeDisplay(): Boolean

    companion object {
        const val MIN_BRIGHTNESS = 0
        const val MAX_BRIGHTNESS = 15

        /** JSOS 2.x default; the wearer's own value is stored once a setting exists. */
        const val DEFAULT_BRIGHTNESS = 0

        /** The glasses turn the display off after this long; a wake restarts the timer. */
        const val SCREEN_OFF_TIMEOUT_S = 30L
    }
}

/** Builds carriers; the app provides the Android SDK ones, tests provide fakes. */
interface CarrierFactory {
    fun direct(
        pairing: DirectPairing,
        attempt: Int,
    ): LinkCarrier

    fun hiRokid(token: String): LinkCarrier
}

/** A carrier distinguishes a temporary transport failure from a terminal authorization or safety failure. */
interface CarrierFailurePolicy {
    val retryableFailure: Boolean
}

/**
 * A carrier that can manage the HUD app on the glasses. Hi Rokid can (it installs and starts
 * apps for its own ecosystem); the direct CXR-M link cannot, so there the HUD is installed the
 * usual Android way. Results arrive on the main thread.
 */
interface GlassesApps {
    /** Is the JSOS HUD on the glasses? */
    fun isHudInstalled(onResult: (Boolean) -> Unit)

    /** Brings the HUD to the front, for example when the glasses sit at their launcher. */
    fun startHud(onResult: (Boolean) -> Unit = {})

    /** Uploads and installs an APK from a local file; minutes, not seconds. */
    fun installHud(
        apkPath: String,
        onResult: (Boolean) -> Unit,
    )
}

/**
 * A carrier that can take a picture with the glasses camera. Both Rokid links can; the frame
 * comes back as JPEG bytes, or an error message when the glasses refuse or stay silent.
 */
interface GlassesCamera {
    /** A photo at [width] x [height] and JPEG [quality]; the defaults are the full photo, small ones travel faster. */
    fun takePhoto(
        width: Int = WIDTH,
        height: Int = HEIGHT,
        quality: Int = QUALITY,
        onResult: (ByteArray?, String?) -> Unit,
    )

    companion object {
        /** JSOS 2.x settings, proven on this camera. */
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val QUALITY = 75
        const val TIMEOUT_MS = 20_000L
    }
}

/** Hardware key on the glasses as the SDKs report it (long press = AI key). */
enum class GlassesKey { AI_KEY_DOWN, AI_KEY_UP, AI_EXIT }

/** A glasses candidate from the BLE scan; [handle] is the platform `BluetoothDevice`. */
data class DiscoveredGlasses(
    val name: String,
    val address: String,
    val rssi: Int,
    val handle: Any,
)
