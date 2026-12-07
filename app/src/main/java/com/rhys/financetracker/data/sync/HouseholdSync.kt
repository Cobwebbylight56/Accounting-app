package com.rhys.financetracker.data.sync

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.backup.BackupFormat
import com.rhys.financetracker.data.backup.BackupManager
import com.rhys.financetracker.data.backup.BackupSerializer
import com.rhys.financetracker.data.backup.optDate
import com.rhys.financetracker.data.backup.optLongOrNull
import com.rhys.financetracker.data.backup.optStringOrNull
import com.rhys.financetracker.data.backup.parentsFirst
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.local.entity.ReceiptEntity
import com.rhys.financetracker.data.local.entity.ReceiptItemChoiceEntity
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONArray
import org.json.JSONObject

/**
 * Two phones holding one household.
 *
 * Each phone sends the other everything it has — [snapshot]: a backup, with
 * each record's uid and when it last changed, the receipts and what's been
 * deleted — and each [merge]s in what it's sent. A record changed more
 * recently on the other phone takes the other phone's version; one deleted
 * there after it last changed here is deleted here. Since both phones apply
 * the same rule to the same two sets, they come out the same.
 *
 * The first time, one phone takes the other's household whole ([adopt]),
 * so the two start from one set of people, accounts and categories rather
 * than two that happen to share names.
 */
