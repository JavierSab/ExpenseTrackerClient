package com.example.expensesplitter

class DriveApiException(val code: Int, message: String) : Exception(message)

/** What the signed-in Google account can currently do with a Drive file. */
data class DriveFileAccess(
    val id: String,
    val name: String,
    val canEdit: Boolean,
    val canRead: Boolean,
)

/**
 * Minimal Google Drive v3 REST client. Used only to resolve a spreadsheet's display
 * name and to check whether the signed-in account currently has read/edit access to
 * it, so the app can show accurate permission status without guessing from a Sheets
 * API error alone (Drive's `capabilities` field is simpler to read and doesn't risk
 * loading the whole spreadsheet's data).
 */
class DriveClient(private val accessToken: suspend () -> String) {

    suspend fun fileAccess(fileId: String): DriveFileAccess {
        val url = "https://www.googleapis.com/drive/v3/files/${encode(fileId)}" +
            "?fields=id,name,capabilities(canEdit)&supportsAllDrives=true"
        val json = try {
            googleApiCall("GET", url, accessToken)
        } catch (e: GoogleApiException) {
            throw DriveApiException(e.code, e.message ?: "HTTP ${e.code}")
        }
        val caps = json.optJSONObject("capabilities")
        return DriveFileAccess(
            id = json.optString("id", fileId),
            name = json.optString("name").ifBlank { fileId },
            canEdit = caps?.optBoolean("canEdit", false) ?: false,
            // Drive has no `canRead` capability: getting the file's metadata at all means the
            // account can see it (otherwise files.get fails with 404).
            canRead = true,
        )
    }

    private fun encode(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}
