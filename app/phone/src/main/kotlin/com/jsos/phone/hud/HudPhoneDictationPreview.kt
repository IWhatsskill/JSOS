package com.jsos.phone.hud

import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.voice.UtteranceRecognition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** In-memory words from a phone microphone, never the contents of the phone's text field. */
data class HudPhoneDictationLine(
    val owner: AttachmentOwner,
    val text: String,
    val listening: Boolean,
    /** Local echo identity while SEND is awaiting acceptance; unrelated messages can contain identical text. */
    val localMessageId: String? = null,
)

class HudPhoneDictationPreview {
    internal val meter = DictationMeter()
    internal class Turn(val owner: AttachmentOwner?, val meterTurn: MeterTurn?)

    private val visible = MutableStateFlow<HudPhoneDictationLine?>(null)
    val state = visible.asStateFlow()
    private var current: Turn? = null

    @Synchronized
    internal fun capturing(): Boolean = current != null

    @Synchronized
    internal fun begin(owner: AttachmentOwner?, microphone: Boolean = false): Turn {
        meter.end(current?.meterTurn)
        val token = if (microphone && owner != null) meter.begin(owner, "phone") else null
        return Turn(owner, token).also { current = it; visible.value = null }
    }

    internal fun levelListener(turn: Turn): ((Float?) -> Unit)? =
        turn.meterTurn?.let { token -> { level -> meter.accept(token, level) } }

    @Synchronized
    internal fun owns(turn: Turn): Boolean = current === turn

    @Synchronized
    internal fun update(turn: Turn, words: String, listening: Boolean) {
        if (current !== turn) return
        if (!listening) meter.end(turn.meterTurn)
        visible.value = line(turn, words, listening)
    }

    private fun line(turn: Turn, words: String, listening: Boolean, id: String? = null): HudPhoneDictationLine? {
        val owner = turn.owner ?: return null
        val text = words.trim()
        if (text.isEmpty() || text == UtteranceRecognition.HEARING || text.startsWith('/')) return null
        return HudPhoneDictationLine(owner, text, listening, id)
    }

    @Synchronized
    internal fun lineFor(turn: Turn?): HudPhoneDictationLine? =
        visible.value.takeIf { turn != null && current === turn }

    @Synchronized
    internal fun sending(turn: Turn, spoken: String): String? {
        if (current !== turn) return null
        meter.end(turn.meterTurn)
        val pending = line(turn, spoken, listening = false, id = UUID.randomUUID().toString())
        visible.value = pending
        return pending?.localMessageId
    }

    @Synchronized
    internal fun end(turn: Turn?) {
        if (turn == null || current !== turn) return
        meter.end(turn.meterTurn)
        current = null
        visible.value = null
    }

    @Synchronized
    fun invalidateUnless(owner: AttachmentOwner?) {
        meter.invalidateUnless(owner)
        current?.takeIf { it.owner != owner }?.let(::end)
    }
}
