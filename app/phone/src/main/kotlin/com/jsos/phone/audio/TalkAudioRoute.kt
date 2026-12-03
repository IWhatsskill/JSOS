package com.jsos.phone.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Where Live Talk audio goes; [external] means a headset or the glasses, i.e. no speaker echo;
 * [glasses] means the Rokid glasses themselves, so their microphone can listen.
 */
data class TalkRoute(
    val label: String,
    val external: Boolean,
    val glasses: Boolean = false,
)

/**
 * Routes Live Talk and dictation in communication mode: the Rokid glasses first (a Bluetooth
 * headset, found as 2.x found them, [GlassesAudio]), then any connected headset (Bluetooth, wired,
 * USB), otherwise the phone speaker.
 */
class TalkAudioRoute(
    context: Context,
    private val log: (String) -> Unit = {},
) {
    private val audioManager: AudioManager = context.applicationContext.getSystemService(AudioManager::class.java)

    /** The glasses while they are the communication device; their microphone is looked up from it. */
    @Volatile private var glassesDevice: AudioDeviceInfo? = null

    fun apply(): TalkRoute {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        val volume = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = audioManager.availableCommunicationDevices
            val glasses =
                GlassesAudio
                    .glasses(
                        devices.map(::port),
                        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map(::port),
                    )?.let { found -> devices.firstOrNull { it.id == found.id } }
            val chosen =
                glasses
                    ?: headsetPriority().firstNotNullOfOrNull { type -> devices.firstOrNull { it.type == type } }
                    ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (chosen != null && audioManager.setCommunicationDevice(chosen)) {
                val route =
                    TalkRoute(
                        label = if (chosen === glasses) "glasses" else label(chosen.type),
                        external = chosen.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                        glasses = chosen === glasses,
                    )
                glassesDevice = glasses.takeIf { route.glasses }
                log("audio route: ${route.label}, voice volume $volume/$max")
                return route
            }
        }
        glassesDevice = null
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = true
        log("audio route: speakerphone fallback, voice volume $volume/$max")
        return TalkRoute("phone speaker", external = false)
    }

    /**
     * The glasses' microphone while they are the communication device ([apply] chose them); null
     * otherwise or while Android does not list it yet.
     */
    fun glassesInput(): AudioDeviceInfo? {
        val output = glassesDevice ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audioManager.communicationDevice?.id != output.id) {
            return null
        }
        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val found = GlassesAudio.input(port(output), inputs.map(::port)) ?: return null
        return inputs.firstOrNull { it.id == found.id }
    }

    /** The phone's own speaker as the communication device (2.x TTS OUT PHONE). */
    fun applySpeaker() {
        glassesDevice = null
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val speaker =
                audioManager.availableCommunicationDevices.firstOrNull {
                    it.type ==
                        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
            if (speaker != null && audioManager.setCommunicationDevice(speaker)) return
        }
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = true
    }

    fun clear() {
        glassesDevice = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager.clearCommunicationDevice()
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = false
        audioManager.mode = AudioManager.MODE_NORMAL
    }

    private fun port(device: AudioDeviceInfo) =
        AudioPort(device.id, device.type, device.productName?.toString().orEmpty(), device.address.orEmpty())

    @RequiresApi(Build.VERSION_CODES.S)
    private fun label(type: Int): String =
        when (type) {
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth headset"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired headset"
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "usb headset"
            AudioDeviceInfo.TYPE_HEARING_AID -> "hearing aid"
            else -> "phone speaker"
        }

    /** Headset types in order of preference; BLE headsets exist from API 31, where this runs. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun headsetPriority(): List<Int> =
        listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
}
