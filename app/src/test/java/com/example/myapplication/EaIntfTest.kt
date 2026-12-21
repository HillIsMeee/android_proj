package com.example.myapplication

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class EaIntfTest {
    @Test
    fun memoryRequest_matchesPb8801WireLayout() {
        val frame = eaIntfFrame(
            EA_DEBUG_PB_ID,
            EaDebugRequest(EaDebugOp.MemoryLog, 0x20000000L, 16L).encodeProto()
        )
        assertEquals("EA 0C 00 23 00 08 01 10 80 80 80 80 02 18 10 EF", frame.hexDump())
    }

    @Test
    fun errorLogRequest_omitsZeroValuedProtobufFields() {
        val frame = eaIntfFrame(EA_DEBUG_PB_ID, EaDebugRequest(EaDebugOp.ErrorLog).encodeProto())
        assertEquals("EA 02 00 23 00 EF", frame.hexDump())
    }

    @Test
    fun response_reassemblesChunksWithLeadingGarbageAndSkipsUnknownFields() {
        val log = "done:air tp_result=0 air_diff=12"
        val payload = buildList {
            addAll(byteArrayOf(0x08, 0x01, 0x10, 0x00).toList()) // op=1, addr=0
            addAll(byteArrayOf(0x18, 0x10).toList()) // len=16
            addAll(byteArrayOf(0x48, 0x07).toList()) // unknown varint field 9
            add(0x22) // log field 4, wire type 2
            add(log.length.toByte())
            addAll(log.encodeToByteArray().toList())
        }.toByteArray()
        val frame = eaIntfFrame(EA_DEBUG_PB_ID, payload)
        val stream = EaIntfStream()
        val frames = mutableListOf<EaIntfFrame>()
        frames += stream.append(byteArrayOf(0x00, 0x7F, 0xEA.toByte()))
        frame.toList().chunked(7).forEach { frames += stream.append(it.toByteArray()) }

        val response = frames.single().toDebugResponse()
        assertNotNull(response)
        assertEquals(1, response!!.op)
        assertEquals(16L, response.memDataLen)
        assertEquals(log, response.log)
    }

    @Test
    fun truncatedFrame_waitsForRemainingBytes() {
        val frame = eaIntfFrame(EA_DEBUG_PB_ID, EaDebugRequest(EaDebugOp.ErrorLog).encodeProto())
        val stream = EaIntfStream()
        assertEquals(0, stream.append(frame.copyOfRange(0, frame.size - 1)).size)
        assertEquals(EA_DEBUG_PB_ID, stream.append(frame.copyOfRange(frame.size - 1, frame.size)).single().id)
    }

    @Test
    fun responseWithEmptyLog_decodesDefaults() {
        val frame = EaIntfFrame(EA_DEBUG_PB_ID, byteArrayOf(0x08, 0x04))
        val response = frame.toDebugResponse()
        assertEquals(4, response?.op)
        assertEquals("", response?.log)
        assertNull(EaIntfFrame(1, byteArrayOf(0x08, 0x04)).toDebugResponse())
    }

    @Test
    fun parseUInt32_acceptsHexAndDecimalAndRejectsOutOfRange() {
        assertEquals(0x20000000L, parseUInt32("0x20000000"))
        assertEquals(0x20000000L, parseUInt32("536870912"))
        assertEquals(0xFFFFFFFFL, parseUInt32("0xFFFFFFFF"))
        assertNull(parseUInt32("0x100000000"))
        assertNull(parseUInt32("-1"))
        assertNull(parseUInt32(""))
        assertNull(parseUInt32("xyz"))
    }

    @Test
    fun invalidFrameLength_resynchronizesOnNextHeader() {
        val good = eaIntfFrame(EA_DEBUG_PB_ID, EaDebugRequest(EaDebugOp.ErrorLog).encodeProto())
        val bad = byteArrayOf(0xEA.toByte(), 0x01, 0x00, 0x23, 0x00, 0xEF.toByte())
        val frames = EaIntfStream().append(bad + good)
        assertEquals(1, frames.size)
        assertArrayEquals(ByteArray(0), frames.single().payload)
    }

    @Test
    fun syncTimeRequest_matchesPb8801WireLayout() {
        val request = EaSyncTimeRequest(
            year = 2026, month = 12, day = 21, hour = 9, minute = 5, second = 30,
            hour24 = true, timeZone = EaTimeZone.East, timeZoneHour = 8, timeZoneMinute = 0
        )
        val frame = eaIntfFrame(EA_SYNC_TIME_PB_ID, request.encodeProto())
        assertEquals("EA 15 00 05 00 08 EA 0F 10 0C 18 15 20 09 28 05 30 1E 38 01 40 01 48 08 EF", frame.hexDump())
    }

    @Test
    fun syncTimeRequest_twelveHourAndZeroOffsetOmitZeroFields() {
        val request = EaSyncTimeRequest(
            year = 2026, month = 1, day = 1, hour = 0, minute = 0, second = 0,
            hour24 = false, timeZone = EaTimeZone.Zero, timeZoneHour = 0, timeZoneMinute = 0
        )
        val frame = eaIntfFrame(EA_SYNC_TIME_PB_ID, request.encodeProto())
        assertEquals("EA 09 00 05 00 08 EA 0F 10 01 18 01 EF", frame.hexDump())
    }

    @Test
    fun syncTimeRequestFromCalendar_derivesTimeZoneDirectionAndOffset() {
        val east = Calendar.getInstance(TimeZone.getTimeZone("GMT+05:30")).apply {
            set(2026, Calendar.MARCH, 8, 14, 7, 9)
        }
        val eastRequest = eaSyncTimeRequest(east, hour24 = true)
        assertEquals(2026, eastRequest.year)
        assertEquals(3, eastRequest.month)
        assertEquals(8, eastRequest.day)
        assertEquals(14, eastRequest.hour)
        assertEquals(7, eastRequest.minute)
        assertEquals(9, eastRequest.second)
        assertEquals(EaTimeZone.East, eastRequest.timeZone)
        assertEquals(5, eastRequest.timeZoneHour)
        assertEquals(30, eastRequest.timeZoneMinute)
        assertEquals("UTC+05:30", eastRequest.timeZoneLabel())

        val west = Calendar.getInstance(TimeZone.getTimeZone("GMT-04:00"))
        val westRequest = eaSyncTimeRequest(west, hour24 = false)
        assertEquals(EaTimeZone.West, westRequest.timeZone)
        assertEquals(4, westRequest.timeZoneHour)
        assertEquals(0, westRequest.timeZoneMinute)
        assertEquals("UTC-04:00", westRequest.timeZoneLabel())

        val zero = Calendar.getInstance(TimeZone.getTimeZone("GMT"))
        assertEquals(EaTimeZone.Zero, eaSyncTimeRequest(zero, hour24 = true).timeZone)
        assertEquals("UTC+00:00", eaSyncTimeRequest(zero, hour24 = true).timeZoneLabel())
    }

    @Test
    fun respondFrame_parsesRequestIdAndErrorCode() {
        val frame = EaIntfFrame(EA_RESPOND_PB_ID, byteArrayOf(0x08, 0x05, 0x10, 0x01))
        assertEquals(EaRespond(5, 1), frame.toRespond())
        assertEquals(EaRespond(5, 0), EaIntfFrame(EA_RESPOND_PB_ID, byteArrayOf(0x08, 0x05)).toRespond())
        assertNull(EaIntfFrame(EA_DEBUG_PB_ID, byteArrayOf(0x08, 0x05)).toRespond())
    }

    @Test
    fun daysInMonth_handlesLeapYears() {
        assertEquals(29, daysInMonth(2024, 2))
        assertEquals(28, daysInMonth(2026, 2))
        assertEquals(31, daysInMonth(2026, 12))
        assertEquals(30, daysInMonth(2026, 4))
    }

    @Test
    fun entries_putSyncTimeBeforeId35() {
        assertEquals(listOf("id5", "id35"), eaIntfEntries.map { it.key })
    }

    @Test
    fun favorites_arePinnedInFavoriteOrderAndOthersKeepOriginalOrder() {
        val a = EaIntfEntry("a", R.string.ea_intf_id, R.string.ea_intf_pb)
        val b = EaIntfEntry("b", R.string.ea_intf_id, R.string.ea_intf_pb)
        val c = EaIntfEntry("c", R.string.ea_intf_id, R.string.ea_intf_pb)
        val entries = listOf(a, b, c)
        assertEquals(listOf(a, b, c), sortEaIntfEntries(entries, emptyList()))
        assertEquals(listOf(c, a, b), sortEaIntfEntries(entries, listOf("c")))
        assertEquals(listOf(c, a, b), sortEaIntfEntries(entries, listOf("c", "a")))
        assertEquals(listOf(c, a, b), sortEaIntfEntries(entries, listOf("c", "missing", "a")))
    }
}
