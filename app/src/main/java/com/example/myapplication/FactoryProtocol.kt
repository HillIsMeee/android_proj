package com.example.myapplication

import androidx.annotation.StringRes
import java.util.Locale
import java.util.UUID

// G32 factory test interface: 0x5500 service, 0x5501 write-without-response / notify channel.
internal val factoryServiceUuid: UUID = UUID.fromString("00005500-0000-1000-8000-00805f9b34fb")
internal val factoryCharacteristicUuid: UUID = UUID.fromString("00005501-0000-1000-8000-00805f9b34fb")

internal val GattCharacteristicId.isFactory: Boolean
    get() = serviceUuid == factoryServiceUuid && uuid == factoryCharacteristicUuid

internal const val FACTORY_CMD_LEN = 6
internal const val FACTORY_STATUS_LEN = 2

internal const val FACTORY_STATUS_OK = "OK"
internal const val FACTORY_STATUS_NO = "NO"
internal const val FACTORY_STATUS_ER = "ER"

internal val FACTORY_STATUSES = setOf(FACTORY_STATUS_OK, FACTORY_STATUS_NO, FACTORY_STATUS_ER)

internal val FACTORY_MANUAL_PASS = FACTORY_STATUS_OK.encodeToByteArray()
internal val FACTORY_MANUAL_FAIL = FACTORY_STATUS_NO.encodeToByteArray()

internal const val FACTORY_CMD_REGISTER = "BFSreg"
internal const val FACTORY_CMD_QUERY = "BFSqry"
internal const val FACTORY_CMD_SUMMARY = "BFSend"
internal const val FACTORY_CMD_EXIT = "BFSext"

internal const val FACTORY_MANUAL_PROMPT_DELAY_MS = 500L

internal enum class FactoryItemState {
    NotRun, Running, AwaitingManual, Pass, Fail, Timeout, Unsupported, Pending
}

internal enum class FactoryLogKind { Tx, Rx, Info, Error }

internal data class FactoryLogEntry(
    val time: String,
    val kind: FactoryLogKind,
    val text: String,
    val rawText: String? = null
)

internal data class FactoryTestItem(
    val id: Int,
    @param:StringRes val name: Int,
    val beginCmd: String,
    val endCmd: String,
    val manual: Boolean = false,
    val longRun: Boolean = false,
    val operatorTag: Boolean = false,
    val timeoutMs: Long = 0L,
    @param:StringRes val hint: Int? = null
)

// Order and ids match the firmware e_ble_ft_item_t. 温控 (id 6) is intentionally omitted.
internal val factoryItems: List<FactoryTestItem> = listOf(
    FactoryTestItem(0, R.string.factory_item_gsensor, "BFgsrb", "BFgsre", timeoutMs = 12_000),
    FactoryTestItem(1, R.string.factory_item_motor, "BFmotb", "BFmote", manual = true),
    FactoryTestItem(2, R.string.factory_item_hr_black, "BFhrkb", "BFhrke", timeoutMs = 10_000),
    FactoryTestItem(3, R.string.factory_item_hr_gray, "BFhrgb", "BFhrge", timeoutMs = 10_000),
    FactoryTestItem(4, R.string.factory_item_hr_air, "BFhrab", "BFhrae", timeoutMs = 24_000),
    FactoryTestItem(5, R.string.factory_item_hr_live, "BFhrlb", "BFhrle", timeoutMs = 24_000),
    FactoryTestItem(7, R.string.factory_item_lcd, "BFlcdb", "BFlcde", manual = true),
    FactoryTestItem(
        8, R.string.factory_item_key, "BFkeyb", "BFkeye",
        operatorTag = true, timeoutMs = 32_000, hint = R.string.factory_hint_key
    ),
    FactoryTestItem(9, R.string.factory_item_aging, "BFagnb", "BFagne", longRun = true),
    FactoryTestItem(10, R.string.factory_item_rest, "BFstwb", "BFstwe", longRun = true)
)

internal val factoryItemByBegin: Map<String, FactoryTestItem> = factoryItems.associateBy { it.beginCmd }
internal val factoryItemByEnd: Map<String, FactoryTestItem> = factoryItems.associateBy { it.endCmd }

internal fun factoryItemSupported(item: FactoryTestItem, bitmap: Int): Boolean =
    (bitmap shr item.id) and 1 != 0

