package com.example.myapplication

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.UUID

// EA S8800 interface: 0x8800 service, 0x8801 write/notify channel carrying PB8801 frames.
internal val eaIntfServiceUuid: UUID = UUID.fromString("00008800-0000-1000-8000-00805f9b34fb")
internal val eaIntfCharacteristicUuid: UUID = UUID.fromString("00008801-0000-1000-8000-00805f9b34fb")

internal val GattCharacteristicId.isEaIntf: Boolean
    get() = serviceUuid == eaIntfServiceUuid && uuid == eaIntfCharacteristicUuid

internal const val EA_DEBUG_PB_ID = 35

private const val EA_FRAME_HEAD = 0xEA
private const val EA_FRAME_TAIL = 0xEF
private const val MAX_EA_FRAME_BYTES = 8192

internal enum class EaDebugOp(val code: Int, @param:StringRes val label: Int) {
    ErrorLog(0, R.string.ea_ops_error_log),
    MemoryLog(1, R.string.ea_ops_mem_log),
    HrLogOn(2, R.string.ea_ops_hr_log_on),
    HrLogOff(3, R.string.ea_ops_hr_log_off),
    ErrorDebug(4, R.string.ea_ops_error_debug);

    companion object {
        fun fromCode(code: Int): EaDebugOp? = entries.firstOrNull { it.code == code }
    }
}

// Request body of PB8801 id 35 (u8801_read_dev_debug).
internal data class EaDebugRequest(
    val eOps: Int,
    val memAddr: Long = 0,
    val memDataLen: Long = 0
) {
    constructor(op: EaDebugOp, memAddr: Long = 0, memDataLen: Long = 0) : this(op.code, memAddr, memDataLen)
}

// Response body of PB8801 id 35 (u8801_read_dev_debug).
internal data class EaDebugResponse(
    val op: Int,
    val memAddr: Long,
    val memDataLen: Long,
    val log: String
)

internal data class EaIntfFrame(val id: Int, val payload: ByteArray)

// PB8801 wire frame: EA | len(u16 LE, = payload + 2 for pb id) | pb_id(u16 LE) | payload | EF.
internal fun eaIntfFrame(pbId: Int, payload: ByteArray): ByteArray {
    val length = payload.size + 2
    val frame = ByteArray(payload.size + 6)
    frame[0] = EA_FRAME_HEAD.toByte()
    frame[1] = length.toByte()
    frame[2] = (length shr 8).toByte()
    frame[3] = pbId.toByte()
    frame[4] = (pbId shr 8).toByte()
    payload.copyInto(frame, 5)
    frame[frame.lastIndex] = EA_FRAME_TAIL.toByte()
    return frame
}

// Reassembles PB8801 frames from the chunked notifications sent on 0x8801.
internal class EaIntfStream {
    private var pending = ByteArray(0)

    fun append(chunk: ByteArray): List<EaIntfFrame> {
        if (chunk.isEmpty()) return emptyList()
        pending += chunk
        val frames = ArrayList<EaIntfFrame>()
        while (pending.size >= 5) {
            if (pending[0].toInt() and 0xFF != EA_FRAME_HEAD) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            val length = pending.unsignedAt(1) or (pending.unsignedAt(2) shl 8)
            val total = length + 4
            if (length < 2 || total > MAX_EA_FRAME_BYTES) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            if (pending.size < total) break
            if (pending.unsignedAt(total - 1) != EA_FRAME_TAIL) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            val id = pending.unsignedAt(3) or (pending.unsignedAt(4) shl 8)
            frames.add(EaIntfFrame(id, pending.copyOfRange(5, total - 1)))
            pending = pending.copyOfRange(total, pending.size)
        }
        return frames
    }
}

private fun ByteArray.unsignedAt(index: Int): Int = this[index].toInt() and 0xFF

internal fun EaDebugRequest.encodeProto(): ByteArray {
    val out = ArrayList<Byte>()
    if (eOps != 0) out.putVarintField(1, eOps.toLong())
    if (memAddr != 0L) out.putVarintField(2, memAddr)
    if (memDataLen != 0L) out.putVarintField(3, memDataLen)
    return out.toByteArray()
}

