package com.rhys.financetracker.data.repository

import androidx.room.withTransaction
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.result.runCatchingApp
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.local.dao.AccountDao
import com.rhys.financetracker.data.local.dao.ImportBatchDao
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.ImportBatchEntryEntity
import com.rhys.financetracker.data.local.projection.ImportBatchWithRemaining
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/** What an undo took back out. */
data class UndoneImport(val removed: Int, val balanceRestored: Boolean)

/**
 * The statements imported into each account, and the way to take one back out.
 *
 * Before this, a statement filed against the wrong account, or read the wrong
 * way round, could only be cleared a row at a time.
 */
@Singleton
class ImportHistoryRepository @Inject constructor(
    private val database: AppDatabase,
    private val batchDao: ImportBatchDao,
    private val transactionDao: TransactionDao,
    private val accountDao: AccountDao,
    private val store: com.rhys.financetracker.data.statements.StatementStore,
) {

    /** One line of a statement as read; see StatementLineEntity. */
    data class Line(val date: LocalDate, val amountMinor: Long, val isIn: Boolean, val description: String, val balanceMinor: Long?)

    /** The lines kept of one statement. */
    suspend fun linesOf(batchId: Long): List<com.rhys.financetracker.data.local.entity.StatementLineEntity> = batchDao.linesOf(batchId)

    suspend fun get(batchId: Long): ImportBatchEntity? = batchDao.getById(batchId)

    /** The statement's own file, when it was kept. */
    fun fileOf(batch: ImportBatchEntity): java.io.File? = batch.storedFile?.let(store::file)

    /** Clears out files whose statement has gone. */
    suspend fun clearUpFiles() = store.clearUp(batchDao.storedFiles())

    fun observeForAccount(accountId: Long): Flow<List<ImportBatchWithRemaining>> =
        batchDao.observeForAccount(accountId)

    /**
     * Records an import of [fileName] into [accountId], the payments it added,
     * every line it had, and its file kept as [storedFile].
     *
     * One imported before the app kept these, and now again, adds nothing
     * new: its lines and file go with the import already listed. So does the
     * same file a second time.
     */
    suspend fun record(
        accountId: Long,
        fileName: String,
        addedIds: List<Long>,
        rowsUpdated: Int,
        firstDate: LocalDate?,
        lastDate: LocalDate?,
        balanceBefore: Pair<Long, LocalDate>?,
        balanceAfter: Pair<Long, LocalDate>?,
        lines: List<Line> = emptyList(),
        storedFile: String? = null,
    ): Long = database.withTransaction {
        if (addedIds.isEmpty() && firstDate != null && lastDate != null) {
            val before = batchDao.forStretch(accountId, firstDate, lastDate)
            val same = before.firstOrNull { batchDao.countLines(it.id) == 0 } ?: before.firstOrNull()
            if (same != null) {
                if (lines.isNotEmpty()) {
                    batchDao.deleteLines(same.id)
                    keepLines(same.id, lines)
                }
                if (storedFile != null) {
                    same.storedFile?.let(store::delete)
                    batchDao.setStoredFile(same.id, storedFile)
                }
                return@withTransaction same.id
            }
        }
        val id = batchDao.insert(
            ImportBatchEntity(
                accountId = accountId,
                fileName = fileName,
                importedAt = Instant.now().toEpochMilli(),
                firstDate = firstDate,
                lastDate = lastDate,
                rowsAdded = addedIds.size,
                rowsUpdated = rowsUpdated,
                balanceBeforeMinor = balanceBefore?.first,
                balanceDateBefore = balanceBefore?.second,
                balanceAfterMinor = balanceAfter?.first,
                balanceDateAfter = balanceAfter?.second,
                storedFile = storedFile,
            ),
        )
        keepLines(id, lines)
        addedIds.chunked(BATCH).forEach { chunk ->
            batchDao.insertEntries(chunk.map { ImportBatchEntryEntity(batchId = id, transactionId = it) })
        }
        id
    }

    private suspend fun keepLines(batchId: Long, lines: List<Line>) {
        lines.mapIndexed { i, line ->
            com.rhys.financetracker.data.local.entity.StatementLineEntity(
                batchId = batchId, position = i, date = line.date, amountMinor = line.amountMinor, isIn = line.isIn,
                description = line.description, balanceMinor = line.balanceMinor,
            )
        }.chunked(BATCH).forEach { batchDao.insertLines(it) }
    }

    /**
     * Takes an import back out: every payment it added goes, and the account's
     * balance goes back to what it was — unless something since (a later
     * statement, an edit) has set it again, in which case that is left alone.
     *
     * Entries the statement corrected keep the statement's version; there is
     * nothing earlier to go back to that is any truer.
     */
    suspend fun undo(batchId: Long): AppResult<UndoneImport> =
        runCatchingApp("Could not undo that import") {
            database.withTransaction {
                val batch = batchDao.getById(batchId) ?: error("That import has already been undone")
                val ids = batchDao.transactionIds(batchId)
                ids.chunked(BATCH).forEach { transactionDao.deleteByIds(it) }

                var restored = false
                val account = accountDao.getById(batch.accountId)
                if (account != null && batch.balanceBeforeMinor != null && batch.balanceDateBefore != null &&
                    account.openingBalanceMinor == batch.balanceAfterMinor &&
                    account.openingBalanceDate == batch.balanceDateAfter
                ) {
                    accountDao.setBalanceAsOf(
                        account.id,
                        batch.balanceBeforeMinor,
                        batch.balanceDateBefore,
                        Instant.now().toEpochMilli(),
                    )
                    restored = true
                }
                batchDao.delete(batchId)
                batch.storedFile?.let(store::delete)
                UndoneImport(removed = ids.size, balanceRestored = restored)
            }
        }

    private companion object {
        /** SQLite caps how many values one IN clause may bind. */
        const val BATCH = 400
    }
}
