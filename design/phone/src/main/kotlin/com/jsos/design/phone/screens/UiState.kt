package com.jsos.design.phone.screens

import com.jsos.design.phone.components.StatusTone

/** Colour intent of a value in the Live State card; mapped to palette roles by the component. */
enum class ValueTone { Plain, Ok, Accent, Live, Muted, Warn }

data class LiveStateRow(
    val label: String,
    val value: String,
    val tone: ValueTone = ValueTone.Plain,
)

enum class GlassesMode { Command, Live }

data class SessionChipState(
    val name: String,
    val unread: Int = 0,
    val selected: Boolean = false,
    /** Gateway session key; defaults to the name for design samples. */
    val key: String = name,
)

data class LatestMessage(
    val sender: String,
    val time: String,
    val text: String,
)

/** Everything the Home screen shows. Core fills it from live state; samples fill it for design work. */
data class HomeUiState(
    val sessionName: String,
    val sessionOnline: Boolean,
    val coreOnline: Boolean,
    val gatewayOnline: Boolean,
    val hudOnline: Boolean,
    val liveState: List<LiveStateRow>,
    val glassesMode: GlassesMode,
    val glassesState: String,
    val sessions: List<SessionChipState>,
    val latest: LatestMessage?,
    val pendingPhotos: Int,
    val gatewayConfigured: Boolean = true,
)

enum class Author { You, Assistant }

enum class MessageKind { Text, Command, Confirmation }

data class ChatMessage(
    val author: Author,
    val label: String,
    val text: String,
    val kind: MessageKind = MessageKind.Text,
    val streaming: Boolean = false,
    val id: String? = null,
    val sentAtMillis: Long? = null,
    val delivery: String? = null,
    val hasReplyImages: Boolean = false,
)

/**
 * One session the SESSION row offers. [hidden] ones are listed apart, to be shown again; [detail]
 * is "open" or the unread count.
 */
data class SessionChoice(
    val name: String,
    val key: String,
    val detail: String = "",
    val selected: Boolean = false,
    val hidden: Boolean = false,
    val agentId: String? = null,
)

data class ChatAgentChoice(val id: String, val name: String, val selected: Boolean = false, val enabled: Boolean = true)

/** One model the picker offers; [detail] says where it runs ("openai", "ollama / cloud"). */
data class ModelChoice(
    val label: String,
    val detail: String,
    val ref: String,
    val selected: Boolean = false,
    val provider: String = "",
    val hidden: Boolean = false,
    val selectable: Boolean = true,
)

/** The last gateway-confirmed permission setting of the displayed session. */
data class ChatAccessState(
    val sessionId: String? = null,
    val selected: String? = null,
    val agentDefault: String? = null,
    val canChange: Boolean = false,
    val canSelectFull: Boolean = false,
    val pending: Boolean = false,
    val busy: Boolean = false,
    val problem: String? = null,
)

data class ChatUiState(
    val sessionName: String,
    val sessionReady: Boolean,
    val model: String,
    /** What the MODEL row offers when tapped; empty keeps the row read-only. */
    val models: List<ModelChoice> = emptyList(),
    /** What the SESSION row offers when tapped; empty keeps the row read-only. */
    val sessions: List<SessionChoice> = emptyList(),
    /** Photos waiting to go with the next message (glasses or camera button). */
    val pendingPhotos: Int = 0,
    val messages: List<ChatMessage>,
    /** Known number of older messages, 0 when unknown; [hasOlder] decides whether the hint shows. */
    val olderCount: Int,
    val composerText: String,
    val offline: Boolean = false,
    /** Reply mode SPEAK: replies to this device are read aloud; shown as the header switch. */
    val speakReplies: Boolean = false,
    val hasOlder: Boolean = olderCount > 0,
    val thinkingLevel: String? = null,
    val fastMode: String? = null,
    val thinkingLevels: List<String> = emptyList(),
    val sessionKey: String? = null,
    val gatewayFingerprint: String? = null,
    val agentName: String = "Agent",
    val agents: List<ChatAgentChoice> = emptyList(),
    val context: ChatContextState = ChatContextState(),
    val supportsFastMode: Boolean? = null,
    val effectiveFastMode: String? = null,
    val access: ChatAccessState = ChatAccessState(),
    val sendPending: Boolean = false,
    val sendProblem: String? = null,
) {
    companion object {
        val FAST_MODES = listOf("default", "off", "auto", "on", "ultrafast")
    }
}

/** How the agent's replies reach the user: shown as text, or also read aloud. */
enum class ReplyMode { Text, Speak }

data class LiveTalkState(
    val live: Boolean,
    val output: String,
    val elapsed: String?,
    /** Latest transcript line ("you: …" / "assistant: …"), shown under the card while live. */
    val transcript: String? = null,
    /** Microphone level 0..100 while live; 0 keeps the static waveform. */
    val level: Int = 0,
)

