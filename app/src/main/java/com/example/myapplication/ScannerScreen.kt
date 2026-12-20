package com.example.myapplication

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.example.myapplication.ui.theme.BluetoothGradient
import com.example.myapplication.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ScannerScreen(
    requirement: Requirement,
    scanning: Boolean,
    results: ScanResults,
    connections: Map<String, Connection>,
    error: BleError?,
    query: String,
    onQueryChange: (String) -> Unit,
    onScan: () -> Unit,
    onSettings: () -> Unit,
    onConnect: (Advertisement) -> Unit,
    onViewServices: (Advertisement) -> Unit,
    onRescan: () -> Unit = {},
    modifier: Modifier = Modifier,
    onOpenMenu: (() -> Unit)? = null,
    filterHistory: List<String> = emptyList(),
    onFilterCommitted: (String) -> Unit = {},
    sortOrder: ScanSort = ScanSort.Discovery,
    onSortSelected: (ScanSort) -> Unit = {}
) {
    val contentInset = dimensionResource(R.dimen.scan_content_inset)
    val action = when {
        scanning -> R.string.stop_scan
        requirement == Requirement.Bluetooth -> R.string.enable_bluetooth
        requirement == Requirement.Location -> R.string.enable_location
        else -> R.string.start_scan
    }
    val search = query.trim()
    val total by remember(results) { derivedStateOf { results.rows.size } }
    val pinnedAddresses by remember(connections) {
        derivedStateOf(structuralEqualityPolicy()) {
            connections.keys.filterTo(mutableSetOf()) { address ->
                val state = connections[address]?.state
                state == LinkState.Connected || state == LinkState.Discovering
            }
        }
    }
    val pinnedDevices by remember(results, pinnedAddresses, sortOrder) {
        derivedStateOf(structuralEqualityPolicy()) {
            if (pinnedAddresses.isEmpty()) emptyList()
            else sortOrder.sort(results.rows.mapNotNull { row -> row.report.takeIf { row.address in pinnedAddresses } }) { it }
        }
    }
    val filteredRows = remember(results, search) {
        // Forward signal updates to the adapter even when the matching row addresses stay the same.
        derivedStateOf(neverEqualPolicy()) {
            val rows = results.rows
            if (search.isEmpty()) rows else rows.filter { it.report.matches(search) }
        }
    }
    val count by remember(filteredRows) {
        derivedStateOf(structuralEqualityPolicy()) { filteredRows.value.size }
    }
    val visibleRows = remember(filteredRows, pinnedAddresses, sortOrder) {
        derivedStateOf(neverEqualPolicy()) {
            val rows = filteredRows.value
            val unpinned = if (pinnedAddresses.isEmpty()) rows else rows.filterNot { it.address in pinnedAddresses }
            sortOrder.sort(unpinned) { it.report }
        }
    }
    val appContext = LocalContext.current.applicationContext
    val companies by produceState(emptyMap<Int, String>(), appContext) {
        value = withContext(Dispatchers.IO) { appContext.loadBluetoothCompanies() }
    }
    var rawAdvertisement by remember { mutableStateOf<Advertisement?>(null) }
    val showRaw: (Advertisement) -> Unit = { rawAdvertisement = it }
    Column(modifier.fillMaxSize()) {
        Surface {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppTitle(Modifier.weight(1f).padding(end = 4.dp))
                IconButton(
                    onClick = onRescan,
                    enabled = requirement == Requirement.Ready,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = stringResource(R.string.rescan),
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Button(
                    onClick = onScan,
                    enabled = requirement != Requirement.Unsupported,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(stringResource(action), maxLines = 1)
                }
                if (onOpenMenu != null) SettingsMenuButton(onOpenMenu)
            }
        }
        if (scanning) {
            Spacer(Modifier.fillMaxWidth().height(2.dp).background(BluetoothGradient))
        } else {
            HorizontalDivider(thickness = 2.dp)
        }
        if (pinnedDevices.isNotEmpty()) {
            val pinnedModifier = Modifier.fillMaxWidth().padding(horizontal = contentInset).padding(top = 14.dp)
            if (pinnedDevices.size == 1) {
                val detailsHeight = minOf(156.dp, LocalConfiguration.current.screenHeightDp.dp * 0.23f)
                PinnedDeviceCard(pinnedDevices.single(), companies, onViewServices, showRaw, detailsHeight, pinnedModifier)
            } else {
                ConnectedDevicesGroup(pinnedDevices, onViewServices, pinnedModifier)
            }
        }
        if (total > 0 || query.isNotEmpty() || filterHistory.isNotEmpty()) {
            DeviceFilterField(
                query = query,
                history = filterHistory,
                onQueryChange = onQueryChange,
                onQueryCommitted = onFilterCommitted,
                modifier = Modifier.fillMaxWidth().padding(horizontal = contentInset).padding(top = 14.dp)
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = contentInset, vertical = if (total > 0) 4.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(
                    R.string.scan_count_summary,
                    pluralStringResource(R.plurals.scan_count, count, count),
                    total
                ),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (total > 0) {
                ScanSortMenu(sortOrder, scanning, onSortSelected)
            } else if (scanning) {
                Caption(stringResource(R.string.scanning))
            }
        }
        if (error != null) {
            Text(error.text(), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        }
        if (total == 0) {
            ScanHint(requirement, scanning, onSettings, Modifier.verticalScroll(rememberScrollState()))
        } else {
            if (requirement != Requirement.Ready) {
                TextButton(onClick = if (requirement == Requirement.Permissions) onSettings else onScan) {
                    Text(stringResource(if (requirement == Requirement.Permissions) R.string.app_settings else action))
                }
            }
            if (count == 0) Caption(stringResource(R.string.no_match), Modifier.padding(horizontal = 16.dp))
            DeviceList(
                results, visibleRows, connections, requirement == Requirement.Ready, onConnect, companies, showRaw, sortOrder,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        }
    }
    rawAdvertisement?.let { advertisement ->
        RawAdvertisingDialog(advertisement, onDismiss = { rawAdvertisement = null })
    }
}

@Composable
private fun AppTitle(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val font = remember(context) {
        try {
            ResourcesCompat.getFont(context, R.font.katibeh_regular)?.let { FontFamily(it) }
        } catch (_: Resources.NotFoundException) {
            null
        }
    }
    val title = stringResource(R.string.app_name)
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        if (font != null) {
            Text(
                text = title,
                // Katibeh reserves space below the Latin letters for longer descenders.
                modifier = Modifier.offset(y = 10.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 40.sp, stepSize = 1.sp),
                style = TextStyle(
                    fontFamily = font,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.hillbletool_wordmark),
                contentDescription = title,
                modifier = Modifier.width(144.dp).height(24.dp)
            )
        }
    }
}

@Composable
private fun ScanHint(
    requirement: Requirement,
    scanning: Boolean,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hint = when (requirement) {
        Requirement.Unsupported -> R.string.ble_unsupported
        Requirement.Permissions -> R.string.permission_hint
        Requirement.Bluetooth -> null
        Requirement.Location -> R.string.location_hint
        Requirement.Ready -> if (scanning) R.string.scanning_hint else R.string.empty_hint
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_ble_scan),
            contentDescription = null,
            modifier = Modifier.size(width = 116.dp, height = 132.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleLarge)
        if (hint != null) {
            Text(
                stringResource(hint), color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium
            )
        }
        if (requirement == Requirement.Permissions) {
            TextButton(onClick = onSettings) { Text(stringResource(R.string.app_settings)) }
        } else if (requirement == Requirement.Ready) {
            Caption(stringResource(R.string.scan_duration, SCAN_DURATION_MINUTES))
        }
    }
}

@Composable
internal fun BleError.text(): String =
    if (code == null) stringResource(message) else stringResource(message, code)

@Composable
internal fun Chevron(expanded: Boolean, modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_chevron), null,
        modifier.size(20.dp).rotate(if (expanded) 180f else 0f),
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Preview(showBackground = true, locale = "zh")
@Composable
private fun ScannerPreview() {
    MyApplicationTheme(dynamicColor = false) {
        ScannerScreen(
            Requirement.Ready, true,
            remember {
                ScanResults().apply {
                    record(Advertisement("D4:8A:FC:10:21:01", "Watch", -48, true))
                    record(Advertisement("DA:DD:FC:10:21:02", null, -82, false))
                    publish()
                }
            },
            emptyMap(), null, "", {}, {}, {}, {}, {}
        )
    }
}
