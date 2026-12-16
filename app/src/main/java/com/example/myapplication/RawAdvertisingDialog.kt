package com.example.myapplication

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun RawAdvertisingDialog(advertisement: Advertisement, onDismiss: () -> Unit) {
    val bytes = advertisement.raw ?: return
    val raw = remember(bytes) { "0x" + bytes.toHexString(HexFormat.UpperCase) }
    val fields = remember(bytes) { bytes.parseAdvertisingFields() }
    val context = LocalContext.current
    val title = stringResource(R.string.raw_data)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(0.9f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(title) },
        text = {
            LazyColumn {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        SelectionContainer(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(raw, fontFamily = FontFamily.Monospace)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText(title, raw))
                            if (Build.VERSION.SDK_INT < 33) {
                                Toast.makeText(context, R.string.ad_copied, Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Text(stringResource(R.string.ad_copy))
                        }
                    }
                }
                item {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                        RawFieldRow(
                            stringResource(R.string.ad_len),
                            stringResource(R.string.ad_type),
                            stringResource(R.string.ad_value),
                            header = true
                        )
                    }
                }
                items(fields) { field ->
                    val hex = if (field.value.isEmpty()) "—" else "0x" + field.value.toHexString(HexFormat.UpperCase)
                    RawFieldRow(
                        length = field.length.toString(),
                        type = field.type?.adHex() ?: "—",
                        value = hex,
                        label = field.typeName(context.resources),
                        truncated = field.truncated
                    )
                    HorizontalDivider()
                }
                item {
                    if (fields.isEmpty()) Text(stringResource(R.string.no_data), Modifier.padding(top = 8.dp))
                    if (advertisement.truncated) {
                        Text(
                            stringResource(R.string.ad_packet_truncated),
                            Modifier.padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        stringResource(R.string.ad_raw_guide),
                        Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } }
    )
}

@Composable
private fun RawFieldRow(
    length: String,
    type: String,
    value: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    header: Boolean = false,
    truncated: Boolean = false
) {
    val weight = if (header) FontWeight.Bold else FontWeight.Normal
    Row(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
        Text(length, Modifier.weight(0.18f), fontFamily = FontFamily.Monospace, fontWeight = weight)
        Text(type, Modifier.weight(0.23f), fontFamily = FontFamily.Monospace, fontWeight = weight)
        Column(Modifier.weight(0.59f)) {
            Text(value, fontFamily = FontFamily.Monospace, fontWeight = weight)
            if (label != null) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (truncated) {
                Text(stringResource(R.string.ad_field_truncated), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