// Downlink frame: CMD[6] (ASCII, space padded) | DATA[n].
internal fun buildFactoryFrame(cmd: String, data: ByteArray = ByteArray(0)): ByteArray {
    val cmdBytes = cmd.encodeToByteArray()
    val frame = ByteArray(FACTORY_CMD_LEN + data.size)
    val copy = minOf(cmdBytes.size, FACTORY_CMD_LEN)
    cmdBytes.copyInto(frame, 0, 0, copy)
    for (i in copy until FACTORY_CMD_LEN) frame[i] = ' '.code.toByte()
    data.copyInto(frame, FACTORY_CMD_LEN)
    return frame
}

internal data class FactoryFrame(
    val cmd: String,
    val status: String,
    val data: ByteArray,
    val raw: ByteArray
) {
    val ok: Boolean get() = status == FACTORY_STATUS_OK
    val itemId: Int
        get() = (factoryItemByBegin[cmd] ?: factoryItemByEnd[cmd])?.id ?: -1
}

private val factoryExpectedDataLength = mapOf(
    "BFgsre" to 12,
    "BFhrke" to 28,
    "BFhrge" to 28,
    "BFhrle" to 4,
    "BFkeye" to 1,
    "BFagne" to 8,
    "BFstwe" to 8,
    "BFtmpe" to 2,
    "BFSqry" to 2
)

// Reassembles uplink frames across notification chunks and resynchronises on "BF".
internal class FactoryFrameParser {
    private var pending = ByteArray(0)

    fun append(chunk: ByteArray): List<FactoryFrame> {
        if (chunk.isEmpty()) return emptyList()
        pending += chunk
        val frames = ArrayList<FactoryFrame>()
        var pos = 0
        while (pos < pending.size) {
            if (pending.size - pos < 2) break
            if (!(pending[pos] == 'B'.code.toByte() && pending[pos + 1] == 'F'.code.toByte())) {
                pos++
                continue
            }
            if (pending.size - pos < FACTORY_CMD_LEN + FACTORY_STATUS_LEN) break
            if (!isFactoryPrintable(pending, pos, FACTORY_CMD_LEN)) {
                pos++
                continue
            }
            val cmd = pending.decodeToString(pos, pos + FACTORY_CMD_LEN)
            val head = pending.decodeToString(pos + FACTORY_CMD_LEN, pos + FACTORY_CMD_LEN + FACTORY_STATUS_LEN)
            val available = pending.size - pos

            // BFhrae may omit the 2-byte status: 6-byte cmd + 12-byte data = 18 bytes.
            if (cmd == "BFhrae") {
                when {
                    head in FACTORY_STATUSES -> {
                        if (available < 20) break
                        frames += FactoryFrame(
                            cmd, head,
                            pending.copyOfRange(pos + 8, pos + 20),
                            pending.copyOfRange(pos, pos + 20)
                        )
                        pos += 20
                    }
                    available < 18 -> break
                    else -> {
                        frames += FactoryFrame(
                            cmd, "",
                            pending.copyOfRange(pos + 6, pos + 18),
                            pending.copyOfRange(pos, pos + 18)
                        )
                        pos += 18
                    }
                }
                continue
            }

            if (head !in FACTORY_STATUSES) {
                pos++
                continue
            }
            val expectedData = factoryExpectedDataLength[cmd]
            if (expectedData != null) {
                val total = FACTORY_CMD_LEN + FACTORY_STATUS_LEN + expectedData
                if (available < total && !(head == FACTORY_STATUS_NO && available == 8)) break
                val length = if (available >= total) total else 8
                frames += FactoryFrame(
                    cmd, head,
                    pending.copyOfRange(pos + 8, pos + length),
                    pending.copyOfRange(pos, pos + length)
                )
                pos += length
                continue
            }
            frames += FactoryFrame(
                cmd, head,
                ByteArray(0),
                pending.copyOfRange(pos, pos + 8)
            )
            pos += 8
        }
        pending = if (pos >= pending.size) ByteArray(0) else pending.copyOfRange(pos, pending.size)
        return frames
    }

    private fun isFactoryPrintable(buffer: ByteArray, offset: Int, length: Int): Boolean {
        for (i in 0 until length) {
            val c = buffer[offset + i].toInt() and 0xFF
            if (c < 0x20 || c > 0x7E) return false
        }
        return true
    }
}

