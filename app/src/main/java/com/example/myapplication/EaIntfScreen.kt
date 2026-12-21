package com.example.myapplication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import android.text.format.DateFormat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.myapplication.ui.theme.DeepBlueButton
import com.example.myapplication.ui.theme.MapleMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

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
    respond: EaRespond?,
    onBack: () -> Unit,
    onEnableReceive: () -> Unit,
    onSend: (EaDebugRequest) -> Unit,
    onSyncTime: (EaSyncTimeRequest) -> Unit,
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
    var queuedSync by remember(device.address) { mutableStateOf<EaSyncTimeRequest?>(null) }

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
            queuedSync?.let { request ->
                queuedSync = null
                onSyncTime(request)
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
    val logText = remember(responses, responses.size, responses.firstOrNull()) {
        responses.asReversed()
            .map { it.log.trimEnd('\u0000', '\n') }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }
    val sortedEntries = remember(favorites) { sortEaIntfEntries(eaIntfEntries, favorites) }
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
                sortedEntries.forEach { entry ->
                    if (entry.key == "id5") {
                        EaSyncTimeCard(
                            entry = entry,
                            expanded = expandedKey == entry.key,
                            onToggle = { expandedKey = if (expandedKey == entry.key) null else entry.key },
                            favorite = entry.key in favorites,
                            onToggleFavorite = { favorites = favoritesStore.toggle(entry.key) },
                            connected = connected,
                            busy = busy,
                            statusLabel = stringResource(statusLabel(state)),
                            respond = respond?.takeIf { it.requestId == EA_SYNC_TIME_PB_ID },
                            transferError = transfer?.error,
                            onSync = { request ->
                                if (connection.pending == null) onSyncTime(request) else queuedSync = request
                            }
                        )
                    } else {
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
            EaEntryHeader(
                entry = entry,
                expanded = expanded,
                onToggle = onToggle,
                favorite = favorite,
                onToggleFavorite = onToggleFavorite,
                summary = summary
            )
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
private fun EaEntryHeader(
    entry: EaIntfEntry,
    expanded: Boolean,
    onToggle: () -> Unit,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    summary: String
) {
    val colors = MaterialTheme.colorScheme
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
}

@Composable
private fun EaSyncTimeCard(
    entry: EaIntfEntry,
    expanded: Boolean,
    onToggle: () -> Unit,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    connected: Boolean,
    busy: Boolean,
    statusLabel: String,
    respond: EaRespond?,
    transferError: BleError?,
    onSync: (EaSyncTimeRequest) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var hour24 by rememberSaveable { mutableStateOf(DateFormat.is24HourFormat(context)) }
    val initial = remember { Calendar.getInstance() }
    var pickedYear by rememberSaveable { mutableStateOf(initial.get(Calendar.YEAR)) }
    var pickedMonth by rememberSaveable { mutableStateOf(initial.get(Calendar.MONTH) + 1) }
    var pickedDay by rememberSaveable { mutableStateOf(initial.get(Calendar.DAY_OF_MONTH)) }
    var pickedHour by rememberSaveable { mutableStateOf(initial.get(Calendar.HOUR_OF_DAY)) }
    var pickedMinute by rememberSaveable { mutableStateOf(initial.get(Calendar.MINUTE)) }
    var pickedSecond by rememberSaveable { mutableStateOf(initial.get(Calendar.SECOND)) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val timeFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
    val timeText = timeFormatter.format(Date(now))
    val request = eaSyncTimeRequest(Calendar.getInstance().apply { timeInMillis = now }, hour24)
    val pickedText = "%04d-%02d-%02d %02d:%02d:%02d".format(
        pickedYear, pickedMonth, pickedDay, pickedHour, pickedMinute, pickedSecond
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        shadowElevation = 1.dp
    ) {
        Column {
            EaEntryHeader(
                entry = entry,
                expanded = expanded,
                onToggle = onToggle,
                favorite = favorite,
                onToggleFavorite = onToggleFavorite,
                summary = "$timeText · ${request.timeZoneLabel()}"
            )
            if (expanded) {
                HorizontalDivider(color = colors.outlineVariant)
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        EaCaption(stringResource(R.string.ea_sync_current))
                        Text(
                            timeText,
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = MapleMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                        EaCaption(
                            stringResource(R.string.ea_sync_zone) + " " + request.timeZoneLabel()
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            stringResource(R.string.ea_sync_hour24),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(checked = hour24, onCheckedChange = { hour24 = it })
                    }
                    Button(
                        onClick = { onSync(eaSyncTimeRequest(Calendar.getInstance(), hour24)) },
                        enabled = connected && !busy,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) { Text(stringResource(R.string.ea_sync_button)) }
                    HorizontalDivider(color = colors.outlineVariant)
                    EaCaption(stringResource(R.string.ea_sync_edit_title))
                    Text(
                        pickedText,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = MapleMonoFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                    Button(
                        onClick = {
                            val current = Calendar.getInstance()
                            pickedYear = current.get(Calendar.YEAR)
                            pickedMonth = current.get(Calendar.MONTH) + 1
                            pickedDay = current.get(Calendar.DAY_OF_MONTH)
                            pickedHour = current.get(Calendar.HOUR_OF_DAY)
                            pickedMinute = current.get(Calendar.MINUTE)
                            pickedSecond = current.get(Calendar.SECOND)
                            showTimePicker = true
                        },
                        enabled = connected && !busy,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) { Text(stringResource(R.string.ea_sync_edit_button)) }
                    val syncStatus = when {
                        respond != null && respond.errorCode == 0 ->
                            stringResource(R.string.ea_sync_success) to colors.primary
                        respond != null ->
                            stringResource(R.string.ea_sync_failed, respond.errorCode) to colors.error
                        !connected ->
                            statusLabel to colors.onSurfaceVariant
                        else -> null
                    }
                    syncStatus?.let { (message, color) ->
                        EaCaption(message, color = color)
                    }
                    transferError?.let {
                        Text(it.text(), color = colors.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (showTimePicker) {
        EaTimePickerDialog(
            initialYear = pickedYear,
            initialMonth = pickedMonth,
            initialDay = pickedDay,
            initialHour = pickedHour,
            initialMinute = pickedMinute,
            initialSecond = pickedSecond,
            onDismiss = { showTimePicker = false },
            onConfirm = { year, month, day, hour, minute, second ->
                pickedYear = year
                pickedMonth = month
                pickedDay = day
                pickedHour = hour
                pickedMinute = minute
                pickedSecond = second
                showTimePicker = false
                val zone = eaSyncTimeRequest(Calendar.getInstance(), hour24)
                onSync(
                    EaSyncTimeRequest(
                        year = year,
                        month = month,
                        day = day,
                        hour = hour,
                        minute = minute,
                        second = second,
                        hour24 = hour24,
                        timeZone = zone.timeZone,
                        timeZoneHour = zone.timeZoneHour,
                        timeZoneMinute = zone.timeZoneMinute
                    )
                )
            }
        )
    }
}

@Composable
private fun EaTimePickerDialog(
    initialYear: Int,
    initialMonth: Int,
    initialDay: Int,
    initialHour: Int,
    initialMinute: Int,
    initialSecond: Int,
    onDismiss: () -> Unit,
    onConfirm: (year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int) -> Unit
) {
    var year by remember { mutableStateOf(initialYear.coerceIn(2000, 2099)) }
    var month by remember { mutableStateOf(initialMonth.coerceIn(1, 12)) }
    var day by remember { mutableStateOf(initialDay) }
    var hour by remember { mutableStateOf(initialHour.coerceIn(0, 23)) }
    var minute by remember { mutableStateOf(initialMinute.coerceIn(0, 59)) }
    var second by remember { mutableStateOf(initialSecond.coerceIn(0, 59)) }
    val maxDay = remember(year, month) { daysInMonth(year, month) }
    LaunchedEffect(maxDay) { if (day > maxDay) day = maxDay }
    val years = remember { (2000..2099).toList() }
    val months = remember { (1..12).toList() }
    val days = remember(maxDay) { (1..maxDay).toList() }
    val hours = remember { (0..23).toList() }
    val minutes = remember { (0..59).toList() }
    val seconds = remember { (0..59).toList() }
    val colors = MaterialTheme.colorScheme
    val itemHeight = 44.dp
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surface,
            tonalElevation = 3.dp
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(itemHeight * 5)) {
                    Box(
                        Modifier.align(Alignment.Center)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(itemHeight)
                            .background(colors.surfaceVariant.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                    )
                    Row(
                        Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WheelPicker(
                            values = years,
                            selectedIndex = year - 2000,
                            onSelected = { year = it },
                            modifier = Modifier.weight(1.4f)
                        )
                        WheelPicker(
                            values = months,
                            selectedIndex = month - 1,
                            onSelected = { month = it },
                            modifier = Modifier.weight(1f)
                        )
                        key(year, month) {
                            WheelPicker(
                                values = days,
                                selectedIndex = day.coerceAtMost(maxDay) - 1,
                                onSelected = { day = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        WheelPicker(
                            values = hours,
                            selectedIndex = hour,
                            onSelected = { hour = it },
                            modifier = Modifier.weight(1f)
                        )
                        WheelPicker(
                            values = minutes,
                            selectedIndex = minute,
                            onSelected = { minute = it },
                            modifier = Modifier.weight(1f)
                        )
                        WheelPicker(
                            values = seconds,
                            selectedIndex = second,
                            onSelected = { second = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
                Button(
                    onClick = { onConfirm(year, month, day, hour, minute, second) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.inverseSurface,
                        contentColor = colors.inverseOnSurface
                    )
                ) { Text(stringResource(R.string.ea_picker_confirm)) }
            }
        }
    }
}

@Composable
private fun WheelPicker(
    values: List<Int>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val itemHeight = 44.dp
    val initialIndex = selectedIndex.coerceIn(0, (values.size - 1).coerceAtLeast(0))
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val centerIndex by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            if (info.visibleItemsInfo.isEmpty()) return@derivedStateOf initialIndex
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index ?: initialIndex
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { centerIndex to state.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (index, scrolling) ->
                if (!scrolling && index in values.indices) onSelected(values[index])
            }
    }
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        state = state,
        flingBehavior = fling,
        contentPadding = PaddingValues(vertical = itemHeight * 2),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.height(itemHeight * 5)
    ) {
        itemsIndexed(values) { index, value ->
            Box(
                Modifier.fillMaxWidth().height(itemHeight).graphicsLayer {
                    val distance = abs(index - centerIndex)
                    val scale = when (distance) {
                        0 -> 1.4f
                        1 -> 1f
                        else -> 0.85f
                    }
                    scaleX = scale
                    scaleY = scale
                    alpha = when (distance) {
                        0 -> 1f
                        1 -> 0.45f
                        2 -> 0.25f
                        else -> 0.12f
                    }
                },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    value.toString(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = MapleMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1
                )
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
