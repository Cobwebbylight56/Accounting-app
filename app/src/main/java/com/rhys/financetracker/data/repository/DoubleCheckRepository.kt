package com.rhys.financetracker.data.repository

import androidx.room.withTransaction
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.result.runCatchingApp
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.importer.MerchantCategoriser
import com.rhys.financetracker.data.importer.SpreadsheetImporter
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.local.entity.ImportBatchEntryEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.di.IoDispatcher
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.report.BillsTold
import com.rhys.financetracker.domain.report.DoubleCheck
import com.rhys.financetracker.domain.report.StatementGaps
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** A person's double check: what [DoubleCheck] found, less what they've said is right. */
data class PersonDoubleCheck(
    val personName: String,
    val report: DoubleCheck.CheckReport,
    /** Every account's name, theirs or not, by id. */
    val accountNames: Map<Long, String>,
    /** The accounts that were gone over. */
    val checked: List<DoubleCheck.Account>,
    /** What the import said about a statement that didn't add up, by account id. */
    val statementNotes: Map<Long, String>,
)

/** What putting payments away changed, to put it all back. */
data class PutAway(
    /** How many were put away. */
    val count: Int,
    /** When: a row changed since isn't overwritten by an undo. */
    val at: Long,
    val before: List<TransactionEntity>,
    /** Receipt id to the payment it was on. */
    val receipts: Map<Long, Long>,
    /** Payment the breakdown moved to, and the one it came from. */
    val splits: Map<Long, Long>,
    /** The ones put away, among [before]. */
    val extras: Set<Long>,
)

/**
 * Goes over everything uploaded for one person, and acts on what they decide.
 *
 * An extra copy is put away rather than deleted: it stops counting, a
 * statement brought in again still knows it, and it can come back.
 */
