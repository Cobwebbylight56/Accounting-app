package com.rhys.financetracker.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/**
 * One line of a statement, just as the bank printed it.
 *
 * Kept apart from the payments: a payment can be renamed, moved, merged or
 * deleted, and this still says what the statement said. It is what Double
 * check goes by. Never changed, and gone only with its statement.
 */
@Entity(
    tableName = "statement_lines",
    foreignKeys = [
        ForeignKey(
            entity = ImportBatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["batch_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("batch_id")],
)
data class StatementLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "batch_id") val batchId: Long,
    /** Its place on the statement. */
    val position: Int,
    val date: LocalDate,
    /** Never negative; the direction is [isIn]. */
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "is_in") val isIn: Boolean,
    val description: String,
    /** The balance printed beside it, when there was one. */
    @ColumnInfo(name = "balance_minor") val balanceMinor: Long? = null,
)
