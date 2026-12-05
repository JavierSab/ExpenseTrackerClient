package com.example.expensesplitter

import java.math.BigDecimal
import java.time.LocalDate

/** Column positions (0-based) found in the tracker tab. */
data class TrackerLayout(
    val tab: String,
    val headerIndex: Int,
    val category: Int?,
    val description: Int?,
    val date: Int?,
    val amount: Int,
    val paidBy: Int,
    val personColumns: Map<String, Int>,
)

/**
 * Column positions (0-based) of the Settlement Tracker block in the tracker tab, and
 * its first data row (1-based).
 */
data class SettlementLayout(
    val firstRow: Int,
    val date: Int?,
    val payor: Int,
    val payee: Int,
    val amount: Int,
) {
    val columns get() = listOfNotNull(date, payor, payee, amount)
}

data class SheetSetup(
    val currency: String,
    val participants: List<String>,
    val knownCategories: List<String>,
    val layout: TrackerLayout,
    val settlement: SettlementLayout,
)

data class Expense(
    val amount: BigDecimal,
    val description: String,
    val category: String,
    val payer: String,
    val sharedWith: Set<String>,
    val date: LocalDate,
)

/** A payment from [payor] to [payee] that settles (part of) a debt. */
data class Settlement(
    val amount: BigDecimal,
    val payor: String,
    val payee: String,
    val date: LocalDate,
)

/** An expense row as the sheet currently displays it (view-only). */
data class RecentExpense(
    val row: Int,
    val date: String,
    val description: String,
    val category: String,
    val amount: String,
    val payer: String,
    val sharedWith: List<String>,
)

/** A Settlement Tracker row as the sheet currently displays it (view-only). */
data class RecentSettlement(
    val row: Int,
    val date: String,
    val payor: String,
    val payee: String,
    val amount: String,
)

data class RecentEntries(
    val expenses: List<RecentExpense>,
    val settlements: List<RecentSettlement>,
)

class SheetFormatException(text: UiText) : LocalizedException(text)

class ExpenseRepository(private val api: SheetsClient) {

    private val excluded = Regex(BuildConfig.EXCLUDED_NAME_PATTERN)

    suspend fun load(): SheetSetup {
        val setupTab = quoteTab(BuildConfig.SETUP_TAB)
        val (nameCells, currencyCells, tracker) = api.batchGet(
            listOf(
                "$setupTab!${BuildConfig.PARTICIPANTS_RANGE}",
                "$setupTab!${BuildConfig.CURRENCY_CELL}",
                quoteTab(BuildConfig.TRACKER_TAB),
            )
        )

        val participants = nameCells
            .mapNotNull { it.firstOrNull()?.trim() }
            .filter { it.isNotEmpty() && !excluded.matches(it) }
            .distinct()
        if (participants.isEmpty()) {
            throw SheetFormatException(
                UiText.res(R.string.error_no_participants, "${BuildConfig.SETUP_TAB}!${BuildConfig.PARTICIPANTS_RANGE}")
            )
        }

        val currency = BuildConfig.CURRENCY_OVERRIDE.ifBlank {
            currencyCells.firstOrNull()?.firstOrNull()?.trim().orEmpty()
        }.uppercase()
        if (currency.isEmpty()) {
            throw SheetFormatException(
                UiText.res(R.string.error_no_currency, "${BuildConfig.SETUP_TAB}!${BuildConfig.CURRENCY_CELL}")
            )
        }

        val layout = parseLayout(tracker, participants)
        val categories = layout.category?.let { col ->
            tracker.drop(layout.headerIndex + 1)
                .mapNotNull { row -> row.getOrNull(col)?.trim()?.takeIf { it.isNotEmpty() } }
                .distinct()
        } ?: emptyList()

        return SheetSetup(currency, participants, categories, layout, parseSettlementLayout(tracker))
    }

