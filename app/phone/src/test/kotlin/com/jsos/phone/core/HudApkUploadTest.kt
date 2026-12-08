package com.jsos.phone.core

import com.jsos.transport.rokid.GlassesApps
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class HudApkUploadTest {
    @get:Rule val folder = TemporaryFolder()

    private class Carrier : GlassesApps {
        val transfers = mutableListOf<Pair<File, (Boolean) -> Unit>>()
        override fun isHudInstalled(onResult: (Boolean) -> Unit) = onResult(true)
        override fun startHud(onResult: (Boolean) -> Unit) = onResult(true)
        override fun installHud(apkPath: String, onResult: (Boolean) -> Unit) {
            transfers += File(apkPath) to onResult
        }
    }

    @Test fun timeoutAndOldCompletionCannotFinishTheRetryOrDeleteItsFile() = runTest {
        val carrier = Carrier()
        val dir = folder.newFolder("upload")
        val unrelated = File(dir, "owned-by-someone-else.apk").apply { writeText("keep") }
        val upload = HudApkUpload(backgroundScope, StandardTestDispatcher(testScheduler), dir, { carrier }, 1_000)
        upload.start { "test".byteInputStream() }
        upload.start { error("a second picker must not start another stream") }
        runCurrent()
        val (first, oldReply) = carrier.transfers.single()
        assertTrue(upload.state.value.running)
        assertTrue(first.isFile)
        advanceTimeBy(1_001)
        runCurrent()
        assertFalse(upload.state.value.running)
        assertTrue(upload.state.value.message.orEmpty().contains("Zeitüberschreitung"))
        assertFalse(first.exists())

        upload.start { "retry".byteInputStream() }
        runCurrent()
        val (retry, freshReply) = carrier.transfers.last()
        assertNotEquals(first, retry)
        oldReply(true)
        runCurrent()
        assertTrue(upload.state.value.running)
        assertEquals("retry", retry.readText())
        freshReply(true)
        runCurrent()
        assertFalse(upload.state.value.running)
        assertFalse(retry.exists())
        assertEquals("HUD auf der Brille installiert.", upload.state.value.message)
        assertEquals("keep", unrelated.readText())
    }

    @Test fun cancellationReadFailureAndCarrierReplacementReleaseTheOperation() = runTest {
        val carrier = Carrier()
        var owner = carrier
        val dir = folder.newFolder("upload")
        val upload = HudApkUpload(backgroundScope, StandardTestDispatcher(testScheduler), dir, { owner })
        upload.start { throw java.io.IOException("reader removed") }
        runCurrent()
        assertFalse(upload.state.value.running)
        assertEquals("Die gewählte APK konnte nicht gelesen werden.", upload.state.value.message)
        assertTrue(dir.listFiles().orEmpty().isEmpty())

        upload.start { owner = Carrier(); "stale".byteInputStream() }
        runCurrent()
        assertTrue(carrier.transfers.isEmpty() && owner.transfers.isEmpty())
        assertTrue(upload.state.value.message.orEmpty().contains("gewechselt"))

        upload.start { "file".byteInputStream() }
        runCurrent()
        val (apk, reply) = owner.transfers.single()
        upload.cancel()
        runCurrent()
        assertFalse(upload.state.value.running)
        assertFalse(apk.exists())
        reply(true)
        runCurrent()
        assertTrue(upload.state.value.message.orEmpty().contains("Warten beendet"))
    }
}

