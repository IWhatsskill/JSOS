package com.jsos.phone.core

import com.jsos.core.openclaw.ImageAttachment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/** A photo waiting to be sent: the image itself and a small preview for the glasses (base64 JPEG). */
data class StagedPhoto(
    val image: ImageAttachment,
    val preview: String = "",
    val owner: AttachmentOwner? = null,
) {
    internal val draftPart = java.util.UUID.randomUUID().toString()
}

/** Resolve an ordinary chat message once so its wire text, local echo and photo notes agree. */
internal fun List<StagedPhoto>.photoMessageText(text: String): String =
    if (text.isBlank() && isNotEmpty()) DEFAULT_PHOTO_PROMPT else text

internal const val DEFAULT_PHOTO_PROMPT =
    "Beschreibe kurz, was auf dem Bild zu sehen ist. Nenne auffällige lesbare Schrift. Wenn etwas nicht klar erkennbar ist, sag das."

/**
 * The photos waiting to be sent, as JSOS 2.x keeps them: up to [MAX] at once, removed one by one
 * from the glasses, all sent together with the next message or with SEND. They live only in
 * memory - never written to storage.
 */
class PhotoStage {
    private val _photos = MutableStateFlow<List<StagedPhoto>>(emptyList())
    val photos: StateFlow<List<StagedPhoto>> = _photos.asStateFlow()

    /** False when [MAX] photos wait already (2.x ignores further captures then). */
    fun stage(photo: StagedPhoto): Boolean {
        var added = false
        _photos.update { current ->
            if (current.size >= MAX) {
                current
            } else {
                added = true
                current + photo
            }
        }
        return added
    }

    fun removeAt(index: Int, matches: (StagedPhoto) -> Boolean = { true }) = _photos.update { current ->
        val actual = current.indices.filter { matches(current[it]) }.getOrNull(index)
        current.filterIndexed { i, _ -> i != actual }
    }

    /** Hands all photos over and empties the stage, so they can only be sent once. */
    fun takeAll(matches: (StagedPhoto) -> Boolean = { true }): List<StagedPhoto> =
        _photos.getAndUpdate { current -> current.filterNot(matches) }.filter(matches)

    /** Restores already accepted work without evicting photos from another simultaneous draft. */
    fun restore(photos: List<StagedPhoto>) = _photos.update { current -> photos + current }

    fun clear() {
        _photos.value = emptyList()
    }

    companion object {
        /** 2.x `MAX_PHOTOS`. */
        const val MAX = 4
    }
}
