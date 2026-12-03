package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.HudCommandKinds
import com.jsos.core.protocol.RingTapAction

/**
 * Rokid's own scene commands on the glasses, as JSOS 2.x sends them (`RokidArCommands`): a
 * broadcast to the assist server with `cmd_type = control_scene`, the scene and `open`. The
 * capture itself is Rokid's; JSOS only asks for it.
 */
object RokidScenes {
    const val ACTION = "com.rokid.os.master.assist.server.cmd"
    const val PACKAGE = "com.rokid.os.sprite.assistserver"
    const val EXTRA_TYPE = "cmd_type"
    const val TYPE_CONTROL_SCENE = "control_scene"
    const val EXTRA_SCENE = "scene"
    const val EXTRA_OPEN = "open"

    /** One scene request: which scene, and whether to open or close it. */
    data class Scene(
        val name: String,
        val open: Boolean,
    )

    const val AI_ASSIST = "ai_assist"
    const val TAKE_PICTURE = "take_picture"
    const val AR_PICTURE = "ar_picture"
    const val MIX_RECORD = "mix_record"

    /**
     * The scene for a ring tap action (outside JSOS); [recording] says whether Core or the ring
     * asked for a recording before, so AR REC stops it. Null for actions handled without a scene.
     */
    fun forTapAction(
        action: RingTapAction,
        recording: Boolean,
    ): Scene? =
        when (action) {
            RingTapAction.ROKID_AI -> Scene(AI_ASSIST, open = true)
            RingTapAction.PHOTO -> Scene(TAKE_PICTURE, open = true)
            RingTapAction.AR_PIC -> Scene(AR_PICTURE, open = true)
            RingTapAction.AR_REC -> Scene(MIX_RECORD, open = !recording)
            RingTapAction.EXTENSION, RingTapAction.NONE -> null
        }

    /** The scene a Core command stands for; null for a command these glasses do not know. */
    fun forCommand(kind: String): Scene? =
        when (kind) {
            HudCommandKinds.AR_PICTURE -> Scene(AR_PICTURE, open = true)
            HudCommandKinds.AR_RECORD_START -> Scene(MIX_RECORD, open = true)
            HudCommandKinds.AR_RECORD_STOP -> Scene(MIX_RECORD, open = false)
            else -> null
        }
}
