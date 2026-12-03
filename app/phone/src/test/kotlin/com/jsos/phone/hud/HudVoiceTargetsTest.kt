package com.jsos.phone.hud

import org.junit.Assert.*
import org.junit.Test

class HudVoiceTargetsTest {
    @Test fun appDictationMayVarySpacesAndHyphensButNeverMatchAFragmentOrHideAnAmbiguity() {
        val apps = listOf("Point", "Photo Book", "Photo-Book")
        fun appsFor(spoken: String) = matchingVoiceTargets(spoken, apps, compact = true) { listOf(it) }
        assertEquals(listOf("Point"), appsFor(" point "))
        assertEquals(listOf("Photo Book", "Photo-Book"), appsFor("photobook"))
        assertTrue(appsFor("Photo").isEmpty())
        assertTrue(matchingVoiceTargets("photobook", apps) { listOf(it) }.isEmpty())
    }
}
