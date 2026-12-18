package com.example.myapplication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.example.myapplication.ui.theme.MapleMonoFontFamily
import kotlin.math.roundToInt

private val LogBackground = Color(0xFF101010)
private val LogForeground = Color(0xFFF2F2F2)
private val LogLabelBackground = Color(0xFF4A4A4A)

@Composable
internal fun EaIntfScreen(
    device: Advertisement,
    connection: Connection,
    characteristicId: GattCharacteristicId,
    responses: List<EaDebugResponse>,
    onBack: () -> Unit,
    onEnableReceive: () -> Unit,
    onSend: (EaDebugRequest) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val transfer = connection.transfers[characteristicId]
    val state = connection.state
    val connected = state == LinkState.Connected
    val pending = connection.pending
    // Enabling notifications happens automatically on entry and should not make Confirm flicker disabled.
    val autoEnabling = pending?.action == GattAction.EnableUpdates && pending.characteristic == characteristicId
    val eaWritePending = pending?.action == GattAction.Write && pending.characteristic == characteristicId
    val busy = pending != null && !autoEnabling && !eaWritePending
    val context = LocalContext.current
    val inputStore = remember(context, device.address) { EaIntfInputStore(context, device.address) }
    var opsText by rememberSaveable(device.address) { mutableStateOf(inputStore.ops) }
    var addressText by rememberSaveable(device.address) { mutableStateOf(inputStore.memAddress) }
    var lengthText by rememberSaveable(device.address) { mutableStateOf(inputStore.length) }
    var receiveRequested by rememberSaveable(device.address) { mutableStateOf(false) }
    var expandedLog by rememberSaveable(device.address) { mutableStateOf(false) }
    var queuedRequest by remember(device.address) { mutableStateOf<EaDebugRequest?>(null) }

    LaunchedEffect(state, connection.pending, transfer?.receiving) {
        if (!receiveRequested && connected && transfer?.receiving != true && connection.pending == null) {
            receiveRequested = true
            onEnableReceive()
        }
    }
    LaunchedEffect(connection.pending) {
        if (connection.pending == null) {
            queuedRequest?.let { request ->
                queuedRequest = null
                onSend(request)
            }
        }
    }

    val ops = parseUInt32(opsText)
    val address = parseUInt32(addressText)
    val length = parseUInt32(lengthText)
    val opsValid = opsText.isBlank() || ops != null
    val addressValid = addressText.isBlank() || address != null
    val lengthValid = lengthText.isBlank() || length != null
    val canSend = connected && !busy && opsValid && addressValid && lengthValid
    val logText = responses.asReversed()
        .map { it.log.trimEnd('\u0000', '\n') }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
        .trim()
    val logScroll = rememberScrollState()
    val expandedScroll = rememberScrollState()
    LaunchedEffect(logText, logScroll.maxValue) { logScroll.scrollTo(logScroll.maxValue) }
    LaunchedEffect(logText, expandedScroll.maxValue) { expandedScroll.scrollTo(expandedScroll.maxValue) }

    BackHandler(onBack = onBack)
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Column(Modifier.fillMaxSize()) {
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
                        stringResource(R.string.ea_intf),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                    )
                    EaCaption((device.name ?: stringResource(R.string.unknown_device)) + " · " + device.address)
                }
                if (responses.isNotEmpty()) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_clear),
                            contentDescription = stringResource(R.string.ea_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp)) {
            Text(
                stringResource(R.string.ea_intf_id),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold
            )
            EqualHeightColumns(Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp)) {
          Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
                OutlinedTextField(
                    value = opsText,
                    onValueChange = {
                        opsText = it
                        inputStore.saveOps(it)
                    },
                    label = { Text(stringResource(R.string.ea_eops)) },
                    isError = opsText.isNotBlank() && !opsValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = addressText,
                    onValueChange = {
                        addressText = it
                        inputStore.saveAddress(it)
                    },
                    label = { Text(stringResource(R.string.ea_address)) },
                    isError = addressText.isNotBlank() && !addressValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = lengthText,
                    onValueChange = {
                        lengthText = it
                        inputStore.saveLength(it)
                    },
                    label = { Text(stringResource(R.string.ea_length)) },
                    isError = lengthText.isNotBlank() && !lengthValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val request = EaDebugRequest(
                            eOps = (ops ?: 0).toInt(),
                            memAddr = address ?: 0,
                            memDataLen = length ?: 0
                        )
                        if (connection.pending == null) onSend(request) else queuedRequest = request
                    },
                    enabled = canSend,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.ea_confirm)) }
                if (opsText.isNotBlank() && !opsValid) {
                    EaCaption(stringResource(R.string.ea_eops_invalid), color = MaterialTheme.colorScheme.error)
                } else if (addressText.isNotBlank() && !addressValid) {
                    EaCaption(stringResource(R.string.ea_address_invalid), color = MaterialTheme.colorScheme.error)
                } else if (lengthText.isNotBlank() && !lengthValid) {
                    EaCaption(stringResource(R.string.ea_length_invalid), color = MaterialTheme.colorScheme.error)
                } else if (!connected) {
                    EaCaption(stringResource(statusLabel(state)))
                }
                transfer?.error?.let {
                    Text(it.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
          }
          Surface(
                Modifier.fillMaxSize(),
                shape = RoundedCornerShape(8.dp),
                color = LogBackground,
                contentColor = LogForeground
          ) {
                Column(Modifier.fillMaxSize().padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.ea_log_label),
                            modifier = Modifier
                                .background(LogLabelBackground, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = MapleMonoFontFamily,
                            color = LogForeground
                        )
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            onClick = { expandedLog = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_expand),
                                contentDescription = stringResource(R.string.ea_expand_log),
                                tint = LogForeground
                            )
                        }
                    }
                    SelectionContainer(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(logScroll)
                    ) {
                        Text(
                            logText,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MapleMonoFontFamily,
                            color = LogForeground
                        )
                    }
                }
          }
          }
        }
    }
    }
    if (expandedLog) {
        Dialog(
            onDismissRequest = { expandedLog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                Modifier.fillMaxSize(),
                color = LogBackground,
                contentColor = LogForeground
            ) {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.ea_log_label),
                            modifier = Modifier
                                .background(LogLabelBackground, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MapleMonoFontFamily,
                            color = LogForeground
                        )
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { expandedLog = false }) {
                            Icon(
                                painterResource(R.drawable.ic_back),
                                contentDescription = stringResource(R.string.ea_close_log),
                                tint = LogForeground
                            )
                        }
                    }
                    SelectionContainer(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(expandedScroll)
                    ) {
                        Text(
                            logText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = MapleMonoFontFamily,
                            color = LogForeground
                        )
                    }
                }
            }
        }
    }
}

