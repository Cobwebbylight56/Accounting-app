package com.rhys.financetracker.data.sync

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The database keeping track of its own changes, for two phones to sync.
 *
 * Done with triggers rather than in the app's code so nothing can be missed:
 * every insert and change stamps `changed_at`, a row's `uid` can never be
 * changed once made, and every deletion is written to `deleted_records`.
 * While the other phone's changes are written in (`sync_state.applying`),
 * the triggers stand aside and its own dates and names are kept.
 *
 * A payment's breakdown and receipts, and a budget line's shares and monthly
 * changes, belong to it: changing one changes the payment or the line.
 */
object SyncTriggers {

    /** The tables whose rows have a uid of their own. */
    val SYNCED_TABLES = listOf(
        "people", "accounts", "categories", "transactions", "recurring_rules",
        "savings_goals", "cash_pot_entries", "income_changes", "budget_lines",
    )

    /** Parts that belong to a parent row: table, its parent table, and the column naming the parent. */
    private val PARTS = listOf(
        Triple("transaction_splits", "transactions", "transaction_id"),
        Triple("receipts", "transactions", "transaction_id"),
        Triple("budget_changes", "budget_lines", "line_id"),
        Triple("budget_shares", "budget_lines", "line_id"),
    )

    /** Milliseconds since 1970, in SQL. */
    private const val NOW = "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"

    /**
     * Whether a trigger should act: 0 is ordinary use, 1 a merge (see
     * withoutTracking), 2 a trigger already at work. Android's SQLite lets a
     * trigger set itself off again, so each trigger says it's at work while
     * it stamps a row, and the stamping doesn't set it off a second time.
     */
    private const val TRACKING = "IFNULL((SELECT applying FROM sync_state WHERE id = 1), 0) = 0"

    private const val BUSY = "UPDATE `sync_state` SET `applying` = 2 WHERE `id` = 1; "
    private const val DONE = "UPDATE `sync_state` SET `applying` = 0 WHERE `id` = 1; "

    /** Made afresh, so a changed definition replaces the old one. */
    private fun SupportSQLiteDatabase.trigger(name: String, on: String, body: String) {
        execSQL("DROP TRIGGER IF EXISTS `$name`")
        execSQL("CREATE TRIGGER `$name` $on WHEN $TRACKING BEGIN $BUSY$body$DONE END")
    }

    /** Makes the triggers and the state row if they aren't there. Safe to run on every open. */
    fun install(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_state` (`id` INTEGER NOT NULL, `applying` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
        db.execSQL("INSERT OR IGNORE INTO `sync_state` (`id`, `applying`) VALUES (1, 0)")
        // Left set by a sync that never finished, nothing would be tracked.
        db.execSQL("UPDATE `sync_state` SET `applying` = 0 WHERE `id` = 1")
        for (table in SYNCED_TABLES) {
            db.trigger(
                "sync_${table}_insert", "AFTER INSERT ON `$table`",
                "UPDATE `$table` SET `changed_at` = $NOW WHERE rowid = NEW.rowid; " +
                    // Put back after being deleted (an undo): not deleted after all.
                    "DELETE FROM `deleted_records` WHERE `uid` = NEW.`uid`; ",
            )
            db.trigger(
                "sync_${table}_update", "AFTER UPDATE ON `$table`",
                "UPDATE `$table` SET `changed_at` = $NOW, " +
                    "`uid` = CASE WHEN OLD.`uid` <> '' THEN OLD.`uid` ELSE NEW.`uid` END " +
                    "WHERE rowid = NEW.rowid; ",
            )
            db.trigger(
                "sync_${table}_delete", "AFTER DELETE ON `$table`",
                "INSERT OR REPLACE INTO `deleted_records` (`uid`, `table_name`, `deleted_at`) VALUES (OLD.`uid`, '$table', $NOW); ",
            )
        }
        for ((part, parent, column) in PARTS) {
            for ((event, row) in listOf("INSERT" to "NEW", "UPDATE" to "NEW", "DELETE" to "OLD")) {
                db.trigger(
                    "sync_${part}_${event.lowercase()}", "AFTER $event ON `$part`",
                    "UPDATE `$parent` SET `changed_at` = $NOW WHERE `id` = $row.`$column`; ",
                )
            }
        }
        // What a receipt's items are filed under, remembered by their words.
        db.trigger(
            "sync_receipt_item_choices_insert", "AFTER INSERT ON `receipt_item_choices`",
            "UPDATE `receipt_item_choices` SET `changed_at` = $NOW WHERE rowid = NEW.rowid; " +
                "DELETE FROM `deleted_records` WHERE `uid` = 'choice:' || NEW.`item_key`; ",
        )
        db.trigger(
            "sync_receipt_item_choices_update", "AFTER UPDATE ON `receipt_item_choices`",
            "UPDATE `receipt_item_choices` SET `changed_at` = $NOW WHERE rowid = NEW.rowid; ",
        )
        db.trigger(
            "sync_receipt_item_choices_delete", "AFTER DELETE ON `receipt_item_choices`",
            "INSERT OR REPLACE INTO `deleted_records` (`uid`, `table_name`, `deleted_at`) VALUES ('choice:' || OLD.`item_key`, 'receipt_item_choices', $NOW); ",
        )
    }
}
