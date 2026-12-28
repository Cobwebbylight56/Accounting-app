package com.rhys.financetracker.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.ImportBatchEntryEntity
import com.rhys.financetracker.data.local.entity.StatementLineEntity
import com.rhys.financetracker.data.local.projection.ImportBatchWithRemaining
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** The statements imported into each account, and the payments each added. */
@Dao
interface ImportBatchDao {

    /** Every import, so a restore can keep the ones whose account came back. */
    @Query("SELECT * FROM import_batches")
    suspend fun getAll(): List<ImportBatchEntity>

    @Query("SELECT * FROM import_batch_entries")
    suspend fun getAllEntries(): List<ImportBatchEntryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(batches: List<ImportBatchEntity>)

    @Query("SELECT * FROM import_batch_entries WHERE transaction_id = :transactionId")
    suspend fun entriesFor(transactionId: Long): List<ImportBatchEntryEntity>

    /** An account's imports, newest first, with how many of their payments are still there. */
    @Query(
        """
        SELECT b.*, (SELECT COUNT(*) FROM import_batch_entries e WHERE e.batch_id = b.id) AS remaining_rows,
            (SELECT COUNT(*) FROM statement_lines l WHERE l.batch_id = b.id) AS line_count
        FROM import_batches b
        WHERE b.account_id = :accountId
        ORDER BY b.imported_at DESC
        """,
    )
    fun observeForAccount(accountId: Long): Flow<List<ImportBatchWithRemaining>>

    @Query("SELECT * FROM import_batches WHERE id = :id")
    suspend fun getById(id: Long): ImportBatchEntity?

    @Query("SELECT transaction_id FROM import_batch_entries WHERE batch_id = :batchId")
    suspend fun transactionIds(batchId: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(batch: ImportBatchEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntries(entries: List<ImportBatchEntryEntity>)

    @Query("DELETE FROM import_batches WHERE id = :id")
    suspend fun delete(id: Long)

    // ------------------------------------------------- what each one said

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLines(lines: List<StatementLineEntity>)

    /** Every line of every statement kept, for Double check. */
    @Query("SELECT * FROM statement_lines ORDER BY batch_id, position")
    suspend fun getAllLines(): List<StatementLineEntity>

    @Query("SELECT * FROM statement_lines WHERE batch_id = :batchId ORDER BY position")
    suspend fun linesOf(batchId: Long): List<StatementLineEntity>

    @Query("SELECT COUNT(*) FROM statement_lines WHERE batch_id = :batchId")
    suspend fun countLines(batchId: Long): Int

    @Query("DELETE FROM statement_lines WHERE batch_id = :batchId")
    suspend fun deleteLines(batchId: Long)

    @Query("UPDATE import_batches SET stored_file = :storedFile WHERE id = :id")
    suspend fun setStoredFile(id: Long, storedFile: String?)

    /** The files still belonging to a statement, so the rest can be cleared up. */
    @Query("SELECT stored_file FROM import_batches WHERE stored_file IS NOT NULL")
    suspend fun storedFiles(): List<String>

    /** The same stretch of the same account, imported before. */
    @Query(
        """
        SELECT * FROM import_batches
        WHERE account_id = :accountId AND first_date = :firstDate AND last_date = :lastDate
        ORDER BY imported_at DESC
        """,
    )
    suspend fun forStretch(accountId: Long, firstDate: LocalDate, lastDate: LocalDate): List<ImportBatchEntity>
}
