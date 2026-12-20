package com.example.myapplication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.myapplication.ui.theme.DeepBlueButton
import com.example.myapplication.ui.theme.MapleMonoFontFamily

private val LogBackground = Color(0xFF262B33)
private val LogForeground = Color(0xFFF2F2F2)
private val LogLabelBackground = Color(0xFF4A4A4A)
private val FavoriteStar = Color(0xFFF5B400)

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
    val favoritesStore = remember(context) { EaIntfFavorites(context) }
    var favorites by remember { mutableStateOf(favoritesStore.keys) }
    var opsText by rememberSaveable(device.address) { mutableStateOf(inputStore.ops) }
    var addressText by rememberSaveable(device.address) { mutableStateOf(inputStore.memAddress) }
    var lengthText by rememberSaveable(device.address) { mutableStateOf(inputStore.length) }
    var receiveRequested by rememberSaveable(device.address) { mutableStateOf(false) }
    var expandedKey by rememberSaveable(device.address) { mutableStateOf<String?>(null) }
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
                        IconButton(onClick = onClear) {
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
            Column(
                Modifier.fillMaxSize().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                sortEaIntfEntries(eaIntfEntries, favorites).forEach { entry ->
                    EaIntfCard(
                        entry = entry,
                        expanded = expandedKey == entry.key,
                        onToggle = { expandedKey = if (expandedKey == entry.key) null else entry.key },
                        favorite = entry.key in favorites,
                        onToggleFavorite = { favorites = favoritesStore.toggle(entry.key) },
                        summary = stringResource(
                            R.string.ea_summary,
                            opsText.trim().ifEmpty { "0" },
                            addressText.trim().ifEmpty { "0" },
                            lengthText.trim().ifEmpty { "0" }
                        ),
                        opsText = opsText,
                        onOpsChange = {
                            if (it.length <= 3) {
                                opsText = it
                                inputStore.saveOps(it)
                            }
                        },
                        opsValid = opsValid,
                        addressText = addressText,
                        onAddressChange = {
                            addressText = it
                            inputStore.saveAddress(it)
                        },
                        addressValid = addressValid,
                        lengthText = lengthText,
                        onLengthChange = {
                            lengthText = it
                            inputStore.saveLength(it)
                        },
                        lengthValid = lengthValid,
                        confirmLabel = stringResource(R.string.ea_confirm),
                        onConfirm = {
                            val request = EaDebugRequest(
                                eOps = (ops ?: 0).toInt(),
                                memAddr = address ?: 0,
                                memDataLen = length ?: 0
                            )
                            if (connection.pending == null) onSend(request) else queuedRequest = request
                        },
                        confirmEnabled = canSend,
                        statusMessage = when {
                            opsText.isNotBlank() && !opsValid ->
                                stringResource(R.string.ea_eops_invalid) to MaterialTheme.colorScheme.error
                            addressText.isNotBlank() && !addressValid ->
                                stringResource(R.string.ea_address_invalid) to MaterialTheme.colorScheme.error
                            lengthText.isNotBlank() && !lengthValid ->
                                stringResource(R.string.ea_length_invalid) to MaterialTheme.colorScheme.error
                            !connected -> stringResource(statusLabel(state)) to MaterialTheme.colorScheme.onSurfaceVariant
                            else -> null
                        },
                        transferError = transfer?.error,
                        logText = logText,
                        logScroll = logScroll,
                        onExpandLog = { expandedLog = true }
                    )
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

@Composable
private fun EaIntfCard(
    entry: EaIntfEntry,
    expanded: Boolean,
    onToggle: () -> Unit,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    summary: String,
    opsText: String,
    onOpsChange: (String) -> Unit,
    opsValid: Boolean,
    addressText: String,
    onAddressChange: (String) -> Unit,
    addressValid: Boolean,
    lengthText: String,
    onLengthChange: (String) -> Unit,
    lengthValid: Boolean,
    confirmLabel: String,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean,
    statusMessage: Pair<String, Color>?,
    transferError: BleError?,
    logText: String,
    logScroll: ScrollState,
    onExpandLog: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        shadowElevation = 1.dp
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle)
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(entry.title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(shape = RoundedCornerShape(6.dp), color = colors.primaryContainer) {
                            Text(
                                stringResource(entry.badge),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                FilledIconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(36.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = colors.surfaceVariant,
                        contentColor = if (favorite) FavoriteStar else colors.onSurfaceVariant
                    )
                ) {
                    Icon(
                        painterResource(if (favorite) R.drawable.ic_star_filled else R.drawable.ic_star),
                        contentDescription = stringResource(if (favorite) R.string.ea_unfavorite else R.string.ea_favorite),
                        modifier = Modifier.size(20.dp),
                        tint = if (favorite) FavoriteStar else colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.size(8.dp))
                FilledIconButton(
                    onClick = onToggle,
                    modifier = Modifier.size(36.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer
                    )
                ) {
                    Icon(
                        painterResource(R.drawable.ic_chevron),
                        contentDescription = stringResource(
                            if (expanded) R.string.ea_collapse_item else R.string.ea_expand_item
                        ),
                        modifier = Modifier.size(20.dp).rotate(if (expanded) 180f else 0f),
                        tint = colors.onPrimaryContainer
                    )
                }
            }
            if (expanded) {
                HorizontalDivider(color = colors.outlineVariant)
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = addressText,
                            onValueChange = onAddressChange,
                            label = { Text(stringResource(R.string.ea_address)) },
                            isError = addressText.isNotBlank() && !addressValid,
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = DeepBlueButton,
                                disabledBorderColor = DeepBlueButton
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lengthText,
                            onValueChange = onLengthChange,
                            label = { Text(stringResource(R.string.ea_length)) },
                            isError = lengthText.isNotBlank() && !lengthValid,
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = DeepBlueButton,
                                disabledBorderColor = DeepBlueButton
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = opsText,
                            onValueChange = onOpsChange,
                            label = { Text(stringResource(R.string.ea_eops)) },
                            isError = opsText.isNotBlank() && !opsValid,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.width(96.dp)
                        )
                        Button(
                            onClick = onConfirm,
                            enabled = confirmEnabled,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 12.dp)
                        ) { Text(confirmLabel) }
                    }
                    statusMessage?.let { (message, color) ->
                        EaCaption(message, color = color)
                    }
                    transferError?.let {
                        Text(it.text(), color = colors.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Surface(
                        Modifier.fillMaxWidth().height(200.dp),
                        shape = RoundedCornerShape(12.dp),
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
                                    onClick = onExpandLog,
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
