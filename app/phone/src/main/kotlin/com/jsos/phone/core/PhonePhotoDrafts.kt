package com.jsos.phone.core

import com.jsos.core.openclaw.OpenClawClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AttachmentOwner(val gateway: String, val session: String, val hudApp: String? = null)

internal fun OpenClawClient.currentChatOwner(): AttachmentOwner? =
    currentGatewayFingerprint?.let { AttachmentOwner(it, currentSessionKey.value ?: OpenClawClient.MAIN_SESSION) }

/** Only the originating phone conversation can consume or discard its pending images. */
class PhonePhotoDrafts {
    /** Exposes no text to the display router. */
    @Volatile internal var hasTextDraft: Boolean = false

    @Synchronized
    internal fun busy(): Boolean = hasTextDraft || pending.value.isNotEmpty() || sending.isNotEmpty()

    private val pending = MutableStateFlow<Map<AttachmentOwner, List<StagedPhoto>>>(emptyMap())
    val photos = pending.asStateFlow()

    /** While the gateway decides, reserve the original batch; new picks must not evict it. */
    class Batch internal constructor(val owner: AttachmentOwner, val phone: List<StagedPhoto>, val glasses: List<StagedPhoto>) {
        val images = phone + glasses
    }
    private val sending = mutableMapOf<AttachmentOwner, Batch>()


    @Synchronized
    fun offer(owner: AttachmentOwner, image: StagedPhoto): Boolean {
        if (pending.value.values.sumOf { it.size } + sending.values.sumOf { it.images.size } >= PhotoStage.MAX) return false
        pending.value = pending.value + (owner to (pending.value[owner].orEmpty() + image))
        return true
    }

    @Synchronized
    fun take(owner: AttachmentOwner): List<StagedPhoto> {
        val images = pending.value[owner].orEmpty()
        if (images.isNotEmpty()) pending.value = pending.value - owner
        return images
    }

    @Synchronized
    fun begin(owner: AttachmentOwner, takeGlasses: () -> List<StagedPhoto>): Batch? {
        if (owner in sending) return null
        val batch = Batch(owner, take(owner), takeGlasses())
        if (batch.images.isNotEmpty()) sending[owner] = batch
        return batch
    }

    @Synchronized
    fun finish(batch: Batch, delivered: Boolean, returnGlasses: (List<StagedPhoto>) -> Unit) {
        if (sending[batch.owner] !== batch) return
        sending.remove(batch.owner)
        if (!delivered) {
            if (batch.phone.isNotEmpty()) pending.value = pending.value + (batch.owner to (batch.phone + pending.value[batch.owner].orEmpty()))
            if (batch.glasses.isNotEmpty()) returnGlasses(batch.glasses)
        }
    }
}
