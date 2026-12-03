package com.jsos.glasses.ring

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import android.os.SystemClock

/** Opens the native assistant through the same Rokid service as JSOS 2.x. */
internal class RokidAssistClient(
    context: Context,
    private val log: (String) -> Unit,
) {
    private data class QueuedOpen(val deadline: Long, val onFailure: () -> Unit)

    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var bound = false
    private var server: IBinder? = null
    private var queuedOpen: QueuedOpen? = null
    private val queuedTimeout = Runnable { takeQueuedOpen()?.onFailure?.invoke() }

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                service: IBinder?,
            ) {
                server = service
                val pending = takeQueuedOpen() ?: return
                val sent = service != null && pending.deadline > SystemClock.elapsedRealtime() && sendOpen(service)
                if (!sent) pending.onFailure()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                server = null
            }

            override fun onNullBinding(name: ComponentName?) = bindingFailed()

            override fun onBindingDied(name: ComponentName?) = bindingFailed()
        }

    fun start() {
        if (bound) return
        val intent = Intent().setComponent(ComponentName(ASSIST_PACKAGE, ASSIST_SERVICE))
        bound =
            runCatching { app.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
                .onFailure { log("rokid assistant bind failed (${it.javaClass.simpleName})") }
                .getOrDefault(false)
    }

    /** True when sent or queued. A deferred failure invokes the fallback at most once. */
    fun openAssistant(onDeferredFailure: () -> Unit = {}): Boolean {
        server?.let { return sendOpen(it) }
        if (queuedOpen != null) return true
        queuedOpen = QueuedOpen(SystemClock.elapsedRealtime() + OPEN_QUEUE_MS, onDeferredFailure)
        start()
        if (!bound) {
            takeQueuedOpen()
            log("rokid assistant service unavailable")
            return false
        }
        handler.postDelayed(queuedTimeout, OPEN_QUEUE_MS)
        return true
    }

    private fun takeQueuedOpen(): QueuedOpen? {
        handler.removeCallbacks(queuedTimeout)
        return queuedOpen.also { queuedOpen = null }
    }

    private fun bindingFailed() {
        val pending = takeQueuedOpen()
        release()
        pending?.onFailure?.invoke()
    }

    private fun sendOpen(binder: IBinder): Boolean {
        val request = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            request.writeInterfaceToken(ASSIST_DESCRIPTOR)
            request.writeString(app.packageName)
            request.writeString(OPEN_ASSISTANT)
            if (binder.transact(CONTROL_MSG_JSON, request, reply, 0)) {
                reply.readException()
                log("rokid assistant request accepted")
                return true
            }
            log("rokid assistant request not handled")
        } catch (error: RemoteException) {
            release()
            log("rokid assistant link dropped (${error.javaClass.simpleName})")
        } catch (error: RuntimeException) {
            log("rokid assistant request failed (${error.javaClass.simpleName})")
        } finally {
            reply.recycle()
            request.recycle()
        }
        return false
    }

    fun release() {
        server = null
        takeQueuedOpen()
        if (!bound) return
        bound = false
        runCatching { app.unbindService(connection) }
    }

    private companion object {
        const val ASSIST_PACKAGE = "com.rokid.os.sprite.assistserver"
        const val ASSIST_SERVICE = "com.rokid.os.sprite.assist.MasterAssistService"
        const val ASSIST_DESCRIPTOR = "com.rokid.os.sprite.assist.server.IAssistServer"
        const val CONTROL_MSG_JSON = 3
        const val OPEN_QUEUE_MS = 1_500L
        const val OPEN_ASSISTANT =
            """{"type":"cmd_open_scene_with_ignore_tips","data":{"sceneKey":"ai_assist","useTips":true,"aiAssist":false}}"""
    }
}
