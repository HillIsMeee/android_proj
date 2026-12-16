package com.example.myapplication

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.os.ParcelUuid
import androidx.annotation.StringRes
import java.util.UUID

internal data class Advertisement(
    val address: String,
    val name: String?,
    val rssi: Int,
    val connectable: Boolean?,
    val serviceUuids: List<ParcelUuid> = emptyList(),
    val raw: ByteArray? = null,
    val count: Int = 1
) {
    fun updatedBy(packet: Advertisement): Advertisement {
        require(address == packet.address)
        // The local name may be present only in a scan response.
        return packet.copy(name = packet.name ?: name, count = count + 1)
    }

    fun matches(query: String): Boolean =
        address.contains(query, ignoreCase = true) || name?.contains(query, ignoreCase = true) == true
}

internal enum class LinkState { Connecting, Discovering, Connected, Disconnected }

internal data class Connection(
    val state: LinkState,
    val services: List<GattService> = emptyList(),
    val error: BleError? = null
)

internal data class BleError(@param:StringRes val message: Int, val code: Int? = null)

internal data class GattService(
    val uuid: UUID,
    val primary: Boolean,
    val characteristics: List<GattCharacteristic>
)

internal fun BluetoothGattService.toGattService() = GattService(
    uuid = uuid,
    primary = type == BluetoothGattService.SERVICE_TYPE_PRIMARY,
    characteristics = characteristics.map { GattCharacteristic(it.uuid, it.properties) }
)

internal data class GattCharacteristic(val uuid: UUID, val properties: Int) {
    val propertyNames: List<String>
        get() = propertyLabels.filterKeys { properties and it != 0 }.values.toList()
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

internal val UUID.assignedName: String?
    get() {
        val id = toString()
        if (!id.startsWith("0000") || !id.endsWith(BASE_SUFFIX)) return null
        return assignedNames[id.substring(4, 8)]
    }

private val assignedNames = mapOf(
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
    "2b2a" to "Database Hash"
)
