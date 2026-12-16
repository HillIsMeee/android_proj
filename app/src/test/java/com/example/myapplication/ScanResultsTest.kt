package com.example.myapplication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ScanResultsTest {
    private val watch = Advertisement("C0:AB:00:11:22:33", "Watch", -50, true)
    private val beacon = Advertisement("C0:AB:00:11:22:34", null, -80, false)

    @Test
    fun scrolling_batchesNewDevicesAndAllPacketsUntilIdle() {
        val results = ScanResults()
        results.record(watch)
        results.publish()
        results.setScrolling(true)
        repeat(1000) { index ->
            results.record(watch.copy(name = null, rssi = -50 - index % 10))
            if (index % 50 == 0) results.publish()
        }
        results.record(beacon)
        results.publish()
        assertSame(watch, results.rows.single().report)

        results.setScrolling(false)
        assertEquals(listOf(watch.address, beacon.address), results.rows.map { it.address })
        assertEquals(watch.copy(rssi = -59, count = 1001), results.rows.first().report)
    }

    @Test
    fun signalChange_keepsListAndOtherDevicesUnchanged() {
        val results = ScanResults()
        results.record(watch)
        results.record(beacon)
        results.publish()
        val rows = results.rows
        results.record(watch.copy(rssi = -70))
        results.publish()
        assertSame(rows, results.rows)
        assertSame(beacon, results.rows.last().report)
        assertEquals(-70, results.rows.first().report.rssi)
    }

    @Test
    fun scanEnd_flushesDuringScrollAndNextScanRetainsConnectedRowsOnly() {
        val results = ScanResults()
        results.setScrolling(true)
        results.record(beacon)
        results.record(watch)
        results.publish(force = true)
        assertEquals(2, results.rows.size)
        results.reset(setOf(watch.address))
        results.setScrolling(false)
        assertSame(watch, results.rows.single().report)
    }

    @Test
    fun cachedName_doesNotReplaceBroadcastNameOrIncrementCount() {
        val results = ScanResults()
        results.record(beacon)
        results.setDeviceInfo(beacon.address, "Cached", null)
        results.publish()
        assertEquals(beacon.copy(name = "Cached"), results.rows.single().report)
        results.record(beacon.copy(name = "Broadcast"))
        results.setDeviceInfo(beacon.address, "Stale", null)
        results.publish()
        assertEquals(beacon.copy(name = "Broadcast", count = 2), results.rows.single().report)
    }
}
