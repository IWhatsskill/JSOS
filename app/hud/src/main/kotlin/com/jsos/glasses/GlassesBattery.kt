package com.jsos.glasses

import android.os.BatteryManager
import com.jsos.design.hud.render.HudBatteryMark

internal data class GlassesBattery(val percent: Int? = null, val mark: HudBatteryMark = HudBatteryMark.NONE)

/** Status, not a cable or an estimate reaching 100%, tells us whether power is flowing. */
internal fun glassesBattery(
    level: Int, scale: Int, status: Int, plugged: Int?, property: (Int) -> Int?,
): GlassesBattery {
    val percent = if (scale > 0 && level in 0..scale) (100L * level / scale).toInt()
        else property(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
    val actualStatus = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_DISCHARGING,
        BatteryManager.BATTERY_STATUS_NOT_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> status
        else -> property(BatteryManager.BATTERY_PROPERTY_STATUS)
    }
    val mark = when {
        actualStatus == BatteryManager.BATTERY_STATUS_CHARGING && plugged != 0 -> HudBatteryMark.CHARGING
        actualStatus == BatteryManager.BATTERY_STATUS_FULL && plugged != null && plugged > 0 -> HudBatteryMark.FULL_PLUGGED
        else -> HudBatteryMark.NONE
    }
    return GlassesBattery(percent, mark)
}