// Measures the left column first, then fixes the right column to the same height in one pass.
@Composable
private fun EqualHeightColumns(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(
        modifier = modifier,
        content = content
    ) { measurables, constraints ->
        if (measurables.size != 2) return@Layout layout(constraints.maxWidth, constraints.minHeight) {}
        val (leftMeasurable, rightMeasurable) = measurables
        val spacing = 12.dp.roundToPx()
        val availableWidth = (constraints.maxWidth - spacing).coerceAtLeast(0)
        val leftWidth = (availableWidth * 0.42f).roundToInt()
        val rightWidth = (availableWidth - leftWidth).coerceAtLeast(0)
        val left = leftMeasurable.measure(
            Constraints(
                minWidth = leftWidth,
                maxWidth = leftWidth,
                minHeight = 0,
                maxHeight = constraints.maxHeight
            )
        )
        val rowHeight = left.height
        val right = rightMeasurable.measure(Constraints.fixed(rightWidth, rowHeight))
        val height = rowHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            left.placeRelative(0, 0)
            right.placeRelative(leftWidth + spacing, 0)
        }
    }
}

@Composable
private fun EaCaption(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = color)
}

private fun statusLabel(state: LinkState): Int = when (state) {
    LinkState.Connecting -> R.string.connecting
    LinkState.Discovering -> R.string.discovering
    LinkState.Connected -> R.string.connected
    LinkState.Disconnected -> R.string.disconnected
}