    /**
     * Writes the expense into the first free row and returns its 1-based row number.
     *
     * There's no atomic "append" that respects the template's pre-filled rows, so two
     * phones saving at the same moment can pick the same row. After writing, the row is
     * read back. If it holds someone else's expense (theirs landed after ours), we try
     * again on the next free row. This catches the usual collision but can't rule out
     * every timing.
     */
    suspend fun save(setup: SheetSetup, expense: Expense): Int {
        val layout = setup.layout
        val lastCol = (listOfNotNull(layout.category, layout.description, layout.date, layout.amount, layout.paidBy) +
            layout.personColumns.values).max()
        return writeVerified(
            tab = layout.tab,
            lastCol = lastCol,
            freeRow = { grid -> nextFreeRow(grid, layout) },
            cells = { row -> cellsFor(layout, row, expense) },
            holds = { written -> holds(written, layout, expense) },
        )
    }

    /**
     * Reads the tab fresh and returns the last [count] filled expense rows and settlement
     * rows, bottom-most first, with values as the sheet displays them. "Last" means the
     * lowest rows on the sheet, which is where new entries go.
     */
    suspend fun loadRecent(setup: SheetSetup, count: Int = AppConfig.RECENT_COUNT): RecentEntries {
        val layout = setup.layout
        val grid = api.batchGet(listOf(quoteTab(layout.tab))).first()
        fun cell(row: List<String>, col: Int?) = col?.let { row.getOrNull(it)?.trim() }.orEmpty()

        val expenseCols = listOfNotNull(layout.category, layout.description, layout.date, layout.amount, layout.paidBy)
        val expenses = (layout.headerIndex + 1 until grid.size).reversed()
            .filter { i -> expenseCols.any { grid[i].getOrNull(it)?.isNotBlank() == true } }
            .take(count)
            .map { i ->
                val row = grid[i]
                RecentExpense(
                    row = i + 1,
                    date = cell(row, layout.date),
                    description = cell(row, layout.description),
                    category = cell(row, layout.category),
                    amount = cell(row, layout.amount),
                    payer = cell(row, layout.paidBy),
                    sharedWith = setup.participants.filter { p ->
                        cell(row, layout.personColumns[p]).equals("TRUE", ignoreCase = true)
                    },
                )
            }

        val s = setup.settlement
        val settlementCols = listOf(s.payor, s.payee, s.amount)
        val settlements = (s.firstRow - 1 until grid.size).reversed()
            .filter { i -> settlementCols.any { grid[i].getOrNull(it)?.isNotBlank() == true } }
            .take(count)
            .map { i ->
                val row = grid[i]
                RecentSettlement(
                    row = i + 1,
                    date = cell(row, s.date),
                    payor = cell(row, s.payor),
                    payee = cell(row, s.payee),
                    amount = cell(row, s.amount),
                )
            }
        return RecentEntries(expenses, settlements)
    }

    /**
     * Writes the settlement into the first free row of the Settlement Tracker block and
     * returns its 1-based row number. Same collision handling as [save].
     */
    suspend fun saveSettlement(setup: SheetSetup, settlement: Settlement): Int {
        val layout = setup.settlement
        return writeVerified(
            tab = setup.layout.tab,
            lastCol = layout.columns.max(),
            freeRow = { grid -> nextFreeSettlementRow(grid, layout) },
            cells = { row -> settlementCells(setup.layout.tab, layout, row, settlement) },
            holds = { written -> holdsSettlement(written, layout, settlement) },
        )
    }

