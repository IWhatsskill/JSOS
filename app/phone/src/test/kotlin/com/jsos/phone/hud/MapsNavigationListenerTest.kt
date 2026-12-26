package com.jsos.phone.hud

import android.app.Notification
import android.content.Context
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import com.jsos.core.hud.document.HudNavigation
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MapsNavigationListenerTest {
    private val service = Robolectric.buildService(MapsNavigationListener::class.java).create()
    private val listener get() = service.get()
    private val system get() = shadowOf(listener as NotificationListenerService)
    private val ready = MutableStateFlow(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var current: HudNavigation? = null
    private var routeActive = false

    @Before
    fun connect() {
        ShadowAlarmManager.setAutoSchedule(true)
        listener.onListenerConnected()
        scope.launch {
            MapsNavigationListener.routesWhileConnected(ready).collect {
                current = it.step
                routeActive = it.active
            }
        }
        ready.value = true
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun reconnect() {
        ready.value = false
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(current)
        ready.value = true
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        scope.cancel()
        service.destroy()
        ShadowAlarmManager.setAutoSchedule(false)
    }

    // The public SDK only exposes the deprecated full StatusBarNotification constructor.
    @Suppress("DEPRECATION")
    private fun notification(
        title: String = "120 m",
        text: String = "Rechts abbiegen",
        pkg: String = MapsNavigationListener.MAPS,
        channel: String = "navigation",
        ongoing: Boolean = true,
        id: Int = 1,
        age: Long = 0,
    ): StatusBarNotification {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val note = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(title).setContentText(text).setOngoing(ongoing).build()
        return StatusBarNotification(
            pkg, pkg, id, null, 10010, 123, 0, note, Process.myUserHandle(), System.currentTimeMillis() - age,
        )
    }

    @Test
    fun onlyOngoingMapsDirectionsReachTheHud() {
        listener.onNotificationPosted(notification(pkg = "example.mail"))
        listener.onNotificationPosted(notification(channel = "recommendations"))
        listener.onNotificationPosted(notification(ongoing = false))
        listener.onNotificationPosted(notification(age = MapsNavigationListener.MAX_AGE_MS + 1))
        assertNull(current)
        listener.onNotificationPosted(notification())
        assertEquals(HudNavigation("120 m · Rechts abbiegen", "right", "120 m"), current)
    }

    @Test
    fun reroutingAndEndClearTheStepAndOldKeysCannotClearReplacement() {
        val original = notification()
        val replacement = notification("Turn left", "200 ft", id = 2)
        listener.onNotificationPosted(original)
        listener.onNotificationPosted(notification("120 m", "Route wird neu berechnet"))
        assertNull(current)
        assertTrue(routeActive)
        listener.onNotificationPosted(replacement)
        listener.onNotificationRemoved(original)
        assertEquals(HudNavigation("200 ft · Turn left", "left", "200 ft"), current)
        listener.onNotificationRemoved(replacement)
        assertNull(current)
        assertFalse(routeActive)
    }

    @Test
    fun freshnessFollowsLatestPostAndDisconnectClearsGuidance() {
        listener.onNotificationPosted(notification(age = MapsNavigationListener.MAX_AGE_MS - 1_000))
        listener.onNotificationPosted(notification("Weiter auf B2", "7 min · 4 km"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(HudNavigation("Weiter auf B2"), current)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MapsNavigationListener.MAX_AGE_MS))
        assertNull(current)
        listener.onNotificationPosted(notification())
        listener.onListenerDisconnected()
        assertNull(current)
        assertFalse(routeActive)
    }

    @Test
    fun reconnectAfterDeepSleepDoesNotReplayAnExpiredStep() {
        listener.onNotificationPosted(notification())
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(4))
        // There was a callback, but Android has no active route to rediscover now.
        reconnect()
        assertNull(current)
    }

    @Test
    fun stationaryRouteIsRestoredOnlyWhileAndroidStillListsIt() {
        val old = notification("80 m · Rechts abbiegen", "", age = MapsNavigationListener.MAX_AGE_MS * 2)
        system.addActiveNotification(old)
        reconnect()
        val expected = HudNavigation("80 m · Rechts abbiegen", "right", "80 m")
        assertEquals(expected, current)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MapsNavigationListener.MAX_AGE_MS + 5))
        assertEquals(expected, current)
        // Simulate a removal missed while disconnected. Reconnect must consult Android again.
        listener.cancelNotification(old.key)
        reconnect()
        assertNull(current)
    }

    @Test
    fun android16ShortDistanceComplementsButNeverDuplicatesAnInstruction() {
        val expected = HudNavigation("80 m · Rechts abbiegen", "right", "80 m")
        assertEquals(expected, mapsStep("Rechts abbiegen", null, null, "80 m"))
        assertEquals(expected, mapsStep("80 m · Rechts abbiegen", null, null, "80 m"))
    }

    @Test
    fun expandedFollowUpAppearsOnlyForItsCurrentMapsTurn() {
        val both = notification().also {
            it.notification.extras.putCharSequence(Notification.EXTRA_BIG_TEXT, "Rechts abbiegen\nDanach links halten")
        }
        listener.onNotificationPosted(both)
        assertEquals(HudNavigation("120 m · Rechts abbiegen · Danach links halten", "right", "120 m", "left"), current)

        val single = notification("80 m", "Geradeaus weiter")
        listener.onNotificationPosted(single)
        assertEquals(HudNavigation("80 m · Geradeaus weiter", "straight", "80 m"), current)
        listener.onNotificationRemoved(single)
        assertNull(current)
    }

    @Test
    fun expandedFollowUpMustBeExplicitAndAgreeWithTheCompactTurn() {
        val compact = HudNavigation("200 ft · Turn right", "right", "200 ft")
        assertEquals(compact, mapsStep("200 ft", "Turn right", "Turn left, then continue straight"))
        assertEquals(compact, mapsStep("200 ft", "Turn right", "Turn right\nLeft Street"))
        assertEquals("straight", mapsStep("200 ft", "Turn right", "Then go straight")?.nextManeuver)
        assertEquals("left", mapsStep("200 ft", "Turn right, then turn left", "Turn right, then keep right")?.nextManeuver)
    }

    @Test
    fun expandedPrimaryStepMaySupplyTheManeuverMissingFromTheCompactFields() {
        val maneuver = "In 200 m rechts abbiegen, danach links halten"
        val expected = HudNavigation(maneuver, "right", "200 m", "left")
        assertEquals(expected, mapsStep("Musterstraße", "Richtung Nordosten", maneuver))
        assertEquals("200 m", mapsStep("200 m", "Auf Musterstraße", "Rechts abbiegen")?.distance)
        assertEquals("80 m", mapsStep("Musterstraße", "Rechts abbiegen", "In 80 Metern rechts abbiegen")?.distance)
        assertEquals("", mapsStep("Musterstraße", "Richtung Süden", "Richtung Süden, dann links abbiegen")?.maneuver)
        assertEquals("", mapsStep("Musterstraße", "Richtung Süden", "Danach rechts abbiegen")?.maneuver)
        assertEquals("", mapsStep("Musterstraße", "Left", "Turn right")?.maneuver)
        assertEquals("", mapsStep("Links abbiegen oder rechts halten", null, "Rechts abbiegen")?.maneuver)
    }

    @Test
    fun explicitTurnDistanceHandlesSpokenWordingAndLocalizedUnits() {
        val german = "Biegen Sie in 100 Metern rechts ab"
        assertEquals(HudNavigation("Biegen Sie in 100 Metern rechts ab", "right", "100 m"),
            mapsStep(german, null, null))
        assertEquals("straight", mapsStep("Weiter geradeaus auf Musterstraße", null, null)?.maneuver)
        assertEquals("1,2 km", mapsStep("In 1,2 Kilometern links abbiegen", null, null)?.distance)
        assertEquals("150 m", mapsStep("Turn left in 150 metres", null, null)?.distance)
        assertEquals("3 mi", mapsStep("Turn left in 3 miles", null, null)?.distance)
        assertEquals("300 ft", mapsStep("Turn right", null, null, "300 feet")?.distance)
        for (start in listOf("Richtung Nordosten auf Musterstraße", "Head west on Main Street", "Linksstraße")) {
            assertEquals(HudNavigation(start), mapsStep(start, null, null))
        }
    }

    @Test
    fun routeTotalsSpeedAndFollowUpDistancesAreNotDistancesToTheCurrentTurn() {
        for (summary in listOf("Ziel in 2 km", "3,5 km bis zum Ziel", "Destination in 5 mi", "8 miles remaining",
                "30 km/h", "30 km / h", "30 kilometres per hour")) {
            assertEquals("", mapsStep("Rechts abbiegen", summary, null)?.distance)
            assertEquals("", mapsStep(summary, "Rechts abbiegen", null)?.distance)
        }
        assertEquals("150 m", mapsStep("In 150 m rechts abbiegen", "Ziel in 2 km", null)?.distance)
        assertEquals("", mapsStep("Turn right, then turn left in 300 feet", null, null)?.distance)
    }

    @Test
    fun primaryInstructionPreservesTheCurrentStreetAndTheFullAccessibleText() {
        val full = "Rechts auf Musterstraße abbiegen; danach links halten"
        val expected = HudNavigation(full, "right", nextManeuver = "left", primaryInstruction = "Rechts auf Musterstraße abbiegen")
        assertEquals(expected, mapsStep(full, null, null))
        assertNull(mapsStep(full, null, null, "100 m")?.primaryInstruction)
        assertNull(mapsStep("Rechts auf Musterstraße abbiegen", null, null)?.primaryInstruction)
    }

    @Test
    fun genericNotificationAndUncertainArrowsDoNotManufactureNavigation() {
        assertNull(mapsStep("Google Maps", "18 min · 8,2 km · 10:34", null))
        assertEquals(HudNavigation("Linksstraße"), mapsStep("Linksstraße", null, null))
        val composite = "Links abbiegen, dann rechts halten"
        assertEquals(HudNavigation(composite, "left", nextManeuver = "right", primaryInstruction = "Links abbiegen"), mapsStep(composite, null, null))
        assertEquals("left", mapsStep("In 120 m rechts, danach in 40 m links", null, null)?.nextManeuver)
        assertEquals("120 m", mapsStep("In 120 m rechts, danach in 40 m links", null, null)?.distance)
        assertEquals("", mapsStep("Links abbiegen oder rechts halten", null, null)?.maneuver)
        assertEquals("", mapsStep("Turn left", "Right Street", null)?.nextManeuver)
        assertEquals("", mapsStep("Rechts abbiegen, danach in 50 m links", null, null)?.distance)
    }
}