internal fun EaIntfFrame.toDebugResponse(): EaDebugResponse? {
    if (id != EA_DEBUG_PB_ID) return null
    var pos = 0
    var op = 0L
    var memAddr = 0L
    var memDataLen = 0L
    var log = ""
    while (pos < payload.size) {
        val key = payload.readVarint(pos) ?: return null
        pos = key.second
        val field = (key.first ushr 3).toInt()
        when (key.first and 7L) {
            0L -> {
                val value = payload.readVarint(pos) ?: return null
                pos = value.second
                when (field) {
                    1 -> op = value.first
                    2 -> memAddr = value.first and 0xFFFFFFFFL
                    3 -> memDataLen = value.first and 0xFFFFFFFFL
                }
            }
            1L -> pos += 8
            5L -> pos += 4
            2L -> {
                val length = payload.readVarint(pos) ?: return null
                pos = length.second
                if (length.first < 0 || length.first > payload.size) return null
                val fieldLength = length.first.toInt()
                val end = pos + fieldLength
                if (end > payload.size) return null
                if (field == 4) log = payload.decodeToString(pos, end)
                pos = end
            }
            else -> return null
        }
        if (pos > payload.size) return null
    }
    return EaDebugResponse(op.toInt(), memAddr, memDataLen, log)
}

private fun MutableList<Byte>.putVarintField(field: Int, value: Long) {
    putVarint(((field shl 3) or 0).toLong())
    putVarint(value)
}

private fun MutableList<Byte>.putVarint(value: Long) {
    var remaining = value
    while (remaining >= 0x80L) {
        add(((remaining and 0x7FL) or 0x80L).toByte())
        remaining = remaining ushr 7
    }
    add(remaining.toByte())
}

private fun ByteArray.readVarint(start: Int): Pair<Long, Int>? {
    var result = 0L
    var shift = 0
    var index = start
    while (index < size && shift < 64) {
        val byte = unsignedAt(index)
        result = result or ((byte and 0x7F).toLong() shl shift)
        index++
        if (byte and 0x80 == 0) return result to index
        shift += 7
    }
    return null
}

// Printable entries on the EA_FUNC screen. Only PB8801 id 35 exists today; more ids will be added here.
internal data class EaIntfEntry(
    val key: String,
    @param:StringRes val title: Int,
    @param:StringRes val badge: Int
)

internal val eaIntfEntries = listOf(
    EaIntfEntry("id35", R.string.ea_intf_id, R.string.ea_intf_pb)
)

// Favorites first, ordered by when they were favorited; the rest keep their original order.
internal fun sortEaIntfEntries(entries: List<EaIntfEntry>, favorites: List<String>): List<EaIntfEntry> {
    if (favorites.isEmpty()) return entries
    val byKey = entries.associateBy { it.key }
    val favoriteEntries = favorites.mapNotNull { byKey[it] }
    val favoriteKeys = favoriteEntries.mapTo(HashSet()) { it.key }
    return favoriteEntries + entries.filter { it.key !in favoriteKeys }
}

// Remembers favorited EA_FUNC entries and their favorite order across app restarts.
internal class EaIntfFavorites(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val favoritesKey = "ea_intf_favorites"

    val keys: List<String>
        get() = prefs.getString(favoritesKey, null)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()

    fun toggle(entryKey: String): List<String> {
        val current = keys
        val updated = if (entryKey in current) current - entryKey else current + entryKey
        prefs.edit { putString(favoritesKey, updated.joinToString(",")) }
        return updated
    }
}

// Remembers the last id 35 inputs per device across page visits and app restarts.
internal class EaIntfInputStore(context: Context, address: String) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val opsKey = "ea_intf_ops_$address"
    private val addressKey = "ea_intf_addr_$address"
    private val lengthKey = "ea_intf_len_$address"

    val ops: String get() = prefs.getString(opsKey, null) ?: "1"
    val memAddress: String get() = prefs.getString(addressKey, "") ?: ""
    val length: String get() = prefs.getString(lengthKey, "") ?: ""

    fun saveOps(value: String) = prefs.edit { putString(opsKey, value) }
    fun saveAddress(value: String) = prefs.edit { putString(addressKey, value) }
    fun saveLength(value: String) = prefs.edit { putString(lengthKey, value) }
}

// Accepts decimal or 0x-prefixed hexadecimal within the uint32 range used by PB8801.
internal fun parseUInt32(text: String): Long? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    return try {
        val value = when {
            trimmed.startsWith("0x", ignoreCase = true) -> trimmed.substring(2).toLong(16)
            else -> trimmed.toLong(10)
        }
        value.takeIf { it in 0L..0xFFFFFFFFL }
    } catch (_: NumberFormatException) {
        null
    }
}
