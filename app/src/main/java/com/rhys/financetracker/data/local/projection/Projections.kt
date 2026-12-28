package com.rhys.financetracker.data.local.projection

import androidx.room.ColumnInfo
import androidx.room.Embedded
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.SavingsGoalEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.Holding
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import java.time.LocalDate

/**
 * Read models returned by DAO queries.
 *
 * These are deliberately flat: joining and aggregating in SQL keeps lists fast
 * even with tens of thousands of transactions, whereas loading entities and
 * combining them in Kotlin would not.
 */

/** A transaction together with the names it needs for display. */
data class TransactionWithDetails(
    @Embedded val transaction: TransactionEntity,
    @ColumnInfo(name = "account_name") val accountName: String?,
    @ColumnInfo(name = "transfer_account_name") val transferAccountName: String?,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "category_color") val categoryColor: String?,
    @ColumnInfo(name = "person_name") val personName: String?,
    @ColumnInfo(name = "person_color") val personColor: String?,
    /** The category's side; TRANSFER for money with people, which is not spending. */
    @ColumnInfo(name = "category_kind") val categoryKind: com.rhys.financetracker.domain.model.CategoryKind? = null,
    /** How many parts it is split into across categories; 0 when it is not split. */
    @ColumnInfo(name = "split_count") val splitCount: Int = 0,
    /** How many receipts, photos or screenshots are kept with it. */
    @ColumnInfo(name = "receipt_count") val receiptCount: Int = 0,
    /** Direct debit, standing order…, when it is one of a regular payment's. */
    @ColumnInfo(name = "regular_kind") val regularKind: com.rhys.financetracker.domain.model.PaymentKind? = null,
    /** Where its account counts, and the account it moved to: OWED for a card or loan. */
    @ColumnInfo(name = "account_holding") val accountHolding: Holding? = null,
    @ColumnInfo(name = "transfer_account_holding") val transferAccountHolding: Holding? = null,
) {
    /** Spent on a credit card or other borrowing: it adds to what's owed. */
    val isOnCredit: Boolean
        get() = transaction.type == TransactionType.EXPENSE && accountHolding == Holding.OWED

    /** A card or loan being paid off: money in on it, or moved into it from another account. */
    val paysOffCredit: Boolean
        get() = when (transaction.type) {
            // Money back from a shop is a refund, not the card being paid.
            TransactionType.INCOME -> accountHolding == Holding.OWED && categoryName != "Refunds"
            TransactionType.TRANSFER -> transferAccountHolding == Holding.OWED
            TransactionType.EXPENSE -> false
        }

    /** Money moved to or from a person rather than spent or earned. */
    val isPersonTransfer: Boolean
        get() = categoryKind == com.rhys.financetracker.domain.model.CategoryKind.TRANSFER &&
            transaction.type != com.rhys.financetracker.domain.model.TransactionType.TRANSFER
}

/** An account with its computed running balance. */
data class AccountWithBalance(
    @Embedded val account: AccountEntity,
    @ColumnInfo(name = "balance_minor") val balanceMinor: Long,
    @ColumnInfo(name = "person_name") val personName: String?,
) {
    /** Liabilities contribute negatively to net worth. */
    val netWorthContributionMinor: Long
        get() = if (!account.includeInNetWorth) 0L else balanceMinor

    /** Counts towards Saved; see [com.rhys.financetracker.domain.model.Holding]. */
    val isSavings: Boolean get() = account.holding == Holding.SET_ASIDE

    /** Counts towards what is owed. */
    val isLiability: Boolean get() = account.holding == Holding.OWED
    val availableMinor: Long get() = balanceMinor + account.overdraftLimitMinor
}

/** Total for one category over a period, used by pie charts and reports. */
data class CategoryTotal(
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "category_color") val categoryColor: String?,
    @ColumnInfo(name = "total_minor") val totalMinor: Long,
    @ColumnInfo(name = "transaction_count") val transactionCount: Int,
)

/**
 * Money moved into and out of a pot — savings, or cash — over a period.
 *
 * Both directions in one row because either alone is misleading. A month that
 * put £200 into a saver and took £500 back out has not saved £200, and showing
 * only what went in says it has.
 */
