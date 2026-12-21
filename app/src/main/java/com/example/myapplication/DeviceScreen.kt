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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myapplication.ui.theme.DeepBlueButton
import com.example.myapplication.ui.theme.MapleMonoFontFamily

@Composable
internal fun DeviceScreen(
    device: Advertisement,
    connection: Connection,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
    onReconnect: () -> Unit,
    onRead: (GattCharacteristicId) -> Unit,
    onReceive: (GattCharacteristicId, Boolean) -> Unit,
    onWrite: (GattCharacteristicId, GattWriteMode, ByteArray) -> Unit,
    modifier: Modifier = Modifier,
    onOpenMenu: (() -> Unit)? = null,
    eaResponses: List<EaDebugResponse> = emptyList(),
    eaRespond: EaRespond? = null,
    onOpenEaIntf: () -> Unit = {},
    onEaSend: (GattCharacteristicId, EaDebugRequest) -> Unit = { _, _ -> },
    onEaSyncTime: (GattCharacteristicId, EaSyncTimeRequest) -> Unit = { _, _ -> },
    onEaClear: () -> Unit = {},
    factoryStates: Map<Int, FactoryItemState> = emptyMap(),
    factoryDetails: Map<Int, String> = emptyMap(),
    factoryLogs: List<FactoryLogEntry> = emptyList(),
    factoryRunning: Boolean = false,
    factoryActiveId: Int? = null,
    onOpenFactory: (GattCharacteristicId) -> Unit = {},
    onFactoryStart: (Int) -> Unit = {},
    onFactoryStop: () -> Unit = {},
    onFactoryRegister: () -> Unit = {},
    onFactorySummary: () -> Unit = {},
    onFactoryExit: () -> Unit = {},
    onFactorySubmitManual: (Boolean) -> Unit = {},
    onFactoryReset: () -> Unit = {},
    onFactoryClearLog: () -> Unit = {}
) {
    val state = connection.state
    var writeTarget by remember(device.address, state) { mutableStateOf<GattCharacteristicId?>(null) }
    var receiveTarget by remember(device.address, state) { mutableStateOf<GattCharacteristicId?>(null) }
    var eaIntfTarget by remember(device.address) { mutableStateOf<GattCharacteristicId?>(null) }
    var factoryTarget by remember(device.address) { mutableStateOf<GattCharacteristicId?>(null) }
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
    val overlayVisible = eaIntfTarget != null || factoryTarget != null
    Box(modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().drawWithContent {
            // Keep this screen composed underneath, but skip drawing it while an overlay covers it.
            if (!overlayVisible) drawContent()
        }
    ) {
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
                OutlinedButton(
                    onClick = if (state == LinkState.Disconnected) onReconnect else onDisconnect,
                    colors = if (state == LinkState.Connecting) {
                        ButtonDefaults.outlinedButtonColors()
                    } else {
                        ButtonDefaults.outlinedButtonColors(
                            containerColor = DeepBlueButton,
                            contentColor = Color.White
                        )
                    }
                ) {
                    if (state == LinkState.Connecting) {
                        Text(stringResource(action))
                    } else {
                        Text(stringResource(action), fontFamily = MapleMonoFontFamily, fontWeight = FontWeight.Medium)
                    }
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
                itemsIndexed(
                    connection.services,
                    key = { _, service -> service.instanceId * 31 + service.uuid.hashCode() }
                ) { index, service ->
                    ServiceCard(
                        service, initiallyExpanded = index == 0, connection.pending, connection.transfers,
                        onRead = onRead, onReceive = onReceive, onOpenWrite = { writeTarget = it },
                        onOpenHistory = { receiveTarget = it },
                        onOpenEaIntf = { id ->
                            onOpenEaIntf()
                            eaIntfTarget = id
                        },
                        onOpenFactory = { id ->
                            onOpenFactory(id)
                            factoryTarget = id
                        }
                    )
                }
            }
        }
    }
    // Keep the GATT screen composed underneath so its scroll position and expanded services survive.
    eaIntfTarget?.let { id ->
        EaIntfScreen(
            device = device,
            connection = connection,
            characteristicId = id,
            responses = eaResponses,
            respond = eaRespond,
            onBack = { eaIntfTarget = null },
            onEnableReceive = { onReceive(id, true) },
            onSend = { request -> onEaSend(id, request) },
            onSyncTime = { request -> onEaSyncTime(id, request) },
            onClear = onEaClear,
            modifier = Modifier.fillMaxSize()
        )
    }
    factoryTarget?.let { id ->
        FactoryScreen(
            device = device,
            connection = connection,
            characteristicId = id,
            states = factoryStates,
            details = factoryDetails,
            logs = factoryLogs,
            running = factoryRunning,
            activeId = factoryActiveId,
            actions = FactoryActions(
                start = onFactoryStart,
                stop = onFactoryStop,
                register = onFactoryRegister,
                summary = onFactorySummary,
                exit = onFactoryExit,
                submitManual = onFactorySubmitManual,
                reset = onFactoryReset,
                clearLog = onFactoryClearLog
            ),
            onBack = { factoryTarget = null },
            onEnableReceive = { onReceive(id, true) },
            modifier = Modifier.fillMaxSize(),
            onOpenMenu = onOpenMenu
        )
    }
    }
    receiveTarget?.let { id ->
        val transfer = connection.transfers[id]
        if (transfer != null) {
            GattReceiveDialog(id, transfer.received, onClear = transfer.received::clear, onDismiss = { receiveTarget = null })
        }
    }
    writeTarget?.let { id ->
        val service = connection.services.firstOrNull { it.uuid == id.serviceUuid && it.instanceId == id.serviceInstance }
        val characteristic = service?.characteristics?.firstOrNull { it.uuid == id.uuid && it.instanceId == id.instance }
        if (characteristic != null) {
            GattWriteDialog(
                characteristic = characteristic,
                mtu = connection.mtu,
                busy = connection.pending != null,
                onDismiss = { writeTarget = null },
                onSend = { mode, value ->
                    writeTarget = null
                    onWrite(id, mode, value)
                }
            )
        }
    }
}

