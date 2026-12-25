package com.aura.music.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/** Últimas búsquedas, solo en el teléfono. */
class SearchHistory(context: Context) {
    private val prefs = context.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<String>> = _items.asStateFlow()

    private fun load(): List<String> = runCatching {
        val array = JSONArray(prefs.getString(KEY, "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    private fun save(list: List<String>) {
        _items.value = list
        prefs.edit().putString(KEY, JSONArray(list).toString()).apply()
    }

    fun add(query: String) {
        val q = query.trim()
        if (q.length >= 2) save((listOf(q) + _items.value.filterNot { it.equals(q, ignoreCase = true) }).take(MAX))
    }

    fun remove(query: String) = save(_items.value - query)
    fun clear() = save(emptyList())

    private companion object {
        const val KEY = "items"
        const val MAX = 12
    }
}
