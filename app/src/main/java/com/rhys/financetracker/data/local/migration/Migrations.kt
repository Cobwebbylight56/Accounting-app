package com.rhys.financetracker.data.local.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rhys.financetracker.data.importer.AccountNaming
import com.rhys.financetracker.domain.model.Holding

/**
 * Schema migrations, oldest first.
 *
 * Every migration must be additive or must copy data across to a new table: a
 * migration that drops a column loses history, and not losing history is the
 * point of the application.
 */
object Migrations {

    /**
     * Adds the import fingerprint used to recognise a re-imported statement.
     *
     * Existing rows are left null. They were typed in or came from the
     * spreadsheet import, so there is nothing to match them against, and a
     * null simply never matches — the worst case is that a statement covering
     * a period already entered by hand offers those rows as new, which is
     * visible on the review screen before anything is saved.
     */
    val MIGRATION_1_2 = Migration(1, 2) { db ->
        db.execSQL("ALTER TABLE transactions ADD COLUMN import_hash TEXT")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS index_transactions_import_hash " +
                "ON transactions (import_hash)",
        )
    }

    /**
     * Records where each transaction came from, so a bank statement can
     * correct a remembered entry rather than sitting beside it as a second
     * copy of the same payment.
     *
     * Existing rows become UNKNOWN rather than being guessed at. A stored
     * import hash says a row was imported but not from what — the spreadsheet
     * import and the statement import both set one — and labelling somebody's
     * hand-built spreadsheet as bank-authoritative would protect it from the
     * very correction this exists to allow. UNKNOWN is the weakest source, so
     * the effect is that everything already in the ledger can be improved by a
     * statement and nothing is wrongly shielded.
     */
    val MIGRATION_2_3 = Migration(2, 3) { db ->
        db.execSQL(
            "ALTER TABLE transactions ADD COLUMN source TEXT NOT NULL DEFAULT 'UNKNOWN'",
        )
    }

    /**
     * Lets an account be counted as savings whatever its type says.
     *
     * Nullable on purpose: null means "no opinion, follow the type", which is
     * true of every account that existed before there was a way to say
     * otherwise. A NOT NULL column would have had to invent an answer for all
     * of them.
     */
    val MIGRATION_3_4 = Migration(3, 4) { db ->
        db.execSQL("ALTER TABLE accounts ADD COLUMN counts_as_savings INTEGER")
    }

    /**
     * The savings redesign: one answer per account to "where does this money
     * count?", a cash pot that is not an account, and yearly pay per person.
     *
     * In order:
     *
     * 1. **Cash accounts become the cash pot.** Their starting balance and
     *    every entry on them are copied into `cash_pot_entries`, so the pot
     *    holds exactly what the accounts held. A transfer between a bank
     *    account and a cash account keeps its effect on the bank account — it
     *    becomes a cash withdrawal or a cash paying-in there — so no bank
     *    balance moves by a penny. Then the cash accounts, and everything
     *    that only existed on them, are removed.
     * 2. **`counts_as_savings` becomes `holding`.** The table is rebuilt
     *    because SQLite on older phones cannot drop a column. Each account
     *    gets the answer it was effectively giving before — the override
     *    where one was set, the type where not — and then one correction:
     *    an account whose *name* says savings (a "saver", an ISA, Start to
     *    Save) is set aside even if it was typed as a current account. That
     *    was the case the old design could not fix, because its suggestion
     *    was suppressed once the override had ever been touched.
     * 3. **Movements on set-aside accounts are filed as savings**, other than
     *    interest. £200 arriving in a saver is money moved, not money earned,
     *    and counting it as income is what put savings "in with everything
     *    else".
     * 4. **People gain yearly gross and net pay**, both empty to begin with.
     *
     * Foreign keys are not enforced while a migration runs, which is what
     * makes dropping and renaming the accounts table safe: the transactions
     * that point at it are untouched, and point at the rebuilt table after.
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cash_pot_entries` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`date` TEXT NOT NULL, `amount_minor` INTEGER NOT NULL, " +
                    "`is_in` INTEGER NOT NULL, `note` TEXT, `created_at` INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_cash_pot_entries_date` " +
                    "ON `cash_pot_entries` (`date`)",
            )
            moveCashAccountsIntoThePot(db)
            val setAsideByName = accountsNamedAsSavings(db)
            rebuildAccountsWithHolding(db)
            if (setAsideByName.isNotEmpty()) {
                db.execSQL(
                    "UPDATE accounts SET holding = 'SET_ASIDE' " +
                        "WHERE holding = 'SPEND' AND id IN (${setAsideByName.joinToString(",")})",
                )
            }
            mergeLookalikePotCategories(db)
            fileSetAsideMovementsAsSavings(db)
            db.execSQL("ALTER TABLE people ADD COLUMN gross_yearly_income_minor INTEGER")
            db.execSQL("ALTER TABLE people ADD COLUMN net_yearly_income_minor INTEGER")
        }
    }

    private const val CASH_ACCOUNTS = "(SELECT id FROM accounts WHERE type = 'CASH')"
    private const val LIVE_CASH_ACCOUNTS =
        "(SELECT id FROM accounts WHERE type = 'CASH' AND is_archived = 0)"

    private fun moveCashAccountsIntoThePot(db: SupportSQLiteDatabase) {
        val cashCategory = firstId(db, "SELECT id FROM categories WHERE kind = 'CASH' ORDER BY id LIMIT 1")
            ?.toString() ?: "NULL"

        // Cash moved from one tin to another never left the pot.
        db.execSQL(
            "DELETE FROM transactions WHERE type = 'TRANSFER' " +
                "AND account_id IN $CASH_ACCOUNTS AND transfer_account_id IN $CASH_ACCOUNTS",
        )

        // What was already in the tin when it was set up.
        db.execSQL(
            "INSERT INTO cash_pot_entries (date, amount_minor, is_in, note, created_at) " +
                "SELECT opening_balance_date, ABS(opening_balance_minor), " +
                "CASE WHEN opening_balance_minor > 0 THEN 1 ELSE 0 END, " +
                "'Already in the pot', created_at FROM accounts " +
                "WHERE id IN $LIVE_CASH_ACCOUNTS AND opening_balance_minor <> 0",
        )
        // Every entry on a cash account: in for money received, out otherwise.
        db.execSQL(
            "INSERT INTO cash_pot_entries (date, amount_minor, is_in, note, created_at) " +
                "SELECT date, amount_minor, CASE WHEN type = 'INCOME' THEN 1 ELSE 0 END, " +
                "description, created_at FROM transactions " +
                "WHERE is_archived = 0 AND account_id IN $LIVE_CASH_ACCOUNTS",
        )
        // Transfers into a cash account from a bank account.
        db.execSQL(
            "INSERT INTO cash_pot_entries (date, amount_minor, is_in, note, created_at) " +
                "SELECT date, amount_minor, 1, description, created_at FROM transactions " +
                "WHERE is_archived = 0 AND type = 'TRANSFER' " +
                "AND transfer_account_id IN $LIVE_CASH_ACCOUNTS",
        )

        // The bank side of those transfers keeps its effect on the bank:
        // money into the tin is cash taken out, money out of it is cash paid in.
        db.execSQL(
            "UPDATE transactions SET type = 'EXPENSE', transfer_account_id = NULL, " +
                "category_id = $cashCategory " +
                "WHERE type = 'TRANSFER' AND transfer_account_id IN $CASH_ACCOUNTS",
        )
        db.execSQL(
            "UPDATE transactions SET type = 'INCOME', account_id = transfer_account_id, " +
                "transfer_account_id = NULL, category_id = $cashCategory " +
                "WHERE type = 'TRANSFER' AND account_id IN $CASH_ACCOUNTS " +
                "AND transfer_account_id IS NOT NULL",
        )

        // Now nothing on a cash account affects anything else.
        db.execSQL("DELETE FROM transactions WHERE account_id IN $CASH_ACCOUNTS")
        db.execSQL("DELETE FROM monthly_snapshots WHERE account_id IN $CASH_ACCOUNTS")
        db.execSQL("DELETE FROM recurring_rules WHERE account_id IN $CASH_ACCOUNTS")
        db.execSQL(
            "UPDATE recurring_rules SET type = 'EXPENSE', transfer_account_id = NULL, " +
                "category_id = $cashCategory WHERE transfer_account_id IN $CASH_ACCOUNTS",
        )
        db.execSQL("UPDATE savings_goals SET account_id = NULL WHERE account_id IN $CASH_ACCOUNTS")
        db.execSQL("DELETE FROM accounts WHERE type = 'CASH'")
    }

    /** Accounts whose name says savings, whatever they were typed as. */
    private fun accountsNamedAsSavings(db: SupportSQLiteDatabase): List<Long> {
        val ids = mutableListOf<Long>()
        db.query(
            "SELECT id, name FROM accounts " +
                "WHERE type NOT IN ('CREDIT_CARD', 'LOAN', 'MORTGAGE')",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                if (AccountNaming.holdingFor(name) == Holding.SET_ASIDE) ids += cursor.getLong(0)
            }
        }
        return ids
    }

    private fun rebuildAccountsWithHolding(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `accounts_new` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`type` TEXT NOT NULL, `person_id` INTEGER, " +
                "`opening_balance_minor` INTEGER NOT NULL, `opening_balance_date` TEXT NOT NULL, " +
                "`currency_code` TEXT NOT NULL, `overdraft_limit_minor` INTEGER NOT NULL, " +
                "`low_balance_threshold_minor` INTEGER, `credit_limit_minor` INTEGER, " +
                "`interest_rate_percent` REAL, `color_hex` TEXT NOT NULL, " +
                "`include_in_net_worth` INTEGER NOT NULL, `holding` TEXT NOT NULL, " +
                "`is_shared` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL, `notes` TEXT, " +
                "`is_archived` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "`updated_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL(
            "INSERT INTO accounts_new (id, name, type, person_id, opening_balance_minor, " +
                "opening_balance_date, currency_code, overdraft_limit_minor, " +
                "low_balance_threshold_minor, credit_limit_minor, interest_rate_percent, " +
                "color_hex, include_in_net_worth, holding, is_shared, sort_order, notes, " +
                "is_archived, created_at, updated_at) " +
                "SELECT id, name, type, person_id, opening_balance_minor, " +
                "opening_balance_date, currency_code, overdraft_limit_minor, " +
                "low_balance_threshold_minor, credit_limit_minor, interest_rate_percent, " +
                "color_hex, include_in_net_worth, " +
                "CASE " +
                "WHEN type IN ('CREDIT_CARD', 'LOAN', 'MORTGAGE') THEN 'OWED' " +
                "WHEN counts_as_savings = 1 THEN 'SET_ASIDE' " +
                "WHEN counts_as_savings = 0 THEN 'SPEND' " +
                "WHEN type IN ('SAVINGS', 'INVESTMENT', 'PENSION') THEN 'SET_ASIDE' " +
                "ELSE 'SPEND' END, " +
                "is_shared, sort_order, notes, is_archived, created_at, updated_at " +
                "FROM accounts",
        )
        db.execSQL("DROP TABLE accounts")
        db.execSQL("ALTER TABLE accounts_new RENAME TO accounts")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_accounts_person_id` ON `accounts` (`person_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_accounts_name` ON `accounts` (`name`)")
    }

    /**
     * Points everything filed under an ordinary category called "Savings" (or
     * "Cash") at the real one.
     *
     * The statement import looked categories up among income or expense
     * only, so a row it had correctly read as savings was filed under a new
     * income or expense category of the same name. Savings never saw any of
     * those rows. The copies are archived rather than deleted, so nothing in
     * history loses its label.
     */
    private fun mergeLookalikePotCategories(db: SupportSQLiteDatabase) {
        val lookalike = "SELECT c.id FROM categories c WHERE c.kind IN ('INCOME', 'EXPENSE') " +
            "AND EXISTS (SELECT 1 FROM categories p WHERE p.kind IN ('SAVING', 'CASH') " +
            "AND LOWER(p.name) = LOWER(c.name))"
        val realOne = "(SELECT p.id FROM categories p WHERE p.kind IN ('SAVING', 'CASH') " +
            "AND LOWER(p.name) = LOWER((SELECT c.name FROM categories c " +
            "WHERE c.id = %s.category_id)) ORDER BY p.id LIMIT 1)"
        db.execSQL(
            "UPDATE transactions SET category_id = ${realOne.format("transactions")} " +
                "WHERE category_id IN ($lookalike)",
        )
        db.execSQL(
            "UPDATE recurring_rules SET category_id = ${realOne.format("recurring_rules")} " +
                "WHERE category_id IN ($lookalike)",
        )
        db.execSQL("UPDATE categories SET is_archived = 1 WHERE id IN ($lookalike)")
    }

    private fun fileSetAsideMovementsAsSavings(db: SupportSQLiteDatabase) {
        val savings = firstId(
            db,
            "SELECT id FROM categories WHERE kind = 'SAVING' ORDER BY id LIMIT 1",
        ) ?: return
        db.execSQL(
            "UPDATE transactions SET category_id = $savings " +
                "WHERE type IN ('INCOME', 'EXPENSE') " +
                "AND account_id IN (SELECT id FROM accounts WHERE holding = 'SET_ASIDE') " +
                "AND (category_id IS NULL OR category_id NOT IN (" +
                "SELECT id FROM categories WHERE kind = 'SAVING' " +
                "OR LOWER(name) LIKE '%interest%'))",
        )
    }

    private fun firstId(db: SupportSQLiteDatabase, sql: String): Long? =
        db.query(sql).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    /**
     * Pay history: every pay rise, yearly review or new job, with the pay
     * before and after and the day it started. Purely additive; the people
     * table already holds what everybody earns now.
     */
    val MIGRATION_5_6 = Migration(5, 6) { db ->
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `income_changes` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`person_id` INTEGER NOT NULL, `effective_date` TEXT NOT NULL, " +
                "`previous_gross_minor` INTEGER, `previous_net_minor` INTEGER, " +
                "`new_gross_minor` INTEGER, `new_net_minor` INTEGER, " +
                "`net_is_estimate` INTEGER NOT NULL, `reason` TEXT, " +
                "`is_applied` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_income_changes_person_id` " +
                "ON `income_changes` (`person_id`)",
        )
    }

    /**
     * The names each person's statements are addressed to, learned when a
     * statement is confirmed as theirs. Nullable and additive.
     */
    val MIGRATION_6_7 = Migration(6, 7) { db ->
        db.execSQL("ALTER TABLE people ADD COLUMN statement_names TEXT")
    }

    /**
     * The balance an account is given becomes "the money in it on that day":
     * entries dated before it are already inside the figure and no longer
     * added on top. No columns change; the balance queries do.
     *
     * Accounts that were never given a balance — made at £0 when a
     * statement was imported into them — have only their history to go on,
     * so their balance date is moved back to before their first entry, and
     * every entry keeps counting exactly as it did.
     */
    val MIGRATION_7_8 = Migration(7, 8) { db ->
        db.execSQL(
            "UPDATE accounts SET opening_balance_date = date((" +
                "SELECT MIN(t.date) FROM transactions t WHERE t.is_archived = 0 " +
                "AND (t.account_id = accounts.id OR t.transfer_account_id = accounts.id)" +
                "), '-1 day') " +
                "WHERE opening_balance_minor = 0 AND EXISTS (" +
                "SELECT 1 FROM transactions t WHERE t.is_archived = 0 " +
                "AND (t.account_id = accounts.id OR t.transfer_account_id = accounts.id) " +
                "AND t.date <= accounts.opening_balance_date)",
        )
    }

    /** Registered with Room in `di/DatabaseModule.kt`. */
    /**
     * 8 → 9: a record of each statement imported into an account, and of the
     * payments it added, so an import can be listed and taken back out.
     * New tables only; nothing already stored changes.
     */
    val MIGRATION_8_9 = Migration(8, 9) { db ->
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `import_batches` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`account_id` INTEGER NOT NULL, " +
                "`file_name` TEXT NOT NULL, " +
                "`imported_at` INTEGER NOT NULL, " +
                "`first_date` TEXT, " +
                "`last_date` TEXT, " +
                "`rows_added` INTEGER NOT NULL, " +
                "`rows_updated` INTEGER NOT NULL, " +
                "`balance_before_minor` INTEGER, " +
                "`balance_date_before` TEXT, " +
                "`balance_after_minor` INTEGER, " +
                "`balance_date_after` TEXT, " +
                "FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_import_batches_account_id` ON `import_batches` (`account_id`)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `import_batch_entries` (" +
                "`batch_id` INTEGER NOT NULL, " +
                "`transaction_id` INTEGER NOT NULL, " +
                "PRIMARY KEY(`batch_id`, `transaction_id`), " +
                "FOREIGN KEY(`batch_id`) REFERENCES `import_batches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`transaction_id`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_import_batch_entries_transaction_id` " +
                "ON `import_batch_entries` (`transaction_id`)",
        )
    }

    /**
     * 9 → 10: a hidden mark on each entry whose category the user chose, so
     * the app can re-sort everything else without undoing their choices.
     *
     * Entries already stored get it where the category was most likely
     * theirs — see TransactionEntity.categoryLikelyByUser, which the backup
     * restore uses too. The column is only added when missing, so a database
     * rebuilt from the current schema in a test migrates too.
     */
    val MIGRATION_9_10 = Migration(9, 10) { db ->
        val hasColumn = db.query("PRAGMA table_info(`transactions`)").use { cursor ->
            val name = cursor.getColumnIndex("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }
                .any { it == "category_by_user" }
        }
        if (!hasColumn) {
            db.execSQL(
                "ALTER TABLE `transactions` ADD COLUMN `category_by_user` INTEGER NOT NULL DEFAULT 0",
            )
        }
        db.execSQL(
            "UPDATE `transactions` SET `category_by_user` = 1 WHERE `category_id` IS NOT NULL AND (" +
                "`source` IN ('MANUAL', 'SPREADSHEET') OR (`source` = 'UNKNOWN' AND `import_hash` IS NULL))",
        )
    }

    /**
     * 10 → 11: money with people becomes a transfer, not spending.
     *
     * "Transfers & payments" was a spending category, and since 1.38 a
     * money-in one too. It becomes a single transfer-kind category, which
     * every total leaves out:
     *
     * - The money-in one held only money from people (bank credits, a name),
     *   so its payments and bills move across whole.
     * - The spending one also held PayPal, Revolut and card readers — mostly
     *   shopping — so it is renamed "Payment apps" and stays spending. The
     *   payments in it that are plainly to a person are moved across by the
     *   app on its next start (TidyUpRepository), where a person can be told
     *   from a shop.
     *
     * Payments keep their direction: money sent still leaves the account.
     */
    val MIGRATION_10_11 = Migration(10, 11) { db ->
        val people = "'Transfers & payments'"
        val apps = "'Payment apps'"
        db.execSQL(
            "INSERT INTO categories (name, kind, color_hex, icon_key, parent_id, monthly_budget_minor, " +
                "sort_order, is_system, is_archived, created_at, updated_at) " +
                "SELECT $people, 'TRANSFER', '#455A64', 'SwapHoriz', NULL, NULL, " +
                "IFNULL((SELECT MAX(sort_order) FROM categories), 0) + 1, 0, 0, 0, 0 " +
                "WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = $people COLLATE NOCASE AND kind = 'TRANSFER')",
        )
        val transfer = "(SELECT id FROM categories WHERE name = $people COLLATE NOCASE AND kind = 'TRANSFER' LIMIT 1)"

        // Money in from people: across, whole.
        val moneyIn = "(SELECT id FROM categories WHERE name = $people COLLATE NOCASE AND kind = 'INCOME')"
        db.execSQL("UPDATE transactions SET category_id = $transfer WHERE category_id IN $moneyIn")
        db.execSQL("UPDATE recurring_rules SET category_id = $transfer WHERE category_id IN $moneyIn")
        db.execSQL("UPDATE categories SET parent_id = NULL WHERE parent_id IN $moneyIn")
        db.execSQL("DELETE FROM categories WHERE id IN $moneyIn")

        // The spending one: "Payment apps", merged into one already there.
        val spending = "(SELECT id FROM categories WHERE name = $people COLLATE NOCASE AND kind = 'EXPENSE')"
        val existingApps = "(SELECT id FROM categories WHERE name = $apps COLLATE NOCASE AND kind = 'EXPENSE' LIMIT 1)"
        db.execSQL(
            "UPDATE transactions SET category_id = $existingApps " +
                "WHERE category_id IN $spending AND $existingApps IS NOT NULL",
        )
        db.execSQL(
            "UPDATE recurring_rules SET category_id = $existingApps " +
                "WHERE category_id IN $spending AND $existingApps IS NOT NULL",
        )
        db.execSQL(
            "DELETE FROM categories WHERE id IN $spending AND $existingApps IS NOT NULL",
        )
        db.execSQL("UPDATE categories SET name = $apps WHERE id IN $spending")
    }

    /** Receipts: photos and screenshots kept with a payment. */
    val MIGRATION_11_12 = Migration(11, 12) { db ->
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `receipts` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`transaction_id` INTEGER NOT NULL, " +
                "`file_name` TEXT NOT NULL, " +
                "`shop` TEXT, " +
                "`total_minor` INTEGER, " +
                "`receipt_date` TEXT, " +
                "`read_text` TEXT, " +
                "`added_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`transaction_id`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipts_transaction_id` ON `receipts` (`transaction_id`)")
    }

    /** Split payments, and the categories chosen for receipt items. */
    val MIGRATION_12_13 = Migration(12, 13) { db ->
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `transaction_splits` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`transaction_id` INTEGER NOT NULL, " +
                "`category_id` INTEGER, " +
                "`amount_minor` INTEGER NOT NULL, " +
                "`label` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, " +
                "FOREIGN KEY(`transaction_id`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`category_id`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transaction_splits_transaction_id` ON `transaction_splits` (`transaction_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transaction_splits_category_id` ON `transaction_splits` (`category_id`)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `receipt_item_choices` (" +
                "`item_key` TEXT NOT NULL, " +
                "`category_id` INTEGER NOT NULL, " +
                "PRIMARY KEY(`item_key`), " +
                "FOREIGN KEY(`category_id`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_receipt_item_choices_category_id` ON `receipt_item_choices` (`category_id`)",
        )
    }

    /** Version 14 names how a regular payment goes: direct debit, standing order… */
    val MIGRATION_13_14 = Migration(13, 14) { db ->
        // Only when missing: a database wound back by hand still has it.
        val has = db.query("PRAGMA table_info(recurring_rules)").use { cursor ->
            val name = cursor.getColumnIndex("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }
                .any { it == "payment_kind" }
        }
        if (!has) db.execSQL("ALTER TABLE recurring_rules ADD COLUMN payment_kind TEXT")
    }

    /** Version 15 marks a payment as a one-off, left out of left over. */
    val MIGRATION_14_15 = Migration(14, 15) { db ->
        val has = db.query("PRAGMA table_info(`transactions`)").use { cursor ->
            val name = cursor.getColumnIndex("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }
                .any { it == "is_one_off" }
        }
        if (!has) db.execSQL("ALTER TABLE `transactions` ADD COLUMN `is_one_off` INTEGER NOT NULL DEFAULT 0")
    }

    /** Version 16 adds the budget: its lines, and lines changed for one month. */
    val MIGRATION_15_16 = Migration(15, 16) { db ->
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `budget_lines` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`category_id` INTEGER, " +
                "`account_id` INTEGER, " +
                "`amount_minor` INTEGER NOT NULL, " +
                "`is_aim` INTEGER NOT NULL DEFAULT 0, " +
                "`follow_average` INTEGER NOT NULL DEFAULT 0, " +
                "`is_put_aside` INTEGER NOT NULL DEFAULT 0, " +
                "`sort_order` INTEGER NOT NULL DEFAULT 0, " +
                "`from_sheet` INTEGER NOT NULL DEFAULT 0, " +
                "FOREIGN KEY(`category_id`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                "FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_lines_category_id` ON `budget_lines` (`category_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_lines_account_id` ON `budget_lines` (`account_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `budget_changes` (" +
                "`line_id` INTEGER NOT NULL, " +
                "`month` TEXT NOT NULL, " +
                "`amount_minor` INTEGER NOT NULL, " +
                "PRIMARY KEY(`line_id`, `month`), " +
                "FOREIGN KEY(`line_id`) REFERENCES `budget_lines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
    }

    /** Version 17 gives each person their part of a budget line: the sheet's columns. */
    val MIGRATION_16_17 = Migration(16, 17) { db ->
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `budget_shares` (" +
                "`line_id` INTEGER NOT NULL, " +
                "`person_id` INTEGER NOT NULL, " +
                "`amount_minor` INTEGER NOT NULL, " +
                "PRIMARY KEY(`line_id`, `person_id`), " +
                "FOREIGN KEY(`line_id`) REFERENCES `budget_lines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_shares_person_id` ON `budget_shares` (`person_id`)")
    }

    /**
     * Version 18 keeps when each account's balance was read, so a bank alert
     * on the balance date counts only if it came after. Existing balances
     * were last set when the account was last saved.
     */
    val MIGRATION_17_18 = Migration(17, 18) { db ->
        // Only when missing: a database wound back by hand still has it.
        val has = db.query("PRAGMA table_info(`accounts`)").use { cursor ->
            val name = cursor.getColumnIndex("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }
                .any { it == "balance_read_at" }
        }
        if (!has) {
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `balance_read_at` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `accounts` SET `balance_read_at` = `updated_at`")
        }
    }

    /**
     * Version 19 readies the database for two phones: each shared record gets
     * a uid that means the same on both, and a changed_at the database keeps
     * itself; deletions are noted in deleted_records. See SyncTriggers.
     */
    val MIGRATION_18_19 = Migration(18, 19) { db ->
        fun columns(table: String): Set<String> = db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val name = cursor.getColumnIndex("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }.toSet()
        }
        // When each row was last changed, as near as the old columns say.
        val since = mapOf(
            "people" to "updated_at", "accounts" to "updated_at", "categories" to "updated_at",
            "transactions" to "updated_at", "recurring_rules" to "updated_at", "savings_goals" to "updated_at",
            "cash_pot_entries" to "created_at", "income_changes" to "created_at", "budget_lines" to "0",
        )
        for ((table, stamp) in since) {
            val has = columns(table)
            if ("uid" !in has) db.execSQL("ALTER TABLE `$table` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
            // Every row its own uid, however the table came to be here.
            db.execSQL("UPDATE `$table` SET `uid` = lower(hex(randomblob(16))) WHERE `uid` = ''")
            if ("changed_at" !in has) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `changed_at` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `$table` SET `changed_at` = $stamp")
            }
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_${table}_uid` ON `$table` (`uid`)")
        }
        if ("changed_at" !in columns("receipt_item_choices")) {
            db.execSQL("ALTER TABLE `receipt_item_choices` ADD COLUMN `changed_at` INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `deleted_records` (`uid` TEXT NOT NULL, `table_name` TEXT NOT NULL, " +
                "`deleted_at` INTEGER NOT NULL, PRIMARY KEY(`uid`))",
        )
        com.rhys.financetracker.data.sync.SyncTriggers.install(db)
    }

    /** Version 20 keeps what each statement said, line by line, and its file. */
    val MIGRATION_19_20 = Migration(19, 20) { db ->
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `statement_lines` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`batch_id` INTEGER NOT NULL, " +
                "`position` INTEGER NOT NULL, " +
                "`date` TEXT NOT NULL, " +
                "`amount_minor` INTEGER NOT NULL, " +
                "`is_in` INTEGER NOT NULL, " +
                "`description` TEXT NOT NULL, " +
                "`balance_minor` INTEGER, " +
                "FOREIGN KEY(`batch_id`) REFERENCES `import_batches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_statement_lines_batch_id` ON `statement_lines` (`batch_id`)")
        // Only when missing: a database wound back by hand still has it.
        val has = db.query("PRAGMA table_info(`import_batches`)").use { cursor ->
            val name = cursor.getColumnIndex("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }.any { it == "stored_file" }
        }
        if (!has) db.execSQL("ALTER TABLE `import_batches` ADD COLUMN `stored_file` TEXT")
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
        MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
        MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17,
        MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20,
    )
}
