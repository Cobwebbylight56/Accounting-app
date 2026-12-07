package com.rhys.financetracker.domain.recurrence

import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.result.runCatchingApp
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.local.dao.RecurringRuleDao
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecurrenceMode
import com.rhys.financetracker.domain.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.withLock

/**
 * Turns due recurring rules into real transactions.
 *
 * This is what removes the manual work: the user sets a bill up once, and every
 * month it appears by itself.  The generator is safe to run as often as you
 * like — it is idempotent, because a rule's cursor only ever moves forwards and
 * because each candidate entry is checked against
 * [TransactionDao.existsForRuleOnDate] before being written.
 *
 * It is called on app start, by a daily background worker, and by the monthly
 * rollover.
 */
@Singleton
class RecurringTransactionGenerator @Inject constructor(
    private val ruleDao: RecurringRuleDao,
    private val transactionDao: TransactionDao,
) {

    /**
     * @param through generate every occurrence dated on or before this day.
     *   Defaults to today, so future bills are forecast but not posted.
     */
    suspend fun generateDue(through: LocalDate = DateUtils.today()): AppResult<GenerationSummary> =
        // One run at a time: the app starting and the midnight worker can
        // both run it, and two at once could each add the same bill.
        runCatchingApp("Could not create the recurring transactions") { lock.withLock { generateNow(through) } }

    private val lock = kotlinx.coroutines.sync.Mutex()

    private suspend fun generateNow(through: LocalDate): GenerationSummary {
            // A wage due over a weekend or bank holiday is paid the working
            // day before, so wage rules are looked at a few days ahead.
            val dueRules = ruleDao.getDueThrough(through.plusDays(WAGE_LOOKAHEAD_DAYS))
            var created = 0
            var skipped = 0
            var rulesTouched = 0

            for (rule in dueRules) {
                val isWage = rule.type == TransactionType.INCOME &&
                    rule.notes == com.rhys.financetracker.data.importer.SpreadsheetImporter.WAGE_MARKER
                if (!isWage && rule.nextDueDate.isAfter(through)) continue
                // The day the money really arrives: a wage's working day.
                fun paidOn(date: LocalDate) = if (isWage) com.rhys.financetracker.domain.report.WorkingDays.onOrBefore(date) else date
                val occurrences = RecurrenceCalculator.occurrencesDue(rule, if (isWage) through.plusDays(WAGE_LOOKAHEAD_DAYS) else through)
                    .filter { !paidOn(it).isAfter(through) }
                if (occurrences.isEmpty()) continue

                var generatedCount = rule.occurrencesGenerated
                var lastGenerated = rule.lastGeneratedDate

                for (date in occurrences) {
                    // REMIND_ONLY rules never post; they exist purely to raise a
                    // notification, so the cursor advances but nothing is written.
                    if (rule.mode == RecurrenceMode.REMIND_ONLY) {
                        skipped++
                    } else if (rule.type == TransactionType.TRANSFER && rule.transferAccountId == null) {
                        // Its other account was deleted: a move to nowhere
                        // would just take money off this one for good.
                        skipped++
                    } else if (transactionDao.existsForRuleOnDate(rule.id, paidOn(date)) ||
                        // Added before — perhaps by the other phone, or put away since.
                        transactionDao.countWithUid(com.rhys.financetracker.data.sync.SyncIds.ruleOccurrence(rule.uid, date)) > 0
                    ) {
                        skipped++
                    } else {
                        // The statement or a bank alert may have got there
                        // first: that is this payment, so it is tied to the
                        // schedule rather than written in a second time.
                        val existing = alreadyIn(rule, date)
                        if (existing != null) {
                            transactionDao.linkToRule(existing, rule.id, Instant.now().toEpochMilli())
                            skipped++
                        } else {
                            transactionDao.insert(rule.toTransaction(paidOn(date), due = date))
                            created++
                        }
                    }
                    generatedCount++
                    lastGenerated = date
                }

                ruleDao.updateSchedule(
                    id = rule.id,
                    nextDueDate = nextCursorAfter(rule, occurrences.last()),
                    lastGenerated = lastGenerated,
                    occurrences = generatedCount,
                    updatedAt = Instant.now().toEpochMilli(),
                )
                rulesTouched++
            }

            return GenerationSummary(
                transactionsCreated = created,
                occurrencesSkipped = skipped,
                rulesProcessed = rulesTouched,
                generatedThrough = through,
            )
    }

    /** A payment already in for this occurrence, from a statement or a bank alert. */
    private suspend fun alreadyIn(rule: RecurringRuleEntity, date: LocalDate): Long? =
        transactionDao.findUnscheduledNear(
            accountId = rule.accountId,
            amountMinor = rule.amountMinor,
            incoming = rule.type == TransactionType.INCOME,
            from = date.minusDays(SAME_PAYMENT_DAYS),
            until = date.plusDays(SAME_PAYMENT_DAYS),
            around = date,
        ) ?: if (rule.type == TransactionType.INCOME) {
            // Pay comes early before a weekend or Christmas, and isn't always
            // the same: the wage already in, not a second one beside it.
            transactionDao.findUnscheduledIncomeNear(
                accountId = rule.accountId,
                amountMinor = rule.amountMinor,
                from = date.minusDays(EARLY_PAY_DAYS),
                until = date.plusDays(SAME_PAYMENT_DAYS),
                around = date,
            )
        } else {
            null
        }

    /**
     * Where the cursor should sit once [lastGenerated] has been posted.
     *
     * A finished rule (one-off, past its end date, or at its occurrence limit)
     * parks its cursor on the day after the last occurrence and is then paused,
     * so it stops being picked up without its history being touched.
     */
    private suspend fun nextCursorAfter(
        rule: RecurringRuleEntity,
        lastGenerated: LocalDate,
    ): LocalDate {
        val next = RecurrenceCalculator.nextOccurrenceAfter(rule, lastGenerated)
        if (next != null && rule.frequency != Frequency.ONE_OFF) return next

        ruleDao.setPaused(rule.id, paused = true, updatedAt = Instant.now().toEpochMilli())
        return lastGenerated.plusDays(1)
    }

    /**
     * Recomputes a rule's cursor from scratch — used after the user edits the
     * start date or frequency, so the schedule matches the new settings.
     */
    fun recalculateCursor(rule: RecurringRuleEntity, from: LocalDate = DateUtils.today()): LocalDate {
        if (!rule.startDate.isBefore(from)) return rule.startDate
        return RecurrenceCalculator.nextOccurrenceAfter(rule, from.minusDays(1)) ?: rule.startDate
    }
}

