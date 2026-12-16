package com.example.myapplication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun GattWriteDialog(
    characteristic: GattCharacteristic,
    mtu: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSend: (GattWriteMode, ByteArray) -> Unit
) {
    val modes = characteristic.writeModes
    if (modes.isEmpty()) return
    var mode by rememberSaveable(characteristic.uuid, characteristic.instanceId) { mutableStateOf(modes.first()) }
    var input by rememberSaveable { mutableStateOf("") }
    var hex by rememberSaveable { mutableStateOf(true) }
    val bytes = remember(input, hex) { if (hex) input.toGattHexBytes() else input.encodeToByteArray() }
    val limit = mode.valueLimit(mtu)
    val invalid = hex && input.isNotBlank() && bytes == null
    val tooLong = bytes != null && bytes.size > limit

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gatt_send_title, characteristic.uuid.gattDisplay())) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = hex, onClick = { hex = true }, label = { Text(stringResource(R.string.gatt_hex)) })
                    FilterChip(selected = !hex, onClick = { hex = false }, label = { Text(stringResource(R.string.gatt_utf8)) })
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.gatt_payload)) },
                    minLines = 2,
                    maxLines = 4,
                    isError = invalid || tooLong,
                    supportingText = {
                        if (invalid) Text(stringResource(R.string.gatt_hex_invalid))
                        else Text(stringResource(R.string.gatt_write_limit, bytes?.size ?: 0, limit))
                    }
                )
                if (modes.size == 1) {
                    Caption(stringResource(mode.label))
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        modes.forEach { option ->
                            FilterChip(
                                selected = mode == option,
                                onClick = { mode = option },
                                label = { Text(stringResource(option.label)) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { bytes?.let { onSend(mode, it) } },
                enabled = !busy && bytes?.isNotEmpty() == true && !tooLong
            ) {
                Text(stringResource(R.string.gatt_send))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