    /**
     * Picks a free row on a fresh read, writes [cells] there, then reads the row back
     * (columns A..[lastCol], unformatted) and checks it with [holds]. If another phone's
     * write replaced ours, tries again on the next free row.
     */
    private suspend fun writeVerified(
        tab: String,
        lastCol: Int,
        freeRow: (List<List<String>>) -> Int,
        cells: (Int) -> List<Pair<String, Any>>,
        holds: (List<String>) -> Boolean,
    ): Int {
        val quoted = quoteTab(tab)
        repeat(MAX_SAVE_ATTEMPTS) {
            // Re-read right before writing so we don't overwrite a row someone just added.
            val grid = api.batchGet(listOf(quoted)).first()
            val row = freeRow(grid)
            api.batchUpdate(cells(row))

            val written = api.batchGet(listOf("$quoted!A$row:${columnLetter(lastCol)}$row"), unformatted = true)
                .first().firstOrNull().orEmpty()
            if (holds(written)) return row
        }
        throw LocalizedException(UiText.res(R.string.error_save_conflict))
    }

    private fun settlementCells(tab: String, layout: SettlementLayout, row: Int, s: Settlement): List<Pair<String, Any>> {
        fun at(col: Int) = "${quoteTab(tab)}!${columnLetter(col)}$row"
        val cells = mutableListOf<Pair<String, Any>>()
        layout.date?.let { cells += at(it) to s.date.toString() }
        cells += at(layout.payor) to safeText(s.payor)
        cells += at(layout.payee) to safeText(s.payee)
        cells += at(layout.amount) to s.amount.toDouble()
        return cells
    }

    private fun holdsSettlement(row: List<String>, layout: SettlementLayout, s: Settlement): Boolean {
        fun cell(col: Int) = row.getOrNull(col)?.trim().orEmpty()
        val amountMatches = cell(layout.amount).toBigDecimalOrNull()
            ?.let { it.compareTo(s.amount.toDouble().toBigDecimal()) == 0 } ?: false
        return amountMatches && cell(layout.payor) == s.payor.trim() && cell(layout.payee) == s.payee.trim()
    }

    private fun cellsFor(layout: TrackerLayout, row: Int, expense: Expense): List<Pair<String, Any>> {
        val tab = quoteTab(layout.tab)
        fun at(col: Int) = "$tab!${columnLetter(col)}$row"
        // Every data column is written, blanks included. Then if two saves hit the same
        // row, the later one fully replaces the earlier one instead of mixing with it.
        val cells = mutableListOf<Pair<String, Any>>()
        layout.category?.let { cells += at(it) to safeText(expense.category) }
        layout.description?.let { cells += at(it) to safeText(expense.description) }
        layout.date?.let { cells += at(it) to expense.date.toString() } // ISO date, parsed by Sheets
        cells += at(layout.amount) to expense.amount.toDouble()
        cells += at(layout.paidBy) to safeText(expense.payer)
        layout.personColumns.forEach { (person, col) ->
            cells += at(col) to (person in expense.sharedWith)
        }
        // Formula columns such as "Amount Per Person" are never touched.
        return cells
    }

    /**
     * Whether a row read back with unformatted values holds [expense]. Only payer, amount
     * and split are compared: free text like the description can be reinterpreted by
     * Sheets (e.g. "1/2" becomes a date) and would cause false alarms.
     */
    private fun holds(row: List<String>, layout: TrackerLayout, expense: Expense): Boolean {
        fun cell(col: Int) = row.getOrNull(col)?.trim().orEmpty()
        val amountMatches = cell(layout.amount).toBigDecimalOrNull()
            ?.let { it.compareTo(expense.amount.toDouble().toBigDecimal()) == 0 } ?: false
        val payerMatches = cell(layout.paidBy) == expense.payer.trim()
        val splitMatches = layout.personColumns.all { (person, col) ->
            cell(col).equals((person in expense.sharedWith).toString(), ignoreCase = true)
        }
        return amountMatches && payerMatches && splitMatches
    }

    private companion object {
        const val MAX_SAVE_ATTEMPTS = 3
    }

