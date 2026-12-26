package com.jsos.core.protocol

import kotlinx.serialization.Serializable

/**
 * What the wearer did on the glasses. The HUD reports the intent, never the raw event, and Core
 * decides what it means: the glasses are a renderer, not a second brain.
 */
@Serializable
data class HudInputBody(
    val kind: String,
    /** `touchpad`, `ring` or `key`; for the log and for later per-source settings. */
    val source: String = HudInputSources.TOUCHPAD,
    /**
     * The glasses' own count of this input (protocol 3.1). Core echoes the last one it handled in
     * each document, so the glasses know which of their guesses Core has answered. 0: not counted.
     */
    val n: Long = 0,
    /** Only a card actually visible when the gesture started carries a target. */
    val prompt: HudPromptTarget? = null,
    /** Opaque identity of the notice that owned the input when the gesture started. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val noticeId: String? = null,
    /** Scope of the photo button that was visible when the wearer tapped. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val photoTarget: HudPhotoTarget? = null,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val darkChoice: DarkChoice? = null,
)

@Serializable
data class HudPromptTarget(val coreSession: String, val windowId: Long, val row: Int)

@Serializable
data class HudPhotoTarget(val coreSession: String, val windowId: Long)

@Serializable
enum class DarkAction { LIGHT, LISTEN, READ, STOP, QUIET }

@Serializable
data class DarkChoice(val token: String, val action: DarkAction)

@Serializable
data class DarkControls(
    val token: String,
    val peer: String,
    val listening: Boolean,
    val reading: Boolean,
    val stopping: Boolean,
    val quiet: Boolean,
    val mic: Boolean,
) {
    fun permits(choice: DarkChoice): Boolean =
        choice.token == token && token.isNotBlank() && choice.action != DarkAction.LIGHT &&
            (choice.action != DarkAction.STOP || stopping)
}

object HudInputKinds {
    const val DARK_CHOICE = "dark.choice"
    /** The HUD is hidden locally and cannot offer STOP for an open microphone. */
    // Only the process on the glasses knows if the wearer is using another app.
    const val REPLY_OPEN = "reply.open"
    const val REPLY_STAY = "reply.stay"

    const val HUD_HIDDEN = "hud-hidden"

    const val APP_NOTICE_OPEN = "app-notice.open"
    const val APP_NOTICE_DISMISS = "app-notice.dismiss"

    /** The wearer left the HUD locally; Core ends its active capture and playback. */
    const val EXIT = "exit"

    /** The wearer opened the HUD and wants the current gateway chat at its newest entry. */
    const val OPEN_CHAT = "openChat"

    /** The wearer triggered the configured triple-tap shortcut on the phone. */
    const val RING_EXTENSION = "ring.extension"

    /** The HUD entered or left the wearer's manual dark display mode. */
    const val MANUAL_DARK_ON = "manual-dark-on"
    const val MANUAL_DARK_OFF = "manual-dark-off"

    /** An explicit voice gesture while the display stays dark. */
    const val DARK_VOICE = "dark-voice"

    /** Show the entries before the ones on screen. */
    const val OLDER = "older"

    /** Back towards the newest entries. */
    const val NEWER = "newer"

    /** Jump to the newest entry. */
    const val NEWEST = "newest"

    /** Next session in the list. */
    const val SESSION_NEXT = "session.next"

    /** Start or stop talking. */
    const val VOICE = "voice"

    /** Take a picture with the glasses camera and send it into the session. */
    const val PHOTO = "photo"

    /** The wearer activated the visible shortcut for a one-shot photo analysis. */
    const val PHOTO_ANALYSIS = "photo.analysis"

    /** Open the menu, or close it again; Core decides what is on it (protocol 3.1). */
    const val MENU = "menu"

    /**
     * The ring's double tap (JSOS 2.x): back out of the menu or a list, and in the conversation,
     * where there is nothing to go back from, start talking.
     */
    const val BACK = "back"

    /** Not the wearer: the glasses missed a patch's base and ask for the whole document (protocol 3.1). */
    const val SYNC = "sync"
}

/**
 * What only the glasses know, for Core to show (2.x RING TOOLS status): the ring as [RingStatus]
 * names it. Sent when it changes and whenever the link comes up.
 */
@Serializable
data class HudStatusBody(
    val ring: String = "",
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val ringForget: HudRingForgetResult? = null,
)

@Serializable
data class HudRingForgetResult(val id: String, val forgotten: Boolean)

object RingStatus {
    /** The ring bridge (accessibility service) is off. */
    const val OFF = "off"

    /** The bridge runs and looks for the R08. */
    const val SEARCHING = "searching"
    const val CONNECTED = "connected"
}

