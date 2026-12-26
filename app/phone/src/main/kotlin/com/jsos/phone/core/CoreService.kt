package com.jsos.phone.core

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.jsos.phone.JsosApplication
import com.jsos.phone.MainActivity
import com.jsos.phone.data.hasPreciseLocation
import com.jsos.phone.data.hasApproximateLocation
import com.jsos.phone.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps Core alive while the phone is locked or JSOS is in the background. The gateway socket,
 * the glasses and watch links and a Live Talk started from the temple key all live in this
 * process, and without a foreground service Android reclaims it. Ported from JSOS 2.x
 * process. Keep a partial wake lock only while JSOS is doing active work.
 *
 * The microphone type is added only while the permission is granted and JSOS is in front:
 * Android refuses it from the background, and a service that got it in front keeps the
 * microphone usable with the screen off.
 */
class CoreService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var status: Job? = null
    private var network: android.net.ConnectivityManager.NetworkCallback? = null
    private var bluetooth: android.content.BroadcastReceiver? = null

    private fun listenForRecovery(core: CoreContainer) {
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            private var previous: android.net.Network? = null
            override fun onAvailable(current: android.net.Network) {
                if (previous != null && previous != current) scope.launch {
                    if (!core.talk.isActive) core.client.onNetworkAvailable()
                }
                previous = current
            }

        }
        runCatching { getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(callback) }
            .onSuccess { network = callback }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED &&
                    intent.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1) == android.bluetooth.BluetoothAdapter.STATE_ON
                ) core.glasses.bluetoothReady()
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                this, receiver, android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }.onSuccess { bluetooth = receiver }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var line = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.core_service_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // Building Core here also brings it back when Android restarts the service on its own.
        val core = (application as JsosApplication).core
        line = CoreServiceState.statusLine(core.client.connectionState.value, core.hudLink.value, core.talk.state.value)
        val startedAtBoot = intent?.action == Intent.ACTION_BOOT_COMPLETED
        val ready = if (startedAtBoot) enterForeground(microphone = false)
        else goForeground(location = hasPreciseLocation() || (core.hud.weatherEnabled.value && hasApproximateLocation(this)))
        if (!ready) {
            stopSelf()
            return START_NOT_STICKY
        }
        getSharedPreferences("core_service", MODE_PRIVATE).edit { putBoolean("previously_started", true) }
        if (status == null) {
            scope.launch {
                core.needsCpu.collect { active ->
                    if (active) holdWakeLock() else {
                        wakeLock?.takeIf { it.isHeld }?.release()
                        wakeLock = null
                    }
                }
            }
            listenForRecovery(core)
            status =
                scope.launch {
                    combine(core.client.connectionState, core.hudLink, core.talk.state, CoreServiceState::statusLine)
                        .distinctUntilChanged()
                        .collect(::show)
                }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        bluetooth?.let { runCatching { unregisterReceiver(it) } }
        network?.let { runCatching { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        if (status != null) (application as JsosApplication).core.measurements.select(null)
        locationReady = false
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        Log.i(TAG, "core service stopped")
        super.onDestroy()
    }

    /**
     * With the microphone when it is granted, otherwise (or when Android refuses it, as it does
     * for a restart in the background) with the device links alone; opening JSOS adds it again.
     * False when Android does not let the service into the foreground at all right now.
     */
    private fun goForeground(location: Boolean): Boolean {
        val microphone =
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        if (location && enterForeground(microphone, location = true)) return true
        if (microphone && enterForeground(microphone = true)) return true
        return enterForeground(microphone = false)
    }

    private fun enterForeground(microphone: Boolean, location: Boolean = false): Boolean =
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), types(microphone, location))
            locationReady = location
            Log.i(TAG, "core service foreground, microphone=$microphone")
            true
        } catch (refused: SecurityException) {
            // Android 14+: a while-in-use type (the microphone) from the background.
            Log.i(TAG, "core service foreground refused, microphone=$microphone: ${refused.javaClass.simpleName}")
            false
        } catch (refused: IllegalStateException) {
            // Android 12+: any foreground start from the background (ForegroundServiceStartNotAllowedException).
            Log.i(TAG, "core service foreground refused, microphone=$microphone: ${refused.javaClass.simpleName}")
            false
        }

    private fun types(microphone: Boolean, location: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (location) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        if (microphone && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return types
    }

    private fun show(text: String) {
        line = text
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun notification(): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_core)
            .setContentTitle(getString(R.string.core_service_title))
            .setContentText(line)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    // The last active task and onDestroy both release the lock.
    @SuppressLint("WakelockTimeout")
    private fun holdWakeLock() {
        if (wakeLock != null) return
        wakeLock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                .apply {
                    setReferenceCounted(false)
                    acquire()
                }
    }

    companion object {
        private const val TAG = "JsosCore"
        @Volatile internal var locationReady = false
            private set
        private const val CHANNEL_ID = "core"
        private const val NOTIFICATION_ID = 1
        private const val WAKE_LOCK_TAG = "JSOS::Core"

        /** Starts the service, or refreshes its foreground types when it already runs. Call it only from the front. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CoreService::class.java))
        }
    }
}

/** Resume only an installation whose user has already brought Core up explicitly. */
class CoreBootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!context.getSharedPreferences("core_service", Context.MODE_PRIVATE).getBoolean("previously_started", false)) return
        runCatching {
            ContextCompat.startForegroundService(
                context, Intent(context, CoreService::class.java).setAction(Intent.ACTION_BOOT_COMPLETED),
            )
        }.onFailure { Log.w("JsosCore", "Automatic start unavailable") }
    }
}