    private fun parseLayout(grid: List<List<String>>, participants: List<String>): TrackerLayout {
        val tab = BuildConfig.TRACKER_TAB
        val headerIndex = grid.take(AppConfig.HEADER_SCAN_ROWS).indexOfFirst { row ->
            row.any { it.trim().equals(AppConfig.HEADER_PAID_BY, ignoreCase = true) }
        }
        if (headerIndex < 0) {
            throw SheetFormatException(UiText.res(R.string.error_no_header, AppConfig.HEADER_PAID_BY, tab))
        }
        val header = grid[headerIndex].map { it.trim() }
        fun find(names: List<String>): Int? =
            header.indexOfFirst { h -> names.any { h.equals(it, ignoreCase = true) } }
                .takeIf { it >= 0 }

        val amount = header.indexOfFirst { AppConfig.HEADER_AMOUNT.matches(it) }
        if (amount < 0) throw SheetFormatException(UiText.res(R.string.error_no_amount_column, tab))
        val paidBy = find(listOf(AppConfig.HEADER_PAID_BY))!!

        val persons = participants.associateWith { header.indexOf(it) }
        val missing = persons.filterValues { it < 0 }.keys
        if (missing.isNotEmpty()) {
            throw SheetFormatException(UiText.res(R.string.error_no_checkbox_columns, tab, missing.joinToString()))
        }

        return TrackerLayout(
            tab = tab,
            headerIndex = headerIndex,
            category = find(AppConfig.HEADER_CATEGORY),
            description = find(AppConfig.HEADER_DESCRIPTION),
            date = find(AppConfig.HEADER_DATE),
            amount = amount,
            paidBy = paidBy,
            personColumns = persons,
        )
    }

    private fun parseSettlementLayout(grid: List<List<String>>): SettlementLayout {
        val start = BuildConfig.SETTLEMENT_START_CELL.trim().uppercase()
        val match = Regex("^([A-Z]{1,3})([1-9][0-9]*)$").matchEntire(start)
            ?: throw SheetFormatException(UiText.res(R.string.error_bad_settlement_start, start))
        val startCol = columnIndex(match.groupValues[1])
        val firstRow = match.groupValues[2].toInt()

        // Header row is the one just above the first data row (if there is one).
        val header = grid.getOrNull(firstRow - 2).orEmpty().map { it.trim() }
        val searchCols = startCol..startCol + AppConfig.SETTLEMENT_HEADER_WIDTH
        fun find(test: (String) -> Boolean): Int? =
            searchCols.firstOrNull { c -> header.getOrNull(c)?.let(test) == true }
        fun find(names: List<String>) = find { h -> names.any { h.equals(it, ignoreCase = true) } }

        val payor = find(AppConfig.HEADER_PAYOR)
        val payee = find(AppConfig.HEADER_PAYEE)
        val amount = find { AppConfig.HEADER_AMOUNT.matches(it) }
        return if (payor != null && payee != null && amount != null) {
            SettlementLayout(firstRow, find(AppConfig.HEADER_DATE), payor, payee, amount)
        } else {
            SettlementLayout(firstRow, date = null, payor = startCol, payee = startCol + 1, amount = startCol + 2)
        }
    }

    /** First row from the block's first data row whose settlement cells are all empty. */
    private fun nextFreeSettlementRow(grid: List<List<String>>, layout: SettlementLayout): Int {
        val cols = layout.columns
        for (i in layout.firstRow - 1 until grid.size) {
            if (cols.all { grid[i].getOrNull(it).isNullOrBlank() }) return i + 1
        }
        return maxOf(grid.size + 1, layout.firstRow)
    }

    /**
     * First row below the header whose data columns are all empty. Rows that only
     * contain pre-filled formulas or unticked checkboxes count as free.
     */
    private fun nextFreeRow(grid: List<List<String>>, layout: TrackerLayout): Int {
        val keyCols = listOfNotNull(
            layout.category, layout.description, layout.date, layout.amount, layout.paidBy
        )
        for (i in layout.headerIndex + 1 until grid.size) {
            val row = grid[i]
            if (keyCols.all { row.getOrNull(it).isNullOrBlank() }) return i + 1
        }
        return maxOf(grid.size, layout.headerIndex + 1) + 1
    }
}
