package com.rhys.financetracker.domain.report

import com.rhys.financetracker.data.importer.StatementPriority
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.recurrence.RecurrenceCalculator
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Bills the app added by itself, against what the bank says happened.
 *
 * A regular payment is added on the day it was set up for. That's a guess:
 * the car loan set up for the 1st may go out on the 18th, and then the month
 * has it twice, once guessed and once told by the bank. Where the bank's own
 * is plainly the same bill, the guess gives way to it. Only a guess nobody
 * has touched ever does, and the bank's payment is never the one to go.
 */
object BillsTold {

    /** [guess] gives way to [bank], the same bill as the bank told of it. */
    data class Join(val guess: TransactionEntity, val bank: TransactionEntity, val rule: RecurringRuleEntity)

    /** The same odd amount in the same month, but going to different accounts: for a person to say. */
    data class Maybe(val guess: TransactionEntity, val bank: TransactionEntity)

    data class Result(val joins: List<Join>, val maybes: List<Maybe>)

    /** Added by the app for a bill, and as it was added: not edited, confirmed, filed or tied to anything since. */
    fun isGuess(row: TransactionEntity): Boolean =
        row.recurringRuleId != null && row.source == RecordSource.MANUAL && row.importHash == null && !row.isArchived &&
            row.createdAt == row.updatedAt && !row.categoryByUser && row.tags == null && row.type != TransactionType.INCOME

    /** The bank said it: on a statement, or in an alert. */
    fun isTold(row: TransactionEntity): Boolean =
        !row.isArchived && row.type != TransactionType.INCOME && (DoubleCheck.fromStatement(row) || row.source == RecordSource.LIVE)

    /** The day [row] was due: in its uid, as a wage or a weekend can move its date. */
    fun dueOf(row: TransactionEntity): LocalDate =
        row.uid.takeIf { it.startsWith("rule:") }?.substringAfterLast(':')?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: row.date

    /**
     * When the bill due on [due] can really have gone out: up to a few days
     * early, and on until the next one is nearly due. Null for ones too
     * often to tell apart.
     */
    fun window(rule: RecurringRuleEntity, due: LocalDate): ClosedRange<LocalDate>? {
        val until = when (rule.frequency) {
            Frequency.FOUR_WEEKLY -> due.plusDays(28 - BEFORE_NEXT)
            Frequency.MONTHLY -> RecurrenceCalculator.addMonthsKeepingDay(due, 1).minusDays(BEFORE_NEXT)
            Frequency.CUSTOM_MONTHS, Frequency.QUARTERLY, Frequency.HALF_YEARLY, Frequency.YEARLY ->
                minOf(due.plusDays(LONG_LATE), RecurrenceCalculator.addMonthsKeepingDay(due, months(rule)).minusDays(BEFORE_NEXT))
            Frequency.WEEKLY, Frequency.FORTNIGHTLY -> return due.minusDays(WEEKLY_EITHER_SIDE)..due.plusDays(WEEKLY_EITHER_SIDE)
            Frequency.ONE_OFF, Frequency.DAILY, Frequency.CUSTOM_DAYS -> return null
        }
        return due.minusDays(EARLY)..until
    }

    private fun months(rule: RecurringRuleEntity): Long = when (rule.frequency) {
        Frequency.QUARTERLY -> 3L
        Frequency.HALF_YEARLY -> 6L
        Frequency.YEARLY -> 12L
        Frequency.CUSTOM_MONTHS -> rule.interval.coerceAtLeast(1).toLong()
        else -> 1L
    }

