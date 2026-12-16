package com.example.myapplication

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.Locale

internal enum class AppLanguage(val tag: String, @param:StringRes val label: Int) {
    Chinese("zh-Hans", R.string.language_chinese),
    English("en", R.string.language_english);

    fun applyTo(configuration: Configuration) {
        configuration.setLocale(Locale.forLanguageTag(tag))
    }

    fun save(context: Context) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit { putString("language", tag) }
    }

    companion object {
        fun load(context: Context): AppLanguage {
            val tag = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getString("language", null)
            return entries.firstOrNull { it.tag == tag } ?: Chinese
        }
    }
}
