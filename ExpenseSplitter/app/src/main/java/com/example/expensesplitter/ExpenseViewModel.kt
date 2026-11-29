package com.example.expensesplitter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Currency

enum class Step { Loading, Amount, Split, Confirm, Saving, Done, Error }

class ExpenseViewModel : ViewModel() {

    /** Set by the current Activity; used to obtain OAuth tokens. */
    var authorizer: GoogleAuthorizer? = null

    private var repository: ExpenseRepository? = null
    private var spreadsheetId: String? = null

    var step by mutableStateOf(Step.Loading)
        private set
    var setup by mutableStateOf<SheetSetup?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var savedRow by mutableStateOf(0)
        private set

    var amountText by mutableStateOf("")
    var description by mutableStateOf("")
    var category by mutableStateOf("")
    var payer by mutableStateOf<String?>(null)
    var selected by mutableStateOf(setOf<String>())
        private set

    private var job: Job? = null

    val currency: String get() = setup?.currency.orEmpty()

    private val fractionDigits: Int
        get() = runCatching { Currency.getInstance(currency).defaultFractionDigits }
            .getOrDefault(2).let { if (it < 0) 2 else it }

    /** The typed amount, or null if it is not a valid positive amount for the currency. */
    val amount: BigDecimal?
        get() = amountText.trim().replace(',', '.').toBigDecimalOrNull()
            ?.takeIf { it > BigDecimal.ZERO && it.stripTrailingZeros().scale() <= fractionDigits }

    val amountError: String?
        get() = when {
            amountText.isBlank() -> null
            amount == null && fractionDigits == 0 -> "Enter a whole amount in $currency"
            amount == null -> "Enter a valid amount (max $fractionDigits decimals)"
            else -> null
        }

    val perPerson: BigDecimal?
        get() {
            val a = amount ?: return null
            if (selected.isEmpty()) return null
            return a.divide(BigDecimal(selected.size), fractionDigits, RoundingMode.HALF_UP)
        }

    val canGoToSplit get() = amount != null && payer != null
    val canGoToConfirm get() = selected.isNotEmpty()

    fun format(value: BigDecimal): String = runCatching {
        NumberFormat.getCurrencyInstance().apply {
            currency = Currency.getInstance(this@ExpenseViewModel.currency)
            maximumFractionDigits = fractionDigits
            minimumFractionDigits = fractionDigits
        }.format(value)
    }.getOrElse { "$currency ${value.toPlainString()}" }

    /**
     * Points the expense flow at a specific spreadsheet and loads it. Safe to call
     * again with the same id (e.g. on recomposition): it won't reload a sheet that
     * is already loaded.
     */
    fun configure(id: String) {
        if (spreadsheetId == id && (setup != null || job?.isActive == true)) return
        spreadsheetId = id
        repository = ExpenseRepository(
            SheetsClient(id) {
                authorizer?.accessToken() ?: throw AuthException("The app is not ready yet. Please retry.")
            }
        )
        setup = null
        load()
    }

    fun retry() {
        if (setup == null) load() else step = Step.Confirm
    }

    private fun load() {
        val repo = repository ?: return
        step = Step.Loading
        job = viewModelScope.launch {
            try {
                val s = repo.load()
                setup = s
                selected = s.participants.toSet()
                step = Step.Amount
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun togglePerson(person: String) {
        selected = if (person in selected) selected - person else selected + person
    }

    fun selectAll(all: Boolean) {
        selected = if (all) setup?.participants?.toSet().orEmpty() else emptySet()
    }

    fun toSplit() { if (canGoToSplit) step = Step.Split }
    fun toConfirm() { if (canGoToConfirm) step = Step.Confirm }

    fun back() {
        step = when (step) {
            Step.Split -> Step.Amount
            Step.Confirm -> Step.Split
            else -> step
        }
    }

    fun confirm() {
        val s = setup ?: return
        val repo = repository ?: return
        val expense = Expense(
            amount = amount ?: return,
            description = description,
            category = category,
            payer = payer ?: return,
            sharedWith = selected,
            date = LocalDate.now(),
        )
        step = Step.Saving
        job = viewModelScope.launch {
            try {
                savedRow = repo.save(s, expense)
                step = Step.Done
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun newExpense() {
        amountText = ""
        description = ""
        category = ""
        selected = setup?.participants?.toSet().orEmpty()
        step = Step.Amount // payer is kept: usually the same person adds several expenses
    }

    private fun fail(e: Exception) {
        errorMessage = when (e) {
            is SheetsApiException -> when (e.code) {
                403 -> "Your Google account cannot edit this spreadsheet. (${e.message})"
                404 -> "Spreadsheet or tab not found. (${e.message})"
                else -> "Google Sheets error: ${e.message}"
            }
            is java.io.IOException -> "Network error: ${e.message ?: "check your connection"}"
            else -> e.message ?: e.toString()
        }
        step = Step.Error
    }
}
