package com.example.myapplication

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.core.content.edit

internal enum class AppTheme(val nightMode: Int, @param:StringRes val label: Int) {
    Light(Configuration.UI_MODE_NIGHT_NO, R.string.theme_light),
    Dark(Configuration.UI_MODE_NIGHT_YES, R.string.theme_dark);

    fun save(context: Context) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit { putString("theme", name) }
    }

    companion object {
        fun load(context: Context): AppTheme? {
            val name = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getString("theme", null)
            return entries.firstOrNull { it.name == name }
        }
    }
}