    /**
     * @param rows every payment that counts.
     * @param names every account's name, by id.
     * @param keep guesses somebody has said are right, by uid.
     */
    fun plan(
        rows: List<TransactionEntity>,
        rules: List<RecurringRuleEntity>,
        names: Map<Long, String>,
        keep: Set<String>,
        today: LocalDate,
    ): Result {
        val ruleById = rules.associateBy { it.id }
        val told = rows.filter(::isTold).groupBy { it.accountId }
        val candidates = mutableListOf<Candidate>()
        val maybes = mutableListOf<Maybe>()

        for (guess in rows.filter { isGuess(it) && it.uid !in keep }) {
            val rule = ruleById[guess.recurringRuleId] ?: continue
            val due = dueOf(guess)
            val span = window(rule, due) ?: continue
            val near = told[guess.accountId].orEmpty().filter { it.date in span && (it.recurringRuleId == null || it.recurringRuleId == rule.id) }
            val exact = near.filter { it.amountMinor == guess.amountMinor }
            for (bank in near) {
                val target = guess.transferAccountId
                val sameTarget = target != null && target == bank.transferAccountId
                val elsewhere = target != null && bank.transferAccountId != null && target != bank.transferAccountId
                val named = StatementPriority.payeesAgree(guess.description, bank.description) || StatementPriority.payeesAgree(rule.name, bank.description) ||
                    (target != null && names[target]?.let { StatementPriority.payeesAgree(it, bank.description) } == true)
                val known = bank.recurringRuleId == rule.id || sameTarget || (named && !elsewhere)
                val same = bank.amountMinor == guess.amountMinor
                // £222.01 once out of the account in the month is the £222.01
                // bill, whatever the bank calls it. A round sum could be anything.
                val telling = same && guess.amountMinor % 100 != 0L && exact.size == 1
                val sure = when {
                    same && known -> SURE
                    telling && !elsewhere -> BY_AMOUNT
                    // A card's direct debit is different every month.
                    rule.isVariableAmount && known && !today.isBefore(due.plusDays(VARIABLE_WAIT)) -> VARIABLE
                    else -> null
                }
                if (sure != null) {
                    candidates += Candidate(guess, bank, rule, sure, abs(ChronoUnit.DAYS.between(due, bank.date)))
                } else if (telling) {
                    maybes += Maybe(guess, bank)
                }
            }
        }

        val joins = mutableListOf<Join>()
        val taken = mutableSetOf<Long>()
        for (c in candidates.sortedWith(compareBy({ it.sure }, { it.days }, { it.guess.date }, { it.guess.uid }, { it.bank.uid }))) {
            if (c.guess.id in taken || c.bank.id in taken) continue
            taken += c.guess.id
            taken += c.bank.id
            joins += Join(c.guess, c.bank, c.rule)
        }
        return Result(joins, maybes.filter { it.guess.id !in taken && it.bank.id !in taken })
    }

    private class Candidate(val guess: TransactionEntity, val bank: TransactionEntity, val rule: RecurringRuleEntity, val sure: Int, val days: Long)

    /**
     * The day of the month [rule] really goes out on, when the bank has taken
     * it on another day two times running; null to leave it. [told] is the
     * bank's own payments of it. The earlier of the two: a direct debit only
     * ever slips later, for a weekend.
     */
    fun realDay(rule: RecurringRuleEntity, told: List<TransactionEntity>): Int? {
        if (rule.frequency != Frequency.MONTHLY || rule.type == TransactionType.INCOME) return null
        val (last, before) = told.sortedByDescending { it.date }.distinctBy { it.date.withDayOfMonth(1) }.take(2).takeIf { it.size == 2 } ?: return null
        if (before.date.withDayOfMonth(1) != last.date.withDayOfMonth(1).minusMonths(1)) return null
        if (abs(last.date.dayOfMonth - before.date.dayOfMonth) > SAME_DAY) return null
        val day = minOf(last.date.dayOfMonth, before.date.dayOfMonth)
        val off = abs(day - rule.startDate.dayOfMonth)
        // The 31st and the 1st are a day apart.
        return day.takeIf { minOf(off, DAYS_IN_A_MONTH - off) >= ANOTHER_DAY }
    }

    private const val EARLY = 4L
    private const val BEFORE_NEXT = 5L
    private const val LONG_LATE = 31L
    private const val WEEKLY_EITHER_SIDE = 2L
    private const val VARIABLE_WAIT = 8L
    private const val SAME_DAY = 3
    private const val ANOTHER_DAY = 5
    private const val DAYS_IN_A_MONTH = 30

    private const val SURE = 0
    private const val BY_AMOUNT = 1
    private const val VARIABLE = 2
}
