package com.example.myapplication

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

@Composable
internal fun ScanSortMenu(
    order: ScanSort,
    scanning: Boolean,
    onSortSelected: (ScanSort) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(modifier.padding(start = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledIconButton(
                onClick = { expanded = true },
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(8.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (expanded) colors.primary else colors.primaryContainer,
                    contentColor = if (expanded) colors.onPrimary else colors.onPrimaryContainer
                )
            ) {
                Icon(
                    painterResource(R.drawable.ic_sort),
                    stringResource(R.string.scan_sort_title),
                    modifier = Modifier.size(20.dp)
                )
            }
            if (scanning) Caption(stringResource(R.string.scanning))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(240.dp),
            offset = DpOffset(0.dp, 4.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = colors.surface
        ) {
            Text(
                stringResource(R.string.scan_sort_title), Modifier.padding(start = 16.dp, top = 4.dp, bottom = 10.dp),
                style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant
            )
            HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp), color = colors.outlineVariant)
            ScanSort.entries.forEach { option ->
                val active = order == option
                val itemModifier = Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(10.dp))
                    .semantics { selected = active }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                stringResource(option.label), style = MaterialTheme.typography.bodyLarge,
                                color = if (active) colors.primary else colors.onSurface
                            )
                            Caption(stringResource(option.description))
                        }
                    },
                    onClick = {
                        onSortSelected(option)
                        expanded = false
                    },
                    modifier = if (active) itemModifier.background(colors.primaryContainer) else itemModifier,
                    trailingIcon = if (active) {
                        { Icon(painterResource(R.drawable.ic_check), null, tint = colors.primary) }
                    } else null
                )
            }
        }
    }
}
