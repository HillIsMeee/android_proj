package com.example.myapplication

import androidx.annotation.StringRes

internal enum class ScanSort(
    @param:StringRes val label: Int,
    @param:StringRes val description: Int,
    private val comparator: Comparator<Advertisement>? = null
) {
    Discovery(R.string.scan_sort_discovery, R.string.scan_sort_default),
    Signal(R.string.scan_sort_signal, R.string.scan_sort_strongest, compareByDescending { it.rssi }),
    Packets(R.string.scan_sort_packets, R.string.scan_sort_most_packets, compareByDescending { it.count }),
    Name(
        R.string.scan_sort_name, R.string.scan_sort_alphabetical,
        compareBy(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.name?.takeIf(String::isNotBlank) }
    ),
    Address(
        R.string.scan_sort_address, R.string.scan_sort_hex_order,
        compareBy(String.CASE_INSENSITIVE_ORDER) { it.address }
    );

    fun <T> sort(items: List<T>, advertisement: (T) -> Advertisement): List<T> {
        val order = comparator ?: return items
        return items.sortedWith { first, second -> order.compare(advertisement(first), advertisement(second)) }
    }
}
