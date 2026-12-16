package com.example.myapplication

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun DeviceScreen(
    device: Advertisement,
    connection: Connection,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
    onReconnect: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMenu: (() -> Unit)? = null
) {
    val state = connection.state
    val status = when (state) {
        LinkState.Connecting -> R.string.connecting
        LinkState.Discovering -> R.string.discovering
        LinkState.Connected -> R.string.connected
        LinkState.Disconnected -> R.string.disconnected
    }
    val action = when (state) {
        LinkState.Connecting -> R.string.cancel
        LinkState.Disconnected -> R.string.reconnect
        else -> R.string.disconnect
    }
    Column(modifier.fillMaxSize()) {
        Surface {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_back), stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        device.name ?: stringResource(R.string.unknown_device),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Caption(device.address)
                }
                OutlinedButton(onClick = if (state == LinkState.Disconnected) onReconnect else onDisconnect) {
                    Text(stringResource(action))
                }
                if (onOpenMenu != null) SettingsMenuButton(onOpenMenu)
            }
        }
        if (state == LinkState.Connecting || state == LinkState.Discovering) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        } else {
            HorizontalDivider()
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    connection.error?.text() ?: stringResource(status),
                    color = if (connection.error != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (state == LinkState.Connected) {
                item {
                    val serviceCount = connection.services.size
                    val characteristicCount = connection.services.sumOf { it.characteristics.size }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.gatt_title), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
                        )
                        Caption(
                            stringResource(
                                R.string.gatt_summary,
                                pluralStringResource(R.plurals.gatt_service_count, serviceCount, serviceCount),
                                pluralStringResource(R.plurals.characteristic_count, characteristicCount, characteristicCount)
                            )
                        )
                    }
                }
                if (connection.services.isEmpty()) item { Caption(stringResource(R.string.no_services)) }
                itemsIndexed(connection.services) { index, service ->
                    ServiceCard(service, initiallyExpanded = index == 0)
                }
            }
        }
    }
}

@Composable
private fun ServiceCard(
    service: GattService,
    initiallyExpanded: Boolean,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(service.uuid) { mutableStateOf(initiallyExpanded) }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column {
            Column(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        service.uuid.assignedName ?: stringResource(R.string.unknown_service),
                        Modifier.weight(1f), fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Chevron(expanded)
                }
                Caption(service.uuid.toString())
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Caption(stringResource(if (service.primary) R.string.primary_service else R.string.secondary_service))
                    val count = service.characteristics.size
                    Caption(pluralStringResource(R.plurals.characteristic_count, count, count))
                }
            }
            if (expanded) {
                service.characteristics.forEach { characteristic ->
                    HorizontalDivider()
                    SelectionContainer {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                characteristic.uuid.assignedName ?: stringResource(R.string.unknown_characteristic),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Caption(characteristic.uuid.toString())
                            Text(
                                characteristic.propertyNames.joinToString("  ·  ")
                                    .ifEmpty { stringResource(R.string.no_properties) },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }
    }
}
