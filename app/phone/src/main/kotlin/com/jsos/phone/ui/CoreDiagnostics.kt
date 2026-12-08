package com.jsos.phone.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsos.core.openclaw.ConnectionState
import com.jsos.core.protocol.LinkState
import com.jsos.design.icons.JsosIcons
import com.jsos.design.localization.uiString
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.JsosCard
import com.jsos.design.phone.components.PillButton
import com.jsos.design.phone.components.SectionLabel
import com.jsos.design.phone.components.StatusChip
import com.jsos.design.phone.components.StatusTone
import com.jsos.phone.R
import com.jsos.phone.core.CoreRuntime
import com.jsos.transport.rokid.HudLinkState
import com.jsos.design.phone.R as PhoneR

/** Reports the active connections and Android grants without exposing raw link errors or identifiers. */
@Composable
internal fun CoreDiagnostics(
    runtime: CoreRuntime,
    onOpenGateway: (() -> Unit)? = null,
    onOpenHud: (() -> Unit)? = null,
    notificationAccess: (@Composable () -> Unit)? = null,
) {
    val gateway by runtime.client.connectionState.collectAsStateWithLifecycle()
    val hud by runtime.hudLink.collectAsStateWithLifecycle()
    val watch by runtime.watchLink.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var access by remember(context) { mutableStateOf(AndroidAccess.read(context)) }
    var settingsFailed by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = AndroidAccess.read(context)
    }

    SectionLabel(uiString(PhoneR.string.jsos_phone_connections))
    JsosCard(emphasized = false) {
        DiagnosticRow(
            uiString(PhoneR.string.jsos_phone_gateway),
            when (gateway) {
                ConnectionState.Disconnected -> DiagnosticState.Offline
                ConnectionState.Connecting, ConnectionState.Authenticating -> DiagnosticState.Connecting
                is ConnectionState.Connected -> DiagnosticState.Online
                is ConnectionState.PairingRequired -> DiagnosticState.PairingRequired
                is ConnectionState.Error -> DiagnosticState.Error
            },
            onOpenGateway,
        )
        DiagnosticRow(
            "Rokid HUD",
            when (hud) {
                HudLinkState.Off -> DiagnosticState.Offline
                is HudLinkState.Connecting -> DiagnosticState.Connecting
                is HudLinkState.Ready -> DiagnosticState.Online
                is HudLinkState.Waiting -> DiagnosticState.Retrying
                is HudLinkState.Failed -> DiagnosticState.Error
            },
            onOpenHud,
        )
        DiagnosticRow(
            "JSOS Watch",
            when (watch) {
                LinkState.Idle, is LinkState.Down -> DiagnosticState.Offline
                is LinkState.Connecting, is LinkState.Handshaking -> DiagnosticState.Connecting
                is LinkState.Ready -> DiagnosticState.Online
                is LinkState.Failed -> DiagnosticState.Error
            },
        )
    }

    SectionLabel(uiString(R.string.jsos_diagnostics_permissions))
    JsosCard(emphasized = false) {
        DiagnosticRow(uiString(R.string.jsos_diagnostics_microphone), DiagnosticState.access(access.microphone))
        DiagnosticRow(uiString(R.string.jsos_diagnostics_location), access.location)
        access.nearbyDevices?.let { granted ->
            DiagnosticRow(uiString(R.string.jsos_diagnostics_nearby_devices), DiagnosticState.access(granted))
        }
        DiagnosticRow(
            uiString(R.string.jsos_diagnostics_app_notifications),
            DiagnosticState.access(access.notifications),
        )
        PillButton(uiString(R.string.jsos_diagnostics_manage_app_access)) {
            settingsFailed = !openAppAccess(context)
        }
        if (settingsFailed) {
            Text(
                uiString(R.string.jsos_diagnostics_settings_unavailable),
                style = JsosPhoneTheme.typography.bodySmall,
                color = JsosPhoneTheme.colors.warnInk,
            )
        }
    }
    notificationAccess?.invoke()
}

@Composable
private fun DiagnosticRow(
    title: String,
    state: DiagnosticState,
    onClick: (() -> Unit)? = null,
) {
    val action = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).then(action),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = JsosPhoneTheme.typography.body,
            color = JsosPhoneTheme.colors.text,
        )
        StatusChip(label = uiString(state.label), tone = state.tone)
        if (onClick != null) {
            Icon(JsosIcons.ChevronRight, contentDescription = null, tint = JsosPhoneTheme.colors.muted)
        }
    }
}

private enum class DiagnosticState(val label: Int, val tone: StatusTone) {
    Online(PhoneR.string.jsos_phone_online, StatusTone.Ok),
    Offline(PhoneR.string.jsos_phone_offline, StatusTone.Off),
    Connecting(R.string.jsos_diagnostics_connecting, StatusTone.Busy),
    PairingRequired(R.string.jsos_diagnostics_pairing_required, StatusTone.Warn),
    Retrying(R.string.jsos_diagnostics_retrying, StatusTone.Busy),
    Error(R.string.jsos_diagnostics_connection_error, StatusTone.Error),
    Granted(R.string.jsos_diagnostics_granted, StatusTone.Ok),
    Denied(R.string.jsos_diagnostics_denied, StatusTone.Warn),
    Precise(R.string.jsos_diagnostics_precise, StatusTone.Ok),
    Approximate(R.string.jsos_diagnostics_approximate, StatusTone.Ok);

    companion object {
        fun access(granted: Boolean): DiagnosticState = if (granted) Granted else Denied
    }
}

private data class AndroidAccess(
    val microphone: Boolean,
    val location: DiagnosticState,
    val nearbyDevices: Boolean?,
    val notifications: Boolean,
) {
    companion object {
        fun read(context: Context): AndroidAccess =
            AndroidAccess(
                microphone = context.hasPermission(Manifest.permission.RECORD_AUDIO),
                location = when {
                    context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) -> DiagnosticState.Precise
                    context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION) -> DiagnosticState.Approximate
                    else -> DiagnosticState.Denied
                },
                nearbyDevices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.hasPermission(Manifest.permission.BLUETOOTH_SCAN) &&
                        context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    null
                },
                notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
            )
    }
}

private fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun openAppAccess(context: Context): Boolean =
    try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
        )
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
