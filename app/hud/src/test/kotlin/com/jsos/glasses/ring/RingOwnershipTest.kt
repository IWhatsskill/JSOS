package com.jsos.glasses.ring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingOwnershipTest {
    @Test
    fun normalizesShortAndFullRegularComponents() {
        val short = "com.jsos.glasses/.input.JsosRingAccessibilityService"
        val full = "com.jsos.glasses/com.jsos.glasses.input.JsosRingAccessibilityService"
        assertEquals(RingOwner.REGULAR, RingOwnershipPolicy.owner(short, true))
        assertEquals(RingOwner.REGULAR, RingOwnershipPolicy.owner(full, true))
        assertEquals(
            RingOwner.REGULAR,
            RingOwnershipPolicy.owner("other.app/.Service: $short :com.jsos.glasses.v2test/.ring.Service", true),
        )
    }

    @Test
    fun onlyTheEnabledRegularRingServiceOwnsTheSharedConnection() {
        val short = "com.jsos.glasses/.input.JsosRingAccessibilityService"
        assertEquals(RingOwner.V2, RingOwnershipPolicy.owner(short, false))
        assertEquals(RingOwner.V2, RingOwnershipPolicy.owner(null, true))
        assertEquals(RingOwner.V2, RingOwnershipPolicy.owner("com.jsos.glasses/.OtherService", true))
        assertEquals(
            RingOwner.V2,
            RingOwnershipPolicy.owner("com.jsos.glasses.v2test/.ring.RingAccessibilityService", true),
        )
    }

    @Test
    fun hudInputPassesThroughAndGlobalInputHasOnlyOneOwner() {
        for (pkg in listOf("com.jsos.glasses", "com.jsos.glasses.v2", "com.jsos.glasses.v2test")) {
            assertFalse(RingOwnershipPolicy.handlesGlobalInput(RingOwner.V2, pkg))
        }
        assertTrue(RingOwnershipPolicy.handlesGlobalInput(RingOwner.V2, "com.rokid.launcher"))
        assertTrue(RingOwnershipPolicy.handlesGlobalInput(RingOwner.V2, "com.jsos.glasses-other"))
        assertFalse(RingOwnershipPolicy.handlesGlobalInput(RingOwner.REGULAR, "com.rokid.launcher"))
        assertFalse(RingOwnershipPolicy.handlesGlobalInput(RingOwner.UNKNOWN, "com.rokid.launcher"))
        assertFalse(RingOwnershipPolicy.mayControlRing(RingOwner.REGULAR))
        assertFalse(RingOwnershipPolicy.mayControlRing(RingOwner.UNKNOWN))
    }

    @Test
    fun ownershipChangesStopBeforeReactivationAndDoNotCreateDuplicateControllers() {
        val events = mutableListOf<String>()
        val handoff = RingOwnerHandoff({ events += "start" }, { events += "stop" }, {})
        handoff.update(RingOwner.REGULAR)
        assertTrue(events.isEmpty())
        handoff.update(RingOwner.V2)
        handoff.update(RingOwner.V2)
        assertEquals(listOf("start"), events)
        handoff.update(RingOwner.REGULAR)
        assertEquals(listOf("start", "stop"), events)
        handoff.update(RingOwner.V2)
        handoff.update(RingOwner.UNKNOWN)
        assertEquals(listOf("start", "stop", "start", "stop"), events)
    }

    @Test
    fun enablingOwnServiceReleasesFallbackWithoutChangingTheOwner() {
        val ownService = "com.jsos.glasses.v2test/com.jsos.glasses.ring.RingAccessibilityService"
        val before = RingOwnershipPolicy.owner(null, true)
        val after = RingOwnershipPolicy.owner(ownService, true)
        assertEquals(RingOwner.V2, before)
        assertEquals(before, after)
        assertTrue(RingOwnershipPolicy.mayUseFallback(before, ownServiceEnabled = false))
        assertFalse(RingOwnershipPolicy.mayUseFallback(after, ownServiceEnabled = true))
        assertFalse(RingOwnershipPolicy.mayUseFallback(RingOwner.REGULAR, ownServiceEnabled = false))
        assertFalse(RingOwnershipPolicy.mayUseFallback(RingOwner.UNKNOWN, ownServiceEnabled = false))
    }

    @Test
    fun aFailedStartStopsAndDefersInsteadOfLeavingAnOwnerActive() {
        val events = mutableListOf<String>()
        val handoff =
            RingOwnerHandoff(
                {
                    events += "start"
                    throw IllegalStateException("start refused")
                },
                { events += "stop" },
                {},
            )
        handoff.update(RingOwner.V2)
        assertEquals(RingOwner.UNKNOWN, handoff.owner)
        assertEquals(listOf("start", "stop"), events)
        assertFalse(RingOwnershipPolicy.mayControlRing(handoff.owner))
    }

    @Test
    fun aFailedStopBlocksASecondControllerUntilCleanupSucceeds() {
        val events = mutableListOf<String>()
        var failStop = true
        val handoff =
            RingOwnerHandoff(
                { events += "start" },
                {
                    events += "stop"
                    if (failStop) throw IllegalStateException("stop refused")
                },
                {},
            )
        handoff.update(RingOwner.V2)
        handoff.update(RingOwner.REGULAR)
        handoff.update(RingOwner.V2)
        assertEquals(RingOwner.UNKNOWN, handoff.owner)
        assertEquals(1, events.count { it == "start" })
        failStop = false
        handoff.update(RingOwner.V2)
        assertEquals(RingOwner.V2, handoff.owner)
        assertEquals(2, events.count { it == "start" })
    }
}
