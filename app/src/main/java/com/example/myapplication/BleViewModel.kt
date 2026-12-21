package com.example.myapplication

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.AndroidViewModel

internal enum class Requirement { Unsupported, Permissions, Bluetooth, Location, Ready }

internal val blePermissions = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
}.toTypedArray()

@SuppressLint("MissingPermission")
internal fun Context.scanRequirement(): Requirement {
    val adapter = getSystemService(BluetoothManager::class.java)?.adapter
    return when {
        adapter == null || !packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) ->
            Requirement.Unsupported
        blePermissions.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } ->
            Requirement.Permissions
        !adapter.isEnabled -> Requirement.Bluetooth
        getSystemService(LocationManager::class.java)?.let {
            LocationManagerCompat.isLocationEnabled(it)
        } != true -> Requirement.Location
        else -> Requirement.Ready
    }
}

// Check permissions before starting each operation. They can also be revoked mid-session.
@SuppressLint("MissingPermission")
internal class BleViewModel(private val app: Application) : AndroidViewModel(app) {
    private val scan = (app as HillBleApplication).scan
    private val main = Handler(Looper.getMainLooper())
    private val clients = mutableMapOf<String, BluetoothGatt>()
    private val links = mutableStateMapOf<String, Connection>()
    private val negotiatingMtu = mutableSetOf<BluetoothGatt>()
    private val deferredDiscovery = mutableSetOf<BluetoothGatt>()
    private val eaParsers = mutableMapOf<String, EaIntfStream>()
    private var eaAddress: String? = null
    private val factoryParsers = mutableMapOf<String, FactoryFrameParser>()
    private val factoryText: FactoryTextProvider = AndroidFactoryText(app)
    private val factoryTimeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val factoryWrites = ArrayDeque<FactoryWrite>()
    private var flushingFactoryWrites = false
    private var factoryAddress: String? = null
    private var factoryRunner: FactoryRunner? = null
    private val factoryTick = object : Runnable {
        override fun run() {
            val runner = factoryRunner ?: return
            runner.tick()
            if (runner.running) main.postDelayed(this, 100L)
        }
    }

