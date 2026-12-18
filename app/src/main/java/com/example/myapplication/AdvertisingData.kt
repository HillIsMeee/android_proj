package com.example.myapplication

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.res.Resources
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import org.json.JSONArray
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal data class AdvertisingField(val length: Int, val type: Int?, val value: ByteArray) {
    val truncated: Boolean get() = type == null || length != value.size + 1

    val uuidWidth: Int
        get() = when (type) {
            0x02, 0x03, 0x14, 0x16 -> 2
            0x04, 0x05, 0x1F, 0x20 -> 4
            0x06, 0x07, 0x15, 0x21 -> 16
            else -> 0
        }

    fun typeName(resources: Resources): String = when (type) {
        0x02, 0x04, 0x06 -> resources.getString(R.string.ad_incomplete_uuids, uuidWidth * 8)
        0x03, 0x05, 0x07 -> resources.getString(R.string.ad_complete_uuids, uuidWidth * 8)
        0x14, 0x15, 0x1F -> resources.getString(R.string.ad_solicitation, uuidWidth * 8)
        0x16, 0x20, 0x21 -> resources.getString(R.string.ad_service_data, uuidWidth * 8)
        else -> resources.getString(when (type) {
            0x01 -> R.string.ad_flags
            0x08 -> R.string.ad_short_name
            0x09 -> R.string.ad_complete_name
            0x0A -> R.string.ad_tx_power
            0x12 -> R.string.ad_connection_interval
            0x19 -> R.string.ad_appearance
            0x1A -> R.string.ad_interval
            0x1C -> R.string.ad_role
            0x24 -> R.string.ad_uri
            0xFF -> R.string.ad_manufacturer
            else -> R.string.ad_unknown_type
        })
    }
}

internal fun ByteArray.parseAdvertisingFields(): List<AdvertisingField> = buildList {
    val packet = this@parseAdvertisingFields
    var offset = 0
    while (offset < packet.size) {
        val length = packet[offset].toInt() and 0xFF
        if (length == 0) break // End of significant data. Keep padding in the full RAW view.
        val typeOffset = offset + 1
        val end = typeOffset + minOf(length, packet.size - typeOffset)
        val type = packet.getOrNull(typeOffset)?.toInt()?.and(0xFF)
        val payload = packet.copyOfRange(minOf(typeOffset + 1, end), end)
        add(AdvertisingField(length, type, payload))
        offset = end
    }
}

internal fun ByteArray.adUuid(offset: Int, width: Int): String = if (width == 16) {
    val bytes = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
    UUID(bytes.getLong(offset + 8), bytes.getLong(offset)).toString()
} else {
    "0x" + copyOfRange(offset, offset + width).reversedArray().toHexString(HexFormat.UpperCase)
}

