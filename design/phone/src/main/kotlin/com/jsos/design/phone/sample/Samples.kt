package com.jsos.design.phone.sample

import com.jsos.design.phone.components.StatusTone
import com.jsos.design.phone.screens.Author
import com.jsos.design.phone.screens.ChatMessage
import com.jsos.design.phone.screens.ChatUiState
import com.jsos.design.phone.screens.GatewayFormState
import com.jsos.design.phone.screens.GlassesMode
import com.jsos.design.phone.screens.HomeUiState
import com.jsos.design.phone.screens.HudCarrier
import com.jsos.design.phone.screens.HudDeviceState
import com.jsos.design.phone.screens.HudLinkFormState
import com.jsos.design.phone.screens.LatestMessage
import com.jsos.design.phone.screens.LiveStateRow
import com.jsos.design.phone.screens.LiveTalkState
import com.jsos.design.phone.screens.MessageKind
import com.jsos.design.phone.screens.ReplyMode
import com.jsos.design.phone.screens.SessionChipState
import com.jsos.design.phone.screens.SettingsRowState
import com.jsos.design.phone.screens.SettingsUiState
import com.jsos.design.phone.screens.ValueTone
import com.jsos.design.phone.screens.VoiceUiState

/**
 * Sample states that reproduce the step-B canvas. They are design fixtures for screenshot tests
 * and the app shell until Core feeds real state; every value is a public demo label.
 */
object Samples {
    val home =
        HomeUiState(
            sessionName = "Review",
            sessionOnline = true,
            coreOnline = true,
            gatewayOnline = true,
            hudOnline = false,
            liveState =
                listOf(
                    LiveStateRow("Gateway", "Connected 00:55:06", ValueTone.Ok),
                    LiveStateRow("Protocol", "4 · TLS", ValueTone.Accent),
                    LiveStateRow("Model", "GPT 5.5"),
                    LiveStateRow("Voice", "LIVE", ValueTone.Live),
                    LiveStateRow("TTS", "OFF", ValueTone.Muted),
                    LiveStateRow("Watch", "Paired · 80 %", ValueTone.Ok),
                ),
            glassesMode = GlassesMode.Command,
            glassesState = "IDLE",
            sessions =
                listOf(
                    SessionChipState("Review – Web", unread = 5, selected = true),
                    SessionChipState("Codex – Admin"),
                    SessionChipState("Research"),
                ),
            latest = LatestMessage(sender = "Review", time = "23:04", text = "Session reset. Ready when you are."),
            pendingPhotos = 0,
        )

    val chat =
        ChatUiState(
            sessionName = "Review – Web",
            sessionReady = true,
            model = "GPT 5.5",
            messages =
                listOf(
                    ChatMessage(Author.You, "YOU", "/reset", MessageKind.Command),
                    ChatMessage(Author.Assistant, "REVIEW", "Session reset.", MessageKind.Confirmation),
                    ChatMessage(Author.You, "YOU · VOICE", "What is on my calendar tomorrow morning?"),
                    ChatMessage(
                        Author.Assistant,
                        "REVIEW",
                        "Two things: dentist at 09:30, then the JSOS review call at 11:00. The morning is otherwise free",
                        streaming = true,
                    ),
                ),
            olderCount = 3,
            composerText = "",
        )

    val voice =
        VoiceUiState(
            engineStatus = "READY",
            engineTone = StatusTone.Ok,
            engineModel = "DEVICE",
            wakeOn = false,
            wakeHint = "Say an agent name first. Continue speaking without repeating it.",
            liveTalk = LiveTalkState(live = true, output = "phone speaker", elapsed = "00:42"),
            glassesMode = GlassesMode.Command,
            glassesState = "IDLE",
            ttsOn = false,
            ttsProvider = "ElevenLabs",
            note = listOf("Core Live = phone speaker.", "Glasses button = STT or Rokid Live."),
        )

    val settings =
        SettingsUiState(
            version = "3.0.0-dev",
            replyMode = ReplyMode.Speak,
            rows =
                listOf(
                    SettingsRowState(
                        "SYSTEM LINK",
                        "OpenClaw gateway",
                        "wss · protocol 4–5 · device key present",
                        "ONLINE" to StatusTone.Ok,
                        emphasized = true,
                    ),
                    SettingsRowState(
                        "HUD LINK",
                        "Rokid glasses",
                        "Hi Rokid CXR-L · direct CXR-M fallback",
                        "OFFLINE" to StatusTone.Warn,
                        emphasized = true,
                    ),
                    SettingsRowState("HUD DEPLOYMENT", "JSOS HUD APK", "installed 3.0.0-dev · via Hi Rokid"),
                    SettingsRowState(
                        "VOICE MATRIX",
                        "Recognition and language",
                        "Realtime STT · fallback device · de-DE",
                    ),
                    SettingsRowState(
                        "WATCH",
                        "JSOS Watch",
                        "Galaxy Watch6 · paired · Data Layer",
                        "PAIRED" to StatusTone.Ok,
                    ),
                    SettingsRowState("CODEX", "Codex bridge", "user-managed host · not configured"),
                    SettingsRowState("DEV ACCESS", "Diagnostics", "debug bridge off · logs redacted"),
                ),
        )

    /** Gateway link form; the host is a documentation address (TEST-NET-1), the token a demo label. */
    val gatewayForm =
        GatewayFormState(
            host = "192.0.2.10",
            token = "demo-token",
            status = "ONLINE",
            tone = StatusTone.Ok,
            deviceId = "3f9a1c07b2e4",
            transport = "ws · protocol 5",
            connected = true,
        )

    /** HUD LINK card as Core renders it while a scan runs; name and id are demo values. */
    val hudForm =
        HudLinkFormState(
            status = "OFFLINE",
            tone = StatusTone.Warn,
            detail = "CXR-M direct · not paired",
            accessKey = "",
            clientSecret = "",
            credentialsSaved = true,
            carrier = HudCarrier.Direct,
            hiRokidInstalled = true,
            scanning = true,
            devices = listOf(HudDeviceState("Rokid Glasses", "7F:3A")),
            connected = false,
            canReconnect = true,
            canDeploy = true,
        )

    /** Settings as Core renders it: the SYSTEM LINK and HUD LINK cards replace the first two rows. */
    val settingsWithGateway = settings.copy(rows = settings.rows.drop(2), gateway = gatewayForm, hud = hudForm)

    /** Online, but the gateway refused the session list: SYSTEM LINK says why (2.x). */
    val settingsSessionListRefused =
        settings.copy(
            rows = emptyList(),
            gateway = gatewayForm.copy(sessionList = "INVALID_REQUEST: missing scope: operator.read"),
        )
}
