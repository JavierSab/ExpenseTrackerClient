package com.example.expensesplitter

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class SheetsApiException(val code: Int, message: String) : Exception(message)

/** Minimal Google Sheets v4 REST client (values:batchGet / values:batchUpdate). */
class SheetsClient(
    spreadsheetId: String,
    private val accessToken: suspend () -> String,
) {
    private val base = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId"

    /**
     * Returns one grid per requested A1 range. Cells are formatted strings as shown in
     * the sheet, or with [unformatted] the raw values ("12.5", "true", date serials).
     */
    suspend fun batchGet(
        ranges: List<String>,
        unformatted: Boolean = false,
    ): List<List<List<String>>> {
        val query = ranges.joinToString("&") { "ranges=" + encode(it) }
        val render = if (unformatted) "&valueRenderOption=UNFORMATTED_VALUE" else ""
        val json = call("GET", "$base/values:batchGet?$query&majorDimension=ROWS$render")
        val valueRanges = json.optJSONArray("valueRanges") ?: JSONArray()
        return ranges.indices.map { i ->
            valueRanges.optJSONObject(i)?.optJSONArray("values").toGrid()
        }
    }

    /** Writes single cells. Values: String, Number or Boolean (Boolean ticks a checkbox). */
    suspend fun batchUpdate(cells: List<Pair<String, Any>>) {
        val data = JSONArray()
        cells.forEach { (range, value) ->
            data.put(
                JSONObject()
                    .put("range", range)
                    .put("values", JSONArray().put(JSONArray().put(value)))
            )
        }
        val body = JSONObject()
            .put("valueInputOption", "USER_ENTERED")
            .put("data", data)
        call("POST", "$base/values:batchUpdate", body)
    }

    /** The spreadsheet's name. Fails with 403/404 if the account can't open it. */
    suspend fun title(): String =
        call("GET", "$base?fields=properties.title")
            .optJSONObject("properties")?.optString("title").orEmpty()

    /**
     * Whether the account can edit the spreadsheet. The Sheets API has no "what can I do"
     * call, so this sends a no-op edit (setting the title to its current value) and
     * treats 403 as view-only. Nothing in the sheet changes.
     */
    suspend fun canEdit(currentTitle: String): Boolean {
        val body = JSONObject().put(
            "requests", JSONArray().put(
                JSONObject().put(
                    "updateSpreadsheetProperties", JSONObject()
                        .put("properties", JSONObject().put("title", currentTitle))
                        .put("fields", "title")
                )
            )
        )
        return try {
            call("POST", "$base:batchUpdate", body)
            true
        } catch (e: SheetsApiException) {
            if (e.code == 403) false else throw e
        }
    }

    private suspend fun call(method: String, url: String, body: JSONObject? = null): JSONObject =
        try {
            googleApiCall(method, url, accessToken, body)
        } catch (e: GoogleApiException) {
            throw SheetsApiException(e.code, e.message ?: "HTTP ${e.code}")
        }

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun JSONArray?.toGrid(): List<List<String>> {
        if (this == null) return emptyList()
        return (0 until length()).map { r ->
            val row = optJSONArray(r) ?: JSONArray()
            (0 until row.length()).map { c -> row.optString(c, "") }
        }
    }
}

/** 'Tab Name' quoted for A1 notation. */
fun quoteTab(tab: String) = "'" + tab.replace("'", "''") + "'"

/** 0-based column index -> A1 letters (0 -> A, 26 -> AA). */
fun columnLetter(index: Int): String {
    var n = index + 1
    val sb = StringBuilder()
    while (n > 0) {
        val rem = (n - 1) % 26
        sb.append('A' + rem)
        n = (n - 1) / 26
    }
    return sb.reverse().toString()
}

/** A1 column letters -> 0-based index (A -> 0, AA -> 26). */
fun columnIndex(letters: String): Int =
    letters.uppercase().fold(0) { acc, c -> acc * 26 + (c - 'A' + 1) } - 1

/** Stops user text from being interpreted as a formula. */
fun safeText(s: String): String {
    val t = s.trim()
    return if (t.isNotEmpty() && t[0] in "=+-@") "'$t" else t
}