/**
 * A command for the glasses from Core, for what only the glasses can do: Rokid's own AR capture
 * lives in a system service on the glasses, the R08 ring is paired to the glasses. The glasses
 * return status for actions that require confirmation. [value] carries the argument where a kind has one.
 */
@Serializable
data class HudCommandBody(
    val kind: String,
    val value: String = "",
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val chatPin: HudChatPinCommand? = null,
)

/** Only the currently visible chat on this pair of link sessions can apply the request. */
@Serializable
data class HudChatPinCommand(val owner: String, val peer: String, val windowId: Long, val pinned: Boolean) {
    fun matches(coreSession: String, hudSession: String, visibleWindow: Long): Boolean =
        coreSession.isNotEmpty() && hudSession.isNotEmpty() && owner == coreSession && peer == hudSession &&
            windowId > 0L && windowId == visibleWindow
}

/** Core owns the deadline. The HUD receives remaining time, never an assumed shared wall clock. */
object HudQuiet {
    const val OFF = 0L
    const val ALWAYS = Long.MAX_VALUE
    const val FOREVER = -1
    val choices = listOf(0, 30, 60, 120, FOREVER)

    fun deadline(minutes: Int, now: Long): Long = when (minutes) {
        FOREVER -> ALWAYS
        30, 60, 120 -> now + minutes * 60_000L
        else -> OFF
    }

    fun active(until: Long, now: Long): Boolean = until == ALWAYS || until > now

    fun encode(until: Long, now: Long): String = when {
        until == ALWAYS -> "on"
        until <= now -> "off"
        else -> (until - now).coerceAtMost(7_200_000L).toString()
    }

    fun decode(value: String, now: Long): Long? = when (value) {
        "on" -> ALWAYS
        "off" -> OFF
        else -> value.toLongOrNull()?.takeIf { it in 1L..7_200_000L }?.let { now + it }
    }
}

object HudCommandKinds {
    const val CHAT_PIN_SET = "chat.pin.set"

    /** One relative step on the glasses. Accepted values are -1 and 1. */
    const val BRIGHTNESS_STEP = "display.brightnessStep"

    /** Open an installed, normally launchable glasses app by its exact display name. */
    const val OPEN_APP = "app.open"

    /** Rokid AR picture: the view through the glasses with the display content. */
    const val AR_PICTURE = "ar.picture"

    /** Rokid mixed recording (camera plus display), started and stopped. */
    const val AR_RECORD_START = "ar.record.start"
    const val AR_RECORD_STOP = "ar.record.stop"

    /** The ring's triple and quadruple tap outside JSOS; value from [RingTapAction.encode]. */
    const val RING_ACTIONS = "ring.actions"

    /** Look for the R08 ring and pair or reconnect it. */
    const val RING_RECONNECT = "ring.reconnect"

    /** Remove the ring's pairing from the glasses. */
    const val RING_FORGET = "ring.forget"

    /** Switch the ring bridge on (or open the accessibility settings where JSOS may not). */
    const val RING_SETUP = "ring.setup"

    const val DARK_CONTROLS = "dark.controls"
    /** 2.x "Wake on Stream": value `on` or `off`; new documents light the display only when on. */
    const val WAKE_ON_STREAM = "wake.stream"

    /** Enable voice gestures with a manually dark display; value is on or off. */
    const val DARK_VOICE_ENABLED = "dark-voice-enabled"
    const val UI_LANGUAGE = "ui.language"

    /** Idempotent request; the HUD reports its actual state back with MANUAL_DARK_ON/OFF. */
    const val MANUAL_DARK_SET = "display.manualDark"

    /** Temporary voice-controlled display blank. Never changes the ring sleep preference. */
    const val VOICE_DARK_SET = "display.voiceDark"

    fun voiceDisplayValue(dark: Boolean, owner: String, peer: String): String =
        (if (dark) "on:" else "off:") + owner.length + ":" + owner + peer

    fun voiceDisplayTarget(value: String, owner: String, peer: String): Boolean? =
        if (owner.isBlank() || peer.isBlank()) null else when (value) {
            voiceDisplayValue(true, owner, peer) -> true
            voiceDisplayValue(false, owner, peer) -> false
            else -> null
        }

    /** A transient completed-reply notice. The value is its display label. */
    const val REPLY_NOTICE = "wake.reply"
    const val QUIET_UNTIL = "quiet.until"
    const val REPLY_CHECK = "wake.check"
    const val REPLY_ROUTED = "wake.routed"

    /** Close JSOS on the glasses; the wearer confirmed with a second double tap (2.x exit). */
    const val EXIT = "exit"
}

object HudInputSources {
    const val TOUCHPAD = "touchpad"
    const val RING = "ring"
    const val KEY = "key"

    /** The glasses themselves, not the wearer (a [HudInputKinds.SYNC]). */
    const val HUD = "hud"
}
