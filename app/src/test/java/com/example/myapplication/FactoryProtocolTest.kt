package com.example.myapplication

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private object FakeFactoryTexts : FactoryTextProvider {
    override fun itemName(item: FactoryTestItem): String = "item${item.id}"

    override fun statusName(status: String): String = when (status) {
        FACTORY_STATUS_OK -> "pass"
        FACTORY_STATUS_NO -> "fail"
        FACTORY_STATUS_ER -> "er"
        else -> "none"
    }

    override fun text(id: Int, vararg args: Any): String =
        args.joinToString(",") { it.toString() } + "#$id"

    override fun describeData(itemId: Int, data: ByteArray): String =
        formatFactoryData(itemId, data, this)
}

private fun responseFrame(cmd: String, status: String, data: ByteArray = ByteArray(0)): FactoryFrame {
    val raw = cmd.encodeToByteArray() + status.encodeToByteArray() + data
    return FactoryFrame(cmd, status, data, raw)
}

private class RunnerHarness {
    var now = 0L
    val sent = mutableListOf<ByteArray>()
    val logs = mutableListOf<Triple<FactoryLogKind, String, String?>>()
    val runner = FactoryRunner(
        texts = FakeFactoryTexts,
        send = { sent += it },
        nowMs = { now },
        onChanged = {},
        onLog = { kind, text, raw -> logs += Triple(kind, text, raw) }
    )
}

