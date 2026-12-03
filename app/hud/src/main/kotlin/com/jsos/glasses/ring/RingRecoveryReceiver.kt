package com.jsos.glasses.ring

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Tries [RingAccessibilityRecovery] after boot, unlock, an update of JSOS and Bluetooth coming on
 * (JSOS 2.x `R08AccessibilityRecoveryReceiver`); the HUD's own start is the fallback on firmware
 * that holds such broadcasts back.
 */
class RingRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action ?: return
        if (action !in ACTIONS) return
        if (action == BluetoothAdapter.ACTION_STATE_CHANGED &&
            intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) != BluetoothAdapter.STATE_ON
        ) {
            return
        }
        Log.i("JsosRing", "recovery after $action: ${RingAccessibilityRecovery.ensureEnabled(context)}")
    }

    private companion object {
        val ACTIONS =
            setOf(
                Intent.ACTION_LOCKED_BOOT_COMPLETED,
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_USER_UNLOCKED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                BluetoothAdapter.ACTION_STATE_CHANGED,
            )
    }
}
