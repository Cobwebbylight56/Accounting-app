package com.rhys.financetracker.data.importer

import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType

/**
 * A spreadsheet as the importer sees it: a grid of trimmed strings, plus the
 * name of the sheet it came from.
 *
 * Everything is text at this stage.  Interpreting a cell as a date, a person or
 * an amount is the mapping step's job, and keeping the two apart is what lets
 * the user correct a bad guess without re-reading the file.
 */
data class SheetData(
    val name: String,
    val rows: List<List<String>>,
) {
    val rowCount: Int get() = rows.size
    val columnCount: Int get() = rows.maxOfOrNull { it.size } ?: 0

    fun cell(row: Int, column: Int): String =
        rows.getOrNull(row)?.getOrNull(column).orEmpty()

    /** Rows that contain at least one non-blank cell. */
    fun nonEmptyRows(): List<Int> =
        rows.indices.filter { index -> rows[index].any { it.isNotBlank() } }
}

/** A whole workbook. */
data class WorkbookData(
    val fileName: String,
    val sheets: List<SheetData>,
) {
    val isEmpty: Boolean get() = sheets.all { it.rows.isEmpty() }
}

/**
 * What a column in the spreadsheet means.
 *
 * `IGNORE` is a first-class choice: real spreadsheets are full of spacer
 * columns and working notes that should not become data.
 */
enum class ColumnRole(val displayName: String, val hint: String) {
    IGNORE("Ignore", "Skip this column"),
    NAME("Name", "What the payment is called"),
    AMOUNT("Amount", "The value, e.g. 24.99"),
    DATE("Date", "When it happened or is due"),
    CATEGORY("Category", "Food, Fuel, Insurance…"),
    PERSON("Person", "Who it belongs to"),
    ACCOUNT("Account", "Which account it comes from"),
    NOTES("Notes", "Any extra detail"),
    TYPE("Type", "Income or expense"),
    MONEY_IN("Money in", "Paid in, credits, receipts"),
    MONEY_OUT("Money out", "Paid out, debits, withdrawals"),
    BALANCE("Balance", "The running balance — read but never imported"),
    FREQUENCY("Frequency", "Monthly, weekly, yearly…"),
    DAY_OF_MONTH("Day of month", "The day a bill is due"),
}

/**
 * How one block of the spreadsheet maps onto the app's records.
 *
 * A single workbook can need more than one of these — the example sheet has an
 * income block, a savings block and an outgoings block, each laid out
 * differently — so the import screen collects a list of them.
 */
data class ImportMapping(
    val sheetName: String,
    /** Row containing the column headings; -1 when there is no header row. */
    val headerRow: Int,
    val firstDataRow: Int,
    val lastDataRow: Int,
    /** Column index to role. Columns not listed are ignored. */
    val columnRoles: Map<Int, ColumnRole>,
    /** What kind of record the rows become. */
    val target: ImportTarget,
    /**
     * Used when a block has no person column because the whole block belongs to
     * one person — the layout the example spreadsheet uses.
     */
    val defaultPersonName: String? = null,
    val defaultAccountName: String? = null,
    /**
     * The exact account to file against, when one has been chosen.
     *
     * Takes precedence over [defaultAccountName], and has to: account names
     * are unique per person, so "Main account" no longer identifies one
     * account on its own.
     */
    val defaultAccountId: Long? = null,
    val defaultCategoryName: String? = null,
    /** Applied to every row when there is no frequency column. */
    val defaultFrequency: String = "MONTHLY",
    /** Skip rows whose amount is zero — spreadsheets are full of empty placeholders. */
    val skipZeroAmounts: Boolean = true,
    /**
     * True when a minus sign means "money out" rather than a mistake.
     *
     * A bank statement with one signed Amount column needs this; a household
     * sheet listing what each bill costs does not, and there a negative figure
     * is worth querying rather than silently importing as income.
     */
    val amountSignIsDirection: Boolean = false,
)

/** What the mapped rows should become. */
enum class ImportTarget(val displayName: String, val description: String) {
    RECURRING_EXPENSE(
        "Regular bills",
        "Each row becomes a repeating payment that the app creates for you",
    ),
    RECURRING_INCOME(
        "Regular income",
        "Each row becomes repeating income, such as a salary",
    ),
    ACCOUNT_BALANCE(
        "Account balances",
        "Each row becomes an account with a starting balance",
    ),
    TRANSACTION(
        "One-off transactions",
        "Each row becomes a single entry in the ledger",
    ),
}

