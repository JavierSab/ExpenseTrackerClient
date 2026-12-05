package com.example.expensesplitter

/**
 * Header labels used to locate columns in the tracker tab. Matching is
 * case-insensitive and the first (left-most) match wins, so the
 * "Settlement Tracker" block to the right of the expenses is never used
 * for expenses.
 */
object AppConfig {
    const val HEADER_PAID_BY = "Paid By"
    val HEADER_CATEGORY = listOf("Category")
    val HEADER_DESCRIPTION = listOf("Payment", "Description", "Concept")
    val HEADER_DATE = listOf("Date")
    /** Matches "Amount" or "Amount (JPY)" but not "Amount Per Person". */
    val HEADER_AMOUNT = Regex("(?i)^amount(\\s*\\(.*\\))?$")
    /** How many rows from the top to scan for the header row. */
    const val HEADER_SCAN_ROWS = 15

    // Settlement Tracker block. It starts at BuildConfig.SETTLEMENT_START_CELL (first
    // data row). Its columns are looked up by these headers in the row just above,
    // from the start column rightwards; without headers, Payor/Payee/Amount are taken
    // to be the start column and the next two.
    val HEADER_PAYOR = listOf("Payor", "From")
    val HEADER_PAYEE = listOf("Payee", "To")
    /** How many columns right of the start column to search for settlement headers. */
    const val SETTLEMENT_HEADER_WIDTH = 6

    /** How many of the latest expenses and settlements the "Recent" view shows. */
    const val RECENT_COUNT = 10
}
