package com.jsos.core.protocol

/**
 * What three or four quick taps on the R08 ring do outside JSOS (JSOS 2.x `R08RingTapAction`).
 * Core keeps the choice and sends it to the glasses; the glasses carry it out through Rokid's own
 * scenes or report a shortcut back to Core. 2.x's EXIT only meant something inside that HUD.
 */
enum class RingTapAction(
    val id: String,
    val label: String,
) {
    ROKID_AI("rokid_ai", "AI"),
    EXTENSION("extension", "APP"),
    PHOTO("photo", "PHOTO"),
    AR_PIC("ar_pic", "AR PIC"),
    AR_REC("ar_rec", "AR REC"),
    NONE("none", "NONE"),
    ;

    /** Cycle the built-in actions, with an optional phone extension for triple tap. */
    fun next(allowExtension: Boolean = false): RingTapAction {
        val next = entries[(ordinal + 1) % entries.size]
        return if (!allowExtension && next == EXTENSION) entries[(next.ordinal + 1) % entries.size] else next
    }

    companion object {
        val TRIPLE_DEFAULT = ROKID_AI
        val QUADRUPLE_DEFAULT = PHOTO

        fun fromId(
            id: String?,
            fallback: RingTapAction,
        ): RingTapAction = entries.firstOrNull { it.id == id } ?: fallback

        /**
         * A ring.actions command carries the two tap actions. An extension adds a third field;
         * older HUDs read just the first two fields and leave triple tap disabled.
         */
        fun encode(
            triple: RingTapAction,
            quadruple: RingTapAction,
        ): String =
            if (triple == EXTENSION) {
                "${NONE.id},${quadruple.id},${EXTENSION.id}"
            } else {
                "${triple.id},${quadruple.id}"
            }

        fun decode(value: String): Pair<RingTapAction, RingTapAction> {
            val parts = value.split(',')
            val first = fromId(parts.getOrNull(0), TRIPLE_DEFAULT)
            val triple = if (first == NONE && parts.getOrNull(2) == EXTENSION.id) EXTENSION else first
            val quadruple = fromId(parts.getOrNull(1), QUADRUPLE_DEFAULT)
            return triple to if (quadruple == EXTENSION) QUADRUPLE_DEFAULT else quadruple
        }
    }
}
