package com.jsos.phone.core

import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.openclaw.TalkState
import com.jsos.core.openclaw.isRunning
import com.jsos.transport.rokid.HudLinkState

/**
 * What the ongoing Core notification says. Built only from link states: never a host, an error
 * text from the gateway, a session name or message content, because the line sits on the lock
 * screen.
 */
internal object CoreServiceState {
    fun statusLine(
        gateway: ConnectionState,
        glasses: HudLinkState,
        talk: TalkState,
    ): String = listOfNotNull(talkPart(talk), gatewayPart(gateway), glassesPart(glasses)).joinToString(SEPARATOR)

    private fun talkPart(talk: TalkState): String? = if (talk.isRunning) "Live Talk" else null

    private fun gatewayPart(gateway: ConnectionState): String =
        when (gateway) {
            is ConnectionState.Connected -> "Gateway connected"
            ConnectionState.Connecting, ConnectionState.Authenticating -> "Gateway connecting"
            is ConnectionState.PairingRequired -> "Gateway pairing required"
            is ConnectionState.Error -> "Gateway error"
            ConnectionState.Disconnected -> "Gateway offline"
        }

    /** Glasses that were never paired are not mentioned at all. */
    private fun glassesPart(glasses: HudLinkState): String? =
        when (glasses) {
            HudLinkState.Off -> null
            is HudLinkState.Ready -> "Glasses linked"
            is HudLinkState.Connecting, is HudLinkState.Waiting -> "Glasses reconnecting"
            is HudLinkState.Failed -> "Glasses offline"
        }

    private const val SEPARATOR = " · "
}
