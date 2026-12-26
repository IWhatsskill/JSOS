package com.jsos.extension.phone

import android.content.Context
import android.media.AudioDeviceInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.jsos.core.hud.document.HudChatHeader
import com.jsos.core.hud.document.HudCompanionPhase
import com.jsos.core.openclaw.OpenClawClient
import com.jsos.core.openclaw.SessionInfo
import com.jsos.core.protocol.HudMediaFrame
import com.jsos.core.protocol.HudMediaStatus
import com.jsos.design.phone.components.JsosTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import java.util.ServiceLoader

/**
 * An extension of JSOS Core from a private overlay build (docs/decisions/0004-private-overlay.md).
 * The public build has none. An overlay module provides implementations through
 * [ServiceLoader] (`META-INF/services/com.jsos.extension.phone.CoreExtension`); Core starts each
 * once, after its own start, and hands it the [ExtensionHost].
 */
interface CoreExtension {
    fun voiceOptions(): List<VoiceOptionSwitch> = emptyList()

    /** Short stable name for the log. */
    val id: String

    fun start(host: ExtensionHost)

    /** Optional explicitly allowlisted settings for user-approved local app migration. */
    val settingsMigrationId: String? get() = null

    /** Reads the extension's own settings. The caller encrypts the returned payload immediately. */
    fun exportSettingsForMigration(context: Context): String? = null

    /** True when a fresh installation already has settings that must not be overwritten. */
    fun hasSettingsForMigration(context: Context): Boolean = false

    /** Validate and durably apply an identical payload on each retry before Core starts. */
    fun importSettingsFromMigration(
        context: Context,
        payload: String,
    ) = Unit

    /** Screens this extension adds to the phone app; asked once after [start]. */
    fun screens(): List<ExtensionScreen> = emptyList()

    /** Views this extension adds to the glasses, each a box on their menu; asked once after [start]. */
    fun hudApps(): List<ExtensionHudApp> = emptyList()

    fun watchChannels(): List<ExtensionWatchChannel> = emptyList()

    /**
     * Words dictated on the glasses, before they go to the agent: true when this extension carried
     * them out as a command itself (then nothing is sent). [withPhotos]: photos wait to go along.
     */
    fun handleCommand(
        text: String,
        withPhotos: Boolean,
    ): Boolean = false

    /** Only final, explicitly addressed wearer speech is eligible for a local live action. */
    fun handleLiveCommand(text: String): Boolean = false

    /** [fromGlasses] identifies a glasses-initiated live turn, not merely a connected headset. */
    fun handleLiveCommand(
        text: String,
        fromGlasses: Boolean,
    ): Boolean = handleLiveCommand(text)

    /** Only explicitly addressed local navigation, before an open HUD app receives a dictated message. */
    fun handleHudAppCommand(
        text: String,
        withPhotos: Boolean,
    ): Boolean = false

    /** What this extension adds to Core's gateway connection (a login proxy in front of a gateway); null for nothing. */
    fun gatewayAccess(): ExtensionGatewayAccess? = null

    /** Available before extension start, so the first connection uses the selected login. */
    fun personalLoginSlot(context: Context, webSocketUrl: String): String? = null

    /** An optional local naming style for chat presentation. */
    fun chatNames(): ExtensionChatNames? = null

    /** Speech recognisers this extension adds; the user chooses one in Settings. Asked once after [start]. */
    fun recognizers(): List<ExtensionRecognizer> = emptyList()

    /** An event from Hi Rokid when the native assistant starts. Observers do not take over the key. */
    fun onNativeAiStart() = Unit

    /** An optional phone action the wearer can assign to a triple tap on the ring. */
    fun ringShortcut(): ExtensionRingShortcut? = null

    /** Names and words the recognisers should expect (this extension's features); asked on every recognition. */
    fun vocabulary(): List<String> = emptyList()
}

/** The menu label and phone action for a configurable ring shortcut. */
data class ExtensionRingShortcut(
    val label: String,
    val trigger: () -> ExtensionRingResult,
)