class FactoryProtocolTest {
    @Test
    fun factoryItems_skipTemperatureAndKeepFirmwareIds() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 7, 8, 9, 10), factoryItems.map { it.id })
        assertTrue(factoryItems.none { it.id == 6 })
        assertEquals("BFgsrb", factoryItems.first { it.id == 0 }.beginCmd)
        assertEquals("BFhrae", factoryItems.first { it.id == 4 }.endCmd)
        assertEquals("BFlcde", factoryItems.first { it.id == 7 }.endCmd)
        assertEquals("BFstwe", factoryItems.first { it.id == 10 }.endCmd)
    }

    @Test
    fun buildFrame_padsCommandAndAppendsData() {
        assertArrayEquals("BFmotb".encodeToByteArray(), buildFactoryFrame("BFmotb"))
        assertArrayEquals(
            "BFSregOK".encodeToByteArray(),
            buildFactoryFrame("BFSreg", "OK".encodeToByteArray())
        )
        assertArrayEquals("BFagnb0".encodeToByteArray(), buildFactoryFrame("BFagnb", "0".encodeToByteArray()))
    }

    @Test
    fun parser_reassemblesSplitFrameAndStatuslessAirFrame() {
        val data = ByteArray(12) { (0x30 + it).toByte() }
        val raw = "BFgsre".encodeToByteArray() + "OK".encodeToByteArray() + data
        val parser = FactoryFrameParser()
        assertTrue(parser.append(raw.copyOfRange(0, 5)).isEmpty())
        val frames = parser.append(raw.copyOfRange(5, raw.size))
        assertEquals(1, frames.size)
        assertEquals("BFgsre", frames[0].cmd)
        assertEquals("OK", frames[0].status)
        assertArrayEquals(data, frames[0].data)

        val airData = ByteArray(12) { it.toByte() }
        val airRaw = "BFhrae".encodeToByteArray() + airData
        val airFrames = parser.append(airRaw)
        assertEquals(1, airFrames.size)
        assertEquals("BFhrae", airFrames[0].cmd)
        assertEquals("", airFrames[0].status)
        assertArrayEquals(airData, airFrames[0].data)
    }

    @Test
    fun parser_handlesMultipleFramesAndNoise() {
        val parser = FactoryFrameParser()
        val no = responseFrame("BFmotb", "NO").raw
        val ok = responseFrame("BFSreg", "OK").raw
        val frames = parser.append(byteArrayOf(0x00, 0x7F) + no + ok)
        assertEquals(listOf("BFmotb", "BFSreg"), frames.map { it.cmd })
        assertEquals(listOf("NO", "OK"), frames.map { it.status })
    }

    @Test
    fun parseFactoryData_decodesEachPayload() {
        fun i16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
        fun i32(v: Int) = byteArrayOf(
            (v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte()
        )

        val gsensor = parseFactoryData(0, i16(1) + i16(-2) + i16(3) + i16(4) + i16(5) + i16(6))
        assertEquals(FactoryData.Gsensor(1, -2, 3, 4, 5, 6), gsensor)

        val block = parseFactoryData(2, i32(10) + i32(1) + i32(2) + i32(3) + i32(4) + i32(5) + i32(6))
        assertEquals(FactoryData.HeartBlock(10, 1, 2, 3, 4, 5, 6), block)

        val air = parseFactoryData(4, i16(1) + i16(2) + i16(3) + i16(4) + i32(5))
        assertEquals(FactoryData.HeartAir(1, 2, 3, 4, 5), air)

        assertEquals(FactoryData.HeartLive(42), parseFactoryData(5, i32(42)))
        assertEquals(FactoryData.Key(2), parseFactoryData(8, byteArrayOf(2)))
        assertEquals(FactoryData.LongRun(3600, 86400), parseFactoryData(9, i32(3600) + i32(86400)))
        assertTrue(parseFactoryData(0, byteArrayOf(1, 2)) is FactoryData.Raw)
        assertEquals("1h00m", formatFactoryDuration(3600))
        assertEquals("5m02s", formatFactoryDuration(302))
    }

    @Test
    fun runner_singleAutoItem_passesOnEndFrame() {
        val h = RunnerHarness()
        h.runner.runOne(0)
        assertTrue(h.runner.running)
        assertEquals(0, h.runner.currentItemId)
        assertEquals(FactoryItemState.Running, h.runner.stateOf(0))
        assertArrayEquals("BFgsrb".encodeToByteArray(), h.sent.single())

        val data = ByteArray(12) { 1 }
        h.runner.handleFrame(responseFrame("BFgsre", "OK", data))
        assertFalse(h.runner.running)
        assertEquals(FactoryItemState.Pass, h.runner.stateOf(0))
        assertEquals(1, h.runner.passCount())
        assertEquals(8, h.runner.judgedCount())
    }

    @Test
    fun runner_autoItem_timesOutWithoutReply() {
        val h = RunnerHarness()
        h.runner.runOne(2)
        h.now = 9_999
        h.runner.tick()
        assertEquals(FactoryItemState.Running, h.runner.stateOf(2))
        h.now = 10_001
        h.runner.tick()
        assertEquals(FactoryItemState.Timeout, h.runner.stateOf(2))
        assertFalse(h.runner.running)
    }

    @Test
    fun runner_manualItem_waitsPromptThenSendsJudgement() {
        val h = RunnerHarness()
        h.runner.runOne(1)
        assertArrayEquals("BFmotb".encodeToByteArray(), h.sent.single())
        h.now = 499
        h.runner.tick()
        assertEquals(FactoryItemState.Running, h.runner.stateOf(1))
        h.now = 500
        h.runner.tick()
        assertEquals(FactoryItemState.AwaitingManual, h.runner.stateOf(1))

        h.runner.submitManual(true)
        assertArrayEquals("BFmoteOK".encodeToByteArray(), h.sent.last())
        assertEquals(FactoryItemState.Pass, h.runner.stateOf(1))
        assertFalse(h.runner.running)
    }

    @Test
    fun runner_manualItem_canFail() {
        val h = RunnerHarness()
        h.runner.runOne(7)
        h.now = 600
        h.runner.tick()
        h.runner.submitManual(false)
        assertArrayEquals("BFlcdeNO".encodeToByteArray(), h.sent.last())
        assertEquals(FactoryItemState.Fail, h.runner.stateOf(7))
    }

    @Test
    fun runner_beginNo_marksItemUnsupported() {
        val h = RunnerHarness()
        h.runner.runOne(1)
        h.runner.handleFrame(responseFrame("BFmotb", "NO"))
        assertEquals(FactoryItemState.Unsupported, h.runner.stateOf(1))
        assertFalse(h.runner.running)
        assertEquals(7, h.runner.judgedCount())
    }

    @Test
    fun runner_longRun_sendsGearByteAndStopWaitsForEnd() {
        val h = RunnerHarness()
        h.runner.runOne(9)
        assertArrayEquals("BFagnb0".encodeToByteArray(), h.sent.single())
        assertEquals(FactoryItemState.Pending, h.runner.stateOf(9))

        h.runner.stop()
        assertArrayEquals("BFagne".encodeToByteArray(), h.sent.last())
        assertFalse(h.runner.running)
        val data = byteArrayOf(0, 0, 0, 10, 0, 0, 0, 100)
        h.runner.handleFrame(responseFrame("BFagne", "ER", data))
        assertEquals(FactoryItemState.Fail, h.runner.stateOf(9))
    }

    @Test
    fun runner_systemCommandsAndReset() {
        val h = RunnerHarness()
        h.runner.requestRegister()
        h.runner.requestSummary()
        h.runner.requestExit()
        assertEquals(
            listOf("BFSreg", "BFSend", "BFSext"),
            h.sent.map { it.decodeToString() }
        )
        h.runner.runOne(0)
        h.runner.handleFrame(responseFrame("BFgsre", "OK", ByteArray(12)))
        assertEquals(1, h.runner.passCount())
        h.runner.reset()
        assertEquals(FactoryItemState.NotRun, h.runner.stateOf(0))
        assertEquals(0, h.runner.passCount())
    }
}
