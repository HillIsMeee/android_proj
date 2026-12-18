package com.example.myapplication

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanSortTest {
    @Test
    fun ordersAdvertisementsWithDiscoveryOrderAsTieBreaker() {
        val zulu = Advertisement("A0:00:00:00:00:02", "Zulu", -70, true, count = 12)
        val alpha = Advertisement("F0:00:00:00:00:01", "alpha", -50, true, count = 5)
        val unnamed = Advertisement("01:00:00:00:00:03", null, -50, false, count = 20)
        val rows = listOf(zulu, alpha, unnamed).map(::ScanRow)

        fun ordered(mode: ScanSort) = mode.sort(rows) { it.report }.map { it.report }

        assertEquals(listOf(zulu, alpha, unnamed), ordered(ScanSort.Discovery))
        assertEquals(listOf(alpha, unnamed, zulu), ordered(ScanSort.Signal))
        assertEquals(listOf(unnamed, zulu, alpha), ordered(ScanSort.Packets))
        assertEquals(listOf(alpha, zulu, unnamed), ordered(ScanSort.Name))
        assertEquals(listOf(unnamed, zulu, alpha), ordered(ScanSort.Address))
    }
}