@Singleton
class HouseholdSync @Inject constructor(
    private val database: AppDatabase,
    private val serializer: BackupSerializer,
    private val backupManager: BackupManager,
) {

    /** What one sync did here. */
    data class Outcome(
        val added: Int = 0,
        val updated: Int = 0,
        val deleted: Int = 0,
        /** Receipt pictures the other phone's receipts name: the transfer fetches any not on this phone. */
        val receiptFilesNamed: Set<String> = emptySet(),
    )

    /** Everything this phone holds, for the other phone; [device] names this phone. */
    suspend fun snapshot(device: String): JSONObject {
        val backup = backupManager.buildBackupJson()
        return database.withTransaction {
            backup.apply {
                put(KEY_DEVICE, device)
                put(KEY_RECEIPTS, JSONArray().apply { database.receiptDao().getAll().forEach { put(receiptToJson(it)) } })
                put(KEY_CHOICES, JSONArray().apply { database.splitDao().itemChoices().forEach { put(choiceToJson(it)) } })
                put(
                    KEY_DELETIONS,
                    JSONArray().apply {
                        database.syncDao().deletions().forEach { d ->
                            put(JSONObject().put("uid", d.uid).put("table", d.tableName).put("at", d.deletedAt))
                        }
                    },
                )
            }
        }
    }

    /**
     * The first sync: this phone's household is replaced by the other's.
     * A copy of what was here is kept first, as for any restore, so it can
     * be put back from Backup and restore.
     */
    suspend fun adopt(theirs: JSONObject, device: String): AppResult<Outcome> {
        return when (val replaced = backupManager.replaceWith(theirs)) {
            is AppResult.Failure -> replaced
            // The restore keeps ids, uids and dates; the receipts and item
            // choices, which backups don't carry, come over with a forced merge.
            is AppResult.Success -> AppResult.Success(merge(theirs, device, force = true))
        }
    }

    /**
     * The other phone's changes, written in here. [device] names this phone,
     * to settle a change made on both in the same millisecond the same way on
     * each. [force] takes every record of theirs over ours: for the first sync.
     */
    suspend fun merge(theirs: JSONObject, device: String, force: Boolean = false): Outcome =
        database.withoutTracking { Merge(theirs, device, force).run() }

    private inner class Merge(
        private val theirs: JSONObject,
        private val ourDevice: String,
        private val force: Boolean,
    ) {
        private val theirDevice = theirs.optString(KEY_DEVICE)
        private var added = 0
        private var updated = 0
        private var deleted = 0
        private lateinit var deletedHere: Map<String, Long>

        // Their row ids → ours, table by table.
        private val people = mutableMapOf<Long, Long>()
        private val accounts = mutableMapOf<Long, Long>()
        private val categories = mutableMapOf<Long, Long>()
        private val goals = mutableMapOf<Long, Long>()
        private val rules = mutableMapOf<Long, Long>()
        private val transactions = mutableMapOf<Long, Long>()
        private val lines = mutableMapOf<Long, Long>()

        private fun <T> read(key: String, parse: (JSONObject) -> T): List<T> =
            serializer.readArray(theirs.optJSONArray(key), parse)

        /** Whether their version of a record replaces ours. */
        private fun theirsWins(theirChange: Long, ourChange: Long): Boolean =
            force || theirChange > ourChange || (theirChange == ourChange && theirDevice > ourDevice)

        suspend fun run(): Outcome {
            deletedHere = database.syncDao().deletions().associate { it.uid to it.deletedAt }
            val db = database

            table(
                incoming = read(BackupFormat.KEY_PEOPLE, serializer::personFromJson),
                local = db.personDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = people,
                // Both phones added "Sam": the same person.
                sameAs = { theirs, ours -> ours.firstOrNull { it.name.equals(theirs.name, ignoreCase = true) } },
                place = { it },
                write = { row, ourId ->
                    if (ourId == null) db.personDao().insert(row.copy(id = 0)) else ourId.also { db.personDao().update(row.copy(id = ourId)) }
                },
            )
            table(
                incoming = read(BackupFormat.KEY_ACCOUNTS, serializer::accountFromJson),
                local = db.accountDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = accounts,
                place = { it.copy(personId = it.personId?.let(people::get)) },
                write = { row, ourId ->
                    if (ourId == null) db.accountDao().insert(row.copy(id = 0)) else ourId.also { db.accountDao().update(row.copy(id = ourId)) }
                },
            )
            table(
                // Groups before what's in them, so a category's group is placed first.
                incoming = parentsFirst(read(BackupFormat.KEY_CATEGORIES, serializer::categoryFromJson)),
                local = db.categoryDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = categories,
                sameAs = { theirs, ours -> ours.firstOrNull { it.kind == theirs.kind && it.name.equals(theirs.name, ignoreCase = true) } },
                place = { it.copy(parentId = it.parentId?.let(categories::get)) },
                write = { row, ourId ->
                    if (ourId == null) db.categoryDao().insert(row.copy(id = 0)) else ourId.also { db.categoryDao().update(row.copy(id = ourId)) }
                },
            )
            table(
                incoming = read(BackupFormat.KEY_GOALS, serializer::goalFromJson),
                local = db.savingsGoalDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = goals,
                place = { it.copy(accountId = it.accountId?.let(accounts::get), personId = it.personId?.let(people::get)) },
                write = { row, ourId ->
                    if (ourId == null) db.savingsGoalDao().insert(row.copy(id = 0)) else ourId.also { db.savingsGoalDao().update(row.copy(id = ourId)) }
                },
            )
            table(
                incoming = read(BackupFormat.KEY_RECURRING, serializer::recurringFromJson),
                local = db.recurringRuleDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = rules,
                place = { rule ->
                    val account = accounts[rule.accountId] ?: return@table null
                    rule.copy(
                        accountId = account,
                        transferAccountId = rule.transferAccountId?.let(accounts::get),
                        categoryId = rule.categoryId?.let(categories::get),
                        personId = rule.personId?.let(people::get),
                        savingsGoalId = rule.savingsGoalId?.let(goals::get),
                    )
                },
                write = { row, ourId ->
                    if (ourId == null) db.recurringRuleDao().insert(row.copy(id = 0)) else ourId.also { db.recurringRuleDao().update(row.copy(id = ourId)) }
                },
            )

            val theirSplits = read(BackupFormat.KEY_SPLITS, serializer::splitFromJson).groupBy { it.transactionId }
            val theirReceipts = serializer.readArray(theirs.optJSONArray(KEY_RECEIPTS), ::receiptFromJson).groupBy { it.transactionId }
            table(
                incoming = read(BackupFormat.KEY_TRANSACTIONS, serializer::transactionFromJson),
                local = db.transactionDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = transactions,
                // The same statement brought in on both phones: the same payments.
                sameAs = { theirs, ours -> theirs.importHash?.let { hash -> ours.firstOrNull { it.importHash == hash } } },
                place = { payment ->
                    val account = accounts[payment.accountId] ?: return@table null
                    payment.copy(
                        accountId = account,
                        transferAccountId = payment.transferAccountId?.let(accounts::get),
                        categoryId = payment.categoryId?.let(categories::get),
                        personId = payment.personId?.let(people::get),
                        recurringRuleId = payment.recurringRuleId?.let(rules::get),
                        savingsGoalId = payment.savingsGoalId?.let(goals::get),
                    )
                },
                write = { row, ourId ->
                    if (ourId == null) db.transactionDao().insert(row.copy(id = 0)) else ourId.also { db.transactionDao().update(row.copy(id = ourId)) }
                },
                // Its breakdown and receipts come with it.
                taken = { theirId, ourId ->
                    val sql = db.openHelper.writableDatabase
                    sql.execSQL("DELETE FROM transaction_splits WHERE transaction_id = ?", arrayOf<Any>(ourId))
                    sql.execSQL("DELETE FROM receipts WHERE transaction_id = ?", arrayOf<Any>(ourId))
                    theirSplits[theirId].orEmpty().takeIf { it.isNotEmpty() }?.let { parts ->
                        db.splitDao().insertAll(parts.map { it.copy(id = 0, transactionId = ourId, categoryId = it.categoryId?.let(categories::get)) })
                    }
                    theirReceipts[theirId].orEmpty().forEach { db.receiptDao().insert(it.copy(id = 0, transactionId = ourId)) }
                },
            )
            table(
                incoming = read(BackupFormat.KEY_CASH_POT, serializer::cashPotEntryFromJson),
                local = db.cashPotDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = mutableMapOf(),
                place = { it },
                write = { row, ourId ->
                    if (ourId == null) db.cashPotDao().insert(row.copy(id = 0)) else ourId.also { db.cashPotDao().update(row.copy(id = ourId)) }
                },
            )
            table(
                incoming = read(BackupFormat.KEY_INCOME_CHANGES, serializer::incomeChangeFromJson),
                local = db.incomeChangeDao().getAll(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = mutableMapOf(),
                place = { change -> people[change.personId]?.let { change.copy(personId = it) } },
                write = { row, ourId ->
                    if (ourId == null) db.incomeChangeDao().insert(row.copy(id = 0)) else ourId.also { db.incomeChangeDao().update(row.copy(id = ourId)) }
                },
            )

            val theirChanges = read(BackupFormat.KEY_BUDGET_CHANGES, serializer::budgetChangeFromJson).groupBy { it.lineId }
            val theirShares = read(BackupFormat.KEY_BUDGET_SHARES, serializer::budgetShareFromJson).groupBy { it.lineId }
            table(
                incoming = read(BackupFormat.KEY_BUDGET_LINES, serializer::budgetLineFromJson),
                local = db.budgetDao().getLines(),
                uid = { it.uid }, changed = { it.changedAt }, id = { it.id }, ids = lines,
                place = { it.copy(categoryId = it.categoryId?.let(categories::get), accountId = it.accountId?.let(accounts::get)) },
                write = { row, ourId ->
                    if (ourId == null) db.budgetDao().insertLine(row.copy(id = 0)) else ourId.also { db.budgetDao().updateLine(row.copy(id = ourId)) }
                },
                // Its shares and month-by-month changes come with it.
                taken = { theirId, ourId ->
                    val sql = db.openHelper.writableDatabase
                    sql.execSQL("DELETE FROM budget_changes WHERE line_id = ?", arrayOf<Any>(ourId))
                    sql.execSQL("DELETE FROM budget_shares WHERE line_id = ?", arrayOf<Any>(ourId))
                    theirChanges[theirId].orEmpty().takeIf { it.isNotEmpty() }?.let { changes ->
                        db.budgetDao().insertChanges(changes.map { it.copy(lineId = ourId) })
                    }
                    theirShares[theirId].orEmpty()
                        .mapNotNull { share -> people[share.personId]?.let { share.copy(lineId = ourId, personId = it) } }
                        .takeIf { it.isNotEmpty() }?.let { db.budgetDao().insertShares(it) }
                },
            )

            mergeItemChoices()
            applyDeletions()

            val haveFiles = db.receiptDao().getAll().map { it.fileName }.toSet()
            return Outcome(
                added = added,
                updated = updated,
                deleted = deleted,
                receiptFilesNamed = theirReceipts.values.flatten().map { it.fileName }.filter { it in haveFiles }.toSet(),
            )
        }

        /**
         * One table's rows. A row of theirs is matched to ours by uid, or
         * failing that by [sameAs] (made on both phones apart); then the
         * newer of the two stands. [place] turns their ids into ours, or says
         * the row can't be placed (its account is gone here); [write] inserts
         * (no id of ours) or overwrites; [taken] brings a row's parts with it.
         */
        private suspend fun <E> table(
            incoming: List<E>,
            local: List<E>,
            uid: (E) -> String,
            changed: (E) -> Long,
            id: (E) -> Long,
            ids: MutableMap<Long, Long>,
            sameAs: (E, List<E>) -> E? = { _, _ -> null },
            place: (E) -> E?,
            write: suspend (E, Long?) -> Long,
            taken: suspend (theirId: Long, ourId: Long) -> Unit = { _, _ -> },
        ) {
            val byUid = local.associateBy(uid).toMutableMap()
            val theirUids = incoming.map(uid).toSet()
            // Ours that no row of theirs is already: free to be matched by sameAs.
            val unmatched = local.filter { uid(it) !in theirUids }.toMutableList()
            for (row in incoming) {
                var ours = byUid[uid(row)]
                // Matched by name rather than uid: the uid both phones settle on.
                var settled: String? = null
                if (ours == null) {
                    sameAs(row, unmatched)?.let { match ->
                        unmatched.remove(match)
                        // From now on one record, under one uid: the lower
                        // of the two, so both phones pick the same one.
                        val chosen = minOf(uid(row), uid(match))
                        settled = chosen
                        if (chosen != uid(match)) takeUid(match, chosen, id)
                        ours = match
                    }
                }
                val existing = ours
                // Known here whether or not theirs is taken: their rows that
                // point at it point at ours.
                if (existing != null) ids[id(row)] = id(existing)
                val placed = place(row) ?: continue
                try {
                    if (existing == null) {
                        val deletedAt = deletedHere[uid(row)]
                        // Deleted here since they last changed it.
                        if (!force && deletedAt != null && deletedAt >= changed(row)) continue
                        val ourId = write(placed, null)
                        ids[id(row)] = ourId
                        added++
                        taken(id(row), ourId)
                    } else {
                        if (theirsWins(changed(row), changed(existing))) {
                            write(placed, id(existing))
                            // Their version carries their uid: put back the settled one.
                            settled?.let { takeUid(existing, it, id) }
                            updated++
                            taken(id(row), id(existing))
                        }
                    }
                } catch (clash: SQLiteConstraintException) {
                    // A name both phones now use for different things: left
                    // as it is here rather than failing the whole sync.
                }
            }
        }

        private fun <E> takeUid(ours: E, newUid: String, id: (E) -> Long) {
            val table = when (ours) {
                is com.rhys.financetracker.data.local.entity.PersonEntity -> "people"
                is com.rhys.financetracker.data.local.entity.CategoryEntity -> "categories"
                is com.rhys.financetracker.data.local.entity.TransactionEntity -> "transactions"
                else -> return
            }
            database.openHelper.writableDatabase.execSQL("UPDATE `$table` SET uid = ? WHERE id = ?", arrayOf<Any>(newUid, id(ours)))
        }

        private suspend fun mergeItemChoices() {
            val ours = database.splitDao().itemChoices().associateBy { it.itemKey }
            val wanted = serializer.readArray(theirs.optJSONArray(KEY_CHOICES), ::choiceFromJson).mapNotNull { choice ->
                val category = categories[choice.categoryId] ?: return@mapNotNull null
                val mine = ours[choice.itemKey]
                val deletedAt = deletedHere["choice:" + choice.itemKey]
                when {
                    mine == null && !force && deletedAt != null && deletedAt >= choice.changedAt -> null
                    mine == null || theirsWins(choice.changedAt, mine.changedAt) -> choice.copy(categoryId = category)
                    else -> null
                }
            }
            if (wanted.isNotEmpty()) database.splitDao().rememberItems(wanted)
        }

        /** What they deleted after it last changed here goes here too. */
        private fun applyDeletions() {
            if (force) return
            val sql = database.openHelper.writableDatabase
            val deletions = theirs.optJSONArray(KEY_DELETIONS) ?: return
            for (i in 0 until deletions.length()) {
                val d = deletions.optJSONObject(i) ?: continue
                val uid = d.optString("uid").takeIf { it.isNotBlank() } ?: continue
                val table = d.optString("table")
                val at = d.optLong("at", 0L)
                val (from, key, value) = when (table) {
                    "receipt_item_choices" -> Triple(table, "item_key", uid.removePrefix("choice:"))
                    in SyncTriggers.SYNCED_TABLES -> Triple(table, "uid", uid)
                    else -> continue
                }
                val ourChange = sql.query("SELECT changed_at FROM `$from` WHERE `$key` = ?", arrayOf<Any>(value)).use { c ->
                    if (c.moveToFirst()) c.getLong(0) else null
                }
                if (ourChange != null && ourChange <= at) {
                    sql.execSQL("DELETE FROM `$from` WHERE `$key` = ?", arrayOf<Any>(value))
                    deleted++
                }
                // Noted here too, keeping the later date if both deleted it.
                sql.execSQL("INSERT OR IGNORE INTO deleted_records (uid, table_name, deleted_at) VALUES (?, ?, ?)", arrayOf<Any>(uid, table, at))
                sql.execSQL("UPDATE deleted_records SET deleted_at = MAX(deleted_at, ?) WHERE uid = ?", arrayOf<Any>(at, uid))
            }
        }
    }

    private fun receiptToJson(receipt: ReceiptEntity): JSONObject = JSONObject().apply {
        put("id", receipt.id)
        put("transactionId", receipt.transactionId)
        put("fileName", receipt.fileName)
        putOpt("shop", receipt.shop)
        putOpt("totalMinor", receipt.totalMinor)
        putOpt("receiptDate", receipt.receiptDate?.toString())
        putOpt("readText", receipt.readText)
        put("addedAt", receipt.addedAt)
    }

    private fun receiptFromJson(json: JSONObject): ReceiptEntity = ReceiptEntity(
        id = json.optLong("id", 0L),
        transactionId = json.optLong("transactionId", 0L),
        fileName = json.optString("fileName"),
        shop = json.optStringOrNull("shop"),
        totalMinor = json.optLongOrNull("totalMinor"),
        receiptDate = json.optDate("receiptDate"),
        readText = json.optStringOrNull("readText"),
        addedAt = json.optLong("addedAt", System.currentTimeMillis()),
    )

    private fun choiceToJson(choice: ReceiptItemChoiceEntity): JSONObject =
        JSONObject().put("itemKey", choice.itemKey).put("categoryId", choice.categoryId).put("changedAt", choice.changedAt)

    private fun choiceFromJson(json: JSONObject): ReceiptItemChoiceEntity = ReceiptItemChoiceEntity(
        itemKey = json.optString("itemKey"),
        categoryId = json.optLong("categoryId", 0L),
        changedAt = json.optLong("changedAt", 0L),
    )

    companion object {
        const val KEY_DEVICE = "syncDevice"
        const val KEY_RECEIPTS = "receipts"
        const val KEY_CHOICES = "receiptItemChoices"
        const val KEY_DELETIONS = "deletions"
    }
}
