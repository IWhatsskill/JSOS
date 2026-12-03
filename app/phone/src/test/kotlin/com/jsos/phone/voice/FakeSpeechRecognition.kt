package com.jsos.phone.voice

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/** Recogniser stand-in: the test delivers results to the last listener. */
class FakeSpeechRecognition(
    override var available: Boolean = true,
) : SpeechRecognition {
    val languages = CopyOnWriteArrayList<String?>()
    private val pending = AtomicReference<Pair<(String) -> Unit, (SpeechResult) -> Unit>?>(null)
    var stops = 0

    override fun listen(
        languageTag: String?,
        onPartial: (String) -> Unit,
        onResult: (SpeechResult) -> Unit,
    ) {
        languages += languageTag
        pending.set(onPartial to onResult)
    }

    override fun stop() {
        stops++
        pending.set(null)
    }

    val listening: Boolean get() = pending.get() != null

    fun partial(text: String) {
        pending.get()?.first?.invoke(text)
    }

    /** Delivers a result and clears the listener, like a one-shot recogniser. */
    fun deliver(result: SpeechResult): Boolean {
        val handlers = pending.getAndSet(null) ?: return false
        handlers.second(result)
        return true
    }
}
