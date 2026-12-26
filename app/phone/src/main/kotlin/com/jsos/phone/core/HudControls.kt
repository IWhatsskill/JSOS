package com.jsos.phone.core

import android.net.Uri
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.DiscoveredGlasses
import kotlinx.coroutines.flow.StateFlow

/** Rokid developer keys as the user entered them; Core keeps them encrypted. */
data class RokidKeys(
    val accessKey: String = "",
    val clientSecret: String = "",
) {
    val isConfigured: Boolean get() = accessKey.isNotBlank() && clientSecret.isNotBlank()
}

/** Pairing and link controls for the glasses (phase E2); the link state itself is [CoreRuntime.hudLink]. */
interface HudControls {
    val keys: StateFlow<RokidKeys>
    val carrier: StateFlow<CarrierKind>
    val devices: StateFlow<List<DiscoveredGlasses>>
    val scanning: StateFlow<Boolean>
    val canReconnect: Boolean
    val hiRokidInstalled: Boolean

    /** Runtime permissions a BLE scan needs on this device. */
    val scanPermissions: List<String>

    fun saveKeys(keys: RokidKeys)

    fun chooseCarrier(kind: CarrierKind)

    /** False when permissions are missing or Bluetooth is off. */
    fun startScan(): Boolean

    fun stopScan()

    fun pair(device: DiscoveredGlasses)

    fun reconnect(): Boolean

    fun connectHiRokid(token: String)

    fun disconnect()

    /** 2.x "Wake on Stream": new content lights the glasses display. */
    val wakeOnStream: StateFlow<Boolean>

    fun setWakeOnStream(on: Boolean)

    val quietUntil: StateFlow<Long> get() = kotlinx.coroutines.flow.MutableStateFlow(0L)
    fun setQuiet(minutes: Int) {}

    val talkVisualEnabled: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(false)

    fun setTalkVisualEnabled(on: Boolean) {}

    val weatherEnabled: StateFlow<Boolean>

    fun setWeatherEnabled(on: Boolean)

    val hudLayout: StateFlow<String>

    fun setHudLayout(layout: String)

    val hudMenuStyle: StateFlow<String>

    fun setHudMenuStyle(style: String)

    val darkHudVoice: StateFlow<Boolean>

    fun setDarkHudVoice(on: Boolean)

    /** The glasses display brightness, 0..15 as the CXR SDK counts; only the direct link can set it (2.x). */
    val brightness: StateFlow<Int>

    fun setBrightness(level: Int)

    /** 2.x "Clear pairing": forget the glasses paired over the direct link. */
    fun forget()

    /** True when the linked carrier can install and start the HUD app (Hi Rokid). */
    val canDeploy: Boolean

    /** Brings the HUD to the front on the glasses. */
    fun startHud(onResult: (Boolean) -> Unit = {})

    /** Takes a picture with the glasses camera and sends it into the current session. */
    fun takePhoto(onResult: (Boolean, String) -> Unit = { _, _ -> })

    val deployment: StateFlow<HudDeployment>
    fun installHud(apk: Uri)
    fun cancelInstallHud()
}
