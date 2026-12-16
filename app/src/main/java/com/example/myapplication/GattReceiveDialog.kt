package com.example.myapplication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun GattReceiveDialog(id: GattCharacteristicId, received: List<String>, onDismiss: () -> Unit) {
    val count = received.size
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (count - 1).coerceAtLeast(0))
    var previousCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(count) {
        val wasAtEnd = (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= previousCount - 1
        if (count > 0 && wasAtEnd && !listState.isScrollInProgress) listState.requestScrollToItem(count - 1)
        previousCount = count
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.70f),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.gatt_receive_history), style = MaterialTheme.typography.titleMedium)
                        val format = if (id.isJw01Log) "JW01" else stringResource(R.string.gatt_utf8)
                        Caption("${id.uuid.gattDisplay()} · $format")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.gatt_close_received))
                    }
                }
                HorizontalDivider()
                if (count == 0) {
                    Caption(stringResource(R.string.gatt_waiting_for_data), Modifier.padding(16.dp))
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
                                    received[index].ifEmpty { stringResource(R.string.gatt_empty_value) },
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
