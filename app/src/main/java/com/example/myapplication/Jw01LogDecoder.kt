package com.example.myapplication

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException

private const val PB6601_CHUNK_BYTES = 200
private const val PB6601_MAX_UPLOAD_BYTES = 2047
private const val FRAME_START = 0xEA
private const val FRAME_END = 0xEF
private const val LINE_FEED = 0x0A

// PB6601 slices the caller's buffer without adding a length, sequence number, or checksum.
internal class Jw01LogDecoder {
    private var pending = byteArrayOf()
    private var frameLayout: Jw01FrameLayout? = null

    fun receive(chunk: ByteArray): List<String> = decode(chunk, endOfUpload = chunk.size < PB6601_CHUNK_BYTES)

    fun finish(): List<String> = decode(byteArrayOf(), endOfUpload = true)

    private fun decode(chunk: ByteArray, endOfUpload: Boolean): List<String> = buildList {
        val data = if (pending.isEmpty()) chunk else pending + chunk
        var offset = 0
        while (offset < data.size) {
            if (data.unsignedAt(offset) == FRAME_START) {
                val layout = frameLayout ?: Jw01FrameLayout.entries.firstOrNull { it.startsFrame(data, offset) }
                if (layout != null && layout.matches(data, offset)) {
                    frameLayout = layout
                    add(layout.format(data, offset))
                    offset += layout.length
                    continue
                }
                if (!endOfUpload && data.size - offset < (layout?.length ?: Jw01FrameLayout.Timestamped.length)) break
                if (frameLayout != null) {
                    // Once synchronized, a damaged frame cannot be split on markers inside its payload.
                    add(data.hexReceiveText(offset, data.size))
                    offset = data.size
                    break
                }
            }

            frameLayout = null
            val lineEnd = data.lineEndFrom(offset)
            if (lineEnd == data.size && data.last().toInt() != LINE_FEED && !endOfUpload &&
                data.size - offset <= PB6601_MAX_UPLOAD_BYTES
            ) break
            add(data.gattReceiveText(offset, lineEnd).removeSuffix("\n").removeSuffix("\r"))
            offset = lineEnd
        }
        pending = data.copyOfRange(offset, data.size)
        if (endOfUpload) frameLayout = null
    }
}

private enum class Jw01FrameLayout(val length: Int, val typeOffset: Int) {
    Timestamped(36, 7),
    Hx3918Legacy(21, 1),
    Hx3691(18, 1);

    fun matches(data: ByteArray, offset: Int): Boolean {
        if (data.size - offset < length) return false
        val type = data.unsignedAt(offset + typeOffset)
        val validType = type == 0x55 || (this != Hx3918Legacy && (type == 0x66 || type == 0x77))
        return validType && data.unsignedAt(offset) == FRAME_START && data.unsignedAt(offset + length - 1) == FRAME_END
    }

    fun startsFrame(data: ByteArray, offset: Int): Boolean {
        val next = offset + length
        return matches(data, offset) && (next == data.size || data.unsignedAt(next) == FRAME_START)
    }

    fun format(data: ByteArray, offset: Int): String {
        val frame = ByteBuffer.wrap(data, offset, length).slice().order(ByteOrder.BIG_ENDIAN)
        val type = when (frame.unsignedByte(typeOffset)) {
            0x55 -> "HR"
            0x66 -> "SpO₂"
            else -> "Stress"
        }
        return buildString {
            append(type)
            when (this@Jw01FrameLayout) {
                Timestamped -> {
                    append('=').append(frame.getShort(5).toInt() and 0xFFFF)
                    append(" · UTC=").append(frame.getInt(1).toUInt())
                    append(" · seq=").append(frame.unsignedByte(8))
                    appendSamples(frame, 9)
                    append(" · green=").append(frame.getInt(23))
                    append(" · ir=").append(frame.getInt(27))
                    append(" · gdiff0=").append(frame.getShort(31))
                    append(" · green_cur=").append(frame.unsignedByte(33))
                    append(" · green_offset=").append(frame.unsignedByte(34))
                }
                Hx3918Legacy -> {
                    append('=').append(frame.unsignedByte(3))
                    append(" · seq=").append(frame.unsignedByte(2))
                    appendSamples(frame, 4)
                    append(" · green_cur=").append(frame.unsignedByte(18))
                    append(" · ir_cur=").append(frame.unsignedByte(19))
                }
                Hx3691 -> {
                    append(" · seq=").append(frame.unsignedByte(2))
                    appendSamples(frame, 3)
                }
            }
        }
    }
}

private fun StringBuilder.appendSamples(frame: ByteBuffer, offset: Int) {
    append(" · PPG=(").append(frame.getInt(offset)).append(", ").append(frame.getInt(offset + 4)).append(')')
    append(" · ACC=(").append(frame.getShort(offset + 8)).append(", ")
        .append(frame.getShort(offset + 10)).append(", ").append(frame.getShort(offset + 12)).append(')')
}

internal fun ByteArray.gattReceiveText(start: Int = 0, end: Int = size): String {
    val decoded = try {
        decodeToString(start, end, throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        null
    }
    return decoded?.takeUnless { text -> text.any { it.isISOControl() && it !in "\t\r\n" } }
        ?: hexReceiveText(start, end)
}

private fun ByteArray.hexReceiveText(start: Int, end: Int): String = "HEX ${copyOfRange(start, end).hexDump()}"

private fun ByteArray.lineEndFrom(start: Int): Int {
    for (index in start until size) {
        if (unsignedAt(index) == LINE_FEED) return index + 1
    }
    return size
}

private fun ByteArray.unsignedAt(index: Int): Int = this[index].toInt() and 0xFF

private fun ByteBuffer.unsignedByte(index: Int): Int = get(index).toInt() and 0xFF