/** A shortcut can open its application while leaving any pending HUD card in place. */
data class ExtensionRingResult(
    val handled: Boolean,
    val openHudAppId: String? = null,
)

/**
 * A recogniser for whole utterances (the speaker stopped): 24 kHz mono 16-bit WAV in, text out.
 * Core records, cuts silence and filters invented sentences; the recogniser only transcribes.
 */
interface ExtensionRecognizer {
    val id: String

    /** Name on the settings card. */
    val label: String

    /** Why it cannot run now, or null. */
    fun unavailable(): String?

    suspend fun transcribe(
        wav: ByteArray,
        durationMs: Int,
        language: String,
        vocabulary: List<String>,
    ): ExtensionTranscript
}

sealed interface ExtensionTranscript {
    data class Text(
        val text: String,
    ) : ExtensionTranscript

    data object NoSpeech : ExtensionTranscript

    data class Failed(
        val message: String,
    ) : ExtensionTranscript
}

/**
 * A gateway behind an identity-aware proxy (Cloudflare Access and the like): the handshake carries
 * the browser session's cookie instead of a token, a workspace may want its own session filters,
 * and a refused handshake means the proxy wants a login again.
 */
interface ExtensionGatewayAccess {
    /** Extra handshake headers for the gateway at [originUrl]; asked on every (re)connect. */
    fun headers(originUrl: String): Map<String, String> = emptyMap()

    /** Extra `sessions.list` filters for the gateway at [webSocketUrl]. */
    fun sessionFilters(webSocketUrl: String): Map<String, Boolean> = emptyMap()

    /** The handshake to [originUrl] was refused with [httpCode]; Core keeps retrying with backoff. */
    fun onRejected(
        originUrl: String,
        httpCode: Int,
    ) = Unit

    /** Selection that owned the actual refused socket, including across asynchronous delivery. */
    fun onRejected(
        originUrl: String,
        httpCode: Int,
        selection: Long,
    ) = onRejected(originUrl, httpCode)
}

/**
 * JSOS Core's application. A service of an extension that Android starts on its own (an
 * accessibility service after a reboot) reaches Core through it; Core starts if it is not running.
 */
interface ExtensionHostProvider {
    val extensionHost: ExtensionHost
}

/**
 * A screen an extension adds. Tool screens use [label] and [icon] on Home and in the sidebar.
 * [settingsLabel] adds an optional localized link in Core settings. [content] draws the screen
 * and leaves through [ExtensionNavigation].
 */
class ExtensionScreen(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val settingsLabel: (@Composable () -> String)? = null,
    val showInTools: Boolean = true,
    val priority: Int = 100,
    val summary: (@Composable () -> String?)? = null,
    val content: @Composable (ExtensionNavigation) -> Unit,
)

/** How an extension screen leaves: to one of the app's tabs, or back to its previous screen. */
class ExtensionNavigation(
    val onTab: (JsosTab) -> Unit,
    val settings: Boolean,
    val openSettings: () -> Unit = {},
    val close: () -> Unit,
) {
    constructor(onTab: (JsosTab) -> Unit, close: () -> Unit) : this(onTab, false, close = close)
}

/**
 * What Core offers an extension. It grows with the features that need it and only ever exposes
 * what the public app has anyway; nothing private is named here.
 */
interface ExtensionHost {
    val context: Context
    val client: OpenClawClient
    val scope: CoroutineScope

    /** Reading aloud with the phone's reading voice. */
    val speech: ExtensionSpeech

    /** The glasses, as far as an extension uses them. */
    val glasses: ExtensionGlasses

    /** The microphone and the audio route for a live voice session of an extension's own. */
    val liveAudio: ExtensionLiveAudio

    /** The gateway Core is set up for, for a service that authenticates with it; null before setup. */
    fun gateway(): ExtensionGateway?

    /** Core's own controls, for commands an extension carries out. */
    val controls: ExtensionControls

    /** Core's log; the same rules apply (never tokens, keys or message content). */
    fun log(message: String)
}

