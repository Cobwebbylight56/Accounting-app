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
 * Only a real change is stamped. Which day a bill is next due, the balance a
 * bank's alert gave, a category the app sorted by itself: the app sees to
 * those on each phone, and stamped, they beat what a person changed on the
 * other. HouseholdSync settles them by their own rules instead.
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

    /** What `deleted_records` calls a breakdown taken off a payment, and a receipt taken off one. */
    const val BREAKDOWN = "breakdown:"
    const val RECEIPT = "receipt:"

    /** And a uid given up when two phones' records turned out to be one: `table_name` is the uid it goes by now. */
    const val WAS = "was:"

    /** A column naming a row in [parent]; with [cascade], the row goes when that one does. */
    data class Parent(val column: String, val table: String, val cascade: Boolean)

    /** Parts that belong to a parent row: table, its parent table, and the column naming the parent. */
    private val PARTS = listOf(
        Triple("transaction_splits", "transactions", "transaction_id"),
        Triple("receipts", "transactions", "transaction_id"),
        Triple("budget_changes", "budget_lines", "line_id"),
        Triple("budget_shares", "budget_lines", "line_id"),
    )

    /** Columns the app itself keeps up, by table: changing only these isn't a change to the record. */
    private val HOUSEKEEPING = mapOf(
        "recurring_rules" to setOf("next_due_date", "last_generated_date", "occurrences_generated"),
        "accounts" to setOf("opening_balance_minor", "opening_balance_date", "balance_read_at"),
        "transactions" to setOf("recurring_rule_id"),
    )

    /** Columns that name another row without the database knowing it. */
    private val LOOSE_PARENTS = mapOf(
        "transactions" to listOf(Parent("savings_goal_id", "savings_goals", cascade = false)),
        "recurring_rules" to listOf(Parent("savings_goal_id", "savings_goals", cascade = false)),
    )

    /** Milliseconds since 1970, in SQL. */
    private const val NOW = "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"

    /**
     * Whether a trigger should act: 0 is ordinary use, 1 a merge (see
     * withoutTracking), 3 the app sorting by itself (see byItself), and ten
     * more than either a trigger already at work. Android's SQLite lets a
     * trigger set itself off again, so each trigger says it's at work while
     * it stamps a row, and the stamping doesn't set it off a second time.
     */
    private const val APPLYING = "IFNULL((SELECT applying FROM sync_state WHERE id = 1), 0)"
    private const val TRACKING = "$APPLYING IN (0, 3)"

    private const val BUSY = "UPDATE `sync_state` SET `applying` = `applying` + 10 WHERE `id` = 1; "
    private const val DONE = "UPDATE `sync_state` SET `applying` = `applying` - 10 WHERE `id` = 1; "

    /**
     * When a change counts as made: now, and later than the row's date
     * [before] even when that came from a phone whose clock is ahead. One the
     * app made by itself is only a moment after what it changed, so that
     * whatever a person did on the other phone since stands over it.
     */
    private fun changedNow(before: String) = "CASE WHEN $APPLYING = 13 THEN $before + 1 ELSE MAX($NOW, $before + 1) END"

    /** Makes the triggers and the state row, afresh, so a changed definition replaces the old one. Safe on every open. */
    fun install(db: SupportSQLiteDatabase) {
        fun columnsOf(table: String): List<String> = db.query("PRAGMA table_info(`$table`)").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        fun parentsOf(table: String): List<Parent> = db.query("PRAGMA foreign_key_list(`$table`)").use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        Parent(
                            column = c.getString(c.getColumnIndexOrThrow("from")),
                            table = c.getString(c.getColumnIndexOrThrow("table")),
                            cascade = c.getString(c.getColumnIndexOrThrow("on_delete")).equals("CASCADE", ignoreCase = true),
                        ),
                    )
                }
            }
        }
        statements(::columnsOf, ::parentsOf).forEach(db::execSQL)
    }

    /** Everything [install] runs, given each table's columns and what they name. */
    internal fun statements(columnsOf: (String) -> List<String>, parentsOf: (String) -> List<Parent>): List<String> = buildList {
        add("CREATE TABLE IF NOT EXISTS `sync_state` (`id` INTEGER NOT NULL, `applying` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
        add("INSERT OR IGNORE INTO `sync_state` (`id`, `applying`) VALUES (1, 0)")
        // Left set by a sync that never finished, nothing would be tracked.
        add("UPDATE `sync_state` SET `applying` = 0 WHERE `id` = 1")

        fun trigger(name: String, on: String, body: String, only: String? = null) {
            add("DROP TRIGGER IF EXISTS `$name`")
            add("CREATE TRIGGER `$name` $on WHEN $TRACKING${only?.let { " AND ($it)" }.orEmpty()} BEGIN $BUSY$body$DONE END")
        }

        for (table in SYNCED_TABLES) {
            val parents = parentsOf(table) + LOOSE_PARENTS[table].orEmpty()
            trigger(
                "sync_${table}_insert", "AFTER INSERT ON `$table`",
                "UPDATE `$table` SET `changed_at` = ${madeAt(table)} WHERE rowid = NEW.rowid; " +
                    // Put back after being deleted (an undo): not deleted after all.
                    "DELETE FROM `deleted_records` WHERE `uid` = NEW.`uid`; ",
            )
            val changed = changed(table, columnsOf(table), parents)
            trigger(
                "sync_${table}_update", "AFTER UPDATE ON `$table`",
                "UPDATE `$table` SET " +
                    "`changed_at` = CASE WHEN $changed THEN ${changedNow("OLD.`changed_at`")} ELSE OLD.`changed_at` END, " +
                    "`uid` = CASE WHEN OLD.`uid` <> '' THEN OLD.`uid` ELSE NEW.`uid` END " +
                    "WHERE rowid = NEW.rowid; ",
                only = "$changed OR OLD.`uid` IS NOT NEW.`uid` OR OLD.`changed_at` IS NOT NEW.`changed_at`",
            )
            trigger(
                "sync_${table}_delete", "AFTER DELETE ON `$table`",
                "INSERT OR REPLACE INTO `deleted_records` (`uid`, `table_name`, `deleted_at`) " +
                    "VALUES (OLD.`uid`, '$table', MAX($NOW, OLD.`changed_at`)); " +
                    // And by the name the other phone may still know it by.
                    "INSERT OR REPLACE INTO `deleted_records` (`uid`, `table_name`, `deleted_at`) " +
                    "SELECT substr(`uid`, ${WAS.length + 1}), '$table', MAX($NOW, OLD.`changed_at`) FROM `deleted_records` " +
                    "WHERE `table_name` = OLD.`uid` AND `uid` LIKE '$WAS%'; ",
                // Gone because its account was: the account's deletion says it all.
                only = parents.filter { it.cascade }.joinToString(" AND ") { exists(it) }.ifEmpty { null },
            )
        }
        for ((part, parent, column) in PARTS) {
            val parents = parentsOf(part)
            fun stamp(row: String) =
                "UPDATE `$parent` SET `changed_at` = ${changedNow("`changed_at`")} WHERE `id` = $row.`$column`; "
            // Taken off a payment that is still there, rather than going with it.
            val still = "EXISTS (SELECT 1 FROM `$parent` WHERE `id` = OLD.`$column`)"
            val (returned, removed) = when (part) {
                "transaction_splits" -> {
                    fun uid(row: String) = "(SELECT '$BREAKDOWN' || `uid` FROM `transactions` WHERE `id` = $row.`transaction_id`)"
                    "DELETE FROM `deleted_records` WHERE `uid` = ${uid("NEW")}; " to noted(uid("OLD"), part, still)
                }
                "receipts" -> "DELETE FROM `deleted_records` WHERE `uid` = '$RECEIPT' || NEW.`file_name`; " to
                    noted("'$RECEIPT' || OLD.`file_name`", part, still)
                else -> "" to ""
            }
            trigger("sync_${part}_insert", "AFTER INSERT ON `$part`", stamp("NEW") + returned)
            trigger(
                "sync_${part}_update", "AFTER UPDATE ON `$part`", stamp("NEW"),
                only = changed(part, columnsOf(part), parents),
            )
            trigger(
                "sync_${part}_delete", "AFTER DELETE ON `$part`", stamp("OLD") + removed,
                // A share that went because the person did isn't a change to the budget.
                only = parents.filter { it.cascade }.joinToString(" AND ") { exists(it) }.ifEmpty { null },
            )
        }
        // What a receipt's items are filed under, remembered by their words.
        trigger(
            "sync_receipt_item_choices_insert", "AFTER INSERT ON `receipt_item_choices`",
            "UPDATE `receipt_item_choices` SET `changed_at` = $NOW WHERE rowid = NEW.rowid; " +
                "DELETE FROM `deleted_records` WHERE `uid` = 'choice:' || NEW.`item_key`; ",
        )
        trigger(
            "sync_receipt_item_choices_update", "AFTER UPDATE ON `receipt_item_choices`",
            "UPDATE `receipt_item_choices` SET `changed_at` = MAX($NOW, OLD.`changed_at` + 1) WHERE rowid = NEW.rowid; ",
        )
        trigger(
            "sync_receipt_item_choices_delete", "AFTER DELETE ON `receipt_item_choices`",
            "INSERT OR REPLACE INTO `deleted_records` (`uid`, `table_name`, `deleted_at`) VALUES ('choice:' || OLD.`item_key`, 'receipt_item_choices', $NOW); ",
        )
    }

    private fun noted(uid: String, table: String, only: String) =
        "INSERT OR REPLACE INTO `deleted_records` (`uid`, `table_name`, `deleted_at`) SELECT $uid, '$table', $NOW WHERE $only; "

    private fun exists(parent: Parent) =
        "(OLD.`${parent.column}` IS NULL OR EXISTS (SELECT 1 FROM `${parent.table}` WHERE `id` = OLD.`${parent.column}`))"

    /**
     * When a new row counts as made. A payment the app adds for a bill is as
     * old as the bill's own last change: added here after a person corrected
     * the same one on the other phone, it doesn't undo the correction.
     */
    private fun madeAt(table: String) =
        if (table != "transactions") {
            NOW
        } else {
            "CASE WHEN NEW.`uid` LIKE 'rule:%' AND NOT EXISTS (SELECT 1 FROM `deleted_records` WHERE `uid` = NEW.`uid`) " +
                "THEN IFNULL((SELECT `changed_at` FROM `recurring_rules` WHERE `id` = NEW.`recurring_rule_id`), 1) ELSE $NOW END"
        }

    /** SQL for: something about the record itself is different. */
    private fun changed(table: String, columns: List<String>, parents: List<Parent>): String {
        val byColumn = parents.associateBy { it.column }
        val ours = columns - setOf("id", "uid", "changed_at", "updated_at") - HOUSEKEEPING[table].orEmpty()
        val differences = ours.map { column ->
            val differs = "OLD.`$column` IS NOT NEW.`$column`"
            val parent = byColumn[column]
            when {
                // The app sorting a payment by itself isn't somebody filing it.
                table == "transactions" && column == "category_id" ->
                    "($differs AND (OLD.`category_by_user` <> 0 OR NEW.`category_by_user` <> 0) AND ${notOrphaned(column, "categories")})"
                // Emptied because the category or person it named was deleted.
                parent != null -> "($differs AND ${notOrphaned(column, parent.table)})"
                else -> differs
            }
        }
        // A balance corrected in the account's own form, not read from the bank.
        val balance = if (table != "accounts") {
            emptyList()
        } else {
            listOf(
                "(NEW.`balance_read_at` IS OLD.`balance_read_at` AND (OLD.`opening_balance_minor` IS NOT NEW.`opening_balance_minor` " +
                    "OR OLD.`opening_balance_date` IS NOT NEW.`opening_balance_date`))",
            )
        }
        return (differences + balance).joinToString(" OR ", "(", ")")
    }

    private fun notOrphaned(column: String, parent: String) =
        "(NEW.`$column` IS NOT NULL OR EXISTS (SELECT 1 FROM `$parent` WHERE `id` = OLD.`$column`))"
}
