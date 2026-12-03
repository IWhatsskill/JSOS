package com.jsos.phone.voice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** One HTTP client for both cloud recognisers; transcription may take a while for a long sentence. */
internal val transcriptionHttp: OkHttpClient by lazy {
    OkHttpClient
        .Builder()
        .connectTimeout(TRANSCRIBE_CONNECT_S, TimeUnit.SECONDS)
        .readTimeout(TRANSCRIBE_READ_S, TimeUnit.SECONDS)
        .writeTimeout(TRANSCRIBE_READ_S, TimeUnit.SECONDS)
        .build()
}

private const val TRANSCRIBE_CONNECT_S = 20L
private const val TRANSCRIBE_READ_S = 75L
private val WAV = "audio/wav".toMediaType()

/**
 * OpenAI's recommended recogniser for recorded speech, `gpt-transcribe`, with the user's own key:
 * the words to hear as `keywords`, German and English as `languages` (for bilingual speech). Failures
 * carry the HTTP status only - never the key, never what was said.
 */
class OpenAiTranscriber(
    private val key: () -> String,
    private val http: () -> OkHttpClient = { transcriptionHttp },
    private val base: String = "https://api.openai.com/v1",
    private val model: String = MODEL,
) : Transcriber {
    override val id = ID
    override val label = "OPENAI"

    override fun unavailable(): String? = if (key().isBlank()) "OpenAI needs its key (Settings, Voice)." else null

    override suspend fun transcribe(
        utterance: Utterance,
        language: String,
        vocabulary: List<String>,
    ): Transcript =
        withContext(Dispatchers.IO) {
            val body =
                MultipartBody
                    .Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("model", model)
                    .addFormDataPart("file", "speech.wav", utterance.wav().toRequestBody(WAV))
                    .addFormDataPart("response_format", "json")
                    .apply {
                        languagesFor(language).forEach { addFormDataPart("languages[]", it) }
                        vocabulary.forEach { addFormDataPart("keywords[]", it) }
                    }.build()
            val request =
                Request
                    .Builder()
                    .url("$base/audio/transcriptions")
                    .header("Authorization", "Bearer ${key()}")
                    .post(body)
                    .build()
            runCatching {
                http().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use Transcript.Failed("OpenAI refused (HTTP ${response.code})")
                    textOf(response.body.string())
                }
            }.getOrElse { Transcript.Failed("OpenAI unreachable") }
        }

    companion object {
        const val ID = "openai"
        const val MODEL = "gpt-transcribe"

        /** The main language first, the other of German and English after it. */
        fun languagesFor(language: String): List<String> = (listOf(language) + listOf("de", "en")).distinct()
    }
}

/**
 * ElevenLabs Scribe v2 with the user's own key: the words to hear as `keyterms` (repeated form
 * fields), the main language as a hint, no sound tags. Keyterms cost extra at ElevenLabs.
 */
class ElevenLabsTranscriber(
    private val key: () -> String,
    private val http: () -> OkHttpClient = { transcriptionHttp },
    private val base: String = "https://api.elevenlabs.io/v1",
    private val model: String = MODEL,
) : Transcriber {
    override val id = ID
    override val label = "ELEVENLABS"

    override fun unavailable(): String? = if (key().isBlank()) "ElevenLabs needs its key (Settings, Voice)." else null

    override suspend fun transcribe(
        utterance: Utterance,
        language: String,
        vocabulary: List<String>,
    ): Transcript =
        withContext(Dispatchers.IO) {
            val body =
                MultipartBody
                    .Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("model_id", model)
                    .addFormDataPart("file", "speech.wav", utterance.wav().toRequestBody(WAV))
                    .addFormDataPart("language_code", language)
                    .addFormDataPart("tag_audio_events", "false")
                    .apply {
                        vocabulary.map { it.take(MAX_KEYTERM_CHARS) }.forEach { addFormDataPart("keyterms", it) }
                    }.build()
            val request =
                Request
                    .Builder()
                    .url("$base/speech-to-text")
                    .header("xi-api-key", key())
                    .post(body)
                    .build()
            runCatching {
                http().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@use Transcript.Failed(
                            "ElevenLabs refused (HTTP ${response.code})",
                        )
                    }
                    textOf(response.body.string())
                }
            }.getOrElse { Transcript.Failed("ElevenLabs unreachable") }
        }

    companion object {
        const val ID = "elevenlabs"
        const val MODEL = "scribe_v2"

        /** ElevenLabs' limit for one keyterm in batch mode. */
        const val MAX_KEYTERM_CHARS = 50
    }
}

/** `{"text": ...}` from either service; an empty text is no speech. */
internal fun textOf(json: String): Transcript {
    val text =
        runCatching { (Json.parseToJsonElement(json) as? JsonObject)?.get("text") as? JsonPrimitive }
            .getOrNull()
            ?.contentOrNull
            ?.trim()
            ?: return Transcript.Failed("unreadable answer")
    return if (text.isEmpty()) Transcript.NoSpeech else Transcript.Text(text)
}
