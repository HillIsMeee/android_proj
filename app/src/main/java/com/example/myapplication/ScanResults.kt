package com.example.myapplication

import android.os.ParcelUuid
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy

// Scan packets can arrive on a background thread while publication runs on the main thread.
// Only published values are Compose state, so a burst of packets cannot invalidate the list.
internal class ScanResults {
    private val lock = Any()
    private val byAddress = linkedMapOf<String, ScanRow>()
    private val changed = mutableSetOf<ScanRow>()
    private var scrolling = false

    // One notification per batch. Reuse the same list while its membership is unchanged.
    private val published = mutableStateOf(emptyList<ScanRow>(), neverEqualPolicy())
    val rows: List<ScanRow> get() = published.value

    fun record(packet: Advertisement) {
        synchronized(lock) {
            val row = byAddress[packet.address]
            if (row == null) {
                byAddress[packet.address] = ScanRow(packet)
            } else {
                row.record(packet)
                changed.add(row)
            }
        }
    }

    // Fast path for scan callbacks: updates a row in place and only builds an immutable
    // Advertisement snapshot when the batch is published.
    fun recordFields(
        address: String,
        name: String?,
        rssi: Int,
        connectable: Boolean?,
        serviceUuids: List<ParcelUuid>,
        raw: ByteArray?,
        legacy: Boolean?,
        truncated: Boolean,
        deviceType: Int? = null
    ) {
        synchronized(lock) {
            val row = byAddress[address]
            if (row == null) {
                byAddress[address] = ScanRow(
                    Advertisement(
                        address = address,
                        name = name,
                        rssi = rssi,
                        connectable = connectable,
                        serviceUuids = serviceUuids,
                        raw = raw,
                        legacy = legacy,
                        truncated = truncated,
                        deviceType = deviceType
                    )
                )
            } else {
                row.record(name, rssi, connectable, serviceUuids, raw, legacy, truncated, deviceType)
                changed.add(row)
            }
        }
    }

    fun setDeviceInfo(address: String, name: String?, type: Int?) {
        synchronized(lock) {
            val row = byAddress[address] ?: return
            if (row.setDeviceInfo(name, type)) changed.add(row)
        }
    }

    fun setScrolling(value: Boolean) {
        synchronized(lock) {
            scrolling = value
            if (!scrolling) publishLocked()
        }
    }

    fun publish(force: Boolean = false) {
        synchronized(lock) { publishLocked(force) }
    }

    private fun publishLocked(force: Boolean = false) {
        if (scrolling && !force) return
        val current = published.value
        val added = current.size != byAddress.size
        if (!added && changed.isEmpty()) return
        changed.forEach { it.publish() }
        changed.clear()
        published.value = if (added) byAddress.values.toList() else current
    }

    fun reset(connected: Set<String>) {
        synchronized(lock) {
            byAddress.keys.retainAll(connected)
            changed.clear()
            published.value = byAddress.values.toList()
        }
    }
}

internal class ScanRow(initial: Advertisement) {
    val address = initial.address
    var report = initial
        private set
    private var name = initial.name
    private var rssi = initial.rssi
    private var connectable = initial.connectable
    private var serviceUuids = initial.serviceUuids
    private var raw = initial.raw
    private var count = initial.count
    private var legacy = initial.legacy
    private var truncated = initial.truncated
    private var deviceType = initial.deviceType

    fun record(packet: Advertisement) {
        record(
            packet.name, packet.rssi, packet.connectable, packet.serviceUuids, packet.raw,
            packet.legacy, packet.truncated, packet.deviceType
        )
    }

    fun record(
        name: String?,
        rssi: Int,
        connectable: Boolean?,
        serviceUuids: List<ParcelUuid>,
        raw: ByteArray?,
        legacy: Boolean?,
        truncated: Boolean,
        deviceType: Int?
    ) {
        // The local name may be present only in a scan response.
        this.name = name ?: this.name
        this.rssi = rssi
        this.connectable = connectable
        this.serviceUuids = serviceUuids
        this.raw = raw
        this.count += 1
        this.legacy = legacy
        this.truncated = truncated
        this.deviceType = deviceType ?: this.deviceType
    }

    fun setDeviceInfo(name: String?, type: Int?): Boolean {
        val resolvedName = this.name ?: name
        val resolvedType = type ?: deviceType
        if (resolvedName == this.name && resolvedType == deviceType) return false
        this.name = resolvedName
        this.deviceType = resolvedType
        return true
    }

    fun publish() {
        report = Advertisement(
            address = address,
            name = name,
            rssi = rssi,
            connectable = connectable,
            serviceUuids = serviceUuids,
            raw = raw,
            count = count,
            legacy = legacy,
            truncated = truncated,
            deviceType = deviceType
        )
    }
}
