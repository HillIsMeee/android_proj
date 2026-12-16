package com.example.myapplication

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeviceFilterField(
    query: String,
    history: List<String>,
    onQueryChange: (String) -> Unit,
    onQueryCommitted: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    var wasFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val hasSuggestions = query.isEmpty() && history.isNotEmpty()
    val showHistory = expanded && hasSuggestions
    val shape = RoundedCornerShape(14.dp)

    ExposedDropdownMenuBox(
        expanded = showHistory,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        TextField(
            value = query,
            onValueChange = {
                expanded = false
                onQueryChange(it)
            },
            modifier = Modifier.fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled = hasSuggestions)
                .onFocusChanged {
                    if (wasFocused && !it.isFocused) {
                        expanded = false
                        onQueryCommitted(query)
                    }
                    wasFocused = it.isFocused
                },
            singleLine = true,
            shape = shape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            trailingIcon = if (query.isEmpty()) null else {
                {
                    IconButton(onClick = {
                        expanded = false
                        onQueryChange("")
                    }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_clear),
                            contentDescription = stringResource(R.string.clear_filter)
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                onQueryCommitted(query)
                expanded = false
                focusManager.clearFocus()
            })
        )
        ExposedDropdownMenu(
            expanded = showHistory,
            onDismissRequest = { expanded = false },
            shape = shape,
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            Caption(
                stringResource(R.string.filter_history),
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            history.forEach { filter ->
                DropdownMenuItem(
                    text = { Text(filter, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        expanded = false
                        focusManager.clearFocus()
                        onQueryChange(filter)
                        onQueryCommitted(filter)
                    }
                )
            }
        }
    }
}
