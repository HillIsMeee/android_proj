package com.example.myapplication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.UUID

class Jw01LogDecoderTest {
    @Test
    fun textLogs_reassembleSplitUtf8AndSeparateLines() {
        val decoder = Jw01LogDecoder()
        val prefix = "[18:19:00] " + "x".repeat(188)
        val upload = "${prefix}中文\r\npause_cnt:1; resume_cnt:2\n".encodeToByteArray()

        assertTrue(decoder.receive(upload.copyOfRange(0, 200)).isEmpty())
        assertEquals(listOf("${prefix}中文", "pause_cnt:1; resume_cnt:2"), decoder.receive(upload.copyOfRange(200, upload.size)))
        assertEquals(listOf("bat_val:89 vbat:4120"), decoder.receive("bat_val:89 vbat:4120".encodeToByteArray()))
    }

    @Test
    fun timestampedFrames_reassembleAt200BytesAndIgnoreMarkersInsideFields() {
        val decoder = Jw01LogDecoder()
        val upload = (1..6).fold(byteArrayOf()) { data, sequence -> data + timestampedFrame(sequence) }
        val first = decoder.receive(upload.copyOfRange(0, 200))
        val rest = decoder.receive(upload.copyOfRange(200, upload.size))

        assertEquals(5, first.size)
        assertEquals(1, rest.size)
        assertEquals((1..6).toList(), (first + rest).map { Regex("seq=(\\d+)").find(it)!!.groupValues[1].toInt() })
        assertTrue(rest.single().startsWith("HR=72 · UTC=1700000000"))
        assertTrue(rest.single().contains("PPG=(-12, 60143) · ACC=(-100, 1, 2)"))
        assertTrue(rest.single().endsWith("gdiff0=-6 · green_cur=9 · green_offset=10"))
    }

    @Test
    fun legacyFrames_decodeBothLengthsAndKeepUnrecognizedBytes() {
        val decoder = Jw01LogDecoder()
        val legacy = "EA5502480000007BFFFFFF900001FFFE0003090AEF".hexToByteArray()
        val samples = "EA6601FFFFFFFE0000EAFFFF9C00010002EF".hexToByteArray()

        assertEquals(listOf("HR=72 · seq=2 · PPG=(123, -112) · ACC=(1, -2, 3) · green_cur=9 · ir_cur=10"), decoder.receive(legacy))
        assertEquals(listOf("SpO₂ · seq=1 · PPG=(-2, 60159) · ACC=(-100, 1, 2)"), decoder.receive(samples))
        assertEquals(listOf("HEX FF 00"), decoder.receive(byteArrayOf(-1, 0)))
    }

    @Test
    fun gattTransfer_decodesOnlyTheJw01LogCharacteristicAsAStream() {
        val id = GattCharacteristicId(
            UUID.fromString("00006600-0000-1000-8000-00805f9b34fb"), 0,
            UUID.fromString("00006601-0000-1000-8000-00805f9b34fb"), 0
        )
        val log = GattTransfer(id)
        val generic = GattTransfer(id.copy(uuid = UUID.randomUUID()))
        val upload = "1\n2\n".encodeToByteArray()
        log.recordReceived(upload)
        generic.recordReceived(upload)
        generic.recordReceived(byteArrayOf(-1, 0))
        assertEquals(listOf("1", "2"), log.received.toList())
        assertEquals(listOf("1\n2\n", "HEX FF 00"), generic.received.toList())
    }

    private fun timestampedFrame(sequence: Int): ByteArray = ByteBuffer.allocate(36)
        .put(0xEA.toByte()).putInt(1_700_000_000).putShort(72).put(0x55).put(sequence.toByte())
        .putInt(-12).putInt(0xEA_EF).putShort(-100).putShort(1).putShort(2)
        .putInt(0xEF_EA).putInt(2).putShort(-6).put(9).put(10).put(0xEF.toByte()).array()
}
