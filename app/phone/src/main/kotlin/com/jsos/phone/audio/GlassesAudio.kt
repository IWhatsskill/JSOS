package com.jsos.phone.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo

/** An audio device as Android lists it, reduced to what finding the glasses needs (testable without Android). */
data class AudioPort(
    val id: Int,
    val type: Int,
    val name: String,
    val address: String,
)

/**
 * How Core finds the Rokid glasses among the phone's audio devices and makes sure their microphone
 * is the one that listens (JSOS 2.x `GlassesMicRoute`): the glasses are a Bluetooth headset named
 * like them or at the address of their media output, their microphone the Bluetooth input at the
 * same address. Android may still record through the phone's own microphone; a recording from the
 * glasses is only taken once Android routes it to theirs.
 */
object GlassesAudio {
    /** What the wearer is told when the glasses' microphone does not take over. */
    const val MIC_MISSING =
        "Glasses microphone not available - nothing recorded, " +
            "the phone's microphone would have listened."

    // Only compared with what Android reports; on a phone without BLE audio the value never shows up.
    @SuppressLint("InlinedApi")
    fun isHeadset(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLE_HEADSET

    fun looksLikeGlasses(name: String): Boolean =
        name.contains("glasses", ignoreCase = true) || name.contains("rokid", ignoreCase = true)

    /** The glasses among the communication [devices], by name or by the address of their media output. */
    fun glasses(
        devices: List<AudioPort>,
        mediaOutputs: List<AudioPort>,
    ): AudioPort? {
        val addresses =
            mediaOutputs
                .filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && looksLikeGlasses(it.name) }
                .map { it.address }
                .filter { it.isNotBlank() }
                .toSet()
        return devices
            .filter { isHeadset(it.type) }
            .firstOrNull { looksLikeGlasses(it.name) || (it.address.isNotBlank() && it.address in addresses) }
    }

    /** The glasses' microphone for their communication device [output], if Android lists it yet. */
    fun input(
        output: AudioPort,
        inputs: List<AudioPort>,
    ): AudioPort? {
        val headsets = inputs.filter { isHeadset(it.type) }
        return headsets.firstOrNull { output.address.isNotBlank() && it.address == output.address }
            ?: headsets.filter { looksLikeGlasses(it.name) }.singleOrNull()
            // The only Bluetooth microphone while the glasses are the communication device is theirs.
            ?: headsets.singleOrNull()
    }

    /**
     * Waits, [attempts] times [stepMs], until a recording goes through the glasses' microphone,
     * asking Android for it once the microphone is listed (its Bluetooth input can appear late).
     * False when it never does or the recording is no longer wanted.
     */
    fun awaitRouted(
        input: () -> Int?,
        routed: () -> Int?,
        prefer: (Int) -> Boolean,
        wanted: () -> Boolean,
        sleep: (Long) -> Unit = Thread::sleep,
        attempts: Int = ROUTE_ATTEMPTS,
        stepMs: Long = ROUTE_STEP_MS,
    ): Boolean {
        var preferred: Int? = null
        repeat(attempts) {
            if (!wanted()) return false
            val id = input()
            if (id != null) {
                if (routed() == id) return true
                if (preferred != id && prefer(id)) preferred = id
                if (routed() == id) return true
            }
            sleep(stepMs)
        }
        return false
    }

    /** 2.x: two seconds for the Bluetooth microphone to take over. */
    private const val ROUTE_ATTEMPTS = 40
    private const val ROUTE_STEP_MS = 50L
}
