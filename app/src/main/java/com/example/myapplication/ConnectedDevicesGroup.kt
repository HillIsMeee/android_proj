package com.example.myapplication

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.ui.theme.ConnectedDeviceGreen
import com.example.myapplication.ui.theme.MapleMonoFontFamily

private const val MAX_VISIBLE_DEVICES = 3
private val ConnectedDeviceNameFont = FontFamily(Font(R.font.katibeh_regular))

@Composable
internal fun ConnectedDevicesGroup(
    devices: List<Advertisement>,
    onViewServices: (Advertisement) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val unnamed = stringResource(R.string.unknown_device)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f))
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                    .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(ConnectedDeviceGreen, CircleShape))
                        Text(
                            stringResource(R.string.scan_connected_devices), Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Surface(shape = CircleShape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                            Text(
                                devices.size.toString(), Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    if (!expanded) {
                        Text(
                            devices.take(MAX_VISIBLE_DEVICES).joinToString("   ·   ") { it.name ?: unnamed },
                            modifier = Modifier.padding(start = 16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    painterResource(R.drawable.ic_chevron), null,
                    Modifier.size(20.dp).rotate(if (expanded) 0f else -90f),
                    tint = if (expanded) colors.primary else colors.onSurfaceVariant
                )
            }
            if (expanded) CompactConnectedList(devices, onViewServices, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CompactConnectedList(
    devices: List<Advertisement>,
    onViewServices: (Advertisement) -> Unit,
    modifier: Modifier = Modifier
) {
    val state = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val showScrollbar = devices.size > MAX_VISIBLE_DEVICES
    val rowHeight = with(LocalDensity.current) { 54.sp.toDp() } + 8.dp
    Box(
        modifier.height(rowHeight * minOf(devices.size, MAX_VISIBLE_DEVICES)).padding(horizontal = 14.dp)
            .drawWithContent {
                drawContent()
                if (!showScrollbar) return@drawWithContent
                val rowPixels = rowHeight.roundToPx()
                val fullHeight = rowPixels * devices.size.toFloat()
                if (fullHeight <= size.height || size.height <= 0f) return@drawWithContent
                val thumbHeight = (size.height * size.height / fullHeight).coerceIn(minOf(16.dp.toPx(), size.height), size.height)
                val offset = state.firstVisibleItemIndex * rowPixels + state.firstVisibleItemScrollOffset
                val progress = (offset / (fullHeight - size.height)).coerceIn(0f, 1f)
                val width = 3.dp.toPx()
                drawRoundRect(
                    color = colors.primary,
                    topLeft = Offset(size.width - width, progress * (size.height - thumbHeight)),
                    size = Size(width, thumbHeight),
                    cornerRadius = CornerRadius(width / 2)
                )
            }
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(end = if (showScrollbar) 8.dp else 0.dp),
            state = state
        ) {
            items(devices, key = { it.address }) { device ->
                Column(Modifier.height(rowHeight)) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                device.name ?: stringResource(R.string.unknown_device),
                                fontFamily = ConnectedDeviceNameFont,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                fontSize = 24.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                device.address, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { onViewServices(device) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                stringResource(R.string.view_services).uppercase(),
                                fontFamily = MapleMonoFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
