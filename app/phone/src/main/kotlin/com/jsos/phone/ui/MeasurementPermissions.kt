package com.jsos.phone.ui

import com.jsos.design.localization.uiString
import com.jsos.phone.R
import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.JsosCard
import com.jsos.design.phone.components.PillButton
import com.jsos.phone.core.CoreService
import com.jsos.phone.data.READ_HEALTH_BACKGROUND
import com.jsos.phone.data.READ_PRESSURE
import com.jsos.phone.data.backgroundReadSupported
import com.jsos.phone.data.granted
import com.jsos.phone.data.hasPreciseLocation
import com.jsos.phone.data.healthAvailable

@Composable
internal fun MeasurementPermissions() {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    var requested by remember { androidx.compose.runtime.mutableStateOf(emptySet<String>()) }
    fun refresh() {
        revision++
        (context.applicationContext as? com.jsos.phone.JsosApplication)?.core?.measurements?.refreshLocalAccess()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    val gps = remember(revision) { context.hasPreciseLocation() }
    val health = remember(revision) { healthAvailable(context) }
    val bp = remember(revision) { context.granted(READ_PRESSURE) }
    val bg = remember(revision) { context.granted(READ_HEALTH_BACKGROUND) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.hasPreciseLocation()) CoreService.start(context)
        refresh()
    }
    fun request(permission: String) {
        if (permission in requested) {
            openMeasurementSettings(context, permission)
            return
        }
        requested = requested + permission
        val permissions = if (permission == Manifest.permission.ACCESS_FINE_LOCATION)
            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, permission) else arrayOf(permission)
        ask.launch(permissions)
    }
    JsosCard {
        val c = JsosPhoneTheme.colors
        val t = JsosPhoneTheme.typography
        Text(uiString(R.string.jsos_core_shell_measurements), style = t.button, color = c.text)
        Text(if (gps) uiString(R.string.jsos_core_shell_speed_access) else uiString(R.string.jsos_core_shell_speed_location_needed),
            style = t.bodySmall, color = c.mutedStrong)
        if (!gps) PillButton(uiString(R.string.jsos_core_shell_allow_precise_location)) { request(Manifest.permission.ACCESS_FINE_LOCATION) }
        Text(when {
            !health -> if (android.os.Build.VERSION.SDK_INT < 34) uiString(R.string.jsos_core_shell_blood_pressure_min_android)
                else uiString(R.string.jsos_core_shell_health_connect_unavailable)
            bp -> uiString(R.string.jsos_core_shell_blood_pressure_granted)
            else -> uiString(R.string.jsos_core_shell_blood_pressure_detail)
        }, style = t.bodySmall, color = c.mutedStrong)
        if (health && !bp) PillButton(uiString(R.string.jsos_core_shell_allow_bp)) { request(READ_PRESSURE) }
        if (health && bp && !bg && backgroundReadSupported(context)) {
            Text(uiString(R.string.jsos_core_shell_locked_phone_access), style = t.bodySmall, color = c.mutedStrong)
            PillButton(uiString(R.string.jsos_core_shell_allow_health_background)) { request(READ_HEALTH_BACKGROUND) }
        }
        if (bp && health) PillButton(uiString(R.string.jsos_core_shell_manage_health_connect)) { openMeasurementSettings(context, READ_PRESSURE) }
    }
}

private fun openMeasurementSettings(context: Context, permission: String) {
    val app = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + context.packageName).toUri())
    if (permission == Manifest.permission.ACCESS_FINE_LOCATION || !healthAvailable(context)) {
        context.startActivity(app)
        return
    }
    val health = Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS")
        .putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
    try { context.startActivity(health) } catch (_: android.content.ActivityNotFoundException) { context.startActivity(app) }
}
