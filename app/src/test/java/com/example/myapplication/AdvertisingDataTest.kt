package com.example.myapplication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvertisingDataTest {
    @Test
    fun parse_preservesRawOrderAndDecodesExampleFields() {
        val packet = "0201020A094732365F495445434809FF00076DFD8E7350A003030088"
        val fields = packet.hexToByteArray().parseAdvertisingFields()

        assertEquals(listOf(2, 10, 9, 3), fields.map { it.length })
        assertEquals(listOf(0x01, 0x09, 0xFF, 0x03), fields.map { it.type })
        assertEquals("G26_ITECH", fields[1].value.decodeToString())
        assertEquals(0x0700, fields[2].value.readAdUInt16(0))
        assertEquals("00076DFD8E7350A0", fields[2].value.toHexString(HexFormat.UpperCase))
        assertEquals("0x8800", fields[3].value.adUuid(0, fields[3].uuidWidth))
        assertTrue(fields.none { it.truncated })
    }

    @Test
    fun parse_stopsAtTerminatorAndRetainsDuplicateAndUnknownTypes() {
        val fields = "02DE0102DE0200020106".hexToByteArray().parseAdvertisingFields()
        assertEquals(listOf(0xDE, 0xDE), fields.map { it.type })
        assertEquals(listOf("01", "02"), fields.map { it.value.toHexString() })
        assertTrue(byteArrayOf(0).parseAdvertisingFields().isEmpty())
    }

    @Test
    fun parse_preservesPartialFieldsAndTreatsLengthAsUnsigned() {
        val fields = "02010680FF0007".hexToByteArray().parseAdvertisingFields()
        assertFalse(fields.first().truncated)
        val partial = fields.last()
        assertEquals(128, partial.length)
        assertEquals(0xFF, partial.type)
        assertEquals("0007", partial.value.toHexString())
        assertTrue(partial.truncated)

        val missingType = byteArrayOf(2).parseAdvertisingFields().single()
        assertNull(missingType.type)
        assertTrue(missingType.truncated)
    }

    @Test
    fun adUuid_decodes32And128BitLittleEndianValues() {
        assertEquals("0x89ABCDEF", "efcdab89".hexToByteArray().adUuid(0, 4))
        assertEquals(
            "00112233-4455-6677-8899-aabbccddeeff",
            "ffeeddccbbaa99887766554433221100".hexToByteArray().adUuid(0, 16)
        )
    }
}