    val results: ScanResults get() = scan.results
    val scanning: Boolean get() = scan.scanning
    val scanError: BleError? get() = scan.error
    var requirement by mutableStateOf(app.scanRequirement())
        private set
    var selected by mutableStateOf<Advertisement?>(null)
        private set
    val connections: Map<String, Connection> get() = links
    val eaResponses = mutableStateListOf<EaDebugResponse>()
    var eaRespond by mutableStateOf<EaRespond?>(null)
        private set
    val factoryStates = mutableStateMapOf<Int, FactoryItemState>()
    val factoryDetails = mutableStateMapOf<Int, String>()
    val factoryLogs = mutableStateListOf<FactoryLogEntry>()
    var factoryRunning by mutableStateOf(false)
        private set
    var factoryActiveId by mutableStateOf<Int?>(null)
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    init {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    fun refresh() {
        scan.finishIfExpired()
        requirement = app.scanRequirement()
        if (requirement != Requirement.Ready) {
            stopScan()
            if (requirement != Requirement.Location) {
                clients.keys.toList().forEach { disconnect(it, BleError(R.string.radio_lost)) }
            }
        }
    }

    fun startScan() {
        refresh()
        if (scanning || requirement != Requirement.Ready) return
        links.keys.retainAll(clients.keys)
        scan.requestStart(clients.keys)
    }

    fun stopScan() = scan.stop()

    fun restartScan() {
        refresh()
        if (requirement != Requirement.Ready) return
        links.keys.retainAll(clients.keys)
        scan.restart(clients.keys)
    }

    fun viewServices(report: Advertisement) {
        when (links[report.address]?.state) {
            LinkState.Discovering, LinkState.Connected -> selected = report
            else -> Unit
        }
    }

    fun connect(report: Advertisement) {
        val address = report.address
        if (address in clients || report.connectable == false) return
        refresh()
        if (requirement != Requirement.Ready) {
            links[address] = Connection(LinkState.Disconnected, error = BleError(R.string.radio_lost))
            return
        }
        links[address] = Connection(LinkState.Connecting)
        eaParsers.remove(address)
        factoryParsers.remove(address)
        factoryWrites.removeAll { it.address == address }
        try {
            @Suppress("DEPRECATION") // This overload supports API 24 through 37.
            val gatt = scan.device(address)?.connectGatt(app, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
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

    fun readCharacteristic(address: String, id: GattCharacteristicId) {
        startOperation(address, id, GattAction.Read) { gatt, characteristic ->
            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0 &&
                gatt.readCharacteristic(characteristic)
        }
    }

    fun writeCharacteristic(address: String, id: GattCharacteristicId, mode: GattWriteMode, bytes: ByteArray) {
        val connection = links[address] ?: return
        startOperation(address, id, GattAction.Write) { gatt, characteristic ->
            characteristic.properties and mode.property != 0 && bytes.size in 1..mode.valueLimit(connection.mtu) &&
                gatt.sendValue(characteristic, mode, bytes)
        }
    }

    fun openEaIntf(address: String) {
        if (eaAddress != address) {
            eaAddress = address
            eaResponses.clear()
            eaRespond = null
            eaParsers.remove(address)
        }
    }

    fun clearEaIntf() {
        eaResponses.clear()
        eaRespond = null
    }

    fun openFactory(address: String, id: GattCharacteristicId) {
        if (factoryAddress == address && factoryRunner != null) return
        if (factoryAddress != address) {
            factoryRunner?.let { previous ->
                if (previous.running) previous.stop()
            }
            factoryWrites.clear()
            main.removeCallbacks(factoryTick)
            factoryAddress = address
        }
        factoryParsers.remove(address)
        factoryLogs.clear()
        factoryStates.clear()
        factoryDetails.clear()
        factoryRunning = false
        factoryActiveId = null
        val runner = FactoryRunner(
            texts = factoryText,
            send = { frame -> sendFactoryFrame(address, id, frame) },
            nowMs = { SystemClock.uptimeMillis() },
            onChanged = { syncFactory() },
            onLog = { kind, text, rawText -> addFactoryLog(kind, text, rawText) }
        )
        factoryRunner = runner
        syncFactory()
    }

    fun startFactoryItem(id: Int) {
        factoryRunner?.runOne(id)
    }

    fun stopFactory() {
        factoryRunner?.stop()
    }

    fun factoryRegister() {
        factoryRunner?.requestRegister()
    }

    fun factorySummary() {
        factoryRunner?.requestSummary()
    }

    fun factoryExit() {
        factoryRunner?.requestExit()
    }

    fun submitFactoryManual(passed: Boolean) {
        factoryRunner?.submitManual(passed)
    }

    fun clearFactoryLog() {
        factoryLogs.clear()
    }

    fun resetFactory() {
        factoryRunner?.reset()
        factoryLogs.clear()
        addFactoryLog(FactoryLogKind.Info, factoryText.text(R.string.factory_log_reset))
    }

    private fun syncFactory() {
        val runner = factoryRunner ?: return
        factoryItems.forEach { item ->
            factoryStates[item.id] = runner.stateOf(item.id)
            factoryDetails[item.id] = runner.detailOf(item.id)
        }
        val wasRunning = factoryRunning
        val nowRunning = runner.running
        if (factoryRunning != nowRunning) factoryRunning = nowRunning
        if (factoryActiveId != runner.currentItemId) factoryActiveId = runner.currentItemId
        if (nowRunning && !wasRunning) {
            main.removeCallbacks(factoryTick)
            main.postDelayed(factoryTick, 100L)
        } else if (!nowRunning && wasRunning) {
            main.removeCallbacks(factoryTick)
        }
    }

    private fun sendFactoryFrame(address: String, id: GattCharacteristicId, frame: ByteArray) {
        factoryWrites.addLast(FactoryWrite(address, id, frame))
        flushFactoryWrites()
    }

    private fun flushFactoryWrites() {
        if (flushingFactoryWrites) return
        flushingFactoryWrites = true
        try {
            while (factoryWrites.isNotEmpty()) {
                val next = factoryWrites.first()
                val connection = links[next.address]
                if (connection == null || connection.state != LinkState.Connected) {
                    factoryWrites.removeFirst()
                    continue
                }
                if (connection.pending != null) return
                factoryWrites.removeFirst()
                writeCharacteristic(next.address, next.id, GattWriteMode.WithoutResponse, next.bytes)
                if (links[next.address]?.pending != null) return
            }
        } finally {
            flushingFactoryWrites = false
        }
    }

    private fun addFactoryLog(kind: FactoryLogKind, text: String, rawText: String? = null) {
        if (factoryLogs.size >= MAX_FACTORY_LOGS) factoryLogs.removeAt(0)
        factoryLogs.add(FactoryLogEntry(factoryTimeFormat.format(Date()), kind, text, rawText))
    }

    private fun logFactoryFrame(frame: FactoryFrame) {
        val item = factoryItemByBegin[frame.cmd] ?: factoryItemByEnd[frame.cmd]
        val head: String
        val desc: String
        if (item != null && frame.cmd == item.beginCmd && frame.status == FACTORY_STATUS_NO) {
            head = FACTORY_STATUS_NO + "  " + factoryText.text(R.string.factory_detail_no_item)
            desc = ""
        } else {
            val statusName = factoryText.statusName(frame.status)
            head = if (frame.status.isNotEmpty()) "${frame.status}  $statusName" else statusName
            desc = if (item != null) factoryText.describeData(item.id, frame.data) else ""
        }
        val message = buildString {
            append("◀ ")
            append(frame.cmd)
            append("  ")
            append(head)
            if (desc.isNotEmpty()) {
                append("  ")
                append(desc)
            }
        }
        addFactoryLog(FactoryLogKind.Rx, message, factoryAsciiText(frame.raw))
    }

    fun sendEaDebug(address: String, id: GattCharacteristicId, request: EaDebugRequest) {
        val frame = eaIntfFrame(EA_DEBUG_PB_ID, request.encodeProto())
        writeCharacteristic(address, id, GattWriteMode.WithoutResponse, frame)
    }

    fun sendEaSyncTime(address: String, id: GattCharacteristicId, request: EaSyncTimeRequest) {
        val frame = eaIntfFrame(EA_SYNC_TIME_PB_ID, request.encodeProto())
        writeCharacteristic(address, id, GattWriteMode.WithoutResponse, frame)
    }

    fun setReceiving(address: String, id: GattCharacteristicId, enabled: Boolean) {
        val active = links[address]?.transfers?.get(id)?.receiving == true
        if (active == enabled) return
        val action = if (enabled) GattAction.EnableUpdates else GattAction.DisableUpdates
        startOperation(address, id, action) { gatt, characteristic ->
            val descriptor = characteristic.getDescriptor(clientConfigurationUuid) ?: return@startOperation false
            val value = when {
                !enabled -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ->
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 ->
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                else -> return@startOperation false
            }
            gatt.setCharacteristicNotification(characteristic, enabled) && gatt.sendDescriptor(descriptor, value)
        }
    }

    private fun startOperation(
        address: String,
        id: GattCharacteristicId,
        action: GattAction,
        start: (BluetoothGatt, BluetoothGattCharacteristic) -> Boolean
    ) {
        val gatt = clients[address] ?: return
        val connection = links[address]?.takeIf { it.state == LinkState.Connected } ?: return
        val transfer = connection.transfers[id] ?: GattTransfer(id)
        if (connection.pending != null) {
            links[address] = connection.copy(transfers = connection.transfers +
                (id to transfer.copy(error = BleError(R.string.gatt_action_busy))))
            return
        }
        val operation = GattOperation(id, action)
        links[address] = connection.copy(
            pending = operation,
            transfers = connection.transfers + (id to transfer.copy(error = null, sent = false))
        )
        val characteristic = gatt.findCharacteristic(id)
        val error = try {
            if (characteristic != null && start(gatt, characteristic)) {
                setTimeout(gatt, R.string.gatt_action_timeout)
                return
            }
            BleError(R.string.gatt_action_failed)
        } catch (_: SecurityException) {
            BleError(R.string.permission_denied)
        } catch (_: IllegalStateException) {
            BleError(R.string.gatt_action_failed)
        }
        completeOperation(gatt, operation, characteristic, error)
    }

    private fun completeOperation(
        gatt: BluetoothGatt,
        operation: GattOperation,
        characteristic: BluetoothGattCharacteristic?,
        error: BleError?,
        value: ByteArray? = null
    ) {
        val address = gatt.device.address
        val connection = links[address] ?: return
        if (clients[address] !== gatt || connection.pending != operation) return
        main.removeCallbacksAndMessages(gatt)
        val transfer = connection.transfers[operation.characteristic] ?: GattTransfer(operation.characteristic)
        val subscription = when (operation.action) {
            GattAction.EnableUpdates -> true
            GattAction.DisableUpdates -> false
            else -> null
        }
        if (error != null && subscription != null && characteristic != null) {
            try {
                gatt.setCharacteristicNotification(characteristic, transfer.receiving)
            } catch (_: SecurityException) {
                // The operating system may have revoked Bluetooth access.
            } catch (_: IllegalStateException) {
                // The connection may have closed during this request.
            }
        }
        if (error == null && value != null) transfer.recordReceived(value)
        if (error == null && subscription == false) transfer.finishReceiving()
        val updated = transfer.copy(
            receiving = if (error == null && subscription != null) subscription else transfer.receiving,
            sent = error == null && operation.action == GattAction.Write,
            error = error
        )
        links[address] = connection.copy(pending = null, transfers = connection.transfers + (operation.characteristic to updated))
        if (deferredDiscovery.remove(gatt)) discover(gatt)
        flushFactoryWrites()
    }

    private fun characteristicResult(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        action: GattAction,
        status: Int,
        value: ByteArray? = null
    ) {
        val id = characteristic.operationId() ?: return
        val error = if (status == BluetoothGatt.GATT_SUCCESS) null else BleError(R.string.gatt_action_status, status)
        completeOperation(gatt, GattOperation(id, action), characteristic, error, value)
    }

    private fun receiveValue(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        val address = gatt.device.address
        if (clients[address] !== gatt) return
        val connection = links[address]?.takeIf { it.state == LinkState.Connected } ?: return
        val id = characteristic.operationId() ?: return
        if (id.isEaIntf) {
            val frames = eaParsers.getOrPut(address) { EaIntfStream() }.append(value)
            if (address == eaAddress) {
                frames.forEach { frame ->
                    frame.toDebugResponse()?.let { response ->
                        eaResponses.add(0, response)
                        while (eaResponses.size > MAX_EA_RESPONSES) eaResponses.removeAt(eaResponses.lastIndex)
                    }
                    frame.toRespond()?.let { response ->
                        if (response.requestId == EA_SYNC_TIME_PB_ID) eaRespond = response
                    }
                }
            }
            return
        }
        if (id.isFactory) {
            val frames = factoryParsers.getOrPut(address) { FactoryFrameParser() }.append(value)
            if (address == factoryAddress) {
                frames.forEach { frame ->
                    if (factoryRunner != null) {
                        logFactoryFrame(frame)
                        factoryRunner?.handleFrame(frame)
                    }
                }
            }
        }
        val transfer = connection.transfers[id]
        if (transfer != null) {
            transfer.recordReceived(value)
        } else {
            val first = GattTransfer(id).apply { recordReceived(value) }
            links[address] = connection.copy(transfers = connection.transfers + (id to first))
        }
    }

    private fun setTimeout(gatt: BluetoothGatt, message: Int) {
        main.removeCallbacksAndMessages(gatt)
        main.postAtTime({
            if (clients[gatt.device.address] === gatt) {
                disconnect(gatt.device.address, BleError(message))
            }
        }, gatt, SystemClock.uptimeMillis() + 15_000)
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
                    newState == BluetoothProfile.STATE_CONNECTED && links[address]?.state == LinkState.Connecting ->
                        requestMtu(gatt)
                }
            }
        }

        override fun onServiceChanged(gatt: BluetoothGatt) {
            main.post {
                val address = gatt.device.address
                if (clients[address] !== gatt || links[address]?.state != LinkState.Connected) return@post
                if (links[address]?.pending != null) deferredDiscovery.add(gatt) else discover(gatt)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            main.post {
                val address = gatt.device.address
                if (clients[address] !== gatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    links[address]?.let { links[address] = it.copy(mtu = mtu.coerceAtLeast(23)) }
                }
                if (negotiatingMtu.remove(gatt)) discover(gatt)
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
                links[address] = Connection(LinkState.Connected, services, mtu = links[address]?.mtu ?: 23)
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            val data = value.copyOf()
            main.post { characteristicResult(gatt, characteristic, GattAction.Read, status, data) }
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= 33) return
            onCharacteristicRead(gatt, characteristic, characteristic.value ?: byteArrayOf(), status)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            main.post { characteristicResult(gatt, characteristic, GattAction.Write, status) }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            val data = value.copyOf()
            main.post { receiveValue(gatt, characteristic, data) }
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            onCharacteristicChanged(gatt, characteristic, characteristic.value ?: byteArrayOf())
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != clientConfigurationUuid) return
            main.post {
                val action = links[gatt.device.address]?.pending?.action
                if (action == GattAction.EnableUpdates || action == GattAction.DisableUpdates) {
                    characteristicResult(gatt, descriptor.characteristic, action, status)
                }
            }
        }
    }

    private fun requestMtu(gatt: BluetoothGatt) {
        val address = gatt.device.address
        links[address] = Connection(LinkState.Discovering)
        main.removeCallbacksAndMessages(gatt)
        try {
            if (gatt.requestMtu(517)) {
                negotiatingMtu.add(gatt)
                main.postAtTime({ if (negotiatingMtu.remove(gatt)) discover(gatt) }, gatt, SystemClock.uptimeMillis() + 3_000)
            } else {
                discover(gatt)
            }
        } catch (_: SecurityException) {
            disconnect(address, BleError(R.string.permission_denied))
        }
    }

    private fun discover(gatt: BluetoothGatt) {
        val address = gatt.device.address
        links[address] = Connection(LinkState.Discovering, mtu = links[address]?.mtu ?: 23)
        setTimeout(gatt, R.string.discovery_timeout)
        try {
            if (!gatt.discoverServices()) disconnect(address, BleError(R.string.discovery_failed))
        } catch (_: SecurityException) {
            disconnect(address, BleError(R.string.permission_denied))
        }
    }

    fun disconnect(address: String, error: BleError? = null) {
        links[address] = Connection(LinkState.Disconnected, error = error)
        eaParsers.remove(address)
        factoryParsers.remove(address)
        factoryWrites.removeAll { it.address == address }
        if (address == factoryAddress) {
            main.removeCallbacks(factoryTick)
            factoryRunner?.onDisconnected()
        }
        val gatt = clients.remove(address) ?: return
        negotiatingMtu.remove(gatt)
        deferredDiscovery.remove(gatt)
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
        main.removeCallbacks(factoryTick)
        clients.keys.toList().forEach { disconnect(it) }
        main.removeCallbacksAndMessages(null)
    }
}

private const val MAX_EA_RESPONSES = 50
private const val MAX_FACTORY_LOGS = 1000

private data class FactoryWrite(val address: String, val id: GattCharacteristicId, val bytes: ByteArray)

// ViewModel outlives language changes, so resolve strings with the app's selected language context.
private class AndroidFactoryText(private val app: Application) : FactoryTextProvider {
    private var cachedTag: String? = null
    private var cachedContext: Context? = null

