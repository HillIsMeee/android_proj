package com.example.myapplication

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SettingsTitleFont = FontFamily(Font(R.font.petit_formal_script_regular))

private enum class SettingsGroup { Language, Theme }

@Composable
internal fun SettingsDrawer(
    state: DrawerState,
    language: AppLanguage,
    onLanguageSelected: (AppLanguage) -> Unit,
    theme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val contentDirection = LocalLayoutDirection.current
    BoxWithConstraints(modifier) {
        val sheetWidth = minOf(maxWidth * 0.72f, 320.dp)
        // Material's drawer opens from the start edge. Mirror the container so it opens on the right.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            ModalNavigationDrawer(
                drawerState = state,
                gesturesEnabled = state.isOpen,
                drawerContent = {
                    CompositionLocalProvider(LocalLayoutDirection provides contentDirection) {
                        ModalDrawerSheet(
                            drawerState = state,
                            modifier = Modifier.width(sheetWidth),
                            drawerShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                            drawerContainerColor = MaterialTheme.colorScheme.background
                        ) {
                            SettingsOptions(state.isClosed, language, onLanguageSelected, theme, onThemeSelected)
                        }
                    }
                },
                content = {
                    CompositionLocalProvider(LocalLayoutDirection provides contentDirection, content = content)
                }
            )
        }
    }
}

@Composable
private fun SettingsOptions(
    drawerClosed: Boolean,
    language: AppLanguage,
    onLanguageSelected: (AppLanguage) -> Unit,
    theme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit
) {
    var expanded by remember { mutableStateOf<SettingsGroup?>(null) }
    LaunchedEffect(drawerClosed) {
        if (drawerClosed) expanded = null
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            text = stringResource(R.string.settings),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = if (language == AppLanguage.English) SettingsTitleFont else null,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 20.dp)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsSection(
                R.string.language, R.drawable.ic_language, expanded == SettingsGroup.Language,
                onToggle = { expanded = if (expanded == SettingsGroup.Language) null else SettingsGroup.Language }
            ) {
                AppLanguage.entries.forEach { option ->
                    SettingsOption(option.label, option == language, onClick = { onLanguageSelected(option) })
                }
            }
            SettingsSection(
                R.string.theme, R.drawable.ic_palette, expanded == SettingsGroup.Theme,
                onToggle = { expanded = if (expanded == SettingsGroup.Theme) null else SettingsGroup.Theme }
            ) {
                AppTheme.entries.forEach { option ->
                    SettingsOption(option.label, option == theme, onClick = { onThemeSelected(option) })
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    @StringRes title: Int,
    @DrawableRes icon: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        shadowElevation = 2.dp
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle)
                    .heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = colors.primary)
                Text(
                    text = stringResource(title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant
                )
                val rotation = if (expanded) 0f else if (LocalLayoutDirection.current == LayoutDirection.Ltr) -90f else 90f
                Icon(
                    painterResource(R.drawable.ic_chevron), contentDescription = null,
                    modifier = Modifier.size(20.dp).rotate(rotation),
                    tint = if (expanded) colors.primary else colors.onSurfaceVariant
                )
            }
            if (expanded) {
                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = colors.outlineVariant)
                Column(
                    Modifier.selectableGroup().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun SettingsOption(
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.secondaryContainer else colors.surface)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 50.dp).padding(start = 30.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(label), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
        )
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
internal fun SettingsMenuButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            painter = painterResource(R.drawable.ic_menu),
            contentDescription = stringResource(R.string.open_settings)
        )
    }
}
