package com.jsos.phone.core

import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.TalkState
import com.jsos.transport.rokid.CarrierKind
import com.jsos.transport.rokid.HudLinkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CoreServiceStateTest {
    private val linked = HudLinkState.Ready(CarrierKind.HI_ROKID, peerApp = "3.0.0-dev-v2debug")

    @Test
    fun `everything up reads as two parts`() {
        assertEquals(
            "Gateway connected · Glasses linked",
            CoreServiceState.statusLine(ConnectionState.Connected(protocol = 3), linked, TalkState.Idle),
        )
    }

    @Test
    fun `glasses that were never paired are left out`() {
        assertEquals(
            "Gateway offline",
            CoreServiceState.statusLine(ConnectionState.Disconnected, HudLinkState.Off, TalkState.Idle),
        )
    }

    @Test
    fun `a running call comes first, whatever its phase`() {
        for (talk in listOf(TalkState.Connecting, TalkState.Listening, TalkState.Speaking)) {
            assertEquals(
                "Live Talk · Gateway connected · Glasses linked",
                CoreServiceState.statusLine(ConnectionState.Connected(protocol = 3), linked, talk),
            )
        }
    }

    @Test
    fun `links on their way back say so`() {
        assertEquals(
            "Gateway connecting · Glasses reconnecting",
            CoreServiceState.statusLine(
                ConnectionState.Authenticating,
                HudLinkState.Waiting(CarrierKind.DIRECT, attempt = 2, retryInMs = 1_500),
                TalkState.Idle,
            ),
        )
        assertEquals(
            "Gateway pairing required · Glasses reconnecting",
            CoreServiceState.statusLine(
                ConnectionState.PairingRequired("approve this device"),
                HudLinkState.Connecting(CarrierKind.DIRECT, attempt = 1),
                TalkState.Idle,
            ),
        )
    }

    @Test
    fun `error texts never reach the lock screen`() {
        val line =
            CoreServiceState.statusLine(
                ConnectionState.Error("ws://gateway.example:18789 refused"),
                HudLinkState.Failed(CarrierKind.DIRECT, "serial ABC123 does not match"),
                TalkState.Error("relay closed by gateway.example"),
            )
        assertEquals("Gateway error · Glasses offline", line)
        assertFalse(line.contains("example"))
        assertFalse(line.contains("ABC123"))
    }
}
