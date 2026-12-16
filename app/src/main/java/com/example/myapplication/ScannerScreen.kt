package com.example.myapplication

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.myapplication.ui.theme.BluetoothGradient
import com.example.myapplication.ui.theme.MyApplicationTheme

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
    modifier: Modifier = Modifier,
    onOpenMenu: (() -> Unit)? = null
) {
    val action = when {
        scanning -> R.string.stop_scan
        requirement == Requirement.Bluetooth -> R.string.enable_bluetooth
        requirement == Requirement.Location -> R.string.enable_location
        else -> R.string.start_scan
    }
    val search = query.trim()
    val total by remember(results) { derivedStateOf { results.rows.size } }
    val count by remember(results, search) {
        derivedStateOf {
            if (search.isEmpty()) total else results.rows.count { it.report.matches(search) }
        }
    }
    Column(modifier.fillMaxSize()) {
        Surface {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painterResource(R.drawable.ic_bluetooth), null,
                    Modifier.size(36.dp)
                )
                Text(
                    stringResource(R.string.app_name),
                    Modifier.weight(1f).padding(start = 8.dp, end = 6.dp),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Bold
                )
                Button(
                    onClick = onScan,
                    enabled = requirement != Requirement.Unsupported,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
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
        if (total > 0) {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                ),
                placeholder = { Text(stringResource(R.string.search_hint)) }
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                pluralStringResource(R.plurals.scan_count, count, count),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (scanning) Caption(stringResource(R.string.scanning))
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
                results, search, connections, requirement == Requirement.Ready, onConnect,
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)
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
            Caption(stringResource(R.string.scan_duration))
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
            emptyMap(), null, "", {}, {}, {}, {}
        )
    }
}
