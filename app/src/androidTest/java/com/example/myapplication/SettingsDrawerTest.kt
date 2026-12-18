package com.example.myapplication

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test

class SettingsDrawerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun options_areCollapsedUntilTappedAndOnlyOneGroupOpens() {
        compose.setContent {
            var language by remember { mutableStateOf(AppLanguage.English) }
            var theme by remember { mutableStateOf(AppTheme.Light) }
            MyApplicationTheme(darkTheme = theme == AppTheme.Dark) {
                SettingsDrawer(
                    state = rememberDrawerState(DrawerValue.Open),
                    language = language,
                    onLanguageSelected = { language = it },
                    theme = theme,
                    onThemeSelected = { theme = it },
                    modifier = Modifier.fillMaxSize()
                ) { Box(Modifier.fillMaxSize()) }
            }
        }

        val language = compose.onNodeWithText(compose.activity.getString(R.string.language))
        val theme = compose.onNodeWithText(compose.activity.getString(R.string.theme))
        val english = compose.onNodeWithText(compose.activity.getString(R.string.language_english))
        val chinese = compose.onNodeWithText(compose.activity.getString(R.string.language_chinese))
        val light = compose.onNodeWithText(compose.activity.getString(R.string.theme_light))
        val dark = compose.onNodeWithText(compose.activity.getString(R.string.theme_dark))

        english.assertDoesNotExist()
        light.assertDoesNotExist()
        language.performClick()
        english.assertIsSelected()
        chinese.assertIsDisplayed()
        light.assertDoesNotExist()

        theme.performClick()
        english.assertDoesNotExist()
        light.assertIsSelected()
        dark.performClick()
        dark.assertIsSelected()

        theme.performClick()
        dark.assertDoesNotExist()
        language.assertIsDisplayed()
    }
}
