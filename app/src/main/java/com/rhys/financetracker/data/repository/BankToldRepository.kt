package com.rhys.financetracker.data.repository

import androidx.room.withTransaction
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.importer.MerchantCategoriser
import com.rhys.financetracker.data.importer.StatementPriority
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.data.live.BankAlertParser
import com.rhys.financetracker.data.live.BankApps
import com.rhys.financetracker.data.live.optionsOf
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.di.IoDispatcher
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.recurrence.RegularSchedule
import com.rhys.financetracker.domain.report.BillsTold
import com.rhys.financetracker.domain.report.StatementMatch
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * What the bank has said, put in place of what the app only guessed: a bill
 * added on its usual day, and an alert standing in until the statement came.
 */
@Singleton
class BankToldRepository @Inject constructor(
    private val database: AppDatabase,
    private val settingsRepository: SettingsRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    /**
     * Taps an earlier version named after the card they were made with:
     * "Nationwide FlexDirect" is no shop. Called a card payment, the
     * statement's line for it can give it its real name.
     */
    suspend fun nameTaps() = withContext(ioDispatcher) {
        database.withTransaction {
            val options = optionsOf(database.accountDao().getAllActive())
            val now = Instant.now().toEpochMilli()
            database.transactionDao().getAll().filter { row ->
                !row.isArchived && row.source == RecordSource.LIVE && row.type == TransactionType.EXPENSE && !row.categoryByUser && row.categoryId == null &&
                    row.importHash.orEmpty().split(':').getOrNull(1) in BankApps.CARD_TAP_APPS &&
                    MerchantCategoriser.ruleCategory(row.description).let { it == null || it == "Credit & loans" } &&
                    BankApps.opensWithABank(row.description) && BankApps.pickByCard(row.description, options) != null
            }.forEach { database.transactionDao().update(it.copy(description = BankAlertParser.CARD_PAYMENT_NAME, updatedAt = now)) }
        }
    }

    /**
     * Payments from alerts, and bills the app added, that are on a statement
     * that's kept: they take the statement's date and wording, as they would
     * have when it was imported.
     */
    suspend fun lines() = withContext(ioDispatcher) {
        database.withTransaction {
            val kept = database.importBatchDao().getAllLines().groupBy { it.batchId }
            if (kept.isEmpty()) return@withTransaction
            val rows = database.transactionDao().getAll().filter { !it.isArchived }
            val now = Instant.now().toEpochMilli()
            for ((accountId, batches) in database.importBatchDao().getAll().filter { it.id in kept }.groupBy { it.accountId }) {
                val theirs = rows.filter { it.accountId == accountId || it.transferAccountId == accountId }
                val matched = StatementMatch.match(accountId, StatementMatch.once(batches.map { kept.getValue(it.id) }), theirs).payments
                for ((line, row) in matched) {
                    if (row.accountId != accountId || !(row.source == RecordSource.LIVE || BillsTold.isGuess(row))) continue
                    if (!StatementPriority.payeesAgree(line.description, row.description) && !BankAlertParser.isNameless(row.description)) continue
                    val type = if (line.isIn) TransactionType.INCOME else TransactionType.EXPENSE
                    database.transactionDao().update(
                        row.copy(
                            date = line.date,
                            description = line.description,
                            source = RecordSource.STATEMENT,
                            importHash = TransactionFingerprint.of(accountId, line.date, line.amountMinor, type, line.description),
                            // Sorted again by what the statement calls it.
                            categoryId = row.categoryId.takeUnless { BankAlertParser.isNameless(row.description) && !row.categoryByUser },
                            isConfirmed = true,
                            isCleared = true,
                            updatedAt = now,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Bills the app added that the bank has since told of give way to the
     * bank's own, and one taken on another day two months running moves to it.
     */
    suspend fun bills(today: LocalDate = DateUtils.today()) = withContext(ioDispatcher) {
        val right = DoubleCheckRepository.saidRight(settingsRepository.doubleCheckRight.first())
        val given = database.withTransaction {
            val transactions = database.transactionDao()
            val rows = transactions.getAll().filter { !it.isArchived }
            val rules = database.recurringRuleDao().getAllActive()
            val accounts = database.accountDao().getAll().associateBy { it.id }
            val joins = BillsTold.plan(rows, rules, accounts, right, today).joins.filter { isBare(it.guess) }
            val now = Instant.now().toEpochMilli()

            val told = joins.associate { it.bank.id to joined(it, now) }
            told.values.forEach { transactions.update(it) }
            val after = rows.map { told[it.id] ?: it }

            val left = mutableListOf<Pair<TransactionEntity, LocalDate>>()
            val gave = joins.map { it.guess.id }.toSet()
            for (rule in rules) {
                val theirs = after.filter { it.recurringRuleId == rule.id && it.accountId == rule.accountId && BillsTold.isTold(it) }
                val day = BillsTold.realDay(rule, theirs) ?: continue
                val last = theirs.maxOf { it.date }
                val planned = RegularSchedule.plan(rule, paid = last, day = day, today = today, doneUpTo = last)
                val early = BillsTold.leftBehind(rule, after, after = last, next = planned.nextDueDate)
                    .filter { it.id !in gave && it.uid !in right && isBare(it) }
                database.recurringRuleDao().update(
                    planned.copy(
                        occurrencesGenerated = (rule.occurrencesGenerated - early.size).coerceAtLeast(0),
                        lastGeneratedDate = last,
                        updatedAt = now,
                    ),
                )
                left += early.map { it to planned.nextDueDate }
            }

            val gone = joins.map { it.guess to "${BillsTold.GAVE_WAY} \"${it.bank.description}\", ${DateUtils.format(it.bank.date)}." } +
                left.map { (row, next) -> row to "Put away: this goes out on another day now, next on ${DateUtils.format(next)}." }
            gone.forEach { (row, why) ->
                transactions.update(row.copy(isArchived = true, notes = listOfNotNull(row.notes, why).joinToString(" "), updatedAt = now))
            }
            joins.map { join ->
                join.guess.id to "${join.guess.description} ${Money.format(join.guess.amountMinor)} on ${DateUtils.formatShort(join.guess.date)} was " +
                    "${join.bank.description} ${Money.format(join.bank.amountMinor)} on ${DateUtils.formatShort(join.bank.date)}"
            } + left.map { (row, next) ->
                row.id to "${row.description} ${Money.format(row.amountMinor)} on ${DateUtils.formatShort(row.date)} moved to its real day, next on ${DateUtils.formatShort(next)}"
            }
        }
        settingsRepository.noteKeptRight(given)
    }

    /** The bank's payment, as the bill it is: tied to it, and into the same loan, card or saver. */
    private fun joined(join: BillsTold.Join, now: Long): TransactionEntity {
        val (guess, bank) = join
        val target = guess.transferAccountId
        val moved = if (bank.type == TransactionType.EXPENSE && target != null && !bank.categoryByUser) {
            TidyUpRepository.asTransfer(bank, target, now)
        } else {
            bank
        }
        return moved.copy(
            recurringRuleId = join.rule.id,
            categoryId = moved.categoryId ?: guess.categoryId.takeIf { moved.type == guess.type },
            personId = moved.personId ?: guess.personId,
            savingsGoalId = moved.savingsGoalId ?: guess.savingsGoalId,
            isConfirmed = true,
            updatedAt = now,
        )
    }

    /** Nothing somebody has added to it: a receipt, or a breakdown. */
    suspend fun isBare(row: TransactionEntity): Boolean =
        database.receiptDao().getFor(row.id).isEmpty() && database.splitDao().getFor(row.id).isEmpty()
}
