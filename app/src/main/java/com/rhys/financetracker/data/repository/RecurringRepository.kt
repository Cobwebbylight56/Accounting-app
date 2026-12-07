package com.rhys.financetracker.data.repository

import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.result.runCatchingApp
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.core.validation.Validators
import com.rhys.financetracker.data.local.dao.RecurringRuleDao
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.projection.RecurringRuleWithDetails
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.PaymentKind
import com.rhys.financetracker.domain.model.RecurrenceMode
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.recurrence.RecurrenceCalculator
import com.rhys.financetracker.domain.recurrence.RegularSchedule
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class RecurringRepository @Inject constructor(
    private val ruleDao: RecurringRuleDao,
    private val transactionDao: TransactionDao,
) {

    fun observeAll(): Flow<List<RecurringRuleWithDetails>> = ruleDao.observeActiveWithDetails()

    /** Every rule, archived ones included, last. */
    fun observeIncludingArchived(): Flow<List<RecurringRuleWithDetails>> = ruleDao.observeAllWithDetails()

    fun observeByType(type: TransactionType): Flow<List<RecurringRuleWithDetails>> =
        ruleDao.observeByType(type)

    fun observeUpcoming(days: Long = 30, today: LocalDate = DateUtils.today()):
        Flow<List<RecurringRuleWithDetails>> =
        ruleDao.observeUpcoming(today, today.plusDays(days))

    fun observeOverdue(today: LocalDate = DateUtils.today()): Flow<List<RecurringRuleWithDetails>> =
        ruleDao.observeOverdue(today)

    fun observe(id: Long): Flow<RecurringRuleWithDetails?> = ruleDao.observeWithDetails(id)

    suspend fun get(id: Long): RecurringRuleEntity? = ruleDao.getById(id)

    suspend fun getAll(): List<RecurringRuleEntity> = ruleDao.getAll()

    /**
     * Saves a rule, recalculating its cursor so that changing the start date or
     * frequency takes effect immediately rather than at the next occurrence of
     * the old schedule.
     */
    suspend fun save(rule: RecurringRuleEntity): AppResult<Long> =
        runCatchingApp("Could not save this recurring payment") {
            validate(rule)
            val stored = if (rule.id == 0L) null else ruleDao.getById(rule.id)
            val prepared = rule.copy(
                nextDueDate = resolveNextDueDate(rule, stored),
                updatedAt = Instant.now().toEpochMilli(),
            )
            if (prepared.id == 0L) {
                ruleDao.insert(prepared)
            } else {
                ruleDao.update(prepared)
                prepared.id
            }
        }

    /**
     * Makes [payment] a regular one — a direct debit, a standing order, money
     * moved to savings — so the app adds it by itself on its day from now on,
     * with no statement needed. Changing one already regular keeps its place:
     * nothing it has added is added again.
     *
     * @param day the day of the month it goes out on.
     * @param addByItself false only reminds, the day before.
     * @param amountChanges adds it marked "to check", for the real amount.
     */
    suspend fun makeRegular(
        payment: TransactionEntity,
        kind: PaymentKind,
        frequency: Frequency,
        day: Int,
        addByItself: Boolean,
        amountChanges: Boolean,
        today: LocalDate = DateUtils.today(),
    ): AppResult<Long> = runCatchingApp("Could not make this a regular payment") {
        val existing = payment.recurringRuleId?.let { ruleDao.getById(it) }
        val now = Instant.now().toEpochMilli()
        val base = existing ?: RecurringRuleEntity(
            name = payment.description.trim(),
            amountMinor = payment.amountMinor,
            type = payment.type,
            frequency = frequency,
            startDate = payment.date,
            nextDueDate = payment.date,
            accountId = payment.accountId,
            transferAccountId = payment.transferAccountId,
            categoryId = payment.categoryId,
            personId = payment.personId,
            savingsGoalId = payment.savingsGoalId,
        )
        val planned = RegularSchedule.plan(
            rule = base.copy(
                amountMinor = payment.amountMinor,
                frequency = frequency,
                interval = 1,
                paymentKind = kind,
                mode = if (addByItself) RecurrenceMode.AUTO_POST else RecurrenceMode.REMIND_ONLY,
                reminderDaysBefore = base.reminderDaysBefore ?: (if (addByItself) null else 1),
                isVariableAmount = amountChanges,
                isPaused = false,
                isArchived = false,
                updatedAt = now,
            ),
            paid = payment.date,
            day = day,
            today = today,
            doneUpTo = existing?.lastGeneratedDate,
        )
        validate(planned)
        // Written as planned: save() would restart a new one from its first
        // date and fill in every month since, which the statements already hold.
        val id = if (existing == null) {
            ruleDao.insert(planned)
        } else {
            ruleDao.update(planned)
            existing.id
        }
        transactionDao.linkToRule(payment.id, id, now)
        id
    }

    suspend fun duplicate(id: Long): AppResult<Long> =
        runCatchingApp("Could not duplicate this recurring payment") {
            val original = ruleDao.getById(id) ?: error("That recurring payment no longer exists")
            ruleDao.insert(
                original.copy(
                    id = 0L,
                    uid = com.rhys.financetracker.data.sync.SyncIds.newUid(),
                    name = "${original.name} (copy)",
                    occurrencesGenerated = 0,
                    lastGeneratedDate = null,
                    createdAt = Instant.now().toEpochMilli(),
                    updatedAt = Instant.now().toEpochMilli(),
                ),
            )
        }

    suspend fun setPaused(id: Long, paused: Boolean): AppResult<Unit> =
        runCatchingApp("Could not pause this recurring payment") {
            ruleDao.setPaused(id, paused, Instant.now().toEpochMilli())
            if (!paused) startFromToday(id)
        }

    suspend fun setArchived(id: Long, archived: Boolean): AppResult<Unit> =
        runCatchingApp("Could not archive this recurring payment") {
            ruleDao.setArchived(id, archived, Instant.now().toEpochMilli())
            if (!archived) startFromToday(id)
        }

    /**
     * A payment brought back after a pause carries on from today: the months
     * it was paused never happened, so none of them are filled in.
     */
    private suspend fun startFromToday(id: Long) {
        val rule = ruleDao.getById(id) ?: return
        val today = DateUtils.today()
        if (!rule.nextDueDate.isBefore(today)) return
        val next = RecurrenceCalculator.nextOccurrenceAfter(rule, today.minusDays(1)) ?: return
        ruleDao.update(rule.copy(nextDueDate = next, updatedAt = Instant.now().toEpochMilli()))
    }

    suspend fun delete(rule: RecurringRuleEntity): AppResult<Unit> =
        runCatchingApp("Could not delete this recurring payment") {
            ruleDao.delete(rule)
        }

    /**
     * The total of every active rule of [type], expressed as a monthly figure.
     * This is what the dashboard means by "committed": money already spoken
     * for, whatever frequency it is actually paid at.
     */
    suspend fun monthlyCommitmentMinor(type: TransactionType): Long =
        ruleDao.getActiveByType(type).sumOf {
            RecurrenceCalculator.monthlyEquivalentMinor(it.amountMinor, it.frequency, it.interval)
        }

    /** Bills still to fall due between [from] and the end of the month. */
    suspend fun remainingThisMonthMinor(from: LocalDate = DateUtils.today()): Long {
        val end = DateUtils.endOfMonth(from)
        return ruleDao.getAllActive()
            .filter { it.type == TransactionType.EXPENSE }
            .sumOf { rule ->
                RecurrenceCalculator.upcomingOccurrences(rule, from, end).size * rule.amountMinor
            }
    }

    private fun resolveNextDueDate(rule: RecurringRuleEntity, stored: RecurringRuleEntity?): LocalDate {
        // A brand-new rule starts at its start date; an edited one keeps its
        // place in the schedule unless the schedule itself changed.
        if (rule.id == 0L) return rule.startDate
        val today = DateUtils.today()
        val scheduleChanged = stored != null && (
            stored.frequency != rule.frequency || stored.interval != rule.interval || stored.startDate != rule.startDate
            )
        if (!scheduleChanged && !rule.nextDueDate.isBefore(rule.startDate)) return rule.nextDueDate
        // The new schedule from after what's already been added (or today),
        // so nothing goes in twice and no past months are filled in.
        val after = maxOf(today.minusDays(1), rule.lastGeneratedDate ?: today.minusDays(1))
        return RecurrenceCalculator.nextOccurrenceAfter(rule, after) ?: rule.startDate
    }

    private fun validate(rule: RecurringRuleEntity) {
        Validators.validateName(rule.name, "Name").errorOrNull?.let { error(it) }
        Validators.validateNotes(rule.notes).errorOrNull?.let { error(it) }
        Validators.validateDate(rule.startDate).errorOrNull?.let { error(it) }
        Validators.validateDateOrder(rule.startDate, rule.endDate).errorOrNull?.let { error(it) }
        if (rule.frequency.isCustom) {
            Validators.validateInterval(rule.interval).errorOrNull?.let { error(it) }
        }
        if (rule.amountMinor <= 0L) error("Enter an amount greater than zero")
        if (rule.type == TransactionType.TRANSFER) {
            val destination = rule.transferAccountId
                ?: error("Choose the account the money is going to")
            if (destination == rule.accountId) {
                error("A transfer must be between two different accounts")
            }
        }
        if (rule.frequency == Frequency.ONE_OFF && rule.endDate != null &&
            rule.endDate.isBefore(rule.startDate)
        ) {
            error("The end date must be after the start date")
        }
    }
}
