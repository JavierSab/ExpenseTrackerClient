package com.example.expensesplitter

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/**
 * Manages the set of Google Sheets the user has connected: adding a new one by its
 * link, checking (and re-checking) whether the signed-in account currently has
 * edit/read access to it, and remembering which one was last selected.
 *
 * This replaces the old build-time `BuildConfig.SPREADSHEET_ID`: the spreadsheet is
 * now chosen at runtime, per user, instead of being baked into the APK.
 */
class SheetsViewModel : ViewModel() {

    /** Set by the current Activity; used to obtain OAuth tokens. */
    var authorizer: GoogleAuthorizer? = null

    private val drive = DriveClient {
        authorizer?.accessToken() ?: throw AuthException("The app is not ready yet. Please retry.")
    }

    private var registry: SheetRegistry? = null

    var entries by mutableStateOf(listOf<SheetEntry>())
        private set
    var selectedId by mutableStateOf<String?>(null)
        private set

    var urlInput by mutableStateOf("")
    var addError by mutableStateOf<String?>(null)
        private set

    /** Must be called once, with the application context, before anything else. */
    fun init(context: Context) {
        if (registry != null) return
        val r = SheetRegistry(context)
        registry = r
        entries = r.loadEntries()
        selectedId = r.lastSelectedId
        // Access can be revoked or granted on Google's side at any time, so re-check
        // everything we know about as soon as the screen opens.
        entries.forEach { refresh(it.id) }
    }

    /** Parses [urlInput] as a sheet link/id and starts tracking it. */
    fun addSheet() {
        val id = extractSpreadsheetId(urlInput)
        if (id == null) {
            addError = "Paste a Google Sheets link (or its spreadsheet ID)."
            return
        }
        addError = null
        urlInput = ""
        refresh(id)
    }

    /** Re-checks (or starts checking) whether the account can read/edit sheet [id]. */
    fun refresh(id: String) {
        val existing = entries.find { it.id == id }
        upsert(existing?.copy(status = AccessStatus.CHECKING) ?: SheetEntry(id, id, AccessStatus.CHECKING))
        viewModelScope.launch {
            val updated = runCatching { drive.fileAccess(id) }.fold(
                onSuccess = { access ->
                    SheetEntry(
                        id = id,
                        title = access.name,
                        status = when {
                            access.canEdit -> AccessStatus.GRANTED
                            access.canRead -> AccessStatus.VIEW_ONLY
                            else -> AccessStatus.NOT_SHARED
                        },
                        lastCheckedMillis = System.currentTimeMillis(),
                        addedMillis = existing?.addedMillis ?: System.currentTimeMillis(),
                    )
                },
                onFailure = { e ->
                    val notShared = e is DriveApiException && (e.code == 403 || e.code == 404)
                    val knownTitle = existing?.let { if (it.title != it.id) it.title else null }
                    SheetEntry(
                        id = id,
                        title = knownTitle ?: id,
                        status = if (notShared) AccessStatus.NOT_SHARED else AccessStatus.ERROR,
                        detail = e.message,
                        lastCheckedMillis = System.currentTimeMillis(),
                        addedMillis = existing?.addedMillis ?: System.currentTimeMillis(),
                    )
                },
            )
            upsert(updated)
        }
    }

    /** Picks a sheet with confirmed edit access to send expenses to. */
    fun select(id: String) {
        selectedId = id
        registry?.lastSelectedId = id
    }

    /** Returns to the sheet list without forgetting the sheet (it stays in the list). */
    fun changeSheet() {
        selectedId = null
    }

    fun forget(id: String) {
        entries = entries.filterNot { it.id == id }
        registry?.saveEntries(entries)
        if (selectedId == id) changeSheet()
    }

    private fun upsert(entry: SheetEntry) {
        entries = (entries.filterNot { it.id == entry.id } + entry)
            .sortedByDescending { it.lastCheckedMillis }
        registry?.saveEntries(entries)
    }
}
