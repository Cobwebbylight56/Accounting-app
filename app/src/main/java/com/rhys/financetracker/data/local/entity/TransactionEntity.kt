package com.rhys.financetracker.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import java.time.Instant
import java.time.LocalDate

/**
 * A single movement of money — the atom of the whole application.
 *
 * Sign convention: [amountMinor] is always **positive**.  The direction is
 * carried by [type], which keeps reports unambiguous and stops a mistyped minus
 * sign from silently turning an expense into income.
 *
 * A `TRANSFER` uses [accountId] as the source and [transferAccountId] as the
 * destination; it is excluded from income and expense totals.
 */
@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["transfer_account_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index(value = ["uid"], unique = true), 
        Index("account_id"),
        Index("transfer_account_id"),
        Index("category_id"),
        Index("person_id"),
        Index("date"),
        Index("recurring_rule_id"),
        Index("savings_goal_id"),
        // Looked up once per row on every import, so it needs to be indexed.
        Index("import_hash"),
        // The dashboard and reports always filter by date and type together.
        Index(value = ["date", "type"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** Never negative; see the class documentation. */
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val type: TransactionType,
    val date: LocalDate,
    val description: String,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "transfer_account_id") val transferAccountId: Long? = null,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    /** Who is responsible; defaults to the account owner when left null. */
    @ColumnInfo(name = "person_id") val personId: Long? = null,
    /** Set when this entry was generated from a [RecurringRuleEntity]. */
    @ColumnInfo(name = "recurring_rule_id") val recurringRuleId: Long? = null,
    /** Set when the entry contributes to a savings goal. */
    @ColumnInfo(name = "savings_goal_id") val savingsGoalId: Long? = null,
    val notes: String? = null,
    /** False for auto-generated entries awaiting confirmation of a variable amount. */
    @ColumnInfo(name = "is_confirmed") val isConfirmed: Boolean = true,
    /** True once the money has actually left/entered the account. */
    @ColumnInfo(name = "is_cleared") val isCleared: Boolean = true,
    /** Free-text tags, comma separated, searchable. */
    val tags: String? = null,
    /**
     * Identifies this entry for duplicate checking on re-import; see
     * [com.rhys.financetracker.data.importer.TransactionFingerprint].
     * Null for anything typed in by hand, which is never a re-import.
     */
    @ColumnInfo(name = "import_hash") val importHash: String? = null,
    /**
     * Where this record came from, which decides what may overwrite it; see
     * [RecordSource]. Rows stored before the app tracked this read as
     * [RecordSource.UNKNOWN], the weakest, so a statement may correct them.
     */
    @ColumnInfo(name = "source", defaultValue = "UNKNOWN")
    val source: RecordSource = RecordSource.MANUAL,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long = Instant.now().toEpochMilli(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = Instant.now().toEpochMilli(),
    /**
     * True when the user chose this entry's category themselves — in the
     * editor, by filing a payee, or by typing it in. Never shown. Entries
     * without it were filed by the app and are re-sorted whenever the app
     * learns better; entries with it are never moved by the app.
     */
    @ColumnInfo(name = "category_by_user", defaultValue = "0") val categoryByUser: Boolean = false,
    /**
     * A one-off: a car, a holiday paid in full, an inheritance. It still moves
     * the balance, but spending, income, left over and the averages leave it
     * out, so one big payment doesn't make every month look broken.
     */
    @ColumnInfo(name = "is_one_off", defaultValue = "0") val isOneOff: Boolean = false,
    /** The same record on both phones: see SyncIds. Never changes. */
    @ColumnInfo(name = "uid", defaultValue = "''") val uid: String = com.rhys.financetracker.data.sync.SyncIds.newUid(),
    /** When it last changed on this phone or the other; kept by the database. */
    @ColumnInfo(name = "changed_at", defaultValue = "0") val changedAt: Long = 0L,
) {
    companion object {
        /**
         * For entries stored before the mark existed: whether the category
         * was most likely the user's. Typed-in and edited entries (an edit
         * used to save as typed-in), and rows from the user's own
         * spreadsheet, count; statement rows were filed by the app.
         */
        fun categoryLikelyByUser(source: RecordSource, importHash: String?, categoryId: Long?): Boolean =
            categoryId != null && when (source) {
                RecordSource.MANUAL, RecordSource.SPREADSHEET -> true
                RecordSource.UNKNOWN -> importHash == null
                RecordSource.STATEMENT, RecordSource.LIVE -> false
            }
    }

    /**
     * The effect this transaction has on [accountId]'s balance, in minor units.
     * Income adds, expenses and outgoing transfers subtract.
     */
    val signedAmountForSourceAccount: Long
        get() = when (type) {
            TransactionType.INCOME -> amountMinor
            TransactionType.EXPENSE, TransactionType.TRANSFER -> -amountMinor
        }
}
