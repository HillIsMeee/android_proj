package com.example.myapplication

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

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