@Composable
private fun ServiceCard(
    service: GattService,
    initiallyExpanded: Boolean,
    pending: GattOperation?,
    transfers: Map<GattCharacteristicId, GattTransfer>,
    onRead: (GattCharacteristicId) -> Unit,
    onReceive: (GattCharacteristicId, Boolean) -> Unit,
    onOpenWrite: (GattCharacteristicId) -> Unit,
    onOpenHistory: (GattCharacteristicId) -> Unit,
    onOpenEaIntf: (GattCharacteristicId) -> Unit,
    onOpenFactory: (GattCharacteristicId) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(service.uuid, service.instanceId) { mutableStateOf(initiallyExpanded) }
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
                Caption(service.uuid.gattDisplay())
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Caption(stringResource(if (service.primary) R.string.primary_service else R.string.secondary_service))
                    val count = service.characteristics.size
                    Caption(pluralStringResource(R.plurals.characteristic_count, count, count))
                }
            }
            if (expanded) {
                service.characteristics.forEach { characteristic ->
                    HorizontalDivider()
                    val id = service.idOf(characteristic)
                    CharacteristicControls(
                        characteristic, transfers[id], enabled = pending == null, working = pending?.characteristic == id,
                        onRead = { onRead(id) }, onReceive = { onReceive(id, it) }, onOpenWrite = { onOpenWrite(id) },
                        onOpenHistory = { onOpenHistory(id) }, isEaIntf = id.isEaIntf,
                        onOpenEaIntf = { onOpenEaIntf(id) },
                        isFactory = id.isFactory,
                        onOpenFactory = { onOpenFactory(id) },
                        modifier = Modifier.fillMaxWidth().padding(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CharacteristicControls(
    characteristic: GattCharacteristic,
    transfer: GattTransfer?,
    enabled: Boolean,
    working: Boolean,
    onRead: () -> Unit,
    onReceive: (Boolean) -> Unit,
    onOpenWrite: () -> Unit,
    onOpenHistory: () -> Unit,
    isEaIntf: Boolean,
    onOpenEaIntf: () -> Unit,
    isFactory: Boolean,
    onOpenFactory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val receiving = transfer?.receiving == true
    val received = transfer?.received.orEmpty()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    characteristic.uuid.assignedName ?: stringResource(R.string.unknown_characteristic),
                    style = MaterialTheme.typography.titleSmall
                )
                Caption(characteristic.uuid.gattDisplay())
                Text(
                    characteristic.propertyNames.joinToString("  ·  ")
                        .ifEmpty { stringResource(R.string.no_properties) },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                if (characteristic.descriptors.isNotEmpty()) {
                    Text(stringResource(R.string.gatt_descriptors), style = MaterialTheme.typography.labelMedium)
                    characteristic.descriptors.forEach { descriptor ->
                        val uuid = descriptor.gattDisplay()
                        Caption(descriptor.assignedName?.let { "$it · $uuid" } ?: uuid)
                    }
                }
            }
        }
        if (receiving || received.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = Color.Gray.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.surface),
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(
                        Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Caption(stringResource(R.string.gatt_receive_history))
                        if (received.isEmpty()) Caption(stringResource(R.string.gatt_waiting_for_data))
                        received.takeLast(3).forEach { value ->
                            Text(
                                value.ifEmpty { stringResource(R.string.gatt_empty_value) },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MapleMonoFontFamily,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onOpenHistory) {
                        Icon(
                            painterResource(R.drawable.ic_expand),
                            contentDescription = stringResource(R.string.gatt_expand_received),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        if (characteristic.canRead || characteristic.canReceive || characteristic.writeModes.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (characteristic.canRead) {
                    TextButton(onClick = onRead, enabled = enabled) { Text(stringResource(R.string.gatt_read)) }
                }
                if (characteristic.canReceive) {
                    val action = if (receiving) R.string.gatt_stop_receiving else R.string.gatt_receive
                    TextButton(onClick = { onReceive(!receiving) }, enabled = enabled) { Text(stringResource(action)) }
                }
                if (characteristic.writeModes.isNotEmpty()) {
                    TextButton(onClick = onOpenWrite, enabled = enabled) { Text(stringResource(R.string.gatt_send)) }
                }
                if (isEaIntf) {
                    FilledTonalButton(
                        onClick = onOpenEaIntf,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.ea_intf))
                    }
                }
                if (isFactory) {
                    FilledTonalButton(
                        onClick = onOpenFactory,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.ea_fac))
                    }
                }
                if (working) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        if (transfer?.sent == true) Caption(stringResource(R.string.gatt_sent))
        transfer?.error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
