package com.jsos.transport.rokid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * BLE scan for Rokid glasses (they advertise the Rokid service UUID, as JSOS 2.x filters).
 * Permissions are checked in [start]; the callback only touches what that check covered, so
 * the missing-permission lint is suppressed there. Names and addresses stay out of the log.
 */
@SuppressLint("MissingPermission")
class BleGlassesScanner(
    context: Context,
    private val log: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val _devices = MutableStateFlow<List<DiscoveredGlasses>>(emptyList())
    val devices: StateFlow<List<DiscoveredGlasses>> = _devices.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    private var scanner: BluetoothLeScanner? = null
    private val stopLater = Runnable { stop() }

    private val callback =
        object : ScanCallback() {
            override fun onScanResult(
                callbackType: Int,
                result: ScanResult,
            ) {
                val device = result.device ?: return
                val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: DEFAULT_NAME
                val found = DiscoveredGlasses(name, device.address, result.rssi, device)
                _devices.value =
                    _devices.value.filterNot { it.address == found.address } + found
            }

            override fun onScanFailed(errorCode: Int) {
                log("ble scan failed ($errorCode)")
                _scanning.value = false
            }
        }

    /** What the app has to hold before [start] can work. */
    fun requiredPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasPermissions(): Boolean =
        requiredPermissions().all {
            ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
        }

    /** False when permissions are missing or Bluetooth is off; the app asks and calls again. */
    fun start(): Boolean {
        if (!hasPermissions()) return false
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            log("ble scan: bluetooth off")
            return false
        }
        val le = adapter.bluetoothLeScanner ?: return false
        stop()
        _devices.value = emptyList()
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(ROKID_SERVICE_UUID)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        return runCatching {
            le.startScan(listOf(filter), settings, callback)
            scanner = le
            _scanning.value = true
            main.postDelayed(stopLater, SCAN_WINDOW_MS)
            log("ble scan started")
            true
        }.getOrElse {
            log("ble scan not started (${it.javaClass.simpleName})")
            false
        }
    }

    fun stop() {
        main.removeCallbacks(stopLater)
        scanner?.let { le -> runCatching { le.stopScan(callback) } }
        scanner = null
        if (_scanning.value) log("ble scan stopped, ${_devices.value.size} device(s)")
        _scanning.value = false
    }

    companion object {
        val ROKID_SERVICE_UUID: UUID = UUID.fromString("00009100-0000-1000-8000-00805f9b34fb")
        const val SCAN_WINDOW_MS = 20_000L
        const val DEFAULT_NAME = "Rokid Glasses"
    }
}
