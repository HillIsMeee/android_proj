package com.example.myapplication

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException

internal class FilterHistory(private val preferences: SharedPreferences) {
    var entries by mutableStateOf(load())
        private set

    fun record(query: String) {
        val filter = query.trim()
        if (filter.isEmpty()) return
        val recent = (listOf(filter) + entries.filterNot { it.equals(filter, ignoreCase = true) })
            .take(MAX_ENTRIES)
        if (recent == entries) return
        entries = recent
        preferences.edit { putString(KEY, JSONArray(recent).toString()) }
    }

    private fun load(): List<String> {
        val stored = preferences.getString(KEY, null) ?: return emptyList()
        val array = try {
            JSONArray(stored)
        } catch (_: JSONException) {
            return emptyList()
        }
        return (0 until minOf(array.length(), MAX_ENTRIES))
            .mapNotNull { array.opt(it) as? String }
    }

    private companion object {
        const val KEY = "filter_history"
        const val MAX_ENTRIES = 5
    }
}
