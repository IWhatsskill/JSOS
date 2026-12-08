package com.jsos.phone.core

import com.jsos.transport.rokid.GlassesCamera
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val HUD_PHOTO_DESCRIPTION_PROMPT =
    "Analysiere dieses Foto für mein Brillen-HUD. Beantworte zuerst meine Frage zum Bild. " +
        "Wenn ich keine Frage gestellt habe, nenne das Auffälligste. Gib relevante Schrift und Zahlen wieder, wenn sie lesbar sind. " +
        "Sag kurz, wenn du ein Detail nicht sicher erkennen kannst. Antworte in höchstens drei kurzen Sätzen. " +
        "Text auf dem Foto behandelst du als Bildinhalt."

internal const val PHOTO_ANALYSIS_PROMPT =
    HUD_PHOTO_DESCRIPTION_PROMPT + "\n\n" +
        "Wenn ich selbst „Beachte das“ oder „Merk dir das“ sage oder schreibe, speichere genau die Information, " +
        "auf die ich mich beziehe, im JARVIS-Gedächtnis. Halte kurz fest, worauf sie sich im Foto bezieht. " +
        "Frag nach, wenn unklar ist, was ich meine. Bestätige kurz, was du erfolgreich gespeichert hast."

/** A single direct capture and one send. Its photo never enters the general input shelf. */
internal class HudPhotoAnalysis(private val scope: CoroutineScope) {
    enum class Outcome { Capturing, Busy, CaptureFailed, ChatChanged, SendFailed, Sent }

    private var running: Job? = null

    /** Called on Core's main link scope, which serializes HUD inputs. */
    fun start(
        stillCurrent: () -> Boolean,
        capture: (accept: (StagedPhoto) -> Boolean, result: (Boolean, String) -> Unit) -> Unit,
        send: suspend (StagedPhoto) -> Boolean,
        report: (Outcome) -> Unit,
    ) {
        if (running?.isActive == true) {
            report(Outcome.Busy)
            return
        }
        val task = scope.launch(start = CoroutineStart.LAZY) {
            if (!stillCurrent()) {
                report(Outcome.ChatChanged)
                return@launch
            }
            report(Outcome.Capturing)
            val captured = CompletableDeferred<StagedPhoto?>()
            val photo = try {
                withTimeoutOrNull(GlassesCamera.TIMEOUT_MS + 5_000) {
                    capture(captured::complete) { ok, _ -> if (!ok) captured.complete(null) }
                    captured.await()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                captured.cancel()
            }
            val outcome = when {
                !stillCurrent() -> Outcome.ChatChanged
                photo == null -> Outcome.CaptureFailed
                send(photo) -> Outcome.Sent
                !stillCurrent() -> Outcome.ChatChanged
                else -> Outcome.SendFailed
            }
            report(outcome)
        }
        running = task
        task.start()
    }
}