    private fun context(): Context {
        val language = AppLanguage.load(app)
        if (cachedContext == null || cachedTag != language.tag) {
            val configuration = Configuration(app.resources.configuration)
            language.applyTo(configuration)
            cachedContext = app.createConfigurationContext(configuration)
            cachedTag = language.tag
        }
        return cachedContext!!
    }

    override fun itemName(item: FactoryTestItem): String = context().getString(item.name)

    override fun statusName(status: String): String = context().getString(
        when (status) {
            FACTORY_STATUS_OK -> R.string.factory_status_pass
            FACTORY_STATUS_NO -> R.string.factory_status_fail
            FACTORY_STATUS_ER -> R.string.factory_status_er
            else -> R.string.factory_status_none
        }
    )

    override fun text(id: Int, vararg args: Any): String = context().getString(id, *args)

    override fun describeData(itemId: Int, data: ByteArray): String =
        formatFactoryData(itemId, data, this)
}

private fun BluetoothGatt.findCharacteristic(id: GattCharacteristicId): BluetoothGattCharacteristic? =
    services.firstOrNull { it.uuid == id.serviceUuid && it.instanceId == id.serviceInstance }
        ?.characteristics?.firstOrNull { it.uuid == id.uuid && it.instanceId == id.instance }

private fun BluetoothGattCharacteristic.operationId(): GattCharacteristicId? = service?.let {
    GattCharacteristicId(it.uuid, it.instanceId, uuid, instanceId)
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun BluetoothGatt.sendValue(characteristic: BluetoothGattCharacteristic, mode: GattWriteMode, value: ByteArray): Boolean {
    if (Build.VERSION.SDK_INT >= 33) {
        return writeCharacteristic(characteristic, value, mode.type) == BluetoothStatusCodes.SUCCESS
    }
    characteristic.writeType = mode.type
    characteristic.value = value
    return writeCharacteristic(characteristic)
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun BluetoothGatt.sendDescriptor(descriptor: BluetoothGattDescriptor, value: ByteArray): Boolean {
    if (Build.VERSION.SDK_INT >= 33) return writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
    descriptor.value = value
    return writeDescriptor(descriptor)
}
