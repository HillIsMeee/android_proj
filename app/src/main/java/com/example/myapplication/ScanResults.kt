package com.example.myapplication

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy

// Scan callbacks and publication both run on the main thread. Only published values are
// Compose state, so a burst of packets cannot invalidate the list on every callback.
internal class ScanResults {
    private val byAddress = linkedMapOf<String, ScanRow>()
    private val changed = mutableSetOf<ScanRow>()
    private var scrolling = false

    // One notification per batch. Reuse the same list while its membership is unchanged.
    private val published = mutableStateOf(emptyList<ScanRow>(), neverEqualPolicy())
    val rows: List<ScanRow> get() = published.value

    fun record(packet: Advertisement) {
        val row = byAddress[packet.address]
        if (row == null) {
            byAddress[packet.address] = ScanRow(packet)
        } else {
            row.latest = row.latest.updatedBy(packet)
            changed.add(row)
        }
    }

    fun setDeviceInfo(address: String, name: String?, type: Int?) {
        val row = byAddress[address] ?: return
        val latest = row.latest
        val resolvedName = latest.name ?: name
        val resolvedType = type ?: latest.deviceType
        if (resolvedName == latest.name && resolvedType == latest.deviceType) return
        row.latest = latest.copy(name = resolvedName, deviceType = resolvedType)
        changed.add(row)
    }

    fun setScrolling(value: Boolean) {
        scrolling = value
        if (!scrolling) publish()
    }

    fun publish(force: Boolean = false) {
        if (scrolling && !force) return
        val added = rows.size != byAddress.size
        if (!added && changed.isEmpty()) return
        changed.forEach { it.publish() }
        changed.clear()
        published.value = if (added) byAddress.values.toList() else rows
    }

    fun reset(connected: Set<String>) {
        byAddress.keys.retainAll(connected)
        changed.clear()
        published.value = byAddress.values.toList()
    }
}

internal class ScanRow(initial: Advertisement) {
    val address = initial.address
    var latest = initial
    var report = initial
        private set

    fun publish() {
        report = latest
    }
}
