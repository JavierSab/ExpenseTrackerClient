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

    private fun sheets(id: String) = SheetsClient(id) {
        authorizer?.accessToken() ?: throw AuthException(UiText.res(R.string.error_app_not_ready))
    }

    private var registry: SheetRegistry? = null
    private var appContext: Context? = null

    var entries by mutableStateOf(listOf<SheetEntry>())
        private set
    var selectedId by mutableStateOf<String?>(null)
        private set

    var urlInput by mutableStateOf("")
    var addError by mutableStateOf<UiText?>(null)
        private set

    /** Must be called once, with the application context, before anything else. */
    fun init(context: Context) {
        if (registry != null) return
        appContext = context.applicationContext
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
            addError = UiText.res(R.string.error_invalid_link)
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
            val updated = runCatching {
                val client = sheets(id)
                val title = client.title()
                title to client.canEdit(title)
            }.fold(
                onSuccess = { (title, canEdit) ->
                    SheetEntry(
                        id = id,
                        title = title.ifBlank { id },
                        // Reaching this point means the title was readable, so at least view access.
                        status = if (canEdit) AccessStatus.GRANTED else AccessStatus.VIEW_ONLY,
                        lastCheckedMillis = System.currentTimeMillis(),
                        addedMillis = existing?.addedMillis ?: System.currentTimeMillis(),
                    )
                },
                onFailure = { e ->
                    val notShared = e is SheetsApiException && (e.code == 403 || e.code == 404)
                    val knownTitle = existing?.let { if (it.title != it.id) it.title else null }
                    SheetEntry(
                        id = id,
                        title = knownTitle ?: id,
                        status = if (notShared) AccessStatus.NOT_SHARED else AccessStatus.ERROR,
                        // Stored as plain text, so translate it now (in the current language).
                        detail = (e as? LocalizedException)?.let { le -> appContext?.let { le.text.resolve(it) } }
                            ?: e.message,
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
