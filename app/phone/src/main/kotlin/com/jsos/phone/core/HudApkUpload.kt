package com.jsos.phone.core

import com.jsos.transport.rokid.GlassesApps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.InputStream

data class HudDeployment(val running: Boolean = false, val message: String? = null)

/** Core owns one transfer across settings screens. The vendor receives its own read-only file descriptor. */
internal class HudApkUpload(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val directory: File,
    private val currentApps: () -> GlassesApps?,
    private val timeoutMs: Long = 5 * 60_000L,
) {
    private val status = MutableStateFlow(HudDeployment())
    val state = status.asStateFlow()
    private var active: Job? = null

    @Synchronized
    fun start(open: () -> InputStream?) {
        if (active != null) return
        val owner = currentApps()
        if (owner == null) {
            status.value = HudDeployment(message = "Zum Installieren zuerst Hi Rokid verbinden.")
            return
        }
        var file: File? = null
        var submitted = false
        var message: String? = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                withTimeout(timeoutMs) {
                    val task = currentCoroutineContext()
                    runInterruptible(io) {
                        check(directory.isDirectory || directory.mkdirs())
                        val copy = File.createTempFile("hud-", ".apk", directory)
                        file = copy
                        checkNotNull(open()).use { input ->
                            copy.outputStream().use { out ->
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                while (true) {
                                    task.ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    out.write(buffer, 0, count)
                                }
                            }
                        }
                        check(copy.length() > 0)
                    }
                    if (currentApps() !== owner) {
                        message = "Brillenverbindung gewechselt. Bitte erneut versuchen."
                    } else {
                        val result = CompletableDeferred<Boolean>()
                        submitted = true
                        owner.installHud(checkNotNull(file).absolutePath) { result.complete(it) }
                        message = if (result.await()) "HUD auf der Brille installiert."
                        else "Hi Rokid hat die Installation nicht bestätigt. Verbindung prüfen und erneut versuchen."
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = if (submitted) "Die Übergabe an Hi Rokid ist fehlgeschlagen." else "Die gewählte APK konnte nicht gelesen werden."
            }
        }
        active = job
        status.value = HudDeployment(true, "HUD wird für Hi Rokid übertragen …")
        job.invokeOnCompletion { failure ->
            file?.delete()
            synchronized(this) {
                if (active === job) {
                    active = null
                    val detail = when {
                        failure is TimeoutCancellationException -> "Zeitüberschreitung. Installationsstand auf der Brille prüfen und erneut versuchen."
                        failure is CancellationException && submitted -> "Warten beendet. Hi Rokid kann noch installieren. Stand auf der Brille prüfen."
                        failure is CancellationException -> "Übertragung abgebrochen."
                        failure != null -> "Die Übergabe an Hi Rokid ist fehlgeschlagen."
                        else -> message
                    }
                    status.value = HudDeployment(message = detail)
                }
            }
        }
        job.start()
    }

    @Synchronized
    fun cancel() { active?.cancel() }
}