/** The alternate name option and a display-only alias, or null for the gateway name. */
data class ExtensionChatNames(
    val label: String,
    val alias: (SessionInfo) -> String?,
)

interface ExtensionGlasses {
    /** True while the glasses app is linked. */
    val linked: StateFlow<Boolean>

    /** The managed camera on the active HUD link, when a host supplies it. */
    val cameraMedia: ExtensionCameraMedia? get() = null

    /** Show the source of a newly completed answer on the connected HUD. */
    fun incomingReply(displayName: String) {}

    /** Local identity only. Never put room or slot identifiers in the glasses notice. */
    fun incomingReply(displayName: String, appId: String, conversation: Any) = incomingReply(displayName)

    /** A photo from the glasses camera (JPEG), or why not. */
    fun takePhoto(
        width: Int,
        height: Int,
        quality: Int,
        onResult: (ByteArray?, String?) -> Unit,
    )
}

/** Camera stream controls for the active HUD link. Invoke these on Core's main thread. */
interface ExtensionCameraMedia {
    /** The started stream, independent of subsequent scene and frame status messages. */
    val readyStream: StateFlow<String?>
    val status: StateFlow<HudMediaStatus?>
    val frames: StateFlow<HudMediaFrame?>
    val binaryReady: StateFlow<Boolean>

    fun start(
        streamId: String,
        fast: Boolean = true,
    ): Boolean

    fun requestFrame(
        streamId: String,
        requestId: Int,
        detail: Boolean,
    ): Boolean

    fun setDark(
        streamId: String,
        dark: Boolean,
    ): Boolean

    fun stop(streamId: String): Boolean

    fun fallBackToText(
        streamId: String,
        throughRequestId: Int? = null,
    ): Boolean
}

/**
 * A live voice session of an extension takes the phone's microphone: Core stops reading aloud,
 * dictation and Live Talk, refuses to start them while the session holds it, and routes the audio
 * as TTS OUT says (glasses, phone speaker, off).
 */
interface ExtensionLiveAudio {
    /** False when the permission is missing or another session holds the microphone. */
    fun take(owner: String): Boolean

    /** Claims audio and selects the glasses as the Android communication device. */
    fun takeGlasses(owner: String): Boolean = false

    /** The owned, currently routed glasses microphone. Android may report it after route selection. */
    fun glassesInput(owner: String): AudioDeviceInfo? = null

    fun release(owner: String)

    /** TTS OUT right now: "GLASSES", "PHONE" or "OFF". */
    val output: String

    /** True when the glasses play as a Bluetooth media device (the Hi Rokid link), not as a headset. */
    val glassesAsMedia: Boolean
}

/** What Core does on its own anyway, for an extension's commands; each answers with a short word for the wearer. */
interface ExtensionControls {
    /** Asks the wearer for a local choice without routing labels through a chat. */
    fun chooseOnGlasses(title: String, labels: List<String>, onSelected: (Int) -> Unit): Boolean = false

    /** Captures the visible glasses app window. Obtain and check this predicate on Main. */
    fun currentGlassesView(appId: String): (() -> Boolean)? = null

    /** One utterance for the visible glasses app. [onLevel] receives its microphone samples on Main. */
    suspend fun dictateOnGlasses(
        appId: String,
        onLevel: (Float) -> Unit = {},
    ): ExtensionDictationResult = ExtensionDictationResult.Unavailable("Brillendiktat nicht verfügbar.")

    fun takeGlassesPhoto(): Pair<Boolean, String> = false to "Brillenkamera nicht verfügbar."

    fun changeGlassesBrightness(step: Int): Pair<Boolean, String> = false to "Helligkeit nicht verfügbar."

    fun openGlassesApp(name: String): Pair<Boolean, String> = false to "Brillen-App nicht verfügbar."

    fun openGlassesSession(name: String): Pair<Boolean, String> = false to "Sitzung nicht verfügbar."

    fun selectGlassesAppSlot(
        appName: String,
        slotName: String,
    ): Pair<Boolean, String> = false to "Slot nicht verfügbar."

