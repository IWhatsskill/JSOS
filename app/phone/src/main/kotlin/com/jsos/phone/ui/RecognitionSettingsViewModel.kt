package com.jsos.phone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsos.design.phone.screens.RecognitionFormState
import com.jsos.design.phone.screens.VoiceOption
import com.jsos.phone.core.CoreRuntime
import com.jsos.phone.tts.TtsSettings
import com.jsos.phone.voice.ElevenLabsTranscriber
import com.jsos.phone.voice.OpenAiTranscriber
import com.jsos.phone.voice.RecognitionSettings
import com.jsos.phone.voice.Vocabulary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The RECOGNITION card: a draft of the user's recogniser and words until SAVE. A cloud recogniser
 * uses the key of the reading voice's provider; typed here, it is stored there. Keys never reach
 * the state - only whether one is stored.
 */
class RecognitionSettingsViewModel(
    private val runtime: CoreRuntime,
) : ViewModel() {
    private val draft = MutableStateFlow<RecognitionSettings?>(null)
    private val keyDraft = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<RecognitionFormState> =
        combine(runtime.recognition, runtime.ttsSettings, draft, keyDraft, message) { stored, tts, edited, key, note ->
            form(stored, tts, edited, key, note)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            form(runtime.recognition.value, runtime.ttsSettings.value, null, "", null),
        )

    fun choose(id: String) {
        draft.value = current().copy(choice = id)
        keyDraft.value = ""
        message.value = null
    }

    fun editKey(key: String) {
        keyDraft.value = key
        message.value = null
    }

    fun editWords(words: String) {
        draft.value = current().copy(words = words)
        message.value = null
    }

    fun save() {
        val settings = current()
        val key = keyDraft.value.trim()
        if (key.isNotEmpty()) {
            val tts = runtime.ttsSettings.value
            when (settings.choice) {
                OpenAiTranscriber.ID -> runtime.saveTtsSettings(tts.copy(openAiKey = key))
                ElevenLabsTranscriber.ID -> runtime.saveTtsSettings(tts.copy(elevenLabsKey = key))
            }
        }
        runtime.saveRecognition(settings)
        draft.value = null
        keyDraft.value = ""
        val problem = runtime.recognitionOptions().firstOrNull { it.id == settings.choice }?.problem
        message.value = problem ?: "Saved"
    }

    private fun current(): RecognitionSettings = draft.value ?: runtime.recognition.value

    private fun form(
        stored: RecognitionSettings,
        tts: TtsSettings,
        edited: RecognitionSettings?,
        key: String,
        note: String?,
    ): RecognitionFormState {
        val settings = edited ?: stored
        val options = runtime.recognitionOptions()
        val chosen = options.firstOrNull { it.id == settings.choice }
        val keyFor =
            when (settings.choice) {
                OpenAiTranscriber.ID -> "OpenAI"
                ElevenLabsTranscriber.ID -> "ElevenLabs"
                else -> ""
            }
        val keyStored =
            when (settings.choice) {
                OpenAiTranscriber.ID -> tts.openAiKey.isNotBlank()
                ElevenLabsTranscriber.ID -> tts.elevenLabsKey.isNotBlank()
                else -> false
            }
        val words = Vocabulary.parse(settings.words).size
        return RecognitionFormState(
            options = options.map { VoiceOption(it.id, it.label) },
            choice = settings.choice,
            needsKey = keyFor.isNotEmpty(),
            keyStored = keyStored,
            apiKey = key,
            keyFor = keyFor,
            words = settings.words,
            status =
                note ?: chosen?.problem
                    ?: "${chosen?.label ?: settings.choice} · $words own word${if (words == 1) "" else "s"}",
            dirty = edited != null || key.isNotEmpty(),
        )
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
