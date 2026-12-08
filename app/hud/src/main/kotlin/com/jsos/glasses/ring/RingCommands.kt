package com.jsos.glasses.ring

import android.content.Context
import android.content.Intent
import com.jsos.core.protocol.HudRingForgetResult
import com.jsos.core.protocol.HudRingMeasure
import com.jsos.core.protocol.HudRingResult
import com.jsos.core.protocol.ProtocolJson
import com.jsos.core.protocol.RingTapAction

/**
 * How the HUD process talks to the ring bridge in the `:ring` process: an app-internal broadcast
 * (JSOS 2.x `R08_COMMAND`).
 */
object RingCommands {
    const val ACTION = "com.jsos.glasses.RING_COMMAND"
    const val EXTRA_COMMAND = "command"
    const val EXTRA_TRIPLE = "triple_tap_action"
    const val EXTRA_QUADRUPLE = "quadruple_tap_action"
    const val RECONNECT = "reconnect"
    const val FORGET = "forget"
    const val SUPPRESS_NATIVE_AI_ONCE = "suppress_native_ai_once"
    const val SYNC_ACTIONS = "sync_actions"

    /** The ring bridge tells the HUD process how the ring is (`RingStatus`). */
    const val STATUS_ACTION = "com.jsos.glasses.RING_STATUS"
    const val EXTRA_STATUS = "status"
    const val EXTRA_FORGET_ID = "forget_id"
    private const val EXTRA_FORGOTTEN = "forgotten"

    const val EXTENSION_ACTION = "com.jsos.glasses.RING_EXTENSION"

    internal const val MEASURE = "measure"
    internal const val MEASURE_RESULT = "com.jsos.glasses.RING_MEASURE_RESULT"
    private const val EXTRA_MEASURE = "measure_payload"

    internal fun measure(context: Context, request: HudRingMeasure) = context.sendBroadcast(
        Intent(ACTION).setPackage(context.packageName).putExtra(EXTRA_COMMAND, MEASURE)
            .putExtra(EXTRA_MEASURE, ProtocolJson.codec.encodeToString(HudRingMeasure.serializer(), request)),
    )

    internal fun request(intent: Intent): HudRingMeasure? = intent.getStringExtra(EXTRA_MEASURE)?.let {
        runCatching { ProtocolJson.codec.decodeFromString(HudRingMeasure.serializer(), it) }.getOrNull()
    }

    internal fun result(context: Context, result: HudRingResult) = context.sendBroadcast(
        Intent(MEASURE_RESULT).setPackage(context.packageName)
            .putExtra(EXTRA_MEASURE, ProtocolJson.codec.encodeToString(HudRingResult.serializer(), result)),
    )

    internal fun result(intent: Intent): HudRingResult? = intent.getStringExtra(EXTRA_MEASURE)?.let {
        runCatching { ProtocolJson.codec.decodeFromString(HudRingResult.serializer(), it) }.getOrNull()
    }

    fun status(
        context: Context,
        status: String,
    ) = context.sendBroadcast(Intent(STATUS_ACTION).setPackage(context.packageName).putExtra(EXTRA_STATUS, status))

    fun forgetResult(context: Context, id: String, forgotten: Boolean) =
        context.sendBroadcast(
            Intent(STATUS_ACTION).setPackage(context.packageName)
                .putExtra(EXTRA_FORGET_ID, id)
                .putExtra(EXTRA_FORGOTTEN, forgotten),
        )

    fun forgetResult(intent: Intent): HudRingForgetResult? {
        val id = intent.getStringExtra(EXTRA_FORGET_ID)?.takeIf { it.isNotBlank() } ?: return null
        if (!intent.hasExtra(EXTRA_FORGOTTEN)) return null
        return HudRingForgetResult(id, intent.getBooleanExtra(EXTRA_FORGOTTEN, false))
    }

    fun triggerExtension(context: Context) =
        context.sendBroadcast(Intent(EXTENSION_ACTION).setPackage(context.packageName))

    fun send(
        context: Context,
        command: String,
        forgetId: String = "",
    ) = context.sendBroadcast(
        Intent(ACTION).setPackage(context.packageName).putExtra(EXTRA_COMMAND, command)
            .putExtra(EXTRA_FORGET_ID, forgetId),
    )

    fun syncActions(
        context: Context,
        triple: RingTapAction,
        quadruple: RingTapAction,
    ) = context.sendBroadcast(
        Intent(ACTION)
            .setPackage(context.packageName)
            .putExtra(EXTRA_COMMAND, SYNC_ACTIONS)
            .putExtra(EXTRA_TRIPLE, triple.id)
            .putExtra(EXTRA_QUADRUPLE, quadruple.id),
    )
}
