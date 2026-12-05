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

enum class Step {
    Loading,
    // Expense flow (the main one)
    Amount, Split, Confirm, Done,
    // Settlement flow
    SettleInput, SettleConfirm, SettleDone,
    // View-only list of the latest rows in the sheet
    Recent,
    // Shared by the flows that save
    Saving, Error;

    val isSettlement get() = this == SettleInput || this == SettleConfirm || this == SettleDone
}

/** The three flows reachable from the tabs at the top of the screen. */
enum class Flow { Expense, Settlement, Recent }

class ExpenseViewModel : ViewModel() {

    /** Set by the current Activity; used to obtain OAuth tokens. */
    var authorizer: GoogleAuthorizer? = null

    private var repository: ExpenseRepository? = null
    private var spreadsheetId: String? = null

    var step by mutableStateOf(Step.Loading)
        private set
    var setup by mutableStateOf<SheetSetup?>(null)
        private set
    var errorMessage by mutableStateOf<UiText?>(null)
        private set
    var savedRow by mutableStateOf(0)
        private set

    var amountText by mutableStateOf("")
    var description by mutableStateOf("")
    var category by mutableStateOf("")
    var payer by mutableStateOf<String?>(null)
    var selected by mutableStateOf(setOf<String>())
        private set

    var settleAmountText by mutableStateOf("")
    var settlePayor by mutableStateOf<String?>(null)
        private set
    var settlePayee by mutableStateOf<String?>(null)
        private set

    /** The step a failed save returns to on retry (also tells which flow is saving). */
    var savingFrom by mutableStateOf(Step.Confirm)
        private set

    var recent by mutableStateOf<RecentEntries?>(null)
        private set
    var recentLoading by mutableStateOf(false)
        private set
    var recentError by mutableStateOf<UiText?>(null)
        private set
    /** Rows saved from this device in this session (0 = none), highlighted in Recent. */
    var lastExpenseRow by mutableStateOf(0)
        private set
    var lastSettlementRow by mutableStateOf(0)
        private set

    private var job: Job? = null
    private var recentJob: Job? = null

    val currency: String get() = setup?.currency.orEmpty()

    private val fractionDigits: Int
        get() = runCatching { Currency.getInstance(currency).defaultFractionDigits }
            .getOrDefault(2).let { if (it < 0) 2 else it }

    /** [text] as a valid positive amount for the currency, or null. */
    private fun parseAmount(text: String): BigDecimal? =
        text.trim().replace(',', '.').toBigDecimalOrNull()
            ?.takeIf { it > BigDecimal.ZERO && it.stripTrailingZeros().scale() <= fractionDigits }

    private fun amountErrorFor(text: String): UiText? = when {
        text.isBlank() || parseAmount(text) != null -> null
        fractionDigits == 0 -> UiText.res(R.string.error_whole_amount, currency)
        else -> UiText.res(R.string.error_amount_decimals, fractionDigits)
    }

    /** The typed amount, or null if it is not a valid positive amount for the currency. */
    val amount: BigDecimal? get() = parseAmount(amountText)
    val amountError: UiText? get() = amountErrorFor(amountText)

    val settleAmount: BigDecimal? get() = parseAmount(settleAmountText)
    val settleAmountError: UiText? get() = amountErrorFor(settleAmountText)

    val perPerson: BigDecimal?
        get() {
            val a = amount ?: return null
            if (selected.isEmpty()) return null
            return a.divide(BigDecimal(selected.size), fractionDigits, RoundingMode.HALF_UP)
        }