    fun setVisibleGlassesChatPin(pinned: Boolean): Pair<Boolean, String> = false to "Keine sichtbare Chatkarte."

    fun setGlassesAppLive(
        id: String,
        on: Boolean,
    ): Pair<Boolean, String> = false to "Live-Ansicht nicht verfügbar."

    /** Dispatch a confirmed wearer utterance through the same bounded local vocabulary as Core Live Talk. */
    fun runAddressedLiveCommand(text: String): Boolean = false

    fun stopSpeaking(): String

    /** Closes JSOS on the glasses. */
    fun closeGlasses(): String

    /** Starts ([on] true), ends (false) or toggles (null) Live Talk. */
    fun liveTalk(on: Boolean?): String

    /** The next ([step] 1) or previous (-1) session of the picker. */
    fun cycleSession(step: Int): String

    /** The next or previous model of the gateway's list. */
    fun cycleModel(step: Int): String

    /**
     * Offers a short, actionable card over the connected glasses chat. [onOpen] only prepares the
     * extension's view. Core calls it on the main thread after the wearer selects this exact card.
     */
    fun showGlassesAppNotice(
        appId: String,
        title: String,
        preview: String = "",
        onOpen: () -> Boolean,
    ): Boolean = false

    /** A short word on the glasses and the watch. */
    fun notice(text: String)

    /** Core's gateway from now on ([token] may be empty behind an identity proxy): saved and connected. */
    fun useGateway(
        host: String,
        token: String,
    ): String
}

sealed interface ExtensionDictationResult {
    data class Text(
        val text: String,
    ) : ExtensionDictationResult

    data object Empty : ExtensionDictationResult

    data class Unavailable(
        val reason: String,
    ) : ExtensionDictationResult
}

data class ExtensionGateway(
    val host: String,
    val token: String,
)

/** The phone's reading voice for an extension: the provider the user chose, TTS OUT, the reply mode. */
interface ExtensionSpeech {
    /** Additional room participants and ambient progress speech respect the phone's quiet period. */
    val quietUntil: StateFlow<Long> get() = kotlinx.coroutines.flow.MutableStateFlow(0L)

    /** True while replies are read aloud (reply mode SPEAK). */
    val enabled: StateFlow<Boolean>

    /** The provider's name ("Android", "ElevenLabs", "OpenAI"). */
    val provider: String

    /** Voices the provider offers; empty for the device voice. */
    suspend fun voices(): List<ExtensionVoice>

    /** Reads [text], with [voice] (an id from [voices]) or the chosen one; false when nothing was read. */
    fun speak(
        text: String,
        voice: String? = null,
        onDone: (Boolean) -> Unit = {},
    )

    fun stop()
}

data class ExtensionVoice(
    val id: String,
    val name: String,
)

/**
 * A view of an extension's own on the glasses: a box on the glasses menu opens it, Core draws it
 * like the conversation - [view]'s entries, its menu row, its lists - and hands the wearer's taps,
 * dictation and photos to it. The JSOS box in its menu leads back to the conversation.
 */
interface ExtensionHudApp {
    /** Short stable name. */
    val id: String

    /** The box on the glasses menu: a short label and a glyph name of the shared icon set. */
    val label: String
    val icon: String

    /** Full name and outline glyph for the floating app carousel. */
    val launcherLabel: String get() = label
    val launcherIcon: String get() = icon

    /** Optional position around Chat in the carousel: 2, 3 after Sessions, or -4 before the
     * final three controls. For each position the first registered app wins; other apps keep
     * their ordinary order. The compact menu ignores this preference. */
    val launcherPosition: Int? get() = null

    /** Actual normalized microphone input for the current listening phase, when available. */
    val microphoneLevel: StateFlow<Float>? get() = null

    /** Measured normalized output of this app only, zero in pauses; null without an attributable signal. */
    val speakerLevel: StateFlow<Float>? get() = null

    val view: StateFlow<ExtensionHudView>