data class PotFlow(
    /** Money that left an account for the pot. */
    @ColumnInfo(name = "into_pot_minor") val intoPotMinor: Long,
    /** Money that came back out of it. */
    @ColumnInfo(name = "out_of_pot_minor") val outOfPotMinor: Long,
) {
    /** What the period actually added to the pot; negative when it drew it down. */
    val netMinor: Long get() = intoPotMinor - outOfPotMinor

    companion object {
        val EMPTY = PotFlow(intoPotMinor = 0L, outOfPotMinor = 0L)
    }
}

/** [PotFlow] for one person, so every person's savings come from one query. */
data class PersonPotFlow(
    @ColumnInfo(name = "person_id") val personId: Long?,
    @ColumnInfo(name = "into_pot_minor") val intoPotMinor: Long,
    @ColumnInfo(name = "out_of_pot_minor") val outOfPotMinor: Long,
) {
    val netMinor: Long get() = intoPotMinor - outOfPotMinor
}

/** Income/expense totals for one calendar month. */
data class MonthTotals(
    @ColumnInfo(name = "year_month") val yearMonth: String,
    @ColumnInfo(name = "income_minor") val incomeMinor: Long,
    @ColumnInfo(name = "expense_minor") val expenseMinor: Long,
) {
    val netMinor: Long get() = incomeMinor - expenseMinor
}

/** Totals for one person, used by the household comparison view. */
data class PersonTotals(
    @ColumnInfo(name = "person_id") val personId: Long?,
    @ColumnInfo(name = "person_name") val personName: String?,
    @ColumnInfo(name = "person_color") val personColor: String?,
    @ColumnInfo(name = "income_minor") val incomeMinor: Long,
    @ColumnInfo(name = "expense_minor") val expenseMinor: Long,
) {
    val netMinor: Long get() = incomeMinor - expenseMinor
}

/** A recurring rule plus display names, and whether it is currently overdue. */
data class RecurringRuleWithDetails(
    @Embedded val rule: RecurringRuleEntity,
    @ColumnInfo(name = "account_name") val accountName: String?,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "category_color") val categoryColor: String?,
    @ColumnInfo(name = "person_name") val personName: String?,
    /** Where its account counts, and the account it pays into: OWED for a card or loan. */
    @ColumnInfo(name = "account_holding") val accountHolding: Holding? = null,
    @ColumnInfo(name = "transfer_account_holding") val transferAccountHolding: Holding? = null,
) {
    /** Paid on a credit card or other borrowing: it adds to what's owed. */
    val isOnCredit: Boolean get() = rule.type == TransactionType.EXPENSE && accountHolding == Holding.OWED

    /** Pays off a card or loan, from another account. */
    val paysOffCredit: Boolean get() = rule.type == TransactionType.TRANSFER && transferAccountHolding == Holding.OWED

    fun isOverdue(today: LocalDate): Boolean = !rule.isPaused && rule.nextDueDate.isBefore(today)
    fun isDueWithin(days: Long, today: LocalDate): Boolean =
        !rule.isPaused && !rule.nextDueDate.isBefore(today) &&
            rule.nextDueDate <= today.plusDays(days)
}

/** A savings goal with its current balance resolved from account or tagged transactions. */
data class SavingsGoalWithProgress(
    @Embedded val goal: SavingsGoalEntity,
    @ColumnInfo(name = "current_amount_minor") val currentAmountMinor: Long,
    @ColumnInfo(name = "account_name") val accountName: String?,
) {
    val remainingMinor: Long get() = (goal.targetAmountMinor - currentAmountMinor).coerceAtLeast(0L)

    /** 0f..1f, safe when the target is zero. */
    val progressFraction: Float
        get() = if (goal.targetAmountMinor <= 0L) {
            0f
        } else {
            (currentAmountMinor.toDouble() / goal.targetAmountMinor.toDouble())
                .coerceIn(0.0, 1.0).toFloat()
        }

    val percentComplete: Int get() = (progressFraction * 100f).toInt()
}

/** Aggregated income/expense pair used across the dashboard and reports. */
data class IncomeExpenseTotals(
    @ColumnInfo(name = "income_minor") val incomeMinor: Long,
    @ColumnInfo(name = "expense_minor") val expenseMinor: Long,
) {
    val netMinor: Long get() = incomeMinor - expenseMinor

    companion object {
        val EMPTY = IncomeExpenseTotals(0L, 0L)
    }
}