internal sealed interface FactoryData {
    data class Gsensor(val x: Int, val y: Int, val z: Int, val cx: Int, val cy: Int, val cz: Int) : FactoryData
    data class HeartBlock(
        val threshold: Int, val green0: Int, val red0: Int, val ir0: Int,
        val green1: Int, val red1: Int, val ir1: Int
    ) : FactoryData
    data class HeartAir(val offset0: Int, val offset1: Int, val base0: Int, val base1: Int, val diff: Int) : FactoryData
    data class HeartLive(val clothDiff: Int) : FactoryData
    data class Key(val count: Int) : FactoryData
    data class LongRun(val elapsed: Long, val target: Long) : FactoryData
    data class Raw(val hex: String) : FactoryData
}

private fun ByteArray.i16be(off: Int): Int {
    val value = ((this[off].toInt() and 0xFF) shl 8) or (this[off + 1].toInt() and 0xFF)
    return value.toShort().toInt()
}

private fun ByteArray.i32be(off: Int): Int {
    return ((this[off].toInt() and 0xFF) shl 24) or
        ((this[off + 1].toInt() and 0xFF) shl 16) or
        ((this[off + 2].toInt() and 0xFF) shl 8) or
        (this[off + 3].toInt() and 0xFF)
}

private fun ByteArray.u32be(off: Int): Long = i32be(off).toLong() and 0xFFFFFFFFL

internal fun parseFactoryData(itemId: Int, data: ByteArray): FactoryData? = try {
    when {
        itemId == 0 && data.size >= 12 -> FactoryData.Gsensor(
            data.i16be(0), data.i16be(2), data.i16be(4),
            data.i16be(6), data.i16be(8), data.i16be(10)
        )
        itemId in 2..3 && data.size >= 28 -> FactoryData.HeartBlock(
            data.i32be(0), data.i32be(4), data.i32be(8), data.i32be(12),
            data.i32be(16), data.i32be(20), data.i32be(24)
        )
        itemId == 4 && data.size >= 12 -> FactoryData.HeartAir(
            data.i16be(0), data.i16be(2), data.i16be(4), data.i16be(6), data.i32be(8)
        )
        itemId == 5 && data.size >= 4 -> FactoryData.HeartLive(data.i32be(0))
        itemId == 8 && data.size >= 1 -> FactoryData.Key(data[0].toInt() and 0xFF)
        itemId in 9..10 && data.size >= 8 -> FactoryData.LongRun(data.u32be(0), data.u32be(4))
        data.isNotEmpty() -> FactoryData.Raw(data.hexDump())
        else -> null
    }
} catch (_: IndexOutOfBoundsException) {
    if (data.isNotEmpty()) FactoryData.Raw(data.hexDump()) else null
}

internal fun formatFactoryData(itemId: Int, data: ByteArray, texts: FactoryTextProvider): String {
    return when (val parsed = parseFactoryData(itemId, data)) {
        is FactoryData.Gsensor -> texts.text(
            R.string.factory_data_gsensor, parsed.x, parsed.y, parsed.z,
            parsed.cx, parsed.cy, parsed.cz
        )
        is FactoryData.HeartBlock -> texts.text(
            R.string.factory_data_heart_block,
            parsed.threshold, parsed.green0, parsed.red0, parsed.ir0,
            parsed.green1, parsed.red1, parsed.ir1
        )
        is FactoryData.HeartAir -> texts.text(
            R.string.factory_data_heart_air,
            parsed.offset0, parsed.offset1, parsed.base0, parsed.base1, parsed.diff
        )
        is FactoryData.HeartLive -> texts.text(R.string.factory_data_heart_live, parsed.clothDiff)
        is FactoryData.Key -> texts.text(R.string.factory_data_key, parsed.count)
        is FactoryData.LongRun -> texts.text(
            R.string.factory_data_long_run,
            formatFactoryDuration(parsed.elapsed), formatFactoryDuration(parsed.target)
        )
        is FactoryData.Raw -> texts.text(R.string.factory_data_raw, parsed.hex)
        null -> ""
    }
}

internal fun formatFactoryDuration(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%dh%02dm", h, m)
    else String.format(Locale.US, "%dm%02ds", m, s)
}

