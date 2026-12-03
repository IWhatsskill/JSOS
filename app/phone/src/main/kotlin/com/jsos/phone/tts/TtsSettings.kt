package com.jsos.phone.tts

/** Who reads the replies: the phone's own engine, or one of the two cloud voices JSOS 2.x offers. */
enum class TtsProvider(
    val label: String,
) {
    DEVICE("Android"),
    ELEVENLABS("ElevenLabs"),
    OPENAI("OpenAI"),
}

/**
 * Where the replies are read (JSOS 2.x TTS OUT): through the glasses, which become the phone's
 * communication device, on the phone's speaker, or not at all. 2.x starts on the glasses.
 */
enum class TtsOutput {
    GLASSES,
    PHONE,
    OFF,
    ;

    /** 2.x's order: glasses, phone, off (its watch step waits for the watch). */
    fun next(): TtsOutput = entries[(ordinal + 1) % entries.size]
}

/**
 * The reading voice. Keys are the user's own API keys; they live encrypted on the phone
 * ([com.jsos.phone.data.TtsSettingsStore]) and never appear in a log or a state string.
 */
data class TtsSettings(
    val provider: TtsProvider = TtsProvider.DEVICE,
    val elevenLabsKey: String = "",
    val elevenLabsVoiceId: String = "",
    val elevenLabsVoiceName: String = "",
    val openAiKey: String = "",
    val openAiModel: String = TtsCatalog.DEFAULT_OPENAI_MODEL,
    val openAiVoice: String = TtsCatalog.defaultOpenAiVoice(TtsCatalog.DEFAULT_OPENAI_MODEL),
    /** 2.x speed, 0.7 to 1.2, for every voice. */
    val speed: Float = TtsCatalog.DEFAULT_SPEED,
    val output: TtsOutput = TtsOutput.GLASSES,
) {
    /** True when the chosen cloud voice has what it needs; the device voice always does. */
    val usable: Boolean
        get() =
            when (provider) {
                TtsProvider.DEVICE -> true
                TtsProvider.ELEVENLABS -> elevenLabsKey.isNotBlank() && elevenLabsVoiceId.isNotBlank()
                TtsProvider.OPENAI -> openAiKey.isNotBlank()
            }

    /** "Android", "ElevenLabs · Rachel", "OpenAI · cedar" - for status rows, never with a key. */
    val summary: String
        get() =
            when (provider) {
                TtsProvider.DEVICE -> provider.label
                TtsProvider.ELEVENLABS ->
                    listOf(
                        provider.label,
                        elevenLabsVoiceName.ifBlank { "no voice" },
                    ).joinToString(" · ")
                TtsProvider.OPENAI -> "${provider.label} · $openAiVoice"
            }
}

/** A voice the ElevenLabs account offers. */
data class TtsVoice(
    val id: String,
    val name: String,
)

/** Models and voices, as JSOS 2.x `TtsSettingsManager` has them. */
object TtsCatalog {
    const val ELEVENLABS_MODEL = "eleven_turbo_v2_5"

    /** 2.x `TtsSettingsManager` speed range, in its steps. */
    const val DEFAULT_SPEED = 1.0f
    val SPEEDS = listOf(0.7f, 0.8f, 0.9f, 1.0f, 1.1f, 1.2f)
    const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini-tts"
    const val REALTIME_OPENAI_MODEL = "gpt-realtime-2.1-mini"
    val OPENAI_MODELS = listOf(DEFAULT_OPENAI_MODEL, "tts-1-hd", "tts-1", REALTIME_OPENAI_MODEL)
    private val OPENAI_LEGACY_VOICES =
        listOf("alloy", "ash", "coral", "echo", "fable", "onyx", "nova", "sage", "shimmer")
    private val OPENAI_VOICES =
        listOf(
            "alloy",
            "ash",
            "ballad",
            "coral",
            "echo",
            "fable",
            "onyx",
            "nova",
            "sage",
            "shimmer",
            "verse",
            "marin",
            "cedar",
        )

    private val OPENAI_REALTIME_VOICES =
        listOf("alloy", "ash", "ballad", "coral", "echo", "sage", "shimmer", "verse", "marin", "cedar")

    fun openAiVoices(model: String): List<String> =
        when (model) {
            DEFAULT_OPENAI_MODEL -> OPENAI_VOICES
            REALTIME_OPENAI_MODEL -> OPENAI_REALTIME_VOICES
            else -> OPENAI_LEGACY_VOICES
        }

    fun defaultOpenAiVoice(model: String): String =
        when (model) {
            DEFAULT_OPENAI_MODEL, REALTIME_OPENAI_MODEL -> "cedar"
            else -> "coral"
        }

    /** An unknown model or a voice the model lacks falls back like 2.x does. */
    fun sanitizeOpenAi(settings: TtsSettings): TtsSettings {
        val model = settings.openAiModel.takeIf { it in OPENAI_MODELS } ?: DEFAULT_OPENAI_MODEL
        val voice = settings.openAiVoice.takeIf { it in openAiVoices(model) } ?: defaultOpenAiVoice(model)
        return settings.copy(openAiModel = model, openAiVoice = voice)
    }
}
