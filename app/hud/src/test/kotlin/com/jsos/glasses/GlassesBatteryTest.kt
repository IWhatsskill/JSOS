package com.jsos.glasses

import android.os.BatteryManager
import com.jsos.design.hud.render.HudBatteryMark
import org.junit.Assert.*
import org.junit.Test

class GlassesBatteryTest {
    @Test fun batteryStatusWinsOverCableAndRoundedPercentage() {
        val charging = BatteryManager.BATTERY_STATUS_CHARGING
        val usb = BatteryManager.BATTERY_PLUGGED_USB
        val unused = { _: Int -> error("Complete broadcast should not require a second reading") }
        assertEquals(GlassesBattery(99, HudBatteryMark.CHARGING), glassesBattery(198, 200, charging, usb, unused))
        assertEquals(GlassesBattery(100, HudBatteryMark.CHARGING), glassesBattery(100, 100, charging, null, unused))
        assertEquals(GlassesBattery(99, HudBatteryMark.NONE), glassesBattery(99, 100, charging, 0, unused))
        assertEquals(HudBatteryMark.FULL_PLUGGED, glassesBattery(100, 100, BatteryManager.BATTERY_STATUS_FULL, usb, unused).mark)
        for (source in listOf(0, -1, null)) {
            assertEquals(HudBatteryMark.NONE, glassesBattery(100, 100, BatteryManager.BATTERY_STATUS_FULL, source, unused).mark)
        }
        for (state in listOf(BatteryManager.BATTERY_STATUS_NOT_CHARGING, BatteryManager.BATTERY_STATUS_DISCHARGING)) {
            assertEquals(HudBatteryMark.NONE, glassesBattery(100, 100, state, usb, unused).mark)
        }
    }

    @Test fun missingStickyDataUsesIndependentStatusAndCapacityFallbacks() {
        val unknown = BatteryManager.BATTERY_STATUS_UNKNOWN
        val both = glassesBattery(-1, -1, unknown, null) { property ->
            if (property == BatteryManager.BATTERY_PROPERTY_CAPACITY) 84 else BatteryManager.BATTERY_STATUS_CHARGING
        }
        assertEquals(GlassesBattery(84, HudBatteryMark.CHARGING), both)
        assertEquals(GlassesBattery(null, HudBatteryMark.CHARGING), glassesBattery(-1, 0, BatteryManager.BATTERY_STATUS_CHARGING, null) { Int.MIN_VALUE })
        assertEquals(GlassesBattery(), glassesBattery(-1, -1, unknown, BatteryManager.BATTERY_PLUGGED_USB) { null })
    }
}
