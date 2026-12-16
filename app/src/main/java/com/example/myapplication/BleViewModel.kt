package com.example.myapplication

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class Requirement { Unsupported, Permissions, Bluetooth, Location, Ready }

internal val blePermissions = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
}.toTypedArray()

// Check permissions before starting each operation. They can also be revoked mid-session.
@SuppressLint("MissingPermission")
internal class BleViewModel(private val app: Application) : AndroidViewModel(app) {
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val main = Handler(Looper.getMainLooper())
    private val nameDispatcher = Dispatchers.IO.limitedParallelism(2)
    private val devices = mutableMapOf<String, BluetoothDevice>()
    val results = ScanResults()
    private val clients = mutableMapOf<String, BluetoothGatt>()
    private val links = mutableStateMapOf<String, Connection>()
    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null

    var requirement by mutableStateOf(checkRequirement())
        private set
    var scanning by mutableStateOf(false)
        private set
    var scanError by mutableStateOf<BleError?>(null)
        private set
    var selected by mutableStateOf<Advertisement?>(null)
        private set
    val connections: Map<String, Connection> get() = links

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    init {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    private fun checkRequirement(): Requirement = when {
        adapter == null || !app.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) ->
            Requirement.Unsupported
        blePermissions.any { app.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } ->
            Requirement.Permissions
        !adapter.isEnabled -> Requirement.Bluetooth
        app.getSystemService(LocationManager::class.java)?.let {
            LocationManagerCompat.isLocationEnabled(it)
        } != true ->
            Requirement.Location
        else -> Requirement.Ready
    }

    fun refresh() {
        requirement = checkRequirement()
        if (requirement != Requirement.Ready) {
            stopScan()
            if (requirement != Requirement.Location) {
                clients.keys.toList().forEach { disconnect(it, BleError(R.string.radio_lost)) }
            }
        }
    }

    private val publish = object : Runnable {
        override fun run() {
            results.publish()
            if (scanning) main.postDelayed(this, 500)
        }
    }
    private val scanTimeout = Runnable {
        stopScan()
        if (results.rows.isEmpty()) scanError = BleError(R.string.no_results)
    }

