package com.example.myapplication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class BleModelsTest {
    private val watch = Advertisement("C0:AB:00:11:22:33", "My Watch", -50, true)

    @Test
    fun repeatedPacket_retainsNameAndReplacesSignalAndPayload() {
        val updated = watch.updatedBy(watch.copy(name = null, rssi = -66, raw = byteArrayOf(-1, 1)))
        assertEquals("My Watch", updated.name)
        assertEquals(-66, updated.rssi)
        assertEquals("FF 01", updated.raw?.hexDump())
        assertEquals(2, updated.count)
    }

    @Test
    fun search_matchesNamesAndAddressesIncludingUnnamedDevices() {
        assertTrue(watch.matches("WATCH"))
        assertTrue(watch.copy(name = null).matches("c0:ab"))
        assertTrue(watch.copy(name = null).matches(""))
        assertFalse(watch.matches("battery"))
    }

    @Test
    fun hexDump_preservesLeadingZeroesAndUnsignedBytes() {
        assertEquals("00 01 0F 80 FF", byteArrayOf(0, 1, 15, -128, -1).hexDump())
    }

    @Test
    fun assignedName_requiresBluetoothBaseUuid() {
        assertEquals("Heart Rate", UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb").assignedName)
        assertNull(UUID.fromString("0000180d-1234-1000-8000-00805f9b34fb").assignedName)
    }

    @Test
    fun properties_includeAllSetFlags() {
        val characteristic = GattCharacteristic(UUID.randomUUID(), 0xff)
        assertEquals(
            listOf("BROADCAST", "READ", "WRITE NO RESPONSE", "WRITE", "NOTIFY", "INDICATE",
                "SIGNED WRITE", "EXTENDED"),
            characteristic.propertyNames
        )
        assertTrue(characteristic.copy(properties = 0).propertyNames.isEmpty())
    }
}
