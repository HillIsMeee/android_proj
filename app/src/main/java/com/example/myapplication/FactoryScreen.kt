package com.example.myapplication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.ui.theme.ConnectedDeviceGreen
import com.example.myapplication.ui.theme.DeepBlueButton
import com.example.myapplication.ui.theme.MapleMonoFontFamily

private val FactoryLogBackground = Color(0xFF20252C)
private val FactoryLogForeground = Color(0xFFF2F2F2)
private val FactoryLogLabelBackground = Color(0xFF4A4A4A)
private val FactoryLogTime = Color(0xFF7E8796)
private val FactoryLogTx = Color(0xFF6CB6FF)
private val FactoryLogRx = Color(0xFFE6EDF3)
private val FactoryLogInfo = Color(0xFFD5DEE8)
private val FactoryLogError = Color(0xFFF87171)

internal data class FactoryActions(
    val start: (Int) -> Unit = {},
    val stop: () -> Unit = {},
    val register: () -> Unit = {},
    val summary: () -> Unit = {},
    val exit: () -> Unit = {},
    val submitManual: (Boolean) -> Unit = {},
    val reset: () -> Unit = {},
    val clearLog: () -> Unit = {}
)

@Composable
internal fun FactoryScreen(
    device: Advertisement,
    connection: Connection,
    characteristicId: GattCharacteristicId,
    states: Map<Int, FactoryItemState>,
    details: Map<Int, String>,
    logs: List<FactoryLogEntry>,
    running: Boolean,
    activeId: Int?,
    actions: FactoryActions,
    onBack: () -> Unit,
    onEnableReceive: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMenu: (() -> Unit)? = null
) {
    val transfer = connection.transfers[characteristicId]
    val connected = connection.state == LinkState.Connected
    var receiveRequested by rememberSaveable(device.address) { mutableStateOf(false) }
    var showHex by rememberSaveable { mutableStateOf(true) }
    var autoScroll by rememberSaveable { mutableStateOf(true) }
    var expandedId by rememberSaveable(device.address) { mutableStateOf<Int?>(null) }
    var confirmLongRun by remember { mutableStateOf<FactoryTestItem?>(null) }

    LaunchedEffect(connection.state, connection.pending, transfer?.receiving) {
        if (!receiveRequested && connected && transfer?.receiving != true && connection.pending == null) {
            receiveRequested = true
            onEnableReceive()
        }
    }
    LaunchedEffect(connected) {
        if (!connected) receiveRequested = false
    }
    LaunchedEffect(activeId) {
        if (activeId != null) expandedId = activeId
    }
    BackHandler(onBack = onBack)

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FactoryHeader(device, connection, onBack, onOpenMenu)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                Modifier.fillMaxSize().weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FactorySystemRow(connected = connected, actions = actions)
                FactoryItemsCard(
                    modifier = Modifier.fillMaxWidth().weight(1.05f),
                    states = states,
                    details = details,
                    expandedId = expandedId,
                    activeId = activeId,
                    running = running,
                    connected = connected,
                    onToggle = { id -> expandedId = if (expandedId == id) null else id },
                    onStart = { item ->
                        if (item.longRun) {
                            confirmLongRun = item
                        } else {
                            expandedId = item.id
                            actions.start(item.id)
                        }
                    },
                    onStop = actions.stop,
                    onSubmitManual = actions.submitManual,
                    onReset = actions.reset
                )
                FactoryLogCard(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    logs = logs,
                    showHex = showHex,
                    onShowHexChange = { showHex = it },
                    autoScroll = autoScroll,
                    onAutoScrollChange = { autoScroll = it },
                    onClearLog = actions.clearLog
                )
            }
        }
    }

    confirmLongRun?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmLongRun = null },
            title = { Text(stringResource(R.string.factory_long_run_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.factory_long_run_message,
                        stringResource(item.name)
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmLongRun = null
                    expandedId = item.id
                    actions.start(item.id)
                }) { Text(stringResource(R.string.factory_long_run_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLongRun = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun FactoryHeader(
    device: Advertisement,
    connection: Connection,
    onBack: () -> Unit,
    onOpenMenu: (() -> Unit)?
) {
    val colors = MaterialTheme.colorScheme
    val connected = connection.state == LinkState.Connected
    val statusText = when (connection.state) {
        LinkState.Connecting -> stringResource(R.string.connecting)
        LinkState.Discovering -> stringResource(R.string.discovering)
        LinkState.Connected -> stringResource(R.string.factory_ready)
        LinkState.Disconnected -> stringResource(R.string.disconnected)
    }
    val statusColor = when {
        connected -> ConnectedDeviceGreen
        connection.error != null -> colors.error
        else -> colors.onSurfaceVariant
    }
    Surface(color = colors.surface) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painterResource(R.drawable.ic_back),
                    stringResource(R.string.back),
                    tint = colors.primary
                )
            }
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    stringResource(R.string.factory_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    (device.name ?: stringResource(R.string.unknown_device)) + " · " + device.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(shape = CircleShape, color = statusColor.copy(alpha = 0.14f)) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(6.dp).background(statusColor, CircleShape))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = statusColor
                    )
                }
            }
            if (onOpenMenu != null) SettingsMenuButton(onOpenMenu)
        }
    }
}