internal fun ByteArray.readAdUInt16(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

internal fun Int.adHex(width: Int = 2): String = "0x" + toString(16).uppercase().padStart(width, '0')

internal fun Context.loadBluetoothCompanies(): Map<Int, String> {
    val source = assets.open("bluetooth-company-ids.json").bufferedReader().use { it.readText() }
    val companies = JSONArray(source)
    return buildMap(companies.length()) {
        for (index in 0 until companies.length()) {
            val company = companies.getJSONObject(index)
            put(company.getInt("code"), company.getString("name"))
        }
    }
}

internal fun Advertisement.advertisingSummary(
    resources: Resources,
    companies: Map<Int, String>,
    labelColor: Int
): CharSequence = SpannableStringBuilder().apply {
    for (detail in advertisingDetails(resources, companies)) {
        if (isNotEmpty()) append('\n')
        detail.label?.let {
            val start = length
            append(it)
            setSpan(ForegroundColorSpan(labelColor), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(": ")
        }
        append(detail.value)
    }
}

internal data class AdvertisingDetail(
    val label: String?,
    val value: String,
    val field: AdvertisingField? = null,
    val isMetadata: Boolean = false
)

internal fun Advertisement.advertisingDetails(
    resources: Resources,
    companies: Map<Int, String>
): List<AdvertisingDetail> = buildList {
    val deviceTypeLabel = when (deviceType) {
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> R.string.ad_classic
        BluetoothDevice.DEVICE_TYPE_DUAL -> R.string.ad_dual
        BluetoothDevice.DEVICE_TYPE_LE -> R.string.ad_le
        else -> null
    }
    deviceTypeLabel?.let {
        add(AdvertisingDetail(resources.getString(R.string.ad_device_type), resources.getString(it), isMetadata = true))
    }
    legacy?.let {
        val format = if (it) R.string.ad_legacy else R.string.ad_extended
        add(AdvertisingDetail(resources.getString(R.string.ad_format), resources.getString(format), isMetadata = true))
    }

    val fields = raw?.parseAdvertisingFields().orEmpty()
    val unknownLabel = resources.getString(R.string.ad_unknown_type)
    fields.forEach { entry ->
        val type = entry.type
        val label = entry.typeName(resources)
        val qualifiedLabel = if (type != null && label == unknownLabel) {
            "$label ${type.adHex()}"
        } else {
            label
        }
        add(AdvertisingDetail(qualifiedLabel, entry.summary(resources, companies), entry))
    }
    if (fields.none { !it.truncated && (it.type ?: 0) in 0x02..0x07 } && serviceUuids.isNotEmpty()) {
        add(AdvertisingDetail(resources.getString(R.string.advertised_services), serviceUuids.joinToString("\n")))
    }
    if (truncated) {
        add(AdvertisingDetail(null, resources.getString(R.string.ad_packet_truncated)))
    }
    if (isEmpty()) add(AdvertisingDetail(null, resources.getString(R.string.no_data)))
}

private fun AdvertisingField.summary(resources: Resources, companies: Map<Int, String>): String {
    val hex = value.previewHex()
    val empty = resources.getString(R.string.no_data)
    if (truncated) return "${resources.getString(R.string.ad_field_truncated)} · ${hex.ifEmpty { empty }}"

    return when (type ?: 0) {
        0x01 -> value.firstOrNull()?.let {
            val flags = it.toInt() and 0xFF
            (resources.adFlagLabels(flags) + flags.adHex()).joinToString(" · ")
        }
        0x08, 0x09 -> value.decodeToString().trimEnd('\u0000').ifEmpty { null }
        0x0A -> value.singleOrNull()?.let { resources.getString(R.string.ad_dbm, it.toInt()) }
        in 0x02..0x07, 0x14, 0x15, 0x1F -> {
            val width = uuidWidth
            if (value.isNotEmpty() && value.size % width == 0) {
                (value.indices step width).joinToString("\n", limit = 8) { value.adUuid(it, width) }
            } else null
        }
        0x16, 0x20, 0x21 -> {
            val width = uuidWidth
            if (value.size >= width) {
                val data = value.copyOfRange(width, value.size).previewHex()
                listOf(value.adUuid(0, width), data).filter { it.isNotEmpty() }.joinToString("\n")
            } else null
        }
        0x19 -> if (value.size == 2) value.readAdUInt16(0).adHex(4) else null
        0xFF -> if (value.size >= 2) {
            val id = value.readAdUInt16(0)
            val company = companies[id]?.let { "$it <${id.adHex(4)}>" } ?: id.adHex(4)
            val data = value.copyOfRange(2, value.size).previewHex()
            if (data.isEmpty()) company else "$company\n$data"
        } else null
        else -> null
    } ?: hex.ifEmpty { empty }
}

internal fun ByteArray.previewHex(): String = if (size > 40) {
    copyOfRange(0, 40).hexDump() + " …"
} else {
    hexDump()
}

internal fun Resources.adFlagLabels(flags: Int): List<String> {
    val labels = listOf(
        R.string.ad_limited_discoverable,
        R.string.ad_general_discoverable,
        R.string.ad_no_bredr,
        R.string.ad_bredr_controller,
        R.string.ad_bredr_host
    )
    return labels.mapIndexedNotNull { bit, label ->
        if (flags and (1 shl bit) != 0) getString(label) else null
    }
}
