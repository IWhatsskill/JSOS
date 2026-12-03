package com.jsos.glasses.ring

import android.content.Context
import android.content.Intent
import com.jsos.transport.rokid.hud.RokidScenes

/** Asks Rokid's assist server for a scene, the 2.x way (`RokidArCommands`). */
internal object RokidSceneSender {
    fun send(
        context: Context,
        scene: RokidScenes.Scene,
        log: (String) -> Unit,
    ): Boolean {
        val intent =
            Intent(RokidScenes.ACTION)
                .setPackage(RokidScenes.PACKAGE)
                .putExtra(RokidScenes.EXTRA_TYPE, RokidScenes.TYPE_CONTROL_SCENE)
                .putExtra(RokidScenes.EXTRA_SCENE, scene.name)
                .putExtra(RokidScenes.EXTRA_OPEN, scene.open.toString())
        return runCatching { context.sendBroadcast(intent) }
            .onSuccess { log("rokid scene ${scene.name} open=${scene.open}") }
            .onFailure { log("rokid scene ${scene.name} refused (${it.javaClass.simpleName})") }
            .isSuccess
    }
}
