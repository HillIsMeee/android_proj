package com.example.myapplication

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.os.ParcelUuid
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import java.util.UUID

internal data class Advertisement(
    val address: String,
    val name: String?,
    val rssi: Int,
    val connectable: Boolean?,
    val serviceUuids: List<ParcelUuid> = emptyList(),
    val raw: ByteArray? = null,
    val count: Int = 1,
    val legacy: Boolean? = null,
    val truncated: Boolean = false,
    val deviceType: Int? = null
) {
    fun updatedBy(packet: Advertisement): Advertisement {
        require(address == packet.address)
        // The local name may be present only in a scan response.
        return packet.copy(name = packet.name ?: name, count = count + 1, deviceType = packet.deviceType ?: deviceType)
    }

    fun matches(query: String): Boolean =
        address.contains(query, ignoreCase = true) || name?.contains(query, ignoreCase = true) == true
}

internal enum class LinkState { Connecting, Discovering, Connected, Disconnected }

internal data class Connection(
    val state: LinkState,
    val services: List<GattService> = emptyList(),
    val error: BleError? = null,
    val mtu: Int = 23,
    val pending: GattOperation? = null,
    val transfers: Map<GattCharacteristicId, GattTransfer> = emptyMap()
)

internal data class BleError(@param:StringRes val message: Int, val code: Int? = null)

internal data class GattService(
    val uuid: UUID,
    val primary: Boolean,
    val characteristics: List<GattCharacteristic>,
    val instanceId: Int = 0
) {
    fun idOf(characteristic: GattCharacteristic) =
        GattCharacteristicId(uuid, instanceId, characteristic.uuid, characteristic.instanceId)
}

internal fun BluetoothGattService.toGattService() = GattService(
    uuid = uuid,
    primary = type == BluetoothGattService.SERVICE_TYPE_PRIMARY,
    characteristics = characteristics.map { characteristic ->
        GattCharacteristic(characteristic.uuid, characteristic.properties, characteristic.instanceId,
            characteristic.descriptors.map { it.uuid })
    },
    instanceId = instanceId
)

internal val clientConfigurationUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

internal data class GattCharacteristic(
    val uuid: UUID,
    val properties: Int,
    val instanceId: Int = 0,
    val descriptors: List<UUID> = emptyList()
) {
    val propertyNames: List<String>
        get() = propertyLabels.filterKeys { properties and it != 0 }.values.toList()
    val canRead: Boolean get() = properties and BluetoothGattCharacteristic.PROPERTY_READ != 0
    val canReceive: Boolean
        get() = clientConfigurationUuid in descriptors &&
            properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
    val writeModes: List<GattWriteMode> get() = GattWriteMode.entries.filter { properties and it.property != 0 }
}

internal data class GattCharacteristicId(
    val serviceUuid: UUID,
    val serviceInstance: Int,
    val uuid: UUID,
    val instance: Int
) {
    val isJw01Log: Boolean get() = serviceUuid == jw01LogService && uuid == jw01LogCharacteristic
}

private val jw01LogService = UUID.fromString("00006600-0000-1000-8000-00805f9b34fb")
private val jw01LogCharacteristic = UUID.fromString("00006601-0000-1000-8000-00805f9b34fb")

internal enum class GattAction { Read, Write, EnableUpdates, DisableUpdates }

internal data class GattOperation(val characteristic: GattCharacteristicId, val action: GattAction)

internal data class GattTransfer(
    val received: SnapshotStateList<String> = mutableStateListOf(),
    val receiving: Boolean = false,
    val sent: Boolean = false,
    val error: BleError? = null,
    private val jw01Decoder: Jw01LogDecoder? = null
) {
    constructor(id: GattCharacteristicId) : this(jw01Decoder = if (id.isJw01Log) Jw01LogDecoder() else null)

    fun recordReceived(value: ByteArray) {
        val decoder = jw01Decoder
        if (decoder == null) received.add(value.gattReceiveText())
        else received.addAll(decoder.receive(value))
    }

    fun finishReceiving() {
        jw01Decoder?.finish()?.let(received::addAll)
    }
}

