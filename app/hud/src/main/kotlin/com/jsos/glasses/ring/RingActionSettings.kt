package com.jsos.glasses.ring

import android.content.Context
import androidx.core.content.edit
import com.jsos.core.protocol.RingTapAction
import com.jsos.transport.rokid.hud.RokidScenes

/**
 * The ring's triple and quadruple tap on the glasses (JSOS 2.x `R08RingActionSettings`). Core
 * chooses and sends them; they are kept here so the ring works while the phone is away. AR REC
 * remembers that a recording was asked for, for two hours at most, so the next AR REC stops it.
 */
internal object RingActionSettings {
    private const val PREFS = "jsos_ring_actions"
    private const val KEY_TRIPLE = "triple_tap_action"
    private const val KEY_QUADRUPLE = "quadruple_tap_action"
    private const val KEY_RECORDING = "ar_recording_requested"
    private const val KEY_RECORDING_AT = "ar_recording_requested_at"
    private const val RECORDING_TTL_MS = 2L * 60L * 60L * 1000L

    fun triple(context: Context): RingTapAction =
        RingTapAction.fromId(prefs(context).getString(KEY_TRIPLE, null), RingTapAction.TRIPLE_DEFAULT)

    fun quadruple(context: Context): RingTapAction =
        RingTapAction.fromId(prefs(context).getString(KEY_QUADRUPLE, null), RingTapAction.QUADRUPLE_DEFAULT)

    fun save(
        context: Context,
        triple: RingTapAction,
        quadruple: RingTapAction,
    ) = prefs(context).edit {
        putString(KEY_TRIPLE, triple.id)
        putString(KEY_QUADRUPLE, quadruple.id)
    }

    /** Extension shortcuts go to Core; built-in actions stay on the glasses. */
    fun execute(
        context: Context,
        action: RingTapAction,
        log: (String) -> Unit,
        nativeAssist: RokidAssistClient? = null,
    ): Boolean {
        if (action == RingTapAction.EXTENSION) {
            RingCommands.triggerExtension(context)
            return true
        }
        val recording = recordingRequested(context)
        val scene = RokidScenes.forTapAction(action, recording) ?: return true
        if (action == RingTapAction.ROKID_AI && nativeAssist != null) {
            val started = nativeAssist.openAssistant {
                if (!RokidSceneSender.send(context, scene, log)) log("assistant scene fallback failed")
            }
            if (started) return true
        }
        val sent = RokidSceneSender.send(context, scene, log)
        if (sent && action == RingTapAction.AR_REC) {
            prefs(context).edit {
                putBoolean(KEY_RECORDING, scene.open)
                if (scene.open) putLong(KEY_RECORDING_AT, System.currentTimeMillis()) else remove(KEY_RECORDING_AT)
            }
        }
        return sent
    }

    private fun recordingRequested(context: Context): Boolean {
        val prefs = prefs(context)
        if (!prefs.getBoolean(KEY_RECORDING, false)) return false
        val age = System.currentTimeMillis() - prefs.getLong(KEY_RECORDING_AT, 0L)
        if (age < 0L || age > RECORDING_TTL_MS) {
            prefs.edit {
                putBoolean(KEY_RECORDING, false)
                remove(KEY_RECORDING_AT)
            }
            return false
        }
        return true
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
