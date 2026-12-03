package com.jsos.phone.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The two cloud voices of JSOS 2.x over plain HTTPS with the user's own key: ElevenLabs
 * (`eleven_turbo_v2_5`) and OpenAI speech. Both answer with MP3. Failures carry the HTTP status
 * only - never the key, never the text.
 */
class CloudSpeech(
    private val http: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build(),
    private val elevenLabsBase: String = "https://api.elevenlabs.io/v1",
    private val openAiBase: String = "https://api.openai.com/v1",
) {
    class Failure(
        message: String,
    ) : IOException(message)

    /** MP3 bytes of [text] in the chosen cloud voice; the device voice is not handled here. */
    suspend fun synthesize(
        settings: TtsSettings,
        text: String,
    ): ByteArray =
        when (settings.provider) {
            TtsProvider.ELEVENLABS ->
                elevenLabs(
                    settings.elevenLabsKey,
                    settings.elevenLabsVoiceId,
                    text,
                    settings.speed,
                )
            TtsProvider.OPENAI ->
                openAi(
                    settings.openAiKey,
                    settings.openAiModel,
                    settings.openAiVoice,
                    text,
                    settings.speed,
                )
            TtsProvider.DEVICE -> throw Failure("the device voice does not use the cloud")
        }

    suspend fun elevenLabs(
        key: String,
        voiceId: String,
        text: String,
        speed: Float = TtsCatalog.DEFAULT_SPEED,
    ): ByteArray {
        val body =
            buildJsonObject {
                put("text", text)
                put("model_id", TtsCatalog.ELEVENLABS_MODEL)
                // 2.x sends voice settings only for a speed other than the default.
                if (speed != TtsCatalog.DEFAULT_SPEED) put("voice_settings", buildJsonObject { put("speed", speed) })
            }
        val request =
            Request
                .Builder()
                .url("$elevenLabsBase/text-to-speech/$voiceId/stream")
                .header("xi-api-key", key)
                .post(body.toString().toRequestBody(JSON))
                .build()
        return fetch(request, "ElevenLabs")
    }

    suspend fun openAi(
        key: String,
        model: String,
        voice: String,
        text: String,
        speed: Float = TtsCatalog.DEFAULT_SPEED,
    ): ByteArray {
        val body =
            buildJsonObject {
                put("model", model)
                put("input", text)
                put("voice", voice)
                put("response_format", "mp3")
                put("speed", speed)
            }
        val request =
            Request
                .Builder()
                .url("$openAiBase/audio/speech")
                .header("Authorization", "Bearer $key")
                .post(body.toString().toRequestBody(JSON))
                .build()
        return fetch(request, "OpenAI")
    }

    /** The voices of the ElevenLabs account behind [key]. */
    suspend fun elevenLabsVoices(key: String): List<TtsVoice> {
        val request =
            Request
                .Builder()
                .url("$elevenLabsBase/voices")
                .header("xi-api-key", key)
                .get()
                .build()
        val payload = Json.parseToJsonElement(String(fetch(request, "ElevenLabs"), Charsets.UTF_8)).jsonObject
        return payload["voices"]
            ?.jsonArray
            .orEmpty()
            .mapNotNull { element ->
                val voice = element as? JsonObject ?: return@mapNotNull null
                val id = voice["voice_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                TtsVoice(id, voice["name"]?.jsonPrimitive?.contentOrNull ?: id)
            }
    }

    private suspend fun fetch(
        request: Request,
        service: String,
    ): ByteArray =
        withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Failure("$service answered HTTP ${response.code}")
                response.body.bytes().also { if (it.isEmpty()) throw Failure("$service sent no audio") }
            }
        }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
