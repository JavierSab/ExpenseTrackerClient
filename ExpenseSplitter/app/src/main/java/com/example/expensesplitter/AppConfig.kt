package com.example.expensesplitter

/**
 * Header labels used to locate columns in the tracker tab. Matching is
 * case-insensitive and the first (left-most) match wins, so the
 * "Settlement Tracker" block to the right of the expenses is never used.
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
}