@Singleton
class DoubleCheckRepository @Inject constructor(
    private val database: AppDatabase,
    private val settingsRepository: SettingsRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    suspend fun check(personId: Long, today: LocalDate = DateUtils.today()): AppResult<PersonDoubleCheck> = withContext(ioDispatcher) {
        runCatchingApp("Could not finish the double check") {
            val person = database.personDao().getById(personId) ?: error("That person is no longer here")
            val everyAccount = database.accountDao().getAll()
            // And the ones that are nobody's: they're on no person's page.
            val theirs = everyAccount.filter { (it.personId == personId || it.personId == null) && !it.isArchived }.map {
                DoubleCheck.Account(it.id, it.uid, it.name, StatementGaps.monthly(it.type, it.holding), it.openingBalanceDate, it.balanceReadAt)
            }
            val ids = theirs.map { it.id }.toSet()
            val settings = settingsRepository.settings.first()
            val said = settings.statementGapsOk.mapNotNull { key ->
                val account = key.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
                DateUtils.parseYearMonthKey(key.substringAfter(':'))?.let { account to it }
            }.groupBy({ it.first }, { it.second }).mapValues { (_, months) -> months.toSet<YearMonth>() }

            val (counted, putAway) = database.transactionDao().getAll().partition { !it.isArchived }
            val right = settingsRepository.doubleCheckRight.first()
            val rules = database.recurringRuleDao().getAllActive()
            val names = everyAccount.associate { it.id to it.name }
            val byId = everyAccount.associateBy { it.id }
            val report = DoubleCheck.check(
                accounts = theirs,
                rows = counted,
                batches = database.importBatchDao().getAll(),
                batchOf = database.importBatchDao().getAllEntries().associate { it.transactionId to it.batchId },
                rules = rules,
                saidEmpty = said,
                today = today,
                lines = database.importBatchDao().getAllLines(),
                putAway = putAway,
                maybeBills = BillsTold.plan(counted, rules, byId, saidRight(right), today).maybes,
            )
            PersonDoubleCheck(
                personName = person.name,
                report = report.copy(findings = report.findings.filter { it.key !in right }),
                accountNames = names,
                checked = theirs,
                statementNotes = settingsRepository.balanceGaps.first().filterKeys { it in ids },
            )
        }
    }

    /**
     * Puts payments away: extra copies, whose filing, receipts and breakdown
     * go to the one kept where it has none of its own, and payments that
     * never happened.
     */
    suspend fun putAway(doubles: List<DoubleCheck.Doubled> = emptyList(), payments: List<TransactionEntity> = emptyList()): AppResult<PutAway> =
        withContext(ioDispatcher) {
            runCatchingApp("Could not put that away") {
                val now = Instant.now().toEpochMilli()
                val transactions = database.transactionDao()
                database.withTransaction {
                    val before = mutableListOf<TransactionEntity>()
                    val receipts = mutableMapOf<Long, Long>()
                    val splits = mutableMapOf<Long, Long>()
                    val extras = mutableSetOf<Long>()
                    for (pair in doubles) {
                        // As they are now: the page may have been open a while.
                        val keep = transactions.getById(pair.keep.id)?.takeIf { !it.isArchived } ?: continue
                        val extra = transactions.getById(pair.extra.id)?.takeIf { !it.isArchived } ?: continue
                        before += extra
                        before += keep
                        extras += extra.id
                        transactions.update(merged(keep, extra).copy(updatedAt = now))
                        val theirs = database.receiptDao().getFor(extra.id)
                        theirs.forEach { receipts[it.id] = extra.id }
                        if (theirs.isNotEmpty()) database.receiptDao().moveTo(theirs.map { it.id }, keep.id)
                        if (database.splitDao().getFor(keep.id).isEmpty() && database.splitDao().getFor(extra.id).isNotEmpty()) {
                            database.splitDao().moveAll(from = extra.id, to = keep.id)
                            splits[keep.id] = extra.id
                        }
                        transactions.update(extra.copy(isArchived = true, notes = noted(extra.notes, SAME_AS), updatedAt = now))
                    }
                    for (payment in payments) {
                        val row = transactions.getById(payment.id)?.takeIf { !it.isArchived } ?: continue
                        before += row
                        extras += row.id
                        transactions.update(row.copy(isArchived = true, notes = noted(row.notes, NOT_ON_IT), updatedAt = now))
                    }
                    PutAway(extras.size, now, before, receipts, splits, extras)
                }
            }
        }

    /** Puts everything back as it was, apart from what's been changed since. */
    suspend fun putBack(away: PutAway): AppResult<Unit> = withContext(ioDispatcher) {
        runCatchingApp("Could not put that back") {
            database.withTransaction {
                away.splits.forEach { (keep, extra) -> database.splitDao().moveAll(from = keep, to = extra) }
                away.receipts.entries.groupBy({ it.value }, { it.key }).forEach { (payment, ids) -> database.receiptDao().moveTo(ids, payment) }
                away.before.forEach { row ->
                    val now = database.transactionDao().getById(row.id) ?: return@forEach
                    if (now.updatedAt == away.at) {
                        // Put back by a person: the background check leaves it be from now on.
                        val back = if (row.id in away.extras && BillsTold.isGuess(row)) BillsTold.saidRight(row, Instant.now().toEpochMilli()) else row
                        database.transactionDao().update(back)
                    } else if (row.id in away.extras) {
                        database.transactionDao().setArchived(row.id, false, Instant.now().toEpochMilli())
                    }
                }
            }
        }
    }

    /**
     * Puts a statement's line into the app: the payment that was put away, or
     * a new one, filed as an import would file it and tied to its statement.
     */
    suspend fun add(missing: DoubleCheck.LineMissing): AppResult<Unit> = withContext(ioDispatcher) {
        runCatchingApp("Could not add that") {
            val now = Instant.now().toEpochMilli()
            val transactions = database.transactionDao()
            val away = missing.putAway?.let { transactions.getById(it.id) }?.takeIf { it.isArchived }
            if (away != null) {
                transactions.setArchived(away.id, false, now)
                return@runCatchingApp
            }
            val line = missing.line
            val type = if (line.isIn) TransactionType.INCOME else TransactionType.EXPENSE
            val learned = MerchantCategoriser.learnedFrom(
                transactions.getUserFiledDescriptions(SpreadsheetImporter.LEARNED_PAYEE_LIMIT).map { it.description to it.categoryName },
            )
            val category = MerchantCategoriser.categoryFor(line.description, type, learned)?.let { name ->
                (listOf(CategoryKind.SAVING, CategoryKind.CASH, CategoryKind.TRANSFER) + if (line.isIn) CategoryKind.INCOME else CategoryKind.EXPENSE)
                    .firstNotNullOfOrNull { database.categoryDao().getByNameAndKind(name, it) }
            }
            database.withTransaction {
                val id = transactions.insert(
                    TransactionEntity(
                        amountMinor = line.amountMinor, type = type, date = line.date, description = line.description,
                        accountId = missing.accountId, categoryId = category?.id, source = RecordSource.STATEMENT,
                        importHash = TransactionFingerprint.of(missing.accountId, line.date, line.amountMinor, type, line.description),
                    ),
                )
                database.importBatchDao().insertEntries(listOf(ImportBatchEntryEntity(batchId = line.batchId, transactionId = id)))
            }
        }
    }

    /** "It's right": not pointed out again. */
    suspend fun itsRight(finding: DoubleCheck.Finding) {
        if (finding is DoubleCheck.MissingMonths) {
            settingsRepository.markStatementGapsOk(finding.months.map { StatementGaps.key(finding.accountId, it) })
        } else {
            settingsRepository.markDoubleCheckRight(finding.key)
            // Said on the payment too, where the other phone sees it.
            val said = when (finding) {
                is DoubleCheck.NotOnStatement -> listOf(finding.payment)
                is DoubleCheck.Doubled -> listOf(finding.keep, finding.extra)
                else -> emptyList()
            }
            said.filter(BillsTold::isGuess).forEach { row ->
                database.transactionDao().getById(row.id)?.let { database.transactionDao().update(BillsTold.saidRight(it, Instant.now().toEpochMilli())) }
            }
        }
    }

    /** Takes back [itsRight]. */
    suspend fun notRightAfterAll(finding: DoubleCheck.Finding) {
        if (finding is DoubleCheck.MissingMonths) {
            settingsRepository.unmarkStatementGapsOk(finding.months.map { StatementGaps.key(finding.accountId, it) })
        } else {
            settingsRepository.unmarkDoubleCheckRight(finding.key)
        }
    }

    suspend fun statementNoteRight(accountId: Long) = settingsRepository.setBalanceGap(accountId, null)

    companion object {
        /** The payments somebody has said are right, by uid, from the keys those are remembered under. */
        internal fun saidRight(keys: Set<String>): Set<String> = keys.filter { it.startsWith("row:") }.map { it.removePrefix("row:") }.toSet()

        /** The payment kept, with whatever the extra copy knew that it didn't. */
        internal fun merged(keep: TransactionEntity, extra: TransactionEntity): TransactionEntity {
            // Filed by hand beats filed by the app. A move keeps its own
            // category: the other telling of it was filed as spending or income.
            val takeCategory = keep.type == extra.type && extra.categoryId != null &&
                (keep.categoryId == null || (extra.categoryByUser && !keep.categoryByUser))
            // A move kept in place of the statement's line has now been seen on it.
            val seen = DoubleCheck.fromStatement(extra) && !DoubleCheck.fromStatement(keep) && keep.accountId == extra.accountId
            return keep.copy(
                categoryId = if (takeCategory) extra.categoryId else keep.categoryId,
                categoryByUser = if (takeCategory) extra.categoryByUser else keep.categoryByUser,
                recurringRuleId = keep.recurringRuleId ?: extra.recurringRuleId,
                savingsGoalId = keep.savingsGoalId ?: extra.savingsGoalId,
                notes = keep.notes ?: extra.notes,
                tags = keep.tags ?: extra.tags,
                isOneOff = keep.isOneOff || extra.isOneOff,
                date = if (seen) extra.date else keep.date,
                source = if (seen) RecordSource.STATEMENT else keep.source,
                isConfirmed = keep.isConfirmed || seen,
                isCleared = keep.isCleared || seen,
            )
        }

        private fun noted(notes: String?, note: String) = listOfNotNull(notes?.takeIf { it.isNotBlank() }, note).joinToString(" ")

        private const val SAME_AS = "Double check: a second copy of a payment, put away."
        private const val NOT_ON_IT = "Double check: not on the statement, put away."
    }
}
