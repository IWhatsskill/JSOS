package com.jsos.transport.rokid.hud

import java.util.UUID

/**
 * What the glasses write to the R08 ring over its custom GATT service so that it sends plain media
 * keys (JSOS 2.x `R08BleController`, device-proven): 16-byte packets with the touch-control opcode,
 * the last byte the sum of the others.
 */
object R08Packets {
    val SERVICE: UUID = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    val WRITE_CHARACTERISTIC: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    const val OPCODE_TOUCH_CONTROL: Byte = 0x3B
    const val APP_TYPE_MUSIC_KEYS: Byte = 0x01
    const val SIZE = 16

    /** Touch mode "music keys" with the ring's own sleep time in minutes. */
    fun touchConfig(
        appType: Byte,
        sleepMinutes: Int,
    ): ByteArray = packet(0x00, appType, sleepMinutes.toByte())

    fun gestureConfig(
        appType: Byte,
        strength: Byte,
    ): ByteArray = packet(0x01, appType, strength)

    /** Keeps the touch pad awake; sent again every keep-alive interval. */
    fun sleepWake(
        category: Byte,
        state: Byte,
    ): ByteArray = packet(0x02, category, state)

    private fun packet(
        sub: Byte,
        a: Byte,
        b: Byte,
    ): ByteArray {
        val bytes = ByteArray(SIZE)
        bytes[0] = OPCODE_TOUCH_CONTROL
        bytes[1] = 0x02
        bytes[2] = sub
        bytes[3] = a
        bytes[4] = b
        bytes[SIZE - 1] = (bytes.take(SIZE - 1).sumOf { it.toInt() and 0xFF } and 0xFF).toByte()
        return bytes
    }

    /** The ring advertises itself as "R08…". */
    fun isRing(name: String?): Boolean = name?.uppercase()?.startsWith("R08") == true
}
