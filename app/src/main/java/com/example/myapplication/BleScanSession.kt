package com.example.myapplication

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val SCAN_DURATION_MINUTES = 5
private const val SCAN_DURATION_MILLIS = SCAN_DURATION_MINUTES * 60_000L

internal class HillBleApplication : Application() {
    @set:VisibleForTesting
    lateinit var scan: BleScanSession

    override fun onCreate() {
        super.onCreate()
        scan = BleScanSession(this)
    }
}

// The foreground service and any recreated activity share one session in the app process.
@SuppressLint("MissingPermission")
internal class BleScanSession(
    private val app: Application,
    private val radio: BleScanRadio = AndroidBleScanRadio(app),
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime
) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val deviceInfoDispatcher = Dispatchers.IO.limitedParallelism(2)
    private val devices = mutableMapOf<String, BluetoothDevice>()
    private var connectedAddresses: Set<String>? = null
    private var service: BleScanService? = null
    private var callback: ScanCallback? = null
    private var deadline = 0L

    val results = ScanResults()
    var scanning by mutableStateOf(false)
        private set
    var error by mutableStateOf<BleError?>(null)
        private set

    private val publish = object : Runnable {
        override fun run() {
            finishIfExpired()
            if (callback == null) return
            results.publish()
            main.postDelayed(this, 500)
        }
    }
    private val timeout = Runnable { finishIfExpired() }

    fun device(address: String): BluetoothDevice? = devices[address]

    fun requestStart(connected: Set<String>) {
        if (scanning) return
        error = null
        connectedAddresses = connected.toSet()
        scanning = true
        try {
            ContextCompat.startForegroundService(app, Intent(app, BleScanService::class.java))
        } catch (_: SecurityException) {
            fail(R.string.permission_denied)
        } catch (_: IllegalStateException) {
            fail(R.string.scan_unavailable)
        }
    }

    fun startFrom(owner: BleScanService) {
        if (!scanning) {
            owner.stopSelf()
            return
        }
        val connected = connectedAddresses ?: return
        connectedAddresses = null
        beginScan(owner, connected)
    }

    // Restarts an active scan in place so the foreground service is not torn down and recreated.
    fun restart(connected: Set<String>) {
        if (!scanning) {
            requestStart(connected)
            return
        }
        error = null
        val owner = service
        if (owner == null) {
            // The foreground service has not attached yet; apply the new set when it does.
            connectedAddresses = connected.toSet()
            return
        }
        val radioFailure = stopRadio()
        deadline = 0L
        main.removeCallbacks(timeout)
        main.removeCallbacks(publish)
        if (radioFailure) {
            fail(R.string.permission_denied)
            return
        }
        beginScan(owner, connected)
    }

    private fun beginScan(owner: BleScanService, connected: Set<String>) {
        service = owner
        if (radio.requirement() != Requirement.Ready) {
            fail(R.string.scan_unavailable)
            return
        }

        val listener = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (callback !== this) return
                val device = result.device
                val address = device.address
                val firstReport = devices.put(address, device) == null
                val record = result.scanRecord
                val name = record?.deviceName?.takeIf { it.isNotBlank() }
                results.record(Advertisement(
                    address = address,
                    name = name,
                    rssi = result.rssi,
                    connectable = if (Build.VERSION.SDK_INT >= 26) result.isConnectable else null,
                    serviceUuids = record?.serviceUuids.orEmpty(),
                    raw = record?.bytes,
                    legacy = Build.VERSION.SDK_INT < 26 || result.isLegacy,
                    truncated = Build.VERSION.SDK_INT >= 26 && result.dataStatus == ScanResult.DATA_TRUNCATED
                ))
                if (firstReport) updateDeviceInfo(device, address, name, this)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                if (callback !== this) return
                stop()
                error = BleError(R.string.scan_failed, errorCode)
            }
        }
        try {
            results.reset(connected)
            devices.keys.retainAll(connected)
            callback = listener
            if (!radio.start(listener)) {
                fail(R.string.scan_unavailable)
                return
            }
            deadline = elapsedRealtime() + SCAN_DURATION_MILLIS
            main.postDelayed(publish, 200)
            main.postDelayed(timeout, SCAN_DURATION_MILLIS)
        } catch (_: SecurityException) {
            fail(R.string.permission_denied)
        } catch (_: IllegalStateException) {
            fail(R.string.scan_unavailable)
        }
    }

    fun finishIfExpired() {
        if (deadline == 0L || elapsedRealtime() < deadline) return
        stop()
        if (results.rows.isEmpty()) error = BleError(R.string.no_results)
    }

    fun foregroundStartFailed(owner: BleScanService) {
        if (service === owner || connectedAddresses != null) fail(R.string.scan_unavailable)
        owner.stopSelf()
    }

    fun serviceDestroyed(owner: BleScanService) {
        if (service !== owner) return
        service = null
        stop()
    }

    fun stopIfUnavailable() {
        if (scanning && radio.requirement() != Requirement.Ready) stop()
    }

    fun stop() {
        val owner = service
        connectedAddresses = null
        service = null
        deadline = 0L
        scanning = false
        main.removeCallbacks(timeout)
        main.removeCallbacks(publish)
        results.publish(force = true)
        if (stopRadio()) error = BleError(R.string.permission_denied)
        owner?.stopSelf()
    }

    // Returns true when Bluetooth access was revoked while stopping the scanner.
    private fun stopRadio(): Boolean {
        val listener = callback
        callback = null
        if (listener == null) return false
        return try {
            radio.stop(listener)
            false
        } catch (_: SecurityException) {
            true
        } catch (_: IllegalStateException) {
            // Bluetooth was turned off during scanning.
            false
        }
    }

    private fun fail(message: Int) {
        stop()
        error = BleError(message)
    }

    private fun updateDeviceInfo(device: BluetoothDevice, address: String, name: String?, listener: ScanCallback) {
        scope.launch {
            val (cached, type) = withContext(deviceInfoDispatcher) {
                try {
                    val cachedName = if (name == null) device.name?.takeIf { it.isNotBlank() } else null
                    cachedName to device.type.takeUnless { it == BluetoothDevice.DEVICE_TYPE_UNKNOWN }
                } catch (_: SecurityException) {
                    null to null
                }
            }
            if (callback === listener) results.setDeviceInfo(address, cached, type)
        }
    }
}

internal interface BleScanRadio {
    fun requirement(): Requirement
    fun start(callback: ScanCallback): Boolean
    fun stop(callback: ScanCallback)
}

@SuppressLint("MissingPermission")
private class AndroidBleScanRadio(private val app: Application) : BleScanRadio {
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private var scanner: BluetoothLeScanner? = null

    override fun requirement(): Requirement = app.scanRequirement()

    override fun start(callback: ScanCallback): Boolean {
        val bluetoothAdapter = adapter ?: return false
        val bluetoothScanner = bluetoothAdapter.bluetoothLeScanner ?: return false
        val settings = ScanSettings.Builder().apply {
            setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            if (Build.VERSION.SDK_INT >= 26 && bluetoothAdapter.isLeExtendedAdvertisingSupported) {
                setLegacy(false)
                setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            }
        }.build()
        scanner = bluetoothScanner
        bluetoothScanner.startScan(null, settings, callback)
        return true
    }

    override fun stop(callback: ScanCallback) {
        val current = scanner
        scanner = null
        current?.stopScan(callback)
    }
}
