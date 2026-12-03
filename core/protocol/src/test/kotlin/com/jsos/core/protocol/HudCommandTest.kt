package com.jsos.core.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HudCommandTest {
    @Test
    fun legacyDeviceCommandsKeepTheSamePayload() {
        val legacy = """{"kind":"app.open","value":"Kamera"}"""
        val command = ProtocolJson.codec.decodeFromString(HudCommandBody.serializer(), legacy)
        assertNull(command.chatPin)
        assertEquals(legacy, ProtocolJson.codec.encodeToString(HudCommandBody.serializer(), command))
    }

    @Test
    fun explicitPinValueRoundTripsAndCannotCrossWindowOrLinkSessions() {
        val pin = HudChatPinCommand("core", "hud", 12L, pinned = true)
        for (pinned in listOf(true, false)) {
            val command = HudCommandBody(HudCommandKinds.CHAT_PIN_SET, chatPin = pin.copy(pinned = pinned))
            val encoded = ProtocolJson.codec.encodeToString(HudCommandBody.serializer(), command)
            assertEquals(command, ProtocolJson.codec.decodeFromString(HudCommandBody.serializer(), encoded))
        }
        assertTrue(pin.matches("core", "hud", 12L))
        assertFalse(pin.matches("new-core", "hud", 12L))
        assertFalse(pin.matches("core", "new-hud", 12L))
        assertFalse(pin.matches("core", "hud", 13L))
        assertFalse(pin.copy(windowId = 0L).matches("core", "hud", 0L))
        assertFalse(pin.copy(owner = "").matches("", "hud", 12L))
    }
}
