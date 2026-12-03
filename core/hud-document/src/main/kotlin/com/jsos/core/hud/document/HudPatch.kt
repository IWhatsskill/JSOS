package com.jsos.core.hud.document

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A document told as the change from the one before (protocol 3.1): the conversation on the
 * glasses carries whole replies, and a streamed reply, a moved selection or one new message would
 * otherwise send all of it again over a link that carries 420 characters per message. The new
 * root panel's children are [parts] in order: runs copied from the [base] document's children and
 * nodes that are new. A surface that does not have [base] asks Core for the whole document.
 */
@Serializable
data class HudPatch(
    val revision: Long,
    val base: Long,
    val parts: List<HudPatchPart>,
    val view: HudView = HudView(),
    val input: Long = 0,
) {
    /** The document this patch describes, or null when [document] is not the one it was made from. */
    fun applyTo(document: HudDocument): HudDocument? {
        if (document.revision != base) return null
        val root = document.root as? Panel ?: return null
        val children = mutableListOf<HudNode>()
        for (part in parts) {
            when (part) {
                is HudPatchPart.Copy -> {
                    if (part.from < 0 || part.count < 1 || part.from + part.count > root.children.size) return null
                    children += root.children.subList(part.from, part.from + part.count)
                }
                is HudPatchPart.Put -> children += part.node
            }
        }
        return HudDocument(revision, root.copy(children = children), view, input)
    }

    companion object {
        /**
         * The patch from [old] to [new], or null when only the whole document says it (another
         * kind of root). Children equal to one further on in [old] are copied, in order; the rest
         * travel as nodes.
         */
        fun between(
            old: HudDocument,
            new: HudDocument,
        ): HudPatch? {
            val before = old.root as? Panel ?: return null
            val after = new.root as? Panel ?: return null
            if (before.outlined != after.outlined ||
                before.talkVisual != after.talkVisual ||
                before.readingVisual != after.readingVisual
            ) return null
            val parts = mutableListOf<HudPatchPart>()
            var next = 0
            for (node in after.children) {
                val found = (next until before.children.size).firstOrNull { before.children[it] == node }
                if (found == null) {
                    parts += HudPatchPart.Put(node)
                    continue
                }
                val last = parts.lastOrNull()
                if (last is HudPatchPart.Copy && last.from + last.count == found) {
                    parts[parts.lastIndex] = last.copy(count = last.count + 1)
                } else {
                    parts += HudPatchPart.Copy(found, 1)
                }
                next = found + 1
            }
            return HudPatch(new.revision, old.revision, parts, new.view, new.input)
        }
    }
}

@Serializable
sealed interface HudPatchPart {
    /** [count] children of the base document from [from] on, unchanged. */
    @Serializable
    @SerialName("copy")
    data class Copy(
        val from: Int,
        val count: Int,
    ) : HudPatchPart

    /** A child that is new or changed. */
    @Serializable
    @SerialName("put")
    data class Put(
        val node: HudNode,
    ) : HudPatchPart
}

object HudPatchJson {
    fun encode(patch: HudPatch): String = HudDocumentJson.codec.encodeToString(HudPatch.serializer(), patch)

    fun decode(text: String): HudPatch = HudDocumentJson.codec.decodeFromString(HudPatch.serializer(), text)
}
