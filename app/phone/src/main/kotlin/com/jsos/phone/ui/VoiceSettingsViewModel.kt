package com.jsos.phone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsos.design.phone.screens.VoiceFormState
import com.jsos.design.phone.screens.VoiceOption
import com.jsos.design.phone.screens.VoiceProvider
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.tts.TtsCatalog
import com.jsos.phone.tts.TtsOutput
import com.jsos.phone.tts.TtsProvider
import com.jsos.phone.tts.TtsSettings
import com.jsos.phone.tts.TtsVoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The VOICE card: a draft of the reading voice until SAVE. A typed key replaces the stored one
 * for the chosen provider; an empty field keeps it. Keys never reach the state - only whether
 * one is stored.
 */
class VoiceSettingsViewModel(
    private val runtime: CoreRuntime,
) : ViewModel() {
    private val draft = MutableStateFlow<TtsSettings?>(null)
    private val keyDraft = MutableStateFlow("")
    private val loaded = MutableStateFlow<List<TtsVoice>>(emptyList())
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<VoiceFormState> =
        combine(runtime.ttsSettings, draft, keyDraft, loaded, message, ::voiceState).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            voiceState(runtime.ttsSettings.value, draft.value, keyDraft.value, loaded.value, message.value),
        )

    fun selectProvider(provider: VoiceProvider) {
        draft.update { (it ?: runtime.ttsSettings.value).copy(provider = provider.toTts()) }
        keyDraft.value = ""
        message.value = null
    }

    fun editKey(key: String) {
        keyDraft.value = key
        message.value = null
    }

    fun selectModel(model: String) =
        draft.update { edited ->
            val saved = runtime.ttsSettings.value
            val settings = edited ?: saved
            val voice =
                if (model == TtsCatalog.REALTIME_OPENAI_MODEL && settings.openAiModel != model) {
                    saved.openAiVoice.takeIf { saved.openAiModel == model } ?: TtsCatalog.defaultOpenAiVoice(model)
                } else {
                    settings.openAiVoice
                }
            TtsCatalog.sanitizeOpenAi(settings.copy(openAiModel = model, openAiVoice = voice))
        }

    fun selectVoice(id: String) =
        draft.update { current ->
            val settings = current ?: runtime.ttsSettings.value
            when (settings.provider) {
                TtsProvider.ELEVENLABS ->
                    settings.copy(
                        elevenLabsVoiceId = id,
                        elevenLabsVoiceName =
                            loaded.value.firstOrNull { it.id == id }?.name ?: settings.elevenLabsVoiceName,
                    )
                TtsProvider.OPENAI -> settings.copy(openAiVoice = id)
                TtsProvider.DEVICE -> settings
            }
        }

    /** The ElevenLabs account's voices, with the typed key or the stored one. */
    fun loadVoices() {
        val key = keyDraft.value.trim().ifEmpty { current().elevenLabsKey }
        if (key.isBlank()) {
            message.value = "Enter the ElevenLabs key first"
            return
        }
        message.value = "Loading voices…"
        viewModelScope.launch {
            runCatching { runtime.elevenLabsVoices(key) }
                .onSuccess { voices ->
                    loaded.value = voices
                    message.value = if (voices.isEmpty()) "No voices on this account" else "${voices.size} voices"
                    if (current().elevenLabsVoiceId.isBlank()) voices.firstOrNull()?.let { selectVoice(it.id) }
                }.onFailure { message.value = it.message ?: "Voices could not be loaded" }
        }
    }

    fun save() {
        runtime.saveTtsSettings(withTypedKey(current(), keyDraft.value))
        draft.value = null
        keyDraft.value = ""
        message.value = "Saved"
    }

    private fun current(): TtsSettings = draft.value ?: runtime.ttsSettings.value

    /** 2.x TTS OUT, at once for the stored voice (and a draft, so SAVE keeps it). */
    fun selectOutput(name: String) {
        val output = TtsOutput.entries.firstOrNull { it.name == name } ?: return
        runtime.saveTtsSettings(runtime.ttsSettings.value.copy(output = output))
        draft.value = draft.value?.copy(output = output)
    }

    /** 2.x speed, at once. */
    fun selectSpeed(label: String) {
        val speed = TtsCatalog.SPEEDS.firstOrNull { speedLabel(it) == label } ?: return
        runtime.saveTtsSettings(runtime.ttsSettings.value.copy(speed = speed))
        draft.value = draft.value?.copy(speed = speed)
    }

    private fun speedLabel(speed: Float): String = String.format(java.util.Locale.ROOT, "%.1f", speed)

    private fun voiceState(
        stored: TtsSettings,
        edited: TtsSettings?,
        key: String,
        voices: List<TtsVoice>,
        note: String?,
    ): VoiceFormState {
        val settings = edited ?: stored
        val dirty = edited != null || key.isNotEmpty()
        val keyStored =
            when (settings.provider) {
                TtsProvider.ELEVENLABS -> settings.elevenLabsKey.isNotBlank()
                TtsProvider.OPENAI -> settings.openAiKey.isNotBlank()
                TtsProvider.DEVICE -> false
            }
        val options =
            when (settings.provider) {
                TtsProvider.OPENAI -> TtsCatalog.openAiVoices(settings.openAiModel).map { VoiceOption(it, it) }
                TtsProvider.ELEVENLABS ->
                    voices.map { VoiceOption(it.id, it.name) }.ifEmpty {
                        listOfNotNull(
                            settings.elevenLabsVoiceId.takeIf { it.isNotBlank() }?.let {
                                VoiceOption(it, settings.elevenLabsVoiceName.ifBlank { it })
                            },
                        )
                    }
                TtsProvider.DEVICE -> emptyList()
            }
        val usable = withTypedKey(settings, key).usable
        val status =
            note ?: when {
                settings.provider == TtsProvider.DEVICE && dirty -> "Android voice · not saved yet"
                settings.provider == TtsProvider.DEVICE -> "Android voice · no key needed"
                !usable && settings.provider == TtsProvider.ELEVENLABS -> "Needs a key and a voice"
                !usable -> "Needs a key"
                dirty -> "Not saved yet"
                else -> "In use · ${settings.summary}"
            }
        return VoiceFormState(
            provider = settings.provider.toCard(),
            apiKey = key,
            keyStored = keyStored,
            models = if (settings.provider == TtsProvider.OPENAI) TtsCatalog.OPENAI_MODELS else emptyList(),
            model = settings.openAiModel,
            voices = options,
            voiceId =
                when (settings.provider) {
                    TtsProvider.ELEVENLABS -> settings.elevenLabsVoiceId
                    TtsProvider.OPENAI -> settings.openAiVoice
                    TtsProvider.DEVICE -> ""
                },
            canLoadVoices = settings.provider == TtsProvider.ELEVENLABS,
            status = status,
            dirty = dirty,
            output = settings.output.name,
            outputs = TtsOutput.entries.map { it.name },
            speed = speedLabel(settings.speed),
            speeds = TtsCatalog.SPEEDS.map(::speedLabel),
        )
    }

    private fun withTypedKey(
        settings: TtsSettings,
        key: String,
    ): TtsSettings {
        val typed = key.trim().takeIf { it.isNotEmpty() } ?: return settings
        return when (settings.provider) {
            TtsProvider.ELEVENLABS -> settings.copy(elevenLabsKey = typed)
            TtsProvider.OPENAI -> settings.copy(openAiKey = typed)
            TtsProvider.DEVICE -> settings
        }
    }

    private fun VoiceProvider.toTts(): TtsProvider =
        when (this) {
            VoiceProvider.Device -> TtsProvider.DEVICE
            VoiceProvider.ElevenLabs -> TtsProvider.ELEVENLABS
            VoiceProvider.OpenAi -> TtsProvider.OPENAI
        }

    private fun TtsProvider.toCard(): VoiceProvider =
        when (this) {
            TtsProvider.DEVICE -> VoiceProvider.Device
            TtsProvider.ELEVENLABS -> VoiceProvider.ElevenLabs
            TtsProvider.OPENAI -> VoiceProvider.OpenAi
        }
}