internal enum class GattWriteMode(val property: Int, val type: Int, @param:StringRes val label: Int) {
    WithResponse(BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT, R.string.gatt_write_request),
    WithoutResponse(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE, R.string.gatt_write_command),
    Signed(BluetoothGattCharacteristic.PROPERTY_SIGNED_WRITE, BluetoothGattCharacteristic.WRITE_TYPE_SIGNED, R.string.gatt_write_signed);

    fun valueLimit(mtu: Int): Int = (mtu - if (this == Signed) 15 else 3).coerceIn(0, 512)
}

internal fun String.toGattHexBytes(): ByteArray? {
    val compact = filterNot(Char::isWhitespace)
    val hex = if (compact.startsWith("0x", ignoreCase = true)) compact.drop(2) else compact
    return if (hex.isNotEmpty() && hex.length % 2 == 0 && hex.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }) {
        hex.hexToByteArray()
    } else null
}

private val propertyLabels = mapOf(
    BluetoothGattCharacteristic.PROPERTY_BROADCAST to "BROADCAST",
    BluetoothGattCharacteristic.PROPERTY_READ to "READ",
    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE to "WRITE NO RESPONSE",
    BluetoothGattCharacteristic.PROPERTY_WRITE to "WRITE",
    BluetoothGattCharacteristic.PROPERTY_NOTIFY to "NOTIFY",
    BluetoothGattCharacteristic.PROPERTY_INDICATE to "INDICATE",
    BluetoothGattCharacteristic.PROPERTY_SIGNED_WRITE to "SIGNED WRITE",
    BluetoothGattCharacteristic.PROPERTY_EXTENDED_PROPS to "EXTENDED"
)

private val hexFormat = HexFormat {
    upperCase = true
    bytes { byteSeparator = " " }
}

internal fun ByteArray.hexDump(): String = toHexString(hexFormat)

private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

internal fun UUID.gattDisplay(): String {
    val id = toString()
    if (!id.endsWith(BASE_SUFFIX)) return id
    val digits = if (id.startsWith("0000")) id.substring(4, 8) else id.take(8)
    return "0x${digits.uppercase()}"
}

internal val UUID.assignedName: String?
    get() {
        val id = toString()
        if (!id.startsWith("0000") || !id.endsWith(BASE_SUFFIX)) return null
        return assignedNames[id.substring(4, 8)]
    }

private val assignedNames = mapOf(
    "6600" to "EA Debug",
    "8800" to "EA Interface Service",
    "9900" to "EA OTA",
    "5500" to "EA Ble Factory",
    "1800" to "Generic Access",
    "1801" to "Generic Attribute",
    "1805" to "Current Time",
    "180a" to "Device Information",
    "180d" to "Heart Rate",
    "180f" to "Battery Service",
    "1810" to "Blood Pressure",
    "1812" to "Human Interface Device",
    "1814" to "Running Speed and Cadence",
    "181d" to "Weight Scale",
    "1822" to "Pulse Oximeter",
    "1826" to "Fitness Machine",
    "2a00" to "Device Name",
    "2a01" to "Appearance",
    "2a04" to "Peripheral Preferred Connection Parameters",
    "2a05" to "Service Changed",
    "2a19" to "Battery Level",
    "2a23" to "System ID",
    "2a24" to "Model Number",
    "2a25" to "Serial Number",
    "2a26" to "Firmware Revision",
    "2a27" to "Hardware Revision",
    "2a28" to "Software Revision",
    "2a29" to "Manufacturer Name",
    "2a2b" to "Current Time",
    "2a37" to "Heart Rate Measurement",
    "2a38" to "Body Sensor Location",
    "2a39" to "Heart Rate Control Point",
    "2a4d" to "Report",
    "2a50" to "PnP ID",
    "2b29" to "Client Supported Features",
    "2b2a" to "Database Hash",
    "2900" to "Characteristic Extended Properties",
    "2901" to "Characteristic User Description",
    "2902" to "Client Characteristic Configuration",
    "2903" to "Server Characteristic Configuration",
    "2904" to "Characteristic Presentation Format"
)
