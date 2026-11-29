package com.example.expensesplitter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Where a connected spreadsheet currently stands, from the signed-in account's point of view. */
enum class AccessStatus { CHECKING, GRANTED, VIEW_ONLY, NOT_SHARED, ERROR }

data class SheetEntry(
    val id: String,
    val title: String,
    val status: AccessStatus,
    val detail: String? = null,
    val lastCheckedMillis: Long = 0L,
    val addedMillis: Long = System.currentTimeMillis(),
)

/**
 * Persists the Google Sheets the user has connected to this app: their spreadsheet
 * id, display name, last known access status, and which one was last selected. The
 * app has no backend of its own, so this lives in SharedPreferences as a small JSON
 * blob rather than a database.
 */
class SheetRegistry(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("sheet_registry", Context.MODE_PRIVATE)

    fun loadEntries(): List<SheetEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifBlank { return@mapNotNull null }
            val status = runCatching { AccessStatus.valueOf(o.optString("status")) }
                .getOrDefault(AccessStatus.ERROR)
            SheetEntry(
                id = id,
                title = o.optString("title").ifBlank { id },
                status = status,
                detail = o.optString("detail").let { if (it.isBlank()) null else it },
                lastCheckedMillis = o.optLong("lastCheckedMillis"),
                addedMillis = o.optLong("addedMillis", System.currentTimeMillis()),
            )
        }
    }

    fun saveEntries(entries: List<SheetEntry>) {
        val array = JSONArray()
        entries.forEach { e ->
            array.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("status", e.status.name)
                    .put("detail", e.detail.orEmpty())
                    .put("lastCheckedMillis", e.lastCheckedMillis)
                    .put("addedMillis", e.addedMillis)
            )
        }
        prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    /** The spreadsheet id the user picked last time, so the app can return straight to it. */
    var lastSelectedId: String?
        get() = prefs.getString(KEY_LAST_SELECTED, null)
        set(value) {
            prefs.edit().putString(KEY_LAST_SELECTED, value).apply()
        }

    private companion object {
        const val KEY_ENTRIES = "entries"
        const val KEY_LAST_SELECTED = "last_selected_id"
    }
}

/** Extracts a spreadsheet id from a pasted Google Sheets URL, or accepts a bare id. */
fun extractSpreadsheetId(input: String): String? {
    val trimmed = input.trim()
    Regex("/spreadsheets/d/([a-zA-Z0-9_-]+)").find(trimmed)?.let { return it.groupValues[1] }
    return trimmed.takeIf { Regex("^[a-zA-Z0-9_-]{20,}$").matches(it) }
}