/** One row of the spreadsheet, interpreted but not yet saved. */
data class ImportCandidate(
    val sourceRow: Int,
    /**
     * The amount column this candidate was read from.  A sheet with a column of
     * figures per person produces one candidate per person from the same row,
     * so the row number alone does not identify it.
     */
    val sourceColumn: Int = -1,
    val name: String,
    val amountMinor: Long,
    val target: ImportTarget,
    val personName: String?,
    val accountName: String?,
    val categoryName: String?,
    val notes: String?,
    val dayOfMonth: Int?,
    val dateIso: String?,
    val frequencyName: String,
    /**
     * Which way the money went, when the sheet says so — a statement's paid-in
     * and paid-out columns, or a signed amount. Null leaves it to the target.
     */
    val transactionType: TransactionType? = null,
    /** Set when the account was chosen rather than named, so no lookup is needed. */
    val accountId: Long? = null,
    /**
     * True when this row is already in the ledger. Shown but not selected, so
     * re-importing an overlapping statement adds only what is new.
     */
    val isAlreadyPresent: Boolean = false,
    /**
     * Where this row came from, which decides what it may overwrite later.
     *
     * Only rows read as a recognised bank statement are marked as such: a
     * hand-mapped sheet may well be a statement, but the app has not been told
     * so and should not claim the bank's authority on a guess.
     */
    val source: RecordSource = RecordSource.SPREADSHEET,
    /** True when the app picked [categoryName]; false when the sheet itself named it. */
    val categoryGuessed: Boolean = false,
    /**
     * Set when this row is the bank's version of something already recorded by
     * hand or from a spreadsheet, and will correct it rather than be added
     * beside it. See [StatementPriority].
     */
    val corrects: StatementCorrection? = null,
    /**
     * Another of the person's own accounts this row moves money to or from —
     * their saver, loan or card. Set, the row is saved as a transfer, so
     * both accounts move: the saver goes up, the loan comes down. Null for
     * ordinary spending and income.
     */
    val transferAccountId: Long? = null,
    val transferAccountName: String? = null,
    /** True when this row is the real wage replacing the one the app paid in by itself. */
    val correctsWage: Boolean = false,
    /** The statement's running balance after this row, when it printed one. */
    val balanceMinor: Long? = null,
    /** Why the row is not being added even though it is new here, for the review screen. */
    val alreadyNote: String? = null,
    /** Set when the row cannot be imported; it is shown but not selected. */
    val problem: String? = null,
    val isSelected: Boolean = true,
) {
    val isImportable: Boolean get() = problem == null

    /** Stable identity for list keys and for toggling one candidate. */
    val id: String get() = "$sourceRow:$sourceColumn"
}

/**
 * The entry a statement row was found to be describing, and what it said.
 *
 * Kept on the candidate so the review screen can show what is about to change
 * — a correction that happens unannounced is indistinguishable from the app
 * losing somebody's entry.
 */
data class StatementCorrection(
    val existingId: Long,
    val existingDescription: String,
    val existingDateIso: String,
    /** True when the payees agreed rather than the pair simply having no alternative. */
    val payeesAgreed: Boolean,
)

/** The outcome of writing the selected candidates to the database. */
data class ImportOutcome(
    val peopleCreated: Int = 0,
    val accountsCreated: Int = 0,
    val categoriesCreated: Int = 0,
    val recurringCreated: Int = 0,
    val transactionsCreated: Int = 0,
    val skipped: Int = 0,
    /**
     * Entries the statement corrected rather than repeated: the bank's date,
     * payee and amount applied to something already recorded by hand.
     */
    val transactionsUpdated: Int = 0,
    /** Rows that were already in the ledger — the cost of overlapping statements. */
    val duplicatesSkipped: Int = 0,
    val problems: List<String> = emptyList(),
    /** The payments this import added, so it can be recorded and undone. */
    val createdTransactionIds: List<Long> = emptyList(),
) {
    val totalCreated: Int
        get() = peopleCreated + accountsCreated + categoriesCreated +
            recurringCreated + transactionsCreated

    fun summary(): String = buildString {
        append("$totalCreated ")
        // "Payments" when that's all it was, as it is for a statement.
        val onlyPayments = totalCreated == transactionsCreated
        append(if (onlyPayments) (if (totalCreated == 1) "payment" else "payments") else (if (totalCreated == 1) "item" else "items"))
        append(" added")
        if (transactionsUpdated > 0) {
            append(" · $transactionsUpdated updated")
        }
        if (duplicatesSkipped > 0) {
            append(" · $duplicatesSkipped were already in")
        }
        if (skipped > 0) append(" · $skipped you unticked weren't added")
    }
}
