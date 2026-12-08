package com.jsos.watch

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/** Explicit local playback. The paired phone owns Live Talk and its provider selection. */
internal class WatchReadAloudState {
    var available by mutableStateOf(false)
        private set
    var speaking by mutableStateOf(false)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var generation = 0L
    private var lastId: String? = null

    internal fun attach(context: Context) {
        engine = TextToSpeech(context.applicationContext) { status ->
            main.post {
                val tts = engine ?: return@post
                available = status == TextToSpeech.SUCCESS &&
                    tts.setLanguage(Locale.getDefault()) >= TextToSpeech.LANG_AVAILABLE
                if (available) {
                    tts.setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    )
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            main.post { if (utteranceId == lastId) { lastId = null; speaking = false } }
                        }
                        @Deprecated("Required by the Android listener")
                        override fun onError(utteranceId: String?) = failed(utteranceId)
                        override fun onError(utteranceId: String?, errorCode: Int) = failed(utteranceId)
                        override fun onStop(utteranceId: String?, interrupted: Boolean) = failed(utteranceId)
                    })
                }
            }
        }
    }

    private fun failed(id: String?) {
        main.post {
            if (speaking && id?.substringBefore(':') == generation.toString()) stop()
        }
    }

    fun speak(text: String) {
        val tts = engine ?: return
        if (!available || text.isBlank()) return
        stop()
        val pieces = watchSpeechParts(text, TextToSpeech.getMaxSpeechInputLength())
        lastId = "$generation:${pieces.lastIndex}"
        speaking = true
        for ((i, part) in pieces.withIndex()) {
            val result = tts.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "$generation:$i")
            if (result != TextToSpeech.SUCCESS) { stop(); break }
        }
    }

    fun stop() {
        generation++
        lastId = null
        speaking = false
        engine?.stop()
    }

    internal fun release() {
        stop()
        available = false
        engine?.shutdown()
        engine = null
    }
}

internal fun watchSpeechParts(text: String, limit: Int): List<String> {
    require(limit >= 2)
    val chunks = mutableListOf<String>()
    var start = 0
    while (start < text.length) {
        var end = minOf(start + limit, text.length)
        if (end < text.length) {
            val space = text.lastIndexOf(' ', end - 1)
            if (space > start) end = space + 1
            if (text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        }
        chunks += text.substring(start, end)
        start = end
    }
    return chunks
}

@Composable
internal fun rememberWatchReadAloud(): WatchReadAloudState {
    val context = LocalContext.current.applicationContext
    val state = remember(context) { WatchReadAloudState() }
    DisposableEffect(state) {
        state.attach(context)
        onDispose { state.release() }
    }
    return state
}