    fun startScan() {
        refresh()
        if (scanning || requirement != Requirement.Ready) return
        scanError = null
        val listener = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (callback !== this) return
                val address = result.device.address
                val firstReport = devices.put(address, result.device) == null
                val record = result.scanRecord
                val name = record?.deviceName?.takeIf { it.isNotBlank() }
                val packet = Advertisement(
                    address = address,
                    name = name,
                    rssi = result.rssi,
                    connectable = if (Build.VERSION.SDK_INT >= 26) result.isConnectable else null,
                    serviceUuids = record?.serviceUuids.orEmpty(),
                    raw = record?.bytes
                )
                results.record(packet)
                if (firstReport && name == null) {
                    // BluetoothDevice.getName() can block on a Binder call.
                    val session = this
                    viewModelScope.launch {
                        val cached = withContext(nameDispatcher) { cachedName(result.device) }
                        if (cached != null && callback === session) results.setCachedName(address, cached)
                    }
                }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                if (callback !== this) return
                stopScan()
                scanError = BleError(R.string.scan_failed, errorCode)
            }
        }
        try {
            val bleScanner = adapter?.bluetoothLeScanner
            if (bleScanner == null) {
                scanError = BleError(R.string.scan_unavailable)
                return
            }
            val settings = ScanSettings.Builder().apply {
                setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                if (Build.VERSION.SDK_INT >= 26 && adapter.isLeExtendedAdvertisingSupported) {
                    setLegacy(false)
                    setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                }
            }.build()
            results.reset(clients.keys)
            devices.keys.retainAll(clients.keys)
            links.keys.retainAll(clients.keys)
            scanner = bleScanner
            callback = listener
            scanning = true
            bleScanner.startScan(null, settings, listener)
            main.postDelayed(publish, 200)
            main.postDelayed(scanTimeout, 30_000)
        } catch (_: SecurityException) {
            stopScan()
            scanError = BleError(R.string.permission_denied)
        } catch (_: IllegalStateException) {
            stopScan()
            scanError = BleError(R.string.scan_unavailable)
        }
    }

    private fun cachedName(device: BluetoothDevice): String? = try {
        device.name?.takeIf { it.isNotBlank() }
    } catch (_: SecurityException) {
        null
    }

    fun stopScan() {
        val listener = callback ?: return
        callback = null
        scanning = false
        main.removeCallbacks(scanTimeout)
        main.removeCallbacks(publish)
        results.publish(force = true)
        try {
            scanner?.stopScan(listener)
        } catch (_: SecurityException) {
            scanError = BleError(R.string.permission_denied)
        } catch (_: IllegalStateException) {
            // Bluetooth was turned off during scanning.
        }
        scanner = null
    }

    fun openDevice(report: Advertisement) {
        val address = report.address
        if (report.connectable == false && address !in clients) return
        stopScan()
        selected = report
        if (address in clients) return
        refresh()
        if (requirement != Requirement.Ready) {
            links[address] = Connection(LinkState.Disconnected, error = BleError(R.string.radio_lost))
            return
        }
        links[address] = Connection(LinkState.Connecting)
        try {
            @Suppress("DEPRECATION") // This overload supports API 24 through 37.
            val gatt = devices[address]?.connectGatt(app, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) {
                disconnect(address, BleError(R.string.connect_failed))
                return
            }
            clients[address] = gatt
            setTimeout(gatt, R.string.connect_timeout)
        } catch (_: SecurityException) {
            disconnect(address, BleError(R.string.permission_denied))
        }
    }

    fun showScanner() {
        selected = null
    }

    private fun setTimeout(gatt: BluetoothGatt, message: Int) {
        main.removeCallbacksAndMessages(gatt)
        main.postAtTime({
            if (clients[gatt.device.address] === gatt) {
                disconnect(gatt.device.address, BleError(message))
            }
        }, gatt, android.os.SystemClock.uptimeMillis() + 15_000)
    }

    // Binder callbacks may arrive after closing a client or reconnecting to the same address.
    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                val address = gatt.device.address
                if (clients[address] !== gatt) return@post
                when {
                    status != BluetoothGatt.GATT_SUCCESS ->
                        disconnect(address, BleError(R.string.gatt_error, status))
                    newState == BluetoothProfile.STATE_DISCONNECTED ->
                        disconnect(address, BleError(R.string.peer_disconnected))
                    newState == BluetoothProfile.STATE_CONNECTED -> discover(gatt)
                }
            }
        }

        override fun onServiceChanged(gatt: BluetoothGatt) {
            main.post {
                if (clients[gatt.device.address] === gatt) discover(gatt)
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            main.post {
                val address = gatt.device.address
                if (clients[address] !== gatt) return@post
                main.removeCallbacksAndMessages(gatt)
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    disconnect(address, BleError(R.string.discovery_error, status))
                    return@post
                }
                val services = gatt.services.map { it.toGattService() }
                links[address] = Connection(LinkState.Connected, services)
            }
        }
    }

    private fun discover(gatt: BluetoothGatt) {
        val address = gatt.device.address
        links[address] = Connection(LinkState.Discovering)
        setTimeout(gatt, R.string.discovery_timeout)
        try {
            if (!gatt.discoverServices()) disconnect(address, BleError(R.string.discovery_failed))
        } catch (_: SecurityException) {
            disconnect(address, BleError(R.string.permission_denied))
        }
    }

    fun disconnect(address: String, error: BleError? = null) {
        links[address] = Connection(LinkState.Disconnected, error = error)
        val gatt = clients.remove(address) ?: return
        main.removeCallbacksAndMessages(gatt)
        try {
            try {
                gatt.disconnect()
            } finally {
                gatt.close()
            }
        } catch (_: SecurityException) {
            // The system revoked access before the client could be closed.
        }
    }

    override fun onCleared() {
        app.unregisterReceiver(receiver)
        stopScan()
        clients.keys.toList().forEach { disconnect(it) }
        main.removeCallbacksAndMessages(null)
    }
}