/**
 * How many stored transactions carry one import fingerprint.
 *
 * A count rather than a flag, because the same purchase can honestly happen
 * twice in a day and both should be kept.
 */
data class FingerprintCount(
    @ColumnInfo(name = "import_hash") val hash: String,
    @ColumnInfo(name = "occurrences") val occurrences: Int,
)

/** One entry for grouping by payee: who, how much, when, and how it is filed. */
data class PayeeEntry(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "date") val date: LocalDate,
    @ColumnInfo(name = "category_name") val categoryName: String?,
)

/** A payment out, as the bill finder reads it. */
data class PaymentOut(
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "date") val date: LocalDate,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "id") val id: Long = 0L,
)

/** A transfer touching an account, used to learn which payee goes where. */
data class TransferLink(
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "transfer_account_id") val transferAccountId: Long?,
)

/** A payee and the category it was filed under, used to learn from past choices. */
data class DescriptionCategory(
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "category_name") val categoryName: String,
)

/** Money in and out of one account over a period. */
data class AccountActivity(
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "income_minor") val incomeMinor: Long,
    @ColumnInfo(name = "expense_minor") val expenseMinor: Long,
)

/**
 * A stored transaction a statement row might turn out to be describing.
 *
 * Only what is needed to recognise the pair and to bring the stored one up to
 * the statement, so a whole month of entities is never loaded to compare a
 * date and an amount.
 */
data class ExistingEntry(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "date") val date: LocalDate,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "type") val type: TransactionType,
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "source") val source: RecordSource,
    /** Added by the app on a regular payment's day, at the amount last known. */
    @ColumnInfo(name = "scheduled") val scheduled: Boolean = false,
)

/**
 * How often one payee appears on one account.
 *
 * Used to judge whether a statement is being filed against the right account:
 * a household's payees are strikingly account-specific, so a file whose payees
 * are all strangers here and all familiar somewhere else is almost certainly
 * pointed at the wrong one.
 */
data class AccountPayee(
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "occurrences") val occurrences: Int,
)

/**
 * An account as a picker shows it: enough to name it, colour it and choose it.
 *
 * Carries the owner because account names are unique per person rather than
 * across the app, so "Main account" can legitimately appear more than once.
 */
/** A payment added from an alert, for telling one payment told twice. */
data class LivePayment(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "import_hash") val hash: String,
    @ColumnInfo(name = "type") val type: TransactionType,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "description") val description: String = "",
)

data class AccountOption(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "color_hex") val colorHex: String?,
    @ColumnInfo(name = "person_name") val personName: String?,
    /** Where its money counts, so a statement is only offered accounts of its kind. */
    @ColumnInfo(name = "holding") val holding: Holding = Holding.SPEND,
    @ColumnInfo(name = "type") val type: AccountType = AccountType.CURRENT,
    /** Whose it is, for choosing the person before the account. */
    @ColumnInfo(name = "person_id") val personId: Long? = null,
    @ColumnInfo(name = "is_shared") val isShared: Boolean = false,
)

/**
 * The label for [option] within this list: the plain name, or the name with its
 * owner when another account shares it.
 *
 * Qualifying only when it is needed keeps the common case short — most
 * households have one "Car insurance" and do not need to be told whose.
 */
fun List<AccountOption>.labelFor(option: AccountOption): String {
    val shared = count { it.name.equals(option.name, ignoreCase = true) } > 1
    return if (shared && option.personName != null) {
        "${option.personName} · ${option.name}"
    } else {
        option.name
    }
}

/** An import with how many of the payments it added are still in the app. */
data class ImportBatchWithRemaining(
    @androidx.room.Embedded val batch: com.rhys.financetracker.data.local.entity.ImportBatchEntity,
    @ColumnInfo(name = "remaining_rows") val remainingRows: Int,
    /** How many of its lines are kept: none, for one imported before 2.18. */
    @ColumnInfo(name = "line_count") val lineCount: Int = 0,
)

/** One payment into an account, with whose account it is: what a wage is looked for in. */
data class PaidInRow(
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "date") val date: LocalDate,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "person_id") val personId: Long?,
)

/** One day's total. */
data class DayTotal(
    @ColumnInfo(name = "date") val date: java.time.LocalDate,
    @ColumnInfo(name = "total_minor") val totalMinor: Long,
)
