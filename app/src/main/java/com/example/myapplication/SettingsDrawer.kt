package com.example.myapplication

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SettingsTitleFont = FontFamily(Font(R.font.petit_formal_script_regular))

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
                            drawerContainerColor = MaterialTheme.colorScheme.surface
                        ) {
                            SettingsOptions(language, onLanguageSelected, theme, onThemeSelected)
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
    language: AppLanguage,
    onLanguageSelected: (AppLanguage) -> Unit,
    theme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(
            text = stringResource(R.string.settings),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = if (language == AppLanguage.English) SettingsTitleFont else null,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 22.dp)
        )
        SettingsSection(R.string.language) {
            AppLanguage.entries.forEach { option ->
                SettingsOption(option.label, option == language, onClick = { onLanguageSelected(option) })
            }
        }
        Spacer(Modifier.height(20.dp))
        SettingsSection(R.string.theme) {
            AppTheme.entries.forEach { option ->
                SettingsOption(option.label, option == theme, onClick = { onThemeSelected(option) })
            }
        }
    }
}

@Composable
private fun SettingsSection(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth().selectableGroup()) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
        )
        content()
    }
}

@Composable
private fun SettingsOption(
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationDrawerItem(
        label = { Text(stringResource(label)) },
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        badge = { RadioButton(selected = selected, onClick = null) }
    )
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
