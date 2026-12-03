package com.jsos.phone.core

import com.jsos.core.protocol.HelloBody
import com.jsos.core.protocol.LinkCarrier
import com.jsos.transport.rokid.CarrierFactory
import com.jsos.transport.rokid.DirectPairing
import com.jsos.transport.rokid.GlassesLinkManager
import com.jsos.transport.rokid.InMemoryGlassesStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class RokidExtensionGlassesTest {
    @Test fun extensionConstructionIsLazyAndItsMediaTracksTheExistingLink() = runTest {
        val noCarrier = object : CarrierFactory {
            override fun direct(pairing: DirectPairing, attempt: Int): LinkCarrier = error("Unexpected connection")
            override fun hiRokid(token: String): LinkCarrier = error("Unexpected connection")
        }
        val link = GlassesLinkManager(HelloBody("core", "test"), backgroundScope, noCarrier, InMemoryGlassesStore())
        var lookups = 0
        var wakeLabel = ""
        val extension = RokidExtensionGlasses({ lookups++; link }, backgroundScope) { wakeLabel = it }
        extension.incomingReply("Lab")
        assertEquals("Lab", wakeLabel)
        assertEquals(0, lookups)

        val media = extension.cameraMedia
        assertEquals(1, lookups)
        assertSame(media, extension.cameraMedia)
        assertSame(link.hudMediaFrames, media.frames)
        assertSame(link.hudMediaStatus, media.status)
        assertFalse(media.start("test", false))
        var replied = false
        extension.takePhoto(640, 480, 80) { image, error ->
            assertNull(image)
            assertEquals("the glasses are not linked", error)
            replied = true
        }
        assertTrue(replied)
    }
}