/** How far either side of its day a payment can land: weekends, bank holidays. */
private const val SAME_PAYMENT_DAYS = 4L

/** How early pay can come: before a long weekend, or Christmas. */
private const val EARLY_PAY_DAYS = 12L

/** What one generation run did, shown in the "what's new" banner and the logs. */
data class GenerationSummary(
    val transactionsCreated: Int,
    val occurrencesSkipped: Int,
    val rulesProcessed: Int,
    val generatedThrough: LocalDate,
) {
    val didAnything: Boolean get() = transactionsCreated > 0
}

/**
 * Builds the transaction for one occurrence of a rule.
 *
 * A variable-amount rule (energy, fuel) posts its last known amount but is left
 * unconfirmed, so the user is prompted to correct it rather than the app
 * quietly recording a figure that is probably wrong.
 */
internal fun RecurringRuleEntity.toTransaction(date: LocalDate, due: LocalDate = date): TransactionEntity {
    val now = Instant.now().toEpochMilli()
    return TransactionEntity(
        // The same name on both phones, which each add it: one payment once synced.
        uid = com.rhys.financetracker.data.sync.SyncIds.ruleOccurrence(uid, due),
        amountMinor = amountMinor,
        type = type,
        date = date,
        description = name,
        accountId = accountId,
        transferAccountId = transferAccountId,
        categoryId = categoryId,
        personId = personId,
        recurringRuleId = id,
        savingsGoalId = savingsGoalId,
        notes = notes,
        isConfirmed = mode == RecurrenceMode.AUTO_POST && !isVariableAmount,
        isCleared = mode == RecurrenceMode.AUTO_POST && !isVariableAmount,
        createdAt = now,
        updatedAt = now,
    )
}

/** How far ahead a wage is looked for: due on Easter Monday, it's paid the Thursday before. */
private const val WAGE_LOOKAHEAD_DAYS = 5L
