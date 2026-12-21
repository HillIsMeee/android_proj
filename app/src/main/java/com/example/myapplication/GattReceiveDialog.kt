package com.example.myapplication

import android.view.Gravity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.myapplication.ui.theme.MapleMonoFontFamily

@Composable
internal fun GattReceiveDialog(
    id: GattCharacteristicId,
    received: SnapshotStateList<String>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var frozenRecords by remember(id) { mutableStateOf<List<String>?>(null) }
    val paused = frozenRecords != null
    // Avoid copying the whole history for every received packet; LazyColumn reads indices lazily.
    val displayedRecords: List<String> = frozenRecords ?: received
    val count = displayedRecords.size
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (count - 1).coerceAtLeast(0))
    var previousCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(count) {
        val wasAtEnd = (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= previousCount - 1
        if (count > 0 && wasAtEnd && !listState.isScrollInProgress) listState.requestScrollToItem(count - 1)
        previousCount = count
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            val gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            if (window != null && window.attributes.gravity != gravity) window.setGravity(gravity)
        }
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.90f).padding(bottom = 8.dp),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.gatt_receive_history), style = MaterialTheme.typography.titleMedium)
                        val uuid = id.uuid.gattDisplay()
                        Caption(if (id.isJw01Log) uuid else "$uuid · ${stringResource(R.string.gatt_utf8)}")
                    }
                    FilledIconButton(
                        onClick = { frozenRecords = if (paused) null else received.toList() },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (paused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                            contentColor = if (paused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            painterResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause),
                            stringResource(if (paused) R.string.gatt_resume_display else R.string.gatt_pause_display)
                        )
                    }
                    FilledIconButton(
                        onClick = {
                            onClear()
                            if (paused) frozenRecords = emptyList()
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.gatt_clear_received))
                    }
                    VerticalDivider(Modifier.padding(horizontal = 4.dp).height(20.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.gatt_close_received))
                    }
                }
                HorizontalDivider()
                if (count == 0) {
                    val message = if (paused) R.string.gatt_display_paused else R.string.gatt_waiting_for_data
                    Caption(stringResource(message), Modifier.padding(16.dp))
                } else {
                    SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            items(count) { index ->
                                Text(
                                    displayedRecords[index].ifEmpty { stringResource(R.string.gatt_empty_value) },
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = MapleMonoFontFamily,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
