package com.jsos.glasses.ring

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.jsos.transport.rokid.hud.R08Packets
import java.io.File
import java.util.ArrayDeque
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Finds the R08 ring, bonds it and keeps it in "media keys" mode over its custom GATT service - a
 * Kotlin port of JSOS 2.x `R08BleController`, same UUIDs, packets and timings (device-proven
 * there): 25 s scan, 18 s GATT timeout, keep-alive every 18 s, reconnects after 3 / 5 / 8 / 12 s.
 * The ring then shows up as a Bluetooth remote whose media keys reach the glasses' input.
 * Every call checks the Bluetooth permissions first; logs name the ring by its advertised name only.
 */
@SuppressLint("MissingPermission")
internal class R08BleController(
    context: Context,
    private val log: (String) -> Unit,
    /** The ring came (true) or went (false); for the status Core shows in RING TOOLS. */
    private val onConnected: (Boolean) -> Unit = {},
) {
    private val context = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private class RingWrite(
        val bytes: ByteArray?, // null subscribes to the measurement characteristic
        val valid: () -> Boolean = { true },
        val dispatched: () -> Unit = {},
        val completed: (Boolean) -> Unit = {},
    )
    private val writes = ArrayDeque<RingWrite>()
    private var inFlight: RingWrite? = null
    private var notifying = false
    private var waitingForServices: RingWrite? = null
    private var bondedOnly = false
    private var mediaKeysReady = false
    private var pendingForget: PendingForget? = null
    // The HUD and bridge run in separate processes, so both read the same marker from disk.
    private val pairingPause = pairingPauseFile(this.context)

    private class PendingForget(val device: BluetoothDevice, val report: (Boolean) -> Unit)
    private val forgetDeadline = Runnable {
        pendingForget?.let { finishForget(it.device.bondState == BluetoothDevice.BOND_NONE) }
    }

    private fun pairingPaused(): Boolean = pairingPause.exists()
    private val meter = R08Meter(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), ::subscribe, ::sensorWrite, trace = log)
    private val writeDeadline = Runnable {
        if (inFlight != null) failConnection("gatt_write_timeout")
    }


    private var adapter: BluetoothAdapter? = null
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var target: BluetoothDevice? = null
    private var started = false
    private var scanning = false
    private var receiverRegistered = false
    private var reconnectScheduled = false
    private var reconnectAttempt = 0
    private var scanMisses = 0
    private val bondDeadline = Runnable {
        if (started && !pairingPaused() && gatt == null && !scanning) scheduleReconnect("bond_timeout")
    }


    private val reconnect =
        Runnable {
            reconnectScheduled = false
            if (!started) return@Runnable
            reconnectAttempt++
            attemptConnection("retry-$reconnectAttempt")
        }

    private val scanTimeout =
        Runnable {
            if (scanning) {
                stopScan()
                log("ring scan timeout")
                scheduleReconnect("scan_timeout")
            }
        }

    private val gattConnectTimeout =
        Runnable {
            if (!started || gatt == null || mediaKeysReady) return@Runnable
            log("ring gatt setup timeout after $GATT_CONNECT_TIMEOUT_MS ms")
            failConnection("gatt_setup_timeout")
        }

    private val keepAlive =
        object : Runnable {
            override fun run() {
                if (!started || writeCharacteristic == null) return
                enqueue(R08Packets.sleepWake(R08Packets.APP_TYPE_MUSIC_KEYS, 1))
                handler.postDelayed(this, KEEPALIVE_MS)
            }
        }

    private val bluetoothReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    log("ring adapter state=$state")
                    if (state == BluetoothAdapter.STATE_ON && started) {
                        cancelReconnect()
                        reconnectAttempt = 0
                        attemptConnection("adapter_on")
                    }
                    return
                }
                if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                val device =
                    IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java,
                    )
                if (device == null) return
                val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                if (pendingForget?.device == device) {
                    if (state == BluetoothDevice.BOND_NONE) finishForget(true)
                    if (state == BluetoothDevice.BOND_BONDED && !removeBond(device)) finishForget(false)
                    return
                }
                if (!started || pairingPaused() || !isRing(device) || target != device) return
                log("ring bond state=$state")
                if (state == BluetoothDevice.BOND_BONDED) {
                    handler.removeCallbacks(bondDeadline)
                    connect(device)
                } else if (state == BluetoothDevice.BOND_NONE) {
                    handler.removeCallbacks(bondDeadline)
                    scheduleReconnect("bond_failed")
                }
            }
        }

    private val scanCallback =
        object : ScanCallback() {
            override fun onScanResult(
                callbackType: Int,
                result: ScanResult,
            ) {
                val device = result.device
                if (!started || !scanning || pairingPaused() || !isRing(device)) return
                log("ring found ${safeName(device)}")
                scanMisses = 0
                cancelReconnect()
                stopScan()
                target = device
                bondOrConnect(device)
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                log("ring scan failed code=$errorCode")
                scheduleReconnect("scan_failed_$errorCode")
            }
        }

    private val gattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                bluetoothGatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                log("ring gatt state=$newState status=$status")
                if (!started) {
                    bluetoothGatt.close()
                    return
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    if (bluetoothGatt !== gatt) {
                        log("ring ignoring stale connected callback")
                        bluetoothGatt.disconnect()
                        bluetoothGatt.close()
                        return
                    }
                    gatt = bluetoothGatt
                    writeCharacteristic = null
                    writes.clear()
                    inFlight = null
                    notifying = false
                    if (!bluetoothGatt.discoverServices()) {
                        log("ring service discovery did not start")
                        failConnection("service_discovery_not_started")
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (bluetoothGatt != gatt) {
                        log("ring ignoring stale disconnected callback")
                        bluetoothGatt.close()
                        return
                    }
                    failConnection("gatt_disconnected")
                }
            }

            override fun onServicesDiscovered(
                bluetoothGatt: BluetoothGatt,
                status: Int,
            ) {
                if (!started || gatt != bluetoothGatt) {
                    log("ring ignoring stale service discovery")
                    return
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("ring service discovery failed status=$status")
                    failConnection("service_discovery_failed")
                    return
                }
                val characteristic =
                    bluetoothGatt
                        .getService(
                            R08Packets.SERVICE,
                        )?.getCharacteristic(R08Packets.WRITE_CHARACTERISTIC)
                if (characteristic == null) {
                    log("ring custom service or write characteristic missing")
                    failConnection("write_characteristic_missing")
                    return
                }
                writeCharacteristic = characteristic
                log("ring gatt services ready")
                configureMediaKeys("initial")
                waitingForServices?.takeIf { it.valid() }?.let(::queue)
                waitingForServices = null
                handler.postDelayed({ if (gatt === bluetoothGatt) configureMediaKeys("retry-1") }, SETUP_RETRY_1_MS)
                handler.postDelayed({ if (gatt === bluetoothGatt) configureMediaKeys("retry-2") }, SETUP_RETRY_2_MS)
                handler.removeCallbacks(keepAlive)
                handler.postDelayed(keepAlive, KEEPALIVE_MS)
            }

            override fun onCharacteristicWrite(
                bluetoothGatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (started && gatt === bluetoothGatt && characteristic.uuid == R08Packets.WRITE_CHARACTERISTIC &&
                    inFlight?.bytes != null) finishWrite(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onDescriptorWrite(bluetoothGatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                val current = inFlight ?: return
                if (!started || gatt !== bluetoothGatt || current.bytes != null || descriptor.uuid != CCCD ||
                    descriptor.characteristic.uuid != CONTROL_NOTIFY) return
                notifying = status == BluetoothGatt.GATT_SUCCESS
                finishWrite(notifying)
            }

            @Deprecated("Compatibility callback on Android 12 and earlier")
            override fun onCharacteristicChanged(bluetoothGatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                characteristic.value?.let { onCharacteristicChanged(bluetoothGatt, characteristic, it) }
            }

            override fun onCharacteristicChanged(
                bluetoothGatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (started && notifying && gatt === bluetoothGatt && characteristic.uuid == CONTROL_NOTIFY) meter.received(value)
            }
        }

    fun start() {
        if (started) return
        started = true
        registerReceiver()
        attemptConnection("start")
    }

    fun stop() {
        started = false
        finishForget(false)
        handler.removeCallbacksAndMessages(null)
        reconnectScheduled = false
        reconnectAttempt = 0
        stopScan()
        closeGatt()
        unregisterReceiver()
    }

    fun restart() {
        if (pendingForget != null) return
        if (pairingPaused() && !pairingPause.delete()) {
            log("ring could not resume pairing")
            return
        }
        bondedOnly = false // an explicit Ring Tools connection may use the normal pairing flow
        cancelReconnect()
        scanMisses = 0
        handler.removeCallbacks(bondDeadline)
        reconnectAttempt = 0
        stopScan()
        closeGatt()
        onConnected(false)
        if (!started) {
            start()
            return
        }
        attemptConnection("manual_restart")
    }

    fun hasBondedRing(): Boolean {
        ensureAdapter()
        return adapter != null && findBondedRing() != null
    }

    /** Pause pairing before disconnecting. Report only when Android confirms the bond is gone. */
    fun forgetBondedRing(report: (Boolean) -> Unit) {
        if (pendingForget != null || !hasConnectPermission() ||
            !runCatching { pairingPause.createNewFile() || pairingPaused() }.getOrDefault(false)
        ) {
            report(false)
            return
        }
        ensureAdapter()
        cancelReconnect()
        stopScan()
        closeGatt()
        onConnected(false)
        val ring = target?.takeIf { it.bondState != BluetoothDevice.BOND_NONE } ?: findBondedRing()
        target = null
        if (adapter?.isEnabled != true || ring == null) {
            report(adapter?.isEnabled == true)
            return
        }
        pendingForget = PendingForget(ring, report)
        registerReceiver()
        handler.postDelayed(forgetDeadline, FORGET_TIMEOUT_MS)
        if (!removeBond(ring)) finishForget(ring.bondState == BluetoothDevice.BOND_NONE)
    }

    /** Android has no public API to remove or cancel bonding. */
    @SuppressLint("DiscouragedPrivateApi", "SoonBlockedPrivateApi")
    private fun removeBond(device: BluetoothDevice): Boolean {
        val method = if (device.bondState == BluetoothDevice.BOND_BONDING) "cancelBondProcess" else "removeBond"
        return runCatching { BluetoothDevice::class.java.getMethod(method).invoke(device) == true }
            .onFailure { log("ring forget failed (${it.javaClass.simpleName})") }
            .getOrDefault(false)
    }

    private fun finishForget(success: Boolean) {
        val pending = pendingForget ?: return
        pendingForget = null
        handler.removeCallbacks(forgetDeadline)
        if (!started) unregisterReceiver()
        pending.report(success)
    }

    private fun ensureAdapter() {
        if (adapter != null) return
        adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        val filter =
            IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
        ContextCompat.registerReceiver(context, bluetoothReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
    }

    private fun unregisterReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(bluetoothReceiver) }
        receiverRegistered = false
    }

    private fun attemptConnection(reason: String) {
        if (!started || pairingPaused()) return
        ensureAdapter()
        val adapter = adapter
        when {
            adapter == null -> {
                log("ring adapter missing ($reason)")
                scheduleReconnect("adapter_missing")
            }
            !hasConnectPermission() -> {
                log("ring missing BLUETOOTH_CONNECT ($reason)")
                scheduleReconnect("connect_permission_missing")
            }
            !adapter.isEnabled -> {
                log("ring adapter off ($reason)")
                scheduleReconnect("adapter_disabled")
            }
            bondedOnly -> {
                // A measurement may reopen only the same bond. Never discover or pair on its behalf.
                val ring = target?.takeIf { it.bondState == BluetoothDevice.BOND_BONDED }
                if (ring != null) connect(ring) else onConnected(false)
            }
            target != null -> bondOrConnect(target!!)
            else -> {
                val bonded = findBondedRing()
                if (bonded != null) {
                    target = bonded
                    connect(bonded)
                } else {
                    startScan()
                }
            }
        }
    }

    private fun findBondedRing(): BluetoothDevice? {
        val adapter = adapter ?: return null
        if (!hasConnectPermission()) return null
        return adapter.bondedDevices?.firstOrNull { isRing(it) }?.also { log("ring using bonded ${safeName(it)}") }
    }

    private fun startScan() {
        if (!started || scanning) return
        val adapter = adapter
        if (adapter == null) {
            scheduleReconnect("adapter_missing")
            return
        }
        if (!hasScanPermission()) {
            log("ring missing BLUETOOTH_SCAN")
            scheduleReconnect("scan_permission_missing")
            return
        }
        val leScanner = adapter.bluetoothLeScanner
        if (leScanner == null) {
            log("ring scanner missing")
            scheduleReconnect("scanner_missing")
            return
        }
        scanner = leScanner
        scanning = true
        try {
            val mode = if (scanMisses >= 2) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY
            leScanner.startScan(null, ScanSettings.Builder().setScanMode(mode).build(), scanCallback)
        } catch (_: RuntimeException) {
            scanning = false
            scheduleReconnect("scan_failed")
            return
        }
        handler.removeCallbacks(scanTimeout)
        handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)
        log("ring scanning")
    }

    private fun stopScan() {
        val leScanner = scanner
        if (scanning && leScanner != null && hasScanPermission()) leScanner.stopScan(scanCallback)
        scanning = false
        handler.removeCallbacks(scanTimeout)
    }

    private fun bondOrConnect(device: BluetoothDevice) {
        if (!hasConnectPermission()) {
            scheduleReconnect("connect_permission_missing")
            return
        }
        handler.removeCallbacks(bondDeadline)
        when (device.bondState) {
            BluetoothDevice.BOND_BONDED -> connect(device)
            BluetoothDevice.BOND_BONDING -> handler.postDelayed(bondDeadline, BOND_TIMEOUT_MS)
            else -> {
                if (runCatching { device.createBond() }.getOrDefault(false)) {
                    handler.postDelayed(bondDeadline, BOND_TIMEOUT_MS)
                } else scheduleReconnect("bond_rejected")
            }
        }
    }

    private fun connect(device: BluetoothDevice) {
        if (!started || pairingPaused()) return
        if (!hasConnectPermission()) {
            scheduleReconnect("connect_permission_missing")
            return
        }
        cancelReconnect()
        closeGatt()
        target = device
        log("ring connecting ${safeName(device)}")
        // The handler overload keeps every GATT callback on the main thread, as in 2.x.
        @Suppress("DEPRECATION")
        val opened =
            device.connectGatt(
                context,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK,
                handler,
            )
        gatt = opened
        if (opened == null) {
            log("ring connectGatt returned null")
            scheduleReconnect("connect_gatt_null")
        } else {
            handler.removeCallbacks(gattConnectTimeout)
            handler.postDelayed(gattConnectTimeout, GATT_CONNECT_TIMEOUT_MS)
        }
    }

    private fun closeGatt() {
        mediaKeysReady = false
        handler.removeCallbacks(writeDeadline)
        writes.clear()
        inFlight = null
        notifying = false
        waitingForServices = null
        meter.disconnected()
        handler.removeCallbacks(gattConnectTimeout)
        handler.removeCallbacks(keepAlive)
        writeCharacteristic = null
        gatt?.let {
            if (hasConnectPermission()) {
                it.disconnect()
                it.close()
            }
        }
        gatt = null
    }

    private fun scheduleReconnect(reason: String) {
        if (!started || reconnectScheduled || pairingPaused()) return
        val delayMs = if (reason.startsWith("scan_") || reason.startsWith("bond_")) {
            scanMisses = (scanMisses + 1).coerceAtMost(5)
            longArrayOf(5_000L, 15_000L, 30_000L, 60_000L, 120_000L)[scanMisses - 1]
        } else RECONNECT_DELAYS_MS[reconnectAttempt.coerceAtMost(RECONNECT_DELAYS_MS.lastIndex)]
        reconnectScheduled = true
        handler.postDelayed(reconnect, delayMs)
        log("ring reconnect in $delayMs ms ($reason)")
    }

    private fun cancelReconnect() {
        handler.removeCallbacks(reconnect)
        reconnectScheduled = false
    }

    private fun resetReconnectBackoff() {
        scanMisses = 0
        handler.removeCallbacks(bondDeadline)
        cancelReconnect()
        reconnectAttempt = 0
    }

    private fun failConnection(reason: String) {
        closeGatt()
        onConnected(false)
        scheduleReconnect(reason)
    }

    private fun configureMediaKeys(reason: String) {
        val owner = gatt ?: return
        if (mediaKeysReady) return
        log("ring configure media keys ($reason)")
        var completed = 0
        var succeeded = true
        fun configure(packet: ByteArray) {
            if (gatt !== owner) return
            queue(RingWrite(packet, completed = { success ->
                succeeded = succeeded && success
                completed++
                if (completed == 3 && succeeded && gatt === owner && !mediaKeysReady) {
                    mediaKeysReady = true
                    handler.removeCallbacks(gattConnectTimeout)
                    resetReconnectBackoff()
                    log("ring media keys ready")
                    onConnected(true)
                }
            }))
        }
        configure(R08Packets.touchConfig(R08Packets.APP_TYPE_MUSIC_KEYS, SLEEP_MINUTES))
        handler.postDelayed({ configure(R08Packets.gestureConfig(0, 0)) }, GESTURE_CONFIG_DELAY_MS)
        handler.postDelayed({ configure(R08Packets.sleepWake(R08Packets.APP_TYPE_MUSIC_KEYS, 1)) }, WAKE_DELAY_MS)
    }

    fun measure(id: String, metric: RingMetric, allowBondedStartup: Boolean = false, report: (RingReading) -> Unit) {
        if (!hasConnectPermission()) {
            report(RingReading("denied"))
            return
        }
        if (pairingPaused()) {
            report(RingReading("unavailable"))
            return
        }
        ensureAdapter()
        val hasLink = useBondedMeasurementConnection(gatt != null, allowBondedStartup, ::findBondedRing) { ring ->
            if (adapter?.isEnabled != true || ring.bondState != BluetoothDevice.BOND_BONDED) return@useBondedMeasurementConnection false
            if (!started) {
                started = true
                bondedOnly = true
                registerReceiver()
            }
            target = ring
            connect(ring)
            gatt != null
        }
        if (hasLink) meter.start(id, metric, report) else report(RingReading("unavailable"))
    }

    fun stopMeasurement(id: String) = meter.stop(id)

    private fun subscribe(valid: () -> Boolean, done: (Boolean) -> Unit) {
        val subscription = RingWrite(null, valid, completed = done)
        when {
            notifying -> done(true)
            writeCharacteristic != null -> queue(subscription)
            started && gatt != null -> waitingForServices = subscription
            else -> done(false)
        }
    }

    private fun sensorWrite(frame: ByteArray, valid: () -> Boolean, dispatched: () -> Unit, failed: () -> Unit) {
        queue(RingWrite(frame, valid, dispatched) { success -> if (!success) failed() })
    }

    private fun enqueue(packet: ByteArray) = queue(RingWrite(packet))

    private fun queue(op: RingWrite) {
        if (writeCharacteristic == null || gatt == null) {
            op.completed(false)
            return
        }
        writes.add(op)
        drainWrites()
    }

    private fun drainWrites() {
        val characteristic = writeCharacteristic ?: return
        val openGatt = gatt ?: return
        if (inFlight != null) return
        while (writes.peek()?.valid?.invoke() == false) writes.poll()
        val op = writes.poll() ?: return
        inFlight = op
        val packet = op.bytes
        val submitted = try {
            when {
                !hasConnectPermission() -> false
                packet == null -> enableHealthNotifications(openGatt)
                else -> writeBytes(openGatt, characteristic, packet)
            }
        } catch (_: SecurityException) { false }
        if (submitted) {
            handler.postDelayed(writeDeadline, 4_000)
            op.dispatched()
        } else {
            // An optional missing sensor characteristic must not interrupt gesture configuration.
            finishWrite(false)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeBytes(connection: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            connection.writeCharacteristic(characteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            characteristic.value = bytes
            connection.writeCharacteristic(characteristic)
        }
    }

    private fun enableHealthNotifications(connection: BluetoothGatt): Boolean {
        val notify = connection.getService(R08Packets.SERVICE)?.getCharacteristic(CONTROL_NOTIFY) ?: return false
        val descriptor = notify.getDescriptor(CCCD) ?: return false
        if (!connection.setCharacteristicNotification(notify, true)) return false
        val enabled = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            connection.writeDescriptor(descriptor, enabled) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = enabled
            @Suppress("DEPRECATION")
            connection.writeDescriptor(descriptor)
        }
    }

    private fun finishWrite(success: Boolean) {
        val completed = inFlight ?: return
        handler.removeCallbacks(writeDeadline)
        // Keep the slot occupied while callbacks enqueue follow-up operations.
        completed.completed(success)
        inFlight = null
        handler.postDelayed(::drainWrites, if (success) WRITE_GAP_MS else WRITE_RETRY_MS)
    }

    private fun isRing(device: BluetoothDevice?): Boolean =
        device != null && hasConnectPermission() && R08Packets.isRing(device.name)

    private fun safeName(device: BluetoothDevice?): String =
        if (device == null || !hasConnectPermission()) "?" else device.name ?: "?"

    private fun hasScanPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            granted(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || granted(Manifest.permission.BLUETOOTH_CONNECT)

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        fun pairingPaused(context: Context): Boolean = pairingPauseFile(context).exists()

        private fun pairingPauseFile(context: Context) = File(context.filesDir, "r08-pairing-paused")

        private val CONTROL_NOTIFY: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val BOND_TIMEOUT_MS = 30_000L
        const val SCAN_TIMEOUT_MS = 25_000L
        const val KEEPALIVE_MS = 18_000L
        const val GATT_CONNECT_TIMEOUT_MS = 18_000L
        const val FORGET_TIMEOUT_MS = 7_000L
        val RECONNECT_DELAYS_MS = longArrayOf(3_000L, 5_000L, 8_000L, 12_000L)
        const val SETUP_RETRY_1_MS = 700L
        const val SETUP_RETRY_2_MS = 1_800L
        const val GESTURE_CONFIG_DELAY_MS = 260L
        const val WAKE_DELAY_MS = 540L
        const val WRITE_GAP_MS = 90L
        const val WRITE_RETRY_MS = 160L
        const val SLEEP_MINUTES = 5
    }
}
