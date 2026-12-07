package com.rhys.financetracker.data.repository

import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.result.runCatchingApp
import com.rhys.financetracker.core.validation.Validators
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.local.dao.TransactionFilter
import com.rhys.financetracker.data.local.dao.TransactionQuery
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.projection.AccountActivity
import com.rhys.financetracker.data.local.projection.CategoryTotal
import com.rhys.financetracker.data.local.projection.IncomeExpenseTotals
import com.rhys.financetracker.data.local.projection.MonthTotals
import com.rhys.financetracker.data.local.projection.PersonPotFlow
import com.rhys.financetracker.data.local.projection.PersonTotals
import com.rhys.financetracker.data.local.projection.PotFlow
import com.rhys.financetracker.data.local.projection.TransactionWithDetails
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.domain.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
/** A payment just deleted, with everything that went with it, so Undo brings it all back. */
data class DeletedPayment(
    val transaction: TransactionEntity,
    val parts: List<com.rhys.financetracker.data.local.entity.TransactionSplitEntity>,
    val receipts: List<com.rhys.financetracker.data.local.entity.ReceiptEntity>,
    val importEntries: List<com.rhys.financetracker.data.local.entity.ImportBatchEntryEntity>,
)

class TransactionRepository @Inject constructor(
    private val transactionDao: TransactionDao,
    private val splitDao: com.rhys.financetracker.data.local.dao.SplitDao,
    private val receiptDao: com.rhys.financetracker.data.local.dao.ReceiptDao,
    private val importBatchDao: com.rhys.financetracker.data.local.dao.ImportBatchDao,
) {

    fun observeRecent(limit: Int = 10): Flow<List<TransactionWithDetails>> =
        transactionDao.observeRecent(limit)

    fun observeBetween(start: LocalDate, end: LocalDate): Flow<List<TransactionWithDetails>> =
        transactionDao.observeBetween(start, end)

    fun observeForAccount(accountId: Long): Flow<List<TransactionWithDetails>> =
        transactionDao.observeForAccount(accountId)

    fun observe(id: Long): Flow<TransactionWithDetails?> = transactionDao.observeDetailsById(id)

    fun observeUnconfirmed(): Flow<List<TransactionWithDetails>> = transactionDao.observeUnconfirmed()

    /** Drives the search screen; see [TransactionQuery] for how the SQL is built. */
    fun search(filter: TransactionFilter): Flow<List<TransactionWithDetails>> =
        transactionDao.searchRaw(TransactionQuery.build(filter))

    /**
     * How much of each broken-down payment in [transactionIds] is in
     * [categoryIds]: a £100 shop with £80 of food counts £80 under Food.
     */
    suspend fun splitSharesIn(transactionIds: List<Long>, categoryIds: Set<Long>): Map<Long, Long> =
        if (transactionIds.isEmpty() || categoryIds.isEmpty()) {
            emptyMap()
        } else {
            transactionIds.chunked(500).flatMap { splitDao.sharesIn(it, categoryIds) }
                .associate { it.transactionId to it.totalMinor }
        }

    suspend fun searchOnce(filter: TransactionFilter): List<TransactionWithDetails> =
        transactionDao.searchRawOnce(TransactionQuery.build(filter))

    fun observeIncomeExpense(
        start: LocalDate,
        end: LocalDate,
        accountId: Long? = null,
        /** Whose money; null for everybody. */
        personIds: Set<Long>? = null,
    ): Flow<IncomeExpenseTotals> =
        transactionDao.observeIncomeExpense(start, end, accountId, personIds == null, personIds.orEmpty().toList())
            .map { it ?: IncomeExpenseTotals.EMPTY }

    /** Spending by day, counted as Spent counts it. */
    fun observeDailySpending(start: LocalDate, end: LocalDate, personIds: Set<Long>? = null) =
        transactionDao.observeDailySpending(start, end, personIds == null, personIds.orEmpty().toList())

    fun observeCategoryTotals(
        type: TransactionType,
        start: LocalDate,
        end: LocalDate,
        accountId: Long? = null,
        /** Whose money; null for everybody. */
        personIds: Set<Long>? = null,
    ): Flow<List<CategoryTotal>> =
        transactionDao.observeCategoryTotals(type.name, start, end, accountId, personIds == null, personIds.orEmpty().toList())

    /**
     * Money moved into and out of savings or cash over a period, read from the
     * categories on the payments rather than from any account balance.
     */
    fun observePotFlow(
        kind: CategoryKind,
        start: LocalDate,
        end: LocalDate,
        accountId: Long? = null,
        /** Whose money; null for everybody. */
        personIds: Set<Long>? = null,
    ): Flow<PotFlow> =
        transactionDao.observePotFlow(kind.name, start, end, accountId, personIds == null, personIds.orEmpty().toList())
            .map { it ?: PotFlow.EMPTY }

    /** Money in and out of every account over a period, one row per account. */
    fun observeAccountActivity(start: LocalDate, end: LocalDate): Flow<List<AccountActivity>> =
        transactionDao.observeAccountActivity(start, end)

    fun observeMonthlyTotals(
        start: LocalDate,
        end: LocalDate,
        accountId: Long? = null,
        /** Whose money; null for everybody. */
        personIds: Set<Long>? = null,
    ): Flow<List<MonthTotals>> =
        transactionDao.observeMonthlyTotals(start, end, accountId, personIds == null, personIds.orEmpty().toList())

    /** One-offs in a period, biggest first; see [TransactionEntity.isOneOff]. */
    suspend fun oneOffs(
        start: LocalDate,
        end: LocalDate,
        accountId: Long? = null,
        personIds: Set<Long>? = null,
    ): List<TransactionWithDetails> =
        transactionDao.getOneOffs(start, end, accountId, personIds == null, personIds.orEmpty().toList())

    /** Leaves a payment out of left over and the totals, or counts it again. */
    suspend fun setOneOff(id: Long, oneOff: Boolean) =
        transactionDao.setOneOff(id, oneOff, java.time.Instant.now().toEpochMilli())

    /** Money paid off loans and mortgages; see [TransactionDao.observeLoanPayments]. */
    fun observeLoanPayments(
        start: LocalDate,
        end: LocalDate,
        accountId: Long? = null,
        personIds: Set<Long>? = null,
    ): Flow<Long> = transactionDao.observeLoanPayments(
        start, end, accountId, personIds == null, personIds.orEmpty().toList(),
    )

    fun observePotFlowByPerson(
        kind: CategoryKind,
        start: LocalDate,
        end: LocalDate,
    ): Flow<List<PersonPotFlow>> = transactionDao.observePotFlowByPerson(kind.name, start, end)

    fun observePersonTotals(start: LocalDate, end: LocalDate): Flow<List<PersonTotals>> =
        transactionDao.observePersonTotals(start, end)

    suspend fun get(id: Long): TransactionEntity? = transactionDao.getById(id)

    /**
     * Turns payments the wrong way round: money recorded as going out that
     * really came in ("Bank credit H Payne" read as a payment), or the other
     * way. Each becomes [toType] under [categoryId], marked as the user's
     * choice, and its fingerprint is worked out again — direction is part of
     * it, so the bank's own row is still recognised on a re-import rather than
     * added beside it. Moves between accounts are left alone. Returns how many
     * were turned.
     */
    suspend fun turnRound(
        ids: List<Long>,
        toType: TransactionType,
        categoryId: Long?,
        /** False when the app turns them by itself, so its own choice can still be improved on. */
        byUser: Boolean = true,
    ): Int {
        val now = Instant.now().toEpochMilli()
        var turned = 0
        ids.forEach { id ->
            val entry = transactionDao.getById(id) ?: return@forEach
            if (entry.type == TransactionType.TRANSFER || entry.type == toType) return@forEach
            transactionDao.update(
                entry.copy(
                    type = toType,
                    categoryId = categoryId,
                    categoryByUser = byUser && categoryId != null,
                    importHash = entry.importHash?.let {
                        com.rhys.financetracker.data.importer.TransactionFingerprint.of(
                            accountId = entry.accountId,
                            date = entry.date,
                            amountMinor = entry.amountMinor,
                            type = toType,
                            description = entry.description,
                        )
                    },
                    updatedAt = now,
                ),
            )
            turned++
        }
        return turned
    }

    suspend fun save(transaction: TransactionEntity): AppResult<Long> =
        runCatchingApp("Could not save this transaction") {
            validate(transaction)
            if (transaction.id == 0L) {
                transactionDao.insert(transaction)
            } else {
                transactionDao.update(transaction.copy(updatedAt = Instant.now().toEpochMilli()))
                transaction.id
            }
        }

    /** Bulk insert used by the importer and the restore, inside one transaction. */
    suspend fun saveAll(transactions: List<TransactionEntity>): AppResult<Int> =
        runCatchingApp("Could not save the transactions") {
            transactionDao.insertAll(transactions).size
        }

    /** Copies an entry onto today's date, for a payment that repeats irregularly. */
    suspend fun duplicate(id: Long, onDate: LocalDate = LocalDate.now()): AppResult<Long> =
        runCatchingApp("Could not duplicate this transaction") {
            val original = transactionDao.getById(id) ?: error("That transaction no longer exists")
            transactionDao.insert(
                original.copy(
                    id = 0L,
                    uid = com.rhys.financetracker.data.sync.SyncIds.newUid(),
                    date = onDate,
                    // A copy is never treated as an instance of the original rule.
                    recurringRuleId = null,
                    // Nor as the statement line it was copied from: with the
                    // old fingerprint the next statement's line for it would
                    // be added beside it, counting it twice.
                    importHash = null,
                    source = com.rhys.financetracker.domain.model.RecordSource.MANUAL,
                    isArchived = false,
                    createdAt = Instant.now().toEpochMilli(),
                    updatedAt = Instant.now().toEpochMilli(),
                ),
            )
        }

    suspend fun setArchived(id: Long, archived: Boolean): AppResult<Unit> =
        runCatchingApp("Could not archive this transaction") {
            transactionDao.setArchived(id, archived, Instant.now().toEpochMilli())
        }

    suspend fun confirm(id: Long): AppResult<Unit> =
        runCatchingApp("Could not confirm this transaction") {
            transactionDao.confirm(id, Instant.now().toEpochMilli())
        }

    /**
     * Deletes every entry [filter] matches, and says how many that was.
     *
     * The way back from an import that went wrong. Correcting the reading is
     * not enough on its own: direction is part of the fingerprint that spots a
     * re-import, so a statement read the wrong way round and then read again
     * correctly does not replace the first attempt — it sits beside it. The
     * bad rows have to be removable, and one at a time is not removal when
     * there are a couple of hundred of them.
     *
     * Deliberately driven by the same filter the list on screen is showing, so
     * what goes is exactly what was being looked at.
     */
    suspend fun deleteMatching(filter: TransactionFilter): AppResult<Int> =
        runCatchingApp("Could not delete those entries") {
            val ids = transactionDao.searchRawOnce(TransactionQuery.build(filter)).map { it.transaction.id }
            ids.chunked(DELETE_BATCH).forEach { transactionDao.deleteByIds(it) }
            ids.size
        }

    /** Puts back an entry that was just deleted, exactly as it was, id and all. */
    suspend fun restore(transaction: TransactionEntity): AppResult<Long> =
        runCatchingApp("Could not put that entry back") {
            transactionDao.insert(transaction)
        }

    /**
     * Deletes a payment, keeping what goes with it — its breakdown, receipt
     * and import record — so [restore] can bring every part back.
     */
    suspend fun deleteForUndo(transaction: TransactionEntity): AppResult<DeletedPayment> =
        runCatchingApp("Could not delete this transaction") {
            val kept = DeletedPayment(
                transaction = transaction,
                parts = splitDao.getFor(transaction.id),
                receipts = receiptDao.getFor(transaction.id),
                importEntries = importBatchDao.entriesFor(transaction.id),
            )
            transactionDao.delete(transaction)
            kept
        }

    /** Undo for [deleteForUndo]: the payment, its breakdown, receipt and import record. */
    suspend fun restore(deleted: DeletedPayment): AppResult<Long> =
        runCatchingApp("Could not put that entry back") {
            val id = transactionDao.insert(deleted.transaction)
            if (deleted.parts.isNotEmpty()) splitDao.insertAll(deleted.parts)
            if (deleted.receipts.isNotEmpty()) receiptDao.insertAll(deleted.receipts)
            val entries = deleted.importEntries.filter { importBatchDao.getById(it.batchId) != null }
            if (entries.isNotEmpty()) importBatchDao.insertEntries(entries)
            id
        }

    suspend fun delete(transaction: TransactionEntity): AppResult<Unit> =
        runCatchingApp("Could not delete this transaction") {
            transactionDao.delete(transaction)
        }

    suspend fun count(): Int = transactionDao.count()

    suspend fun earliestDate(): LocalDate? = transactionDao.earliestDate()

    /**
     * Rules that keep the ledger honest.  They run on every write, so a bad row
     * cannot enter the database from a form, an import or a restore.
     */
    private fun validate(transaction: TransactionEntity) {
        Validators.validateDescription(transaction.description).errorOrNull
            ?.let { error(it) }
        Validators.validateNotes(transaction.notes).errorOrNull?.let { error(it) }
        Validators.validateDate(transaction.date).errorOrNull?.let { error(it) }
        if (transaction.amountMinor < 0L) {
            error("Amounts are stored as positive numbers; choose Income or Expense instead")
        }
        if (transaction.amountMinor == 0L) error("Enter an amount")
        if (transaction.type == TransactionType.TRANSFER) {
            val destination = transaction.transferAccountId
                ?: error("Choose the account the money is going to")
            if (destination == transaction.accountId) {
                error("A transfer must be between two different accounts")
            }
        }
    }

    private companion object {
        /** SQLite caps how many values an IN clause may bind. */
        const val DELETE_BATCH = 400
    }
}