@Composable
private fun FactorySystemRow(connected: Boolean, actions: FactoryActions) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FactorySystemButton(
            Modifier.weight(1f),
            icon = R.drawable.ic_factory_register,
            title = R.string.factory_register,
            command = "BFSreg",
            enabled = connected,
            onClick = actions.register
        )
        FactorySystemButton(
            Modifier.weight(1f),
            icon = R.drawable.ic_factory_summary,
            title = R.string.factory_summary,
            command = "BFSend",
            enabled = connected,
            onClick = actions.summary
        )
        FactorySystemButton(
            Modifier.weight(1f),
            icon = R.drawable.ic_factory_exit,
            title = R.string.factory_exit,
            command = "BFSext",
            enabled = connected,
            onClick = actions.exit
        )
    }
}

@Composable
private fun FactorySystemButton(
    modifier: Modifier,
    icon: Int,
    title: Int,
    command: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val content = if (enabled) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.45f)
    Surface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        contentColor = content,
        shadowElevation = 1.dp
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(26.dp).background(
                    if (enabled) colors.primaryContainer else colors.surfaceVariant,
                    RoundedCornerShape(8.dp)
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = content
                )
            }
            Spacer(Modifier.width(6.dp))
            Column {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                    maxLines = 1
                )
                Text(
                    command,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontFamily = MapleMonoFontFamily,
                    color = colors.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FactoryItemsCard(
    modifier: Modifier,
    states: Map<Int, FactoryItemState>,
    details: Map<Int, String>,
    expandedId: Int?,
    activeId: Int?,
    running: Boolean,
    connected: Boolean,
    onToggle: (Int) -> Unit,
    onStart: (FactoryTestItem) -> Unit,
    onStop: () -> Unit,
    onSubmitManual: (Boolean) -> Unit,
    onReset: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val passed = factoryPassCount(states)
    val listState = rememberLazyListState()
    Surface(modifier, shape = RoundedCornerShape(20.dp), color = colors.surface, shadowElevation = 1.dp) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.factory_items_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.factory_items_summary, factoryItems.size, passed),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                FactoryResetButton(onClick = onReset)
            }
            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                    .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
            ) {
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        itemsIndexed(factoryItems, key = { _, item -> item.id }) { index, item ->
                            val state = states[item.id] ?: FactoryItemState.NotRun
                            FactoryItemRow(
                                displayIndex = index + 1,
                                item = item,
                                state = state,
                                detail = details[item.id].orEmpty(),
                                expanded = expandedId == item.id,
                                active = activeId == item.id,
                                running = running,
                                connected = connected,
                                onToggle = { onToggle(item.id) },
                                onStart = { onStart(item) },
                                onStop = onStop,
                                onSubmitManual = onSubmitManual
                            )
                            if (index < factoryItems.lastIndex) {
                                HorizontalDivider(color = colors.outlineVariant)
                            }
                        }
                    }
                    FactoryScrollbar(
                        listState,
                        Modifier.width(7.dp).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FactoryItemRow(
    displayIndex: Int,
    item: FactoryTestItem,
    state: FactoryItemState,
    detail: String,
    expanded: Boolean,
    active: Boolean,
    running: Boolean,
    connected: Boolean,
    onToggle: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSubmitManual: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val activeBackground = if (active) colors.primaryContainer.copy(alpha = if (dark) 0.55f else 0.6f) else Color.Transparent
    val tag = when {
        item.manual || item.operatorTag -> R.string.factory_tag_manual
        item.longRun -> R.string.factory_tag_long_run
        else -> null
    }
    val disabledContainer = colors.surfaceVariant.copy(alpha = 0.7f)
    val disabledContent = colors.onSurfaceVariant.copy(alpha = 0.45f)
    val pauseContainer = if (dark) colors.secondaryContainer else Color(0xFFFFF4D6)
    val pauseContent = if (dark) colors.secondary else Color(0xFFB87400)
    val hasDetail = detail.isNotEmpty()
    val itemActive = running && active
    val toggleEnabled = connected && (itemActive || !running)
    val toggleContainer = when {
        !toggleEnabled -> disabledContainer
        itemActive -> pauseContainer
        else -> colors.primaryContainer
    }
    val toggleContent = when {
        !toggleEnabled -> disabledContent
        itemActive -> pauseContent
        else -> colors.primary
    }

    Column(Modifier.fillMaxWidth().background(activeBackground)) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = hasDetail, onClick = onToggle)
                .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(38.dp).background(
                    if (active) colors.primaryContainer else colors.surfaceVariant,
                    RoundedCornerShape(10.dp)
                ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    String.format(java.util.Locale.US, "%02d", displayIndex),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = MapleMonoFontFamily,
                    color = if (active) colors.primary else colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        stringResource(item.name),
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (tag != null) {
                        Surface(shape = RoundedCornerShape(6.dp), color = colors.surfaceVariant) {
                            Text(
                                stringResource(tag),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                FactoryStatusLine(state)
            }
            Spacer(Modifier.width(8.dp))
            ActionPill(
                label = stringResource(if (itemActive) R.string.factory_pause else R.string.factory_start),
                icon = if (itemActive) R.drawable.ic_pause else R.drawable.ic_play,
                enabled = toggleEnabled,
                container = toggleContainer,
                content = toggleContent,
                onClick = if (itemActive) onStop else onStart
            )
            if (hasDetail) {
                Spacer(Modifier.width(2.dp))
                Icon(
                    painterResource(R.drawable.ic_chevron),
                    contentDescription = stringResource(
                        if (expanded) R.string.factory_collapse_item else R.string.factory_expand_item
                    ),
                    modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                    tint = colors.onSurfaceVariant
                )
            }
        }
        if (expanded && hasDetail) {
            Column(
                Modifier.fillMaxWidth().padding(start = 60.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (detail.isNotEmpty()) {
                    Text(
                        detail,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                if (item.manual && state == FactoryItemState.AwaitingManual) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ManualJudgePill(
                            label = stringResource(R.string.factory_state_pass),
                            enabled = connected,
                            color = ConnectedDeviceGreen,
                            onClick = { onSubmitManual(true) }
                        )
                        ManualJudgePill(
                            label = stringResource(R.string.factory_state_fail),
                            enabled = connected,
                            color = colors.error,
                            onClick = { onSubmitManual(false) }
                        )
                    }
                } else if (item.hint != null && (state == FactoryItemState.Running || state == FactoryItemState.Pending)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Text(
                            stringResource(item.hint),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: Int,
    enabled: Boolean,
    container: Color,
    content: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = container,
        contentColor = content
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(11.dp),
                tint = content
            )
            Spacer(Modifier.width(3.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = content,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FactoryStatusLine(state: FactoryItemState) {
    val colors = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val label: Int
    val foreground: Color
    when (state) {
        FactoryItemState.NotRun -> {
            label = R.string.factory_state_not_run
            foreground = colors.onSurfaceVariant
        }
        FactoryItemState.Running, FactoryItemState.Pending -> {
            label = R.string.factory_state_running
            foreground = colors.primary
        }
        FactoryItemState.AwaitingManual -> {
            label = R.string.factory_state_awaiting_manual
            foreground = colors.secondary
        }
        FactoryItemState.Pass -> {
            label = R.string.factory_state_pass
            foreground = ConnectedDeviceGreen
        }
        FactoryItemState.Fail -> {
            label = R.string.factory_state_fail
            foreground = colors.error
        }
        FactoryItemState.Timeout -> {
            label = R.string.factory_state_timeout
            foreground = if (dark) Color(0xFFFFB65C) else Color(0xFFD97706)
        }
        FactoryItemState.Unsupported -> {
            label = R.string.factory_state_unsupported
            foreground = colors.onSurfaceVariant
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp).background(foreground, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            fontWeight = FontWeight.Medium,
            color = foreground,
            maxLines = 1
        )
    }
}

@Composable
private fun ManualJudgePill(label: String, enabled: Boolean, color: Color, onClick: () -> Unit) {
    val content = if (enabled) color else color.copy(alpha = 0.4f)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        contentColor = content
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = content
        )
    }
}

@Composable
private fun FactoryLogCard(
    modifier: Modifier,
    logs: List<FactoryLogEntry>,
    showHex: Boolean,
    onShowHexChange: (Boolean) -> Unit,
    autoScroll: Boolean,
    onAutoScrollChange: (Boolean) -> Unit,
    onClearLog: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(logs.size, autoScroll) {
        if (autoScroll && logs.isNotEmpty()) {
            listState.scrollToItem(logs.lastIndex)
        }
    }
    Surface(
        modifier,
        shape = RoundedCornerShape(20.dp),
        color = FactoryLogBackground,
        contentColor = FactoryLogForeground
    ) {
        Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.ea_log_label),
                    modifier = Modifier
                        .background(FactoryLogLabelBackground, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = MapleMonoFontFamily,
                    color = FactoryLogForeground
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.factory_log_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = FactoryLogForeground
                )
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = onClearLog,
                    shape = CircleShape,
                    color = Color(0xFF333B45),
                    contentColor = FactoryLogForeground
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_delete),
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = FactoryLogForeground
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.factory_clear_log),
                            style = MaterialTheme.typography.labelSmall,
                            color = FactoryLogForeground
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LogCheckbox(
                    checked = showHex,
                    onCheckedChange = onShowHexChange,
                    label = stringResource(R.string.factory_show_hex)
                )
                LogCheckbox(
                    checked = autoScroll,
                    onCheckedChange = onAutoScrollChange,
                    label = stringResource(R.string.factory_auto_scroll)
                )
            }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (logs.isEmpty()) {
                    Text(
                        stringResource(R.string.factory_log_empty),
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.bodySmall,
                        color = FactoryLogTime
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(logs) { _, entry -> FactoryLogLine(entry, showHex) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String) {
    val accent = Color(0xFF38BDF8)
    Row(
        Modifier.clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(16.dp)
                .background(if (checked) accent else Color.Transparent, RoundedCornerShape(3.dp))
                .border(1.dp, if (checked) accent else Color(0xFF64748B), RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = Color(0xFF0B1B2B)
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = FactoryLogForeground,
            maxLines = 1
        )
    }
}

@Composable
private fun FactoryLogLine(entry: FactoryLogEntry, showHex: Boolean) {
    val text = remember(entry, showHex) {
        val messageColor = when (entry.kind) {
            FactoryLogKind.Tx -> FactoryLogTx
            FactoryLogKind.Rx -> FactoryLogRx
            FactoryLogKind.Info -> FactoryLogInfo
            FactoryLogKind.Error -> FactoryLogError
        }
        buildAnnotatedString {
            append(entry.time)
            append("  ")
            withStyle(SpanStyle(color = messageColor)) {
                append(entry.text)
                if (showHex && !entry.rawText.isNullOrEmpty()) {
                    append("   ")
                    append(entry.rawText)
                }
            }
        }
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
        fontFamily = MapleMonoFontFamily,
        color = FactoryLogTime
    )
}

@Composable
private fun FactoryResetButton(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = DeepBlueButton,
        contentColor = Color.White
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painterResource(R.drawable.ic_refresh),
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = Color.White
            )
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(R.string.factory_reset),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }
    }
}

@Composable
private fun FactoryScrollbar(listState: LazyListState, modifier: Modifier = Modifier) {
    val layoutInfo = listState.layoutInfo
    val total = layoutInfo.totalItemsCount
    val visible = layoutInfo.visibleItemsInfo
    if (total == 0 || visible.isEmpty() || visible.size >= total) {
        // Keep occupying the same width before first layout / when not scrollable,
        // otherwise the list width (and the Start button) shifts once the scrollbar appears.
        Spacer(modifier)
        return
    }
    val first = visible.first()
    val scrolled = first.index + (-first.offset.toFloat() / first.size.coerceAtLeast(1))
    val maxScroll = (total - visible.size).toFloat().coerceAtLeast(1f)
    val fraction = (scrolled / maxScroll).coerceIn(0f, 1f)
    val visibleFraction = visible.size.toFloat() / total
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val thumbColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Canvas(modifier) {
        val radius = CornerRadius(size.width / 2f, size.width / 2f)
        drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
        val thumbHeight = (size.height * visibleFraction).coerceIn(24.dp.toPx(), size.height)
        val top = (size.height - thumbHeight) * fraction
        drawRoundRect(
            color = thumbColor,
            topLeft = Offset(0f, top),
            size = Size(size.width, thumbHeight),
            cornerRadius = radius
        )
    }
}
