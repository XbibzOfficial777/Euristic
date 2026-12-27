package com.app.euristic.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/**
 * Pure search-history list rules (audit #17: search had no history at
 * all). Unit-tested.
 *
 * A query is recorded only on an explicit commit (keyboard search
 * action, tapping a result, tapping an explore/history entry) — never
 * per keystroke, so half-typed fragments do not pollute the list.
 * Newest first, case-insensitive dedupe (re-searching moves the entry
 * to the front with the latest casing), capped at [MAX_ENTRIES].
 */
object SearchHistoryPolicy {
    const val MAX_ENTRIES = 20
    const val MIN_LENGTH = 2
    const val MAX_LENGTH = 80

    /** Trim + collapse inner whitespace; null when not worth recording. */
    fun normalize(query: String): String? {
        val normalized = query.trim().replace(Regex("\\s+"), " ")
        return normalized.takeIf { it.length in MIN_LENGTH..MAX_LENGTH }
    }

    fun record(history: List<String>, query: String): List<String> {
        val normalized = normalize(query) ?: return history
        return (listOf(normalized) +
            history.filterNot { it.equals(normalized, ignoreCase = true) })
            .take(MAX_ENTRIES)
    }

    fun remove(history: List<String>, query: String): List<String> =
        history.filterNot { it.equals(query, ignoreCase = true) }

    fun encode(history: List<String>): String =
        JSONArray().also { array -> history.forEach { array.put(it) } }.toString()

    fun decode(text: String?): List<String> = runCatching {
        val array = JSONArray(text ?: return emptyList())
        (0 until array.length())
            .mapNotNull { normalize(array.optString(it)) }
            .distinctBy { it.lowercase() }
            .take(MAX_ENTRIES)
    }.getOrDefault(emptyList())
}

/**
 * Persisted search history (SharedPreferences JSON, same lightweight
 * pattern as pinned playlists). One instance owned by AppViewModel;
 * writes are tiny (<= 20 short strings) and happen on explicit commits
 * only, so no IO coroutine is needed.
 */
class SearchHistoryStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _history = MutableStateFlow(
        SearchHistoryPolicy.decode(prefs.getString(KEY, null)),
    )
    val history: StateFlow<List<String>> = _history.asStateFlow()

    fun record(query: String) {
        val next = SearchHistoryPolicy.record(_history.value, query)
        if (next != _history.value) persist(next)
    }

    fun remove(query: String) {
        val next = SearchHistoryPolicy.remove(_history.value, query)
        if (next != _history.value) persist(next)
    }

    fun clear() {
        if (_history.value.isNotEmpty()) persist(emptyList())
    }

    private fun persist(next: List<String>) {
        _history.value = next
        prefs.edit { putString(KEY, SearchHistoryPolicy.encode(next)) }
    }

    private companion object {
        const val PREFS = "euristic_search"
        const val KEY = "search_history"
    }
}