// Printable ASCII kept as-is; other bytes rendered as \xNN (matches the PC tool log).
internal fun factoryAsciiText(data: ByteArray): String = buildString {
    for (b in data) {
        val v = b.toInt() and 0xFF
        if (v in 0x20..0x7E) append(v.toChar())
        else append(String.format(Locale.US, "\\x%02X", v))
    }
}

internal fun factoryPassCount(states: Map<Int, FactoryItemState>): Int =
    factoryItems.count { states[it.id] == FactoryItemState.Pass }

internal fun factoryJudgedCount(states: Map<Int, FactoryItemState>): Int =
    factoryItems.count { !it.longRun && states[it.id] != FactoryItemState.Unsupported }

internal interface FactoryTextProvider {
    fun itemName(item: FactoryTestItem): String
    fun statusName(status: String): String
    fun text(@StringRes id: Int, vararg args: Any): String
    fun describeData(itemId: Int, data: ByteArray): String
}

// State machine matching G32_Factory_Tool_Py/test_runner.py, without BFSqry/single-round automation.
internal class FactoryRunner(
    private val texts: FactoryTextProvider,
    private val send: (ByteArray) -> Unit,
    private val nowMs: () -> Long,
    private val onChanged: () -> Unit,
    private val onLog: (kind: FactoryLogKind, text: String, rawText: String?) -> Unit
) {
    private val states = factoryItems.associate { it.id to FactoryItemState.NotRun }.toMutableMap()
    private val details = factoryItems.associate { it.id to "" }.toMutableMap()

    var running: Boolean = false
        private set
    var currentItemId: Int? = null
        private set
    private var current: FactoryTestItem? = null
    private var bitmap = 0xFFFF
    private var queue: List<Int> = emptyList()
    private var queuePos = 0
    private var manualWaiting = false
    private var manualPromptAt = 0L
    private var deadline = 0L
    private var awaitingEnd: FactoryTestItem? = null

    fun stateOf(itemId: Int): FactoryItemState = states[itemId] ?: FactoryItemState.NotRun
    fun detailOf(itemId: Int): String = details[itemId] ?: ""

    fun runOne(itemId: Int) {
        if (running) {
            log(FactoryLogKind.Info, texts.text(R.string.factory_log_busy))
            return
        }
        val item = factoryItems.firstOrNull { it.id == itemId } ?: return
        states[item.id] = FactoryItemState.NotRun
        details[item.id] = ""
        queue = listOf(item.id)
        queuePos = 0
        current = null
        manualWaiting = false
        manualPromptAt = 0L
        deadline = 0L
        awaitingEnd = null
        running = true
        log(FactoryLogKind.Info, texts.text(R.string.factory_log_retest, texts.itemName(item)))
        beginItem(item)
    }

    fun stop() = stopInternal(sendEnd = true)

    fun onDisconnected() {
        val item = current
        if (item != null && running) {
            setState(item.id, FactoryItemState.Fail, texts.text(R.string.factory_detail_disconnected))
        }
        deadline = 0L
        manualPromptAt = 0L
        manualWaiting = false
        awaitingEnd = null
        running = false
        current = null
        currentItemId = null
        queue = emptyList()
        queuePos = 0
        notifyChanged()
    }

    private fun stopInternal(sendEnd: Boolean) {
        deadline = 0L
        awaitingEnd = null
        val item = current
        if (item != null && running) {
            if (sendEnd) {
                if (item.manual) {
                    sendCommand(item.endCmd, FACTORY_MANUAL_FAIL)
                    setState(item.id, FactoryItemState.Fail, texts.text(R.string.factory_detail_stopped))
                } else {
                    sendCommand(item.endCmd)
                    awaitingEnd = item
                    setState(item.id, stateOf(item.id), texts.text(R.string.factory_detail_stopped))
                }
            }
        }
        running = false
        manualWaiting = false
        manualPromptAt = 0L
        current = null
        currentItemId = null
        queue = emptyList()
        queuePos = 0
        log(FactoryLogKind.Info, texts.text(R.string.factory_log_stopped))
        notifyChanged()
    }

    fun reset() {
        if (running) stopInternal(sendEnd = true)
        for (item in factoryItems) {
            states[item.id] = FactoryItemState.NotRun
            details[item.id] = ""
        }
        bitmap = 0xFFFF
        awaitingEnd = null
        deadline = 0L
        manualPromptAt = 0L
        manualWaiting = false
        queue = emptyList()
        queuePos = 0
        current = null
        currentItemId = null
        running = false
        notifyChanged()
    }

    fun requestRegister() = sendCommand(FACTORY_CMD_REGISTER)
    fun requestSummary() = sendCommand(FACTORY_CMD_SUMMARY)
    fun requestExit() = sendCommand(FACTORY_CMD_EXIT)

    fun submitManual(passed: Boolean) {
        val item = current ?: return
        if (!manualWaiting) return
        manualWaiting = false
        manualPromptAt = 0L
        sendCommand(item.endCmd, if (passed) FACTORY_MANUAL_PASS else FACTORY_MANUAL_FAIL)
        finish(
            item,
            if (passed) FactoryItemState.Pass else FactoryItemState.Fail,
            texts.text(if (passed) R.string.factory_detail_manual_pass else R.string.factory_detail_manual_fail)
        )
    }

    fun tick() {
        val now = nowMs()
        if (deadline != 0L && now > deadline) {
            deadline = 0L
            val item = current
            if (item != null) {
                log(FactoryLogKind.Info, texts.text(R.string.factory_log_host_timeout, texts.itemName(item)))
                finish(item, FactoryItemState.Timeout, texts.text(R.string.factory_detail_host_timeout))
                return
            }
        }
        val promptAt = manualPromptAt
        if (promptAt != 0L && now >= promptAt) {
            manualPromptAt = 0L
            val item = current
            if (item != null && manualWaiting) {
                setState(item.id, FactoryItemState.AwaitingManual, texts.text(R.string.factory_detail_waiting_manual))
            }
        }
    }

    fun handleFrame(frame: FactoryFrame) {
        when (frame.cmd) {
            FACTORY_CMD_REGISTER -> {
                log(FactoryLogKind.Info, texts.text(R.string.factory_log_register_reply, texts.statusName(frame.status)))
                return
            }
            FACTORY_CMD_QUERY -> {
                if (frame.data.size >= 2) {
                    bitmap = ((frame.data[0].toInt() and 0xFF) shl 8) or (frame.data[1].toInt() and 0xFF)
                    log(
                        FactoryLogKind.Info,
                        texts.text(
                            R.string.factory_log_bitmap,
                            String.format(Locale.US, "%04X", bitmap),
                            Integer.bitCount(bitmap)
                        )
                    )
                    markUnsupported()
                } else {
                    log(FactoryLogKind.Info, texts.text(R.string.factory_log_query_no_bitmap, texts.statusName(frame.status)))
                }
                return
            }
            FACTORY_CMD_SUMMARY -> {
                log(FactoryLogKind.Info, texts.text(R.string.factory_log_summary_reply, texts.statusName(frame.status)))
                return
            }
            FACTORY_CMD_EXIT -> {
                log(FactoryLogKind.Info, texts.text(R.string.factory_log_exit_reply, texts.statusName(frame.status)))
                return
            }
        }

        val item = current
        if (item == null) {
            val waiting = awaitingEnd
            if (waiting != null && frame.cmd == waiting.endCmd) {
                awaitingEnd = null
                if (waiting.manual) {
                    log(
                        FactoryLogKind.Info,
                        texts.text(R.string.factory_log_manual_receipt, texts.itemName(waiting), texts.statusName(frame.status))
                    )
                    return
                }
                val desc = texts.describeData(waiting.id, frame.data)
                log(
                    FactoryLogKind.Info,
                    texts.text(
                        R.string.factory_log_stopped_result,
                        texts.itemName(waiting), texts.statusName(frame.status), desc
                    )
                )
                setState(waiting.id, if (frame.ok) FactoryItemState.Pass else FactoryItemState.Fail, desc)
                return
            }
            log(FactoryLogKind.Info, texts.text(R.string.factory_log_unrelated, frame.cmd, texts.statusName(frame.status)))
            return
        }

        if (frame.cmd == item.beginCmd && frame.status == FACTORY_STATUS_NO) {
            markNoItem(item)
            return
        }

        if (frame.cmd == item.endCmd) {
            val desc = texts.describeData(item.id, frame.data)
            if (item.manual) return
            log(
                FactoryLogKind.Info,
                texts.text(
                    R.string.factory_log_item_done,
                    texts.itemName(item),
                    texts.statusName(frame.status)
                )
            )
            when {
                frame.status.isEmpty() -> finish(item, FactoryItemState.Pass, desc)
                frame.ok -> finish(item, FactoryItemState.Pass, desc)
                frame.status == FACTORY_STATUS_NO -> finish(item, FactoryItemState.Fail, desc)
                else -> finish(
                    item,
                    FactoryItemState.Fail,
                    texts.text(R.string.factory_detail_er, desc).trim()
                )
            }
            return
        }

        log(
            FactoryLogKind.Info,
            texts.text(R.string.factory_log_non_current, frame.cmd, texts.statusName(frame.status))
        )
    }

    fun passCount(): Int = factoryPassCount(states)
    fun judgedCount(): Int = factoryJudgedCount(states)

    private fun beginItem(item: FactoryTestItem) {
        current = item
        currentItemId = item.id
        manualWaiting = false
        manualPromptAt = 0L
        deadline = 0L
        awaitingEnd = null
        setState(item.id, FactoryItemState.Running, texts.text(R.string.factory_detail_sent))
        log(FactoryLogKind.Info, texts.text(R.string.factory_log_item, texts.itemName(item)))
        sendCommand(item.beginCmd, if (item.longRun) "0".encodeToByteArray() else ByteArray(0))
        when {
            item.longRun -> setState(item.id, FactoryItemState.Pending, texts.text(R.string.factory_detail_started))
            item.manual -> {
                manualWaiting = true
                manualPromptAt = nowMs() + FACTORY_MANUAL_PROMPT_DELAY_MS
            }
            item.timeoutMs > 0 -> deadline = nowMs() + item.timeoutMs
        }
        notifyChanged()
    }

    private fun markNoItem(item: FactoryTestItem) {
        deadline = 0L
        manualWaiting = false
        manualPromptAt = 0L
        log(FactoryLogKind.Info, texts.text(R.string.factory_log_unsupported, texts.itemName(item)))
        setState(item.id, FactoryItemState.Unsupported, texts.text(R.string.factory_detail_no_item))
        current = null
        currentItemId = null
        queuePos++
        startNext()
    }

    private fun startNext() {
        while (queuePos < queue.size) {
            val item = factoryItems.firstOrNull { it.id == queue[queuePos] } ?: break
            if (!factoryItemSupported(item, bitmap)) {
                setState(item.id, FactoryItemState.Unsupported, texts.text(R.string.factory_detail_no_item))
                queuePos++
                continue
            }
            beginItem(item)
            return
        }
        running = false
        current = null
        currentItemId = null
        deadline = 0L
        notifyChanged()
    }

    private fun finish(item: FactoryTestItem, state: FactoryItemState, detail: String) {
        deadline = 0L
        manualPromptAt = 0L
        manualWaiting = false
        setState(item.id, state, detail)
        current = null
        currentItemId = null
        queuePos++
        startNext()
    }

    private fun markUnsupported() {
        for (item in factoryItems) {
            if (stateOf(item.id) == FactoryItemState.NotRun && !factoryItemSupported(item, bitmap)) {
                setState(item.id, FactoryItemState.Unsupported, texts.text(R.string.factory_detail_no_item))
            }
        }
    }

    private fun setState(itemId: Int, state: FactoryItemState, detail: String) {
        val changed = states[itemId] != state || details[itemId] != detail
        states[itemId] = state
        details[itemId] = detail
        if (changed) notifyChanged()
    }

    private fun notifyChanged() = onChanged()

    private fun sendCommand(cmd: String, data: ByteArray = ByteArray(0)) {
        val frame = buildFactoryFrame(cmd, data)
        val cmdText = frame.copyOfRange(0, FACTORY_CMD_LEN).decodeToString()
        log(FactoryLogKind.Tx, "▶ $cmdText", txRawText(frame, cmdText))
        send(frame)
    }

    private fun txRawText(frame: ByteArray, cmd: String): String {
        val tail = frame.copyOfRange(FACTORY_CMD_LEN, frame.size)
        val tailText = if (tail.size == FACTORY_STATUS_LEN) tail.decodeToString() else ""
        val item = factoryItemByEnd[cmd]
        return if (tailText in FACTORY_STATUSES && (cmd == FACTORY_CMD_REGISTER || item?.manual == true)) {
            cmd + tailText
        } else {
            "[" + frame.hexDump() + "]"
        }
    }

    private fun log(kind: FactoryLogKind, message: String, rawText: String? = null) {
        onLog(kind, message, rawText)
    }
}