data class VoiceUiState(
    val engineStatus: String,
    val engineTone: StatusTone,
    val engineModel: String,
    val wakeOn: Boolean,
    val wakeHint: String,
    val liveTalk: LiveTalkState,
    val glassesMode: GlassesMode,
    val glassesState: String,
    val ttsOn: Boolean,
    val ttsProvider: String,
    val note: List<String>,
)

data class SettingsRowState(
    val section: String,
    val title: String,
    val detail: String,
    val status: Pair<String, StatusTone>? = null,
    val emphasized: Boolean = false,
)

/** Gateway link form on Settings; null when the screen shows rows only (design samples). */
data class GatewayFormState(
    val host: String,
    val token: String,
    val status: String,
    val tone: StatusTone,
    val deviceId: String,
    val transport: String,
    val connected: Boolean,
    /** "Attempt 3 · retry in 4 s" while a reconnect waits (2.x); null otherwise. */
    val retry: String? = null,
    /** Why the gateway refused the session list (2.x); null while it loads. */
    val sessionList: String? = null,
    val alternateChatName: String? = null,
    val useChatAlias: Boolean = false,
    val identityFailures: Int = 0,
    val identityRepairFailed: Boolean = false,
)

/** How Core reaches the glasses; mirrors the transport's carrier kinds. */
enum class HudCarrier(
    val label: String,
) {
    Direct("DIRECT"),
    HiRokid("HI ROKID"),
}

data class HudDeviceState(
    val name: String,
    /** Short, non-identifying tail of the address for telling two pairs apart. */
    val id: String,
)

/** HUD LINK card on Settings; null when the screen shows the plain row (design samples). */
data class HudLinkFormState(
    val status: String,
    val tone: StatusTone,
    val detail: String,
    /** Field values; both are masked unless [keysRevealed], and hidden entirely once saved unless [editingKeys]. */
    val accessKey: String,
    val clientSecret: String,
    val credentialsSaved: Boolean,
    val editingKeys: Boolean = !credentialsSaved,
    val keysRevealed: Boolean = false,
    val carrier: HudCarrier,
    val hiRokidInstalled: Boolean,
    val scanning: Boolean,
    val devices: List<HudDeviceState>,
    val connected: Boolean,
    val canReconnect: Boolean,
    /** The carrier can install and start the HUD app on the glasses (Hi Rokid). */
    val canDeploy: Boolean = false,
    val deploying: Boolean = false,
    val deploymentMessage: String? = null,
    /** 2.x "Wake on Stream". */
    val wakeOnStream: Boolean = true,
    val quietUntil: Long? = null,
    val darkHudVoice: Boolean = false,
    /** Display brightness 0..[brightnessMax] (direct link only); null hides the row. */
    val brightness: Int? = null,
    val brightnessMax: Int = 15,
    /** Glasses paired over the direct link that can be forgotten (2.x "Clear pairing"). */
    val canForget: Boolean = false,
)

/** Who reads replies aloud, as the VOICE card offers it; [label] fits a third of the card. */
enum class VoiceProvider(
    val label: String,
    val title: String,
) {
    Device("DEVICE", "Android"),
    ElevenLabs("ELEVEN", "ElevenLabs"),
    OpenAi("OPENAI", "OpenAI"),
}

data class VoiceOption(
    val id: String,
    val name: String,
    val detail: String = "",
)

/**
 * The VOICE card: provider, the key field (a draft; [keyStored] says one is saved already, the
 * field never shows it), model and voice choices, and one status line.
 */
data class VoiceFormState(
    val provider: VoiceProvider,
    val apiKey: String = "",
    val keyStored: Boolean = false,
    val models: List<String> = emptyList(),
    val model: String = "",
    val voices: List<VoiceOption> = emptyList(),
    val voiceId: String = "",
    val canLoadVoices: Boolean = false,
    val status: String = "",
    val dirty: Boolean = false,
    /** Where replies are read (2.x TTS OUT) and the choices, e.g. GLASSES / PHONE / OFF. */
    val output: String = "",
    val outputs: List<String> = emptyList(),
    /** Reading speed ("1.0") and its steps. */
    val speed: String = "",
    val speeds: List<String> = emptyList(),
)

/**
 * RECOGNITION card: who turns the user's speech into text. [options] are the recognisers (id, label);
 * a cloud one takes its key here too (the same key the reading voice uses); [words] are his own
 * names and terms, comma separated.
 */
data class RecognitionFormState(
    val options: List<VoiceOption>,
    val choice: String,
    val needsKey: Boolean = false,
    val keyStored: Boolean = false,
    val apiKey: String = "",
    val keyFor: String = "",
    val words: String = "",
    val status: String = "",
    val dirty: Boolean = false,
)

data class RecognitionCardActions(
    val onChoice: (String) -> Unit = {},
    val onKeyChange: (String) -> Unit = {},
    val onWordsChange: (String) -> Unit = {},
    val onSave: () -> Unit = {},
)

