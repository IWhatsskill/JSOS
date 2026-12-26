package com.jsos.phone.core

import com.jsos.core.hud.document.StagedInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An unacknowledged HUD message. It never leaves memory or changes recipient. */
internal data class HudSendDraft(val owner: AttachmentOwner, val text: String, val photos: List<StagedPhoto>) {
    /** Stable for retries. Data-class copy on edit deliberately gets a new id. */
    val requestId: String = java.util.UUID.randomUUID().toString()
    fun input() = StagedInput(
        photos = photos.size, text = text,
        thumbnails = photos.map { it.preview }.takeIf { list -> list.all { it.isNotEmpty() } }.orEmpty(),
    )
}

/** At most one outstanding HUD send per recipient. Only an explicit SEND retries a failure. */
internal class HudSendRecovery {
    private val inFlight = mutableSetOf<AttachmentOwner>()
    private val pending = MutableStateFlow<Map<AttachmentOwner, HudSendDraft>>(emptyMap())
    val failed = pending.asStateFlow()

    @Synchronized
    fun begin(owner: AttachmentOwner, retry: HudSendDraft?): Boolean {
        if (owner in inFlight || pending.value[owner] !== retry) return false
        inFlight.add(owner)
        if (retry != null) pending.value -= owner
        return true
    }

    @Synchronized
    fun finish(draft: HudSendDraft, sent: Boolean) {
        if (!inFlight.remove(draft.owner)) return
        if (!sent) pending.value += draft.owner to draft
    }

    @Synchronized
    fun edit(draft: HudSendDraft, photoIndex: Int? = null) {
        if (pending.value[draft.owner] !== draft) return
        val updated = if (photoIndex == null) draft.copy(text = "")
            else draft.copy(photos = draft.photos.filterIndexed { index, _ -> index != photoIndex })
        pending.value = if (updated.text.isBlank() && updated.photos.isEmpty()) pending.value - draft.owner
            else pending.value + (draft.owner to updated)
    }
}
