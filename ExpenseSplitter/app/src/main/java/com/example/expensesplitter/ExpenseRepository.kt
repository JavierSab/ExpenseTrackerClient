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

data class SheetSetup(
    val currency: String,
    val participants: List<String>,
    val knownCategories: List<String>,
    val layout: TrackerLayout,
)

data class Expense(
    val amount: BigDecimal,
    val description: String,
    val category: String,
    val payer: String,
    val sharedWith: Set<String>,
    val date: LocalDate,
)

class SheetFormatException(message: String) : Exception(message)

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
                "No participants found in ${BuildConfig.SETUP_TAB}!${BuildConfig.PARTICIPANTS_RANGE}."
            )
        }

        val currency = BuildConfig.CURRENCY_OVERRIDE.ifBlank {
            currencyCells.firstOrNull()?.firstOrNull()?.trim().orEmpty()
        }.uppercase()
        if (currency.isEmpty()) {
            throw SheetFormatException(
                "No currency code in ${BuildConfig.SETUP_TAB}!${BuildConfig.CURRENCY_CELL}."
            )
        }

        val layout = parseLayout(tracker, participants)
        val categories = layout.category?.let { col ->
            tracker.drop(layout.headerIndex + 1)
                .mapNotNull { row -> row.getOrNull(col)?.trim()?.takeIf { it.isNotEmpty() } }
                .distinct()
        } ?: emptyList()

        return SheetSetup(currency, participants, categories, layout)
    }

    /** Writes the expense into the first free row and returns its 1-based row number. */
    suspend fun save(setup: SheetSetup, expense: Expense): Int {
        val layout = setup.layout
        // Re-read right before writing so we don't overwrite a row someone just added.
        val grid = api.batchGet(listOf(quoteTab(layout.tab))).first()
        val row = nextFreeRow(grid, layout)
        val tab = quoteTab(layout.tab)
        fun at(col: Int) = "$tab!${columnLetter(col)}$row"

        val cells = mutableListOf<Pair<String, Any>>()
        layout.category?.let { if (expense.category.isNotBlank()) cells += at(it) to safeText(expense.category) }
        layout.description?.let { if (expense.description.isNotBlank()) cells += at(it) to safeText(expense.description) }
        layout.date?.let { cells += at(it) to expense.date.toString() } // ISO date, parsed by Sheets
        cells += at(layout.amount) to expense.amount.toDouble()
        cells += at(layout.paidBy) to safeText(expense.payer)
        layout.personColumns.forEach { (person, col) ->
            cells += at(col) to (person in expense.sharedWith)
        }
        // Formula columns such as "Amount Per Person" are never touched.
        api.batchUpdate(cells)
        return row
    }

    private fun parseLayout(grid: List<List<String>>, participants: List<String>): TrackerLayout {
        val tab = BuildConfig.TRACKER_TAB
        val headerIndex = grid.take(AppConfig.HEADER_SCAN_ROWS).indexOfFirst { row ->
            row.any { it.trim().equals(AppConfig.HEADER_PAID_BY, ignoreCase = true) }
        }
        if (headerIndex < 0) {
            throw SheetFormatException("No \"${AppConfig.HEADER_PAID_BY}\" header found in \"$tab\".")
        }
        val header = grid[headerIndex].map { it.trim() }
        fun find(names: List<String>): Int? =
            header.indexOfFirst { h -> names.any { h.equals(it, ignoreCase = true) } }
                .takeIf { it >= 0 }

        val amount = header.indexOfFirst { AppConfig.HEADER_AMOUNT.matches(it) }
        if (amount < 0) throw SheetFormatException("No \"Amount\" column found in \"$tab\".")
        val paidBy = find(listOf(AppConfig.HEADER_PAID_BY))!!

        val persons = participants.associateWith { header.indexOf(it) }
        val missing = persons.filterValues { it < 0 }.keys
        if (missing.isNotEmpty()) {
            throw SheetFormatException("No checkbox column in \"$tab\" for: ${missing.joinToString()}")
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