data class VoiceCardActions(
    val onProvider: (VoiceProvider) -> Unit = {},
    val onKeyChange: (String) -> Unit = {},
    val onModel: (String) -> Unit = {},
    val onVoice: (String) -> Unit = {},
    val onLoadVoices: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onOutput: (String) -> Unit = {},
    val onSpeed: (String) -> Unit = {},
)

data class SettingsUiState(
    val version: String,
    val rows: List<SettingsRowState>,
    val replyMode: ReplyMode = ReplyMode.Text,
    val gateway: GatewayFormState? = null,
    val hud: HudLinkFormState? = null,
    val language: String = "",
    val languages: List<VoiceOption> = emptyList(),
)

/** What Home can do. Core supplies the handlers; samples and screenshots keep the no-ops. */
data class HomeActions(
    val onTalk: () -> Unit = {},
    val onCamera: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    /** Receives the tile's stable ID, independent of its displayed label. */
    val onQuickAction: (String) -> Unit = {},
    val onGlassesMode: (GlassesMode) -> Unit = {},
    val onSelectSession: (SessionChipState) -> Unit = {},
    val onNewSession: () -> Unit = {},
    val onOpenLatest: () -> Unit = {},
) {
    companion object {
        const val CHAT = "home.chat"
        const val HUD = "home.hud"
        const val GATEWAY = "home.gateway"
    }
}

data class ChatActions(
    val onComposerChange: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onCamera: () -> Unit = {},
    val onMic: () -> Unit = {},
    val onLoadOlder: () -> Unit = {},
    /** Header speaker switch: reply mode TEXT <-> SPEAK. */
    val onToggleSpeak: () -> Unit = {},
    /** A model picked from the MODEL row, by its ref ("openai/gpt-5.5"). */
    val onSelectModel: (String) -> Unit = {},
    /** SESSION row: open a session, hide it on this phone, or show a hidden one again (by key). */
    val onSelectSession: (String) -> Unit = {},
    val onHideSession: (String) -> Unit = {},
    val onShowSession: (String) -> Unit = {},
    /** Drops the photo waiting for the next message. */
    val onDropPhoto: () -> Unit = {},
    val onOpenModels: () -> Unit = {},
    val onSelectThinking: (String) -> Unit = {},
    val onSelectFastMode: (String) -> Unit = {},
    val onOpenAccess: () -> Unit = {},
    val onSelectAccess: (ChatAccessState, String?) -> Unit = { _, _ -> },
    val onHideModel: (String) -> Unit = {},
    val onShowModel: (String) -> Unit = {},
    val onOpenAgents: () -> Unit = {},
    val onSelectAgent: (String) -> Unit = {},
    /** Read this conversation's latest draft when a delayed screen snapshot arrives. */
    val latestComposerText: (() -> String)? = null,
    val onSteer: () -> Unit = {},
    val onStopReply: () -> Unit = {},
)

data class VoiceActions(
    /** Tap on the Voice Engine card: one spoken message to the current session. */
    val onListenOnce: () -> Unit = {},
    val onStartLive: () -> Unit = {},
    val onStopLive: () -> Unit = {},
    val onStartWake: () -> Unit = {},
    val onStopWake: () -> Unit = {},
    val onGlassesMode: (GlassesMode) -> Unit = {},
    /** Tap on the TTS Engine card: read replies aloud on or off. */
    val onToggleTts: () -> Unit = {},
    val onOpenPlayback: (() -> Unit)? = null,
    val onOpenRecognition: (() -> Unit)? = null,
)

data class SettingsActions(
    /** A tap on one of the rows below the gateway form, by its section label. */
    val onRow: (String) -> Unit = {},
    val onRetryNow: () -> Unit = {},
    val onWakeOnStream: (Boolean) -> Unit = {},
    val onQuiet: (Int) -> Unit = {},
    val onDarkHudVoice: (Boolean) -> Unit = {},
    val onBrightness: (Int) -> Unit = {},
    val onForget: () -> Unit = {},
    val onHostChange: (String) -> Unit = {},
    val onTokenChange: (String) -> Unit = {},
    val onSave: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onReplyMode: (ReplyMode) -> Unit = {},
    val onAccessKeyChange: (String) -> Unit = {},
    val onClientSecretChange: (String) -> Unit = {},
    val onSaveCredentials: () -> Unit = {},
    val onEditKeys: () -> Unit = {},
    val onCancelKeys: () -> Unit = {},
    val onToggleKeysVisible: () -> Unit = {},
    val onCarrier: (HudCarrier) -> Unit = {},
    val onScan: () -> Unit = {},
    val onStopScan: () -> Unit = {},
    val onPair: (HudDeviceState) -> Unit = {},
    val onReconnect: () -> Unit = {},
    val onHiRokid: () -> Unit = {},
    val onHudDisconnect: () -> Unit = {},
    val onStartHud: () -> Unit = {},
    val onInstallHud: () -> Unit = {},
    val onCancelInstallHud: () -> Unit = {},
    val onChatAlias: (Boolean) -> Unit = {},
    val onLanguage: (String) -> Unit = {},
    val onRecoverDevice: () -> Unit = {},
)