    val canGoToSplit get() = amount != null && payer != null
    val canGoToConfirm get() = selected.isNotEmpty()
    val canGoToSettleConfirm get() =
        settleAmount != null && settlePayor != null && settlePayee != null && settlePayor != settlePayee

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
                authorizer?.accessToken() ?: throw AuthException(UiText.res(R.string.error_app_not_ready))
            }
        )
        setup = null
        settleAmountText = ""
        settlePayor = null // names belong to the previous sheet
        settlePayee = null
        recentJob?.cancel()
        recent = null
        recentError = null
        lastExpenseRow = 0
        lastSettlementRow = 0
        load()
    }

    fun retry() {
        if (setup == null) load() else step = savingFrom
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
            Step.SettleConfirm -> Step.SettleInput
            Step.SettleInput, Step.Recent -> Step.Amount
            else -> step
        }
    }

    /** Whether the top-bar button that switches between the two flows can be used now. */
    val canSwitchFlow get() = setup != null && step != Step.Loading && step != Step.Saving

    /** The flow whose tab is highlighted, or null while loading/saving/failed. */
    val flow: Flow?
        get() = when {
            step == Step.Recent -> Flow.Recent
            step.isSettlement -> Flow.Settlement
            step == Step.Amount || step == Step.Split || step == Step.Confirm || step == Step.Done -> Flow.Expense
            else -> null
        }

    /**
     * Switches to [target]'s first screen. What was typed in the other flows is kept,
     * except after a save, which starts that flow afresh next time.
     */
    fun open(target: Flow) {
        if (!canSwitchFlow || target == flow) return
        if (step == Step.Done) newExpense()
        if (step == Step.SettleDone) newSettlement()
        step = when (target) {
            Flow.Expense -> Step.Amount
            Flow.Settlement -> Step.SettleInput.also { if (settlePayor == null) settlePayor = payer }
            Flow.Recent -> Step.Recent
        }
        if (target == Flow.Recent) refreshRecent()
    }

    /** Re-reads the latest expenses and settlements from the sheet. */
    fun refreshRecent() {
        val s = setup ?: return
        val repo = repository ?: return
        recentJob?.cancel()
        recentLoading = true
        recentError = null
        recentJob = viewModelScope.launch {
            try {
                recent = repo.loadRecent(s)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                recentError = errorText(e)
            } finally {
                recentLoading = false
            }
        }
    }

    fun pickPayor(person: String) {
        settlePayor = person
        if (settlePayee == person) settlePayee = null
    }

    fun pickPayee(person: String) {
        settlePayee = person
        if (settlePayor == person) settlePayor = null
    }

    fun toSettleConfirm() { if (canGoToSettleConfirm) step = Step.SettleConfirm }

    fun confirmSettlement() {
        val s = setup ?: return
        val repo = repository ?: return
        val settlement = Settlement(
            amount = settleAmount ?: return,
            payor = settlePayor ?: return,
            payee = settlePayee ?: return,
            date = LocalDate.now(),
        )
        savingFrom = Step.SettleConfirm
        step = Step.Saving
        job = viewModelScope.launch {
            try {
                savedRow = repo.saveSettlement(s, settlement)
                lastSettlementRow = savedRow
                step = Step.SettleDone
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun newSettlement() {
        settleAmountText = ""
        settlePayor = null
        settlePayee = null
        step = Step.SettleInput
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
        savingFrom = Step.Confirm
        step = Step.Saving
        job = viewModelScope.launch {
            try {
                savedRow = repo.save(s, expense)
                lastExpenseRow = savedRow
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
        errorMessage = errorText(e)
        step = Step.Error
    }

    private fun errorText(e: Exception): UiText =
        when (e) {
            is LocalizedException -> e.text
            is SheetsApiException -> when (e.code) {
                403 -> UiText.res(R.string.error_cannot_edit, e.message.orEmpty())
                404 -> UiText.res(R.string.error_not_found, e.message.orEmpty())
                else -> UiText.res(R.string.error_sheets, e.message.orEmpty())
            }
            is java.io.IOException -> e.message?.let { UiText.res(R.string.error_network, it) }
                ?: UiText.res(R.string.error_network_generic)
            else -> UiText.Raw(e.message ?: e.toString())
        }
}