    /** Identity of the selected conversation for direct photo analysis. Null means unsupported. */
    val photoAnalysisContext: Any? get() = null

    /** Changes with the selected conversation, including a re-selection of the same room. */
    val replyContext: Any? get() = null
    val hasPhoneDraft: Boolean get() = false

    /** A fresh draft for sending a supported source chat to the default agent. */
    fun createChatHandoff(): ChatHandoff? = null

    val supportsChatHandoff: Boolean get() = false

    /** Implemented by a glasses view with an explicit, idempotent live session switch. */
    fun setLive(on: Boolean): Pair<Boolean, String>? = null

    /** Only apps offering named slots implement this. Null means the action is unsupported. */
    fun selectVoiceSlot(name: String): Pair<Boolean, String>? = null

    /** A box of the view's menu, or a row of one of its lists with the row's value, was tapped. */
    fun onAction(
        action: String,
        value: String = "",
    )

    /** SEND on the glasses while the view is open: the dictated text and the photos (JPEG) taken; false when nothing went out. */
    fun onSend(
        text: String,
        photos: List<ByteArray>,
    ): Boolean
}

/** What an extension's glasses view shows right now. */
data class ExtensionHudView(
    /** The strip's line after the connection tag. */
    val title: String,
    /** True while something runs (the strip says THINK). */
    val busy: Boolean = false,
    val entries: List<ExtensionHudEntry> = emptyList(),
    /** Shown while there are no entries. */
    val empty: String = "",
    /**
     * The menu row after Core's JSOS box. [ExtensionHudBox.MIC], [ExtensionHudBox.CAMERA] and
     * [ExtensionHudBox.SIZE] are Core's own (dictation, a photo for SEND, the reading size).
     */
    val menu: List<ExtensionHudBox> = emptyList(),
    /** The lists boxes open, by the box's action. */
    val lists: Map<String, ExtensionHudList> = emptyMap(),
    /** Known voice state of this view. A text response by itself is never speech. */
    val companion: HudCompanionPhase? = null,
    /** Settings of this app's active chat only. Unknown fields stay absent. */
    val chatHeader: HudChatHeader? = null,
    /** Whether the current question still needs its first reply. Null keeps the legacy busy behavior. */
    val awaitingReply: Boolean? = null,
    /** This extension's conversation uses the standard chat height controls. */
    val conversationControls: Boolean = false,
)

data class ExtensionHudEntry(
    val label: String,
    val text: String,
    /** The wearer's own words. */
    val own: Boolean = false,
    /** Still being written. */
    val streaming: Boolean = false,
    /** Draw a confirmed draft as supplied by the extension, including any markup characters. */
    val literalText: Boolean = false,
    /** Optional base64 JPEG using the existing HUD message thumbnail limits. */
    val imagePreview: String? = null,
)

data class ExtensionHudBox(
    val action: String,
    val label: String,
    val icon: String = "",
) {
    companion object {
        const val MIC = "jsos.mic"
        const val CAMERA = "jsos.camera"
        const val SIZE = "jsos.size"
    }
}

data class ExtensionHudList(
    val title: String,
    val rows: List<ExtensionHudRow>,
)

data class ExtensionHudRow(
    val action: String,
    val label: String,
    val detail: String = "",
    /** One character before the label: `*` current or on. */
    val mark: String = "",
    val value: String = "",
    /** The list stays open after a tap (a switch); otherwise the view comes back. */
    val stays: Boolean = false,
    /** A nested list in [ExtensionHudView.lists]. Opening it does not dispatch the row action. */
    val opensList: String? = null,
)

object CoreExtensions {
    /** The extensions on the class path, in a stable order; none in the public build. */
    fun load(loader: ClassLoader = CoreExtension::class.java.classLoader!!): List<CoreExtension> =
        ServiceLoader.load(CoreExtension::class.java, loader).toList().sortedBy { it.id }
}

class VoiceOptionSwitch(
    val title: String,
    val enabled: kotlinx.coroutines.flow.StateFlow<Boolean>,
    val update: (Boolean) -> Unit,
)
