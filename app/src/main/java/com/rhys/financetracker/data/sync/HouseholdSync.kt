package com.rhys.financetracker.data.sync

import androidx.room.withTransaction
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.backup.BackupFormat
import com.rhys.financetracker.data.backup.BackupManager
import com.rhys.financetracker.data.backup.BackupSerializer
import com.rhys.financetracker.data.backup.optDate
import com.rhys.financetracker.data.backup.optLongOrNull
import com.rhys.financetracker.data.backup.optStringOrNull
import com.rhys.financetracker.data.backup.parentsFirst
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.BudgetLineEntity
import com.rhys.financetracker.data.local.entity.CashPotEntryEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.entity.IncomeChangeEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.ReceiptEntity
import com.rhys.financetracker.data.local.entity.ReceiptItemChoiceEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.SavingsGoalEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.entity.TransactionSplitEntity
import com.rhys.financetracker.domain.model.TransactionType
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
) : SyncConversation.Household {

    /** What one sync did here. */
    data class Outcome(
        val added: Int = 0,
        val updated: Int = 0,
        val deleted: Int = 0,
        /** Receipt pictures the other phone's receipts name: the transfer fetches any not on this phone. */
        val receiptFilesNamed: Set<String> = emptySet(),
    )

    /** Everything this phone holds, for the other phone; [device] names this phone. */
    override suspend fun snapshot(device: String): JSONObject {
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
    override suspend fun adopt(theirs: JSONObject, device: String): AppResult<Outcome> {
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
     * each. [force] takes every record of theirs over ours: for the first
     * sync. All of it goes in or, if anything goes wrong, none of it.
     */
    override suspend fun merge(theirs: JSONObject, device: String): Outcome = merge(theirs, device, force = false)

    private suspend fun merge(theirs: JSONObject, device: String, force: Boolean): Outcome =
        database.withoutTracking { Merge(theirs, device, force).run() }

    /** How one table's rows are read and written. */
    private class Rows<E>(
        val table: String,
        val id: (E) -> Long,
        val uid: (E) -> String,
        val changed: (E) -> Long,
        /** The same row, with this phone's id and the uid both phones settled on. */
        val numbered: (E, Long, String) -> E,
        val insert: suspend (E) -> Long,
        val update: suspend (E) -> Unit,
    )

    /** How a table that can't hold two of one name says so: the name, and what it has to be the only one in. */
    private class Named<E>(val name: (E) -> String, val within: (E) -> Any, val with: (E, String) -> E)

    private inner class Merge(
        private val theirs: JSONObject,
        private val ourDevice: String,
        private val force: Boolean,
    ) {
        private val theirDevice = theirs.optString(KEY_DEVICE)
        private val sql = database.openHelper.writableDatabase
        private var added = 0
        private var updated = 0
        private var deleted = 0

        // What each phone has deleted, by uid, and when.
        private lateinit var deletedHere: Map<String, Long>
        private lateinit var deletedThere: Map<String, Long>

        // Their row ids → ours, table by table.
        private val people = mutableMapOf<Long, Long>()
        private val accounts = mutableMapOf<Long, Long>()
        private val categories = mutableMapOf<Long, Long>()
        private val goals = mutableMapOf<Long, Long>()
        private val rules = mutableMapOf<Long, Long>()
        private val transactions = mutableMapOf<Long, Long>()
        private val lines = mutableMapOf<Long, Long>()

        /** Their payments whose version stands here, by their id: new here, or changed later there. */
        private val theirPaymentsStand = mutableSetOf<Long>()

        private fun <T> read(key: String, parse: (JSONObject) -> T): List<T> =
            serializer.readArray(theirs.optJSONArray(key), parse)

        /** Whether their version of a record is the later one. */
        private fun theirsWins(theirChange: Long, ourChange: Long): Boolean =
            force || theirChange > ourChange || (theirChange == ourChange && theirDevice > ourDevice)

        suspend fun run(): Outcome {
            val db = database
            deletedHere = db.syncDao().deletions().associate { it.uid to it.deletedAt }
            val theirPayments = read(BackupFormat.KEY_TRANSACTIONS, serializer::transactionFromJson)
            val theirAccounts = read(BackupFormat.KEY_ACCOUNTS, serializer::accountFromJson)
            // Deleted here, but the other phone has used it since: it stays.
            val usedSince = theirAccounts.filter { account ->
                val at = deletedHere[account.uid] ?: return@filter false
                theirPayments.any { it.accountId == account.id && it.changedAt > at }
            }.map { it.uid }.toSet()
            usedSince.forEach { forgetDeletion(it) }
            deletedHere = deletedHere - usedSince
            applyDeletions()

            table(
                Rows<PersonEntity>(
                    "people", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.personDao()::insert, db.personDao()::update,
                ),
                incoming = read(BackupFormat.KEY_PEOPLE, serializer::personFromJson),
                local = db.personDao().getAll(), ids = people, place = { it },
                // Both phones added "Sam": the same person.
                bucket = { it.name.lowercase() },
                named = Named({ it.name }, { "" }, { row, name -> row.copy(name = name) }),
            )
            table(
                Rows<AccountEntity>(
                    "accounts", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.accountDao()::insert, db.accountDao()::update,
                ),
                incoming = theirAccounts,
                local = db.accountDao().getAll(), ids = accounts,
                place = { it.copy(personId = it.personId?.let(people::get)) },
                bucket = { Triple(it.name.lowercase(), it.personId, it.type) },
                blend = { winner, loser -> MergeRules.blend(winner, loser) },
            )
            table(
                Rows<CategoryEntity>(
                    "categories", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.categoryDao()::insert, db.categoryDao()::update,
                ),
                // Groups before what's in them, so a category's group is placed first.
                incoming = parentsFirst(read(BackupFormat.KEY_CATEGORIES, serializer::categoryFromJson)),
                local = db.categoryDao().getAll(), ids = categories,
                place = { it.copy(parentId = it.parentId?.let(categories::get)) },
                bucket = { it.name.lowercase() to it.kind },
                named = Named({ it.name }, { it.kind }, { row, name -> row.copy(name = name) }),
            )
            table(
                Rows<SavingsGoalEntity>(
                    "savings_goals", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.savingsGoalDao()::insert, db.savingsGoalDao()::update,
                ),
                incoming = read(BackupFormat.KEY_GOALS, serializer::goalFromJson),
                local = db.savingsGoalDao().getAll(), ids = goals,
                place = { it.copy(accountId = it.accountId?.let(accounts::get), personId = it.personId?.let(people::get)) },
                bucket = { it.name.lowercase() to it.personId },
            )
            table(
                Rows<RecurringRuleEntity>(
                    "recurring_rules", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.recurringRuleDao()::insert, db.recurringRuleDao()::update,
                ),
                incoming = read(BackupFormat.KEY_RECURRING, serializer::recurringFromJson),
                local = db.recurringRuleDao().getAll(), ids = rules,
                place = { rule ->
                    accounts[rule.accountId]?.let { account ->
                        rule.copy(
                            accountId = account,
                            transferAccountId = rule.transferAccountId?.let(accounts::get),
                            categoryId = rule.categoryId?.let(categories::get),
                            personId = rule.personId?.let(people::get),
                            savingsGoalId = rule.savingsGoalId?.let(goals::get),
                        )
                    }
                },
                bucket = { listOf(it.name.lowercase(), it.accountId, it.type, it.frequency) },
                blend = { winner, loser -> MergeRules.blend(winner, loser) },
            )
            mergePayments(theirPayments)
            mergeReceipts()
            table(
                Rows<CashPotEntryEntity>(
                    "cash_pot_entries", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.cashPotDao()::insert, db.cashPotDao()::update,
                ),
                incoming = read(BackupFormat.KEY_CASH_POT, serializer::cashPotEntryFromJson),
                local = db.cashPotDao().getAll(), ids = mutableMapOf(), place = { it },
            )
            table(
                Rows<IncomeChangeEntity>(
                    "income_changes", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.incomeChangeDao()::insert, db.incomeChangeDao()::update,
                ),
                incoming = read(BackupFormat.KEY_INCOME_CHANGES, serializer::incomeChangeFromJson),
                local = db.incomeChangeDao().getAll(), ids = mutableMapOf(),
                place = { change -> people[change.personId]?.let { change.copy(personId = it) } },
                bucket = { Triple(it.personId, it.effectiveDate, it.newGrossMinor to it.newNetMinor) },
            )
            mergeBudget()
            mergeItemChoices()

            val named = serializer.readArray(theirs.optJSONArray(KEY_RECEIPTS), ::receiptFromJson).map { it.fileName }.toSet()
            return Outcome(
                added = added,
                updated = updated,
                deleted = deleted,
                receiptFilesNamed = db.receiptDao().getAll().map { it.fileName }.filter { it in named }.toSet(),
            )
        }

        private suspend fun mergePayments(incoming: List<TransactionEntity>) {
            val db = database
            val theirSplits = read(BackupFormat.KEY_SPLITS, serializer::splitFromJson).groupBy { it.transactionId }
            val ourSplits = db.splitDao().getAll().groupBy { it.transactionId }
            table(
                Rows<TransactionEntity>(
                    "transactions", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    db.transactionDao()::insert, db.transactionDao()::update,
                ),
                incoming = incoming,
                local = db.transactionDao().getAll(), ids = transactions,
                place = { payment ->
                    accounts[payment.accountId]?.let { account ->
                        payment.copy(
                            accountId = account,
                            transferAccountId = payment.transferAccountId?.let(accounts::get),
                            categoryId = payment.categoryId?.let(categories::get),
                            personId = payment.personId?.let(people::get),
                            recurringRuleId = payment.recurringRuleId?.let(rules::get),
                            savingsGoalId = payment.savingsGoalId?.let(goals::get),
                            importHash = fingerprintHere(payment, account),
                        )
                    }
                },
                bucket = { Triple(it.accountId, it.amountMinor, it.type) },
                rank = MergeRules::samePayment,
                blend = { winner, loser -> MergeRules.blend(winner, loser) },
                // Its breakdown goes with it: the later version's, unless that
                // one never had one and the other does.
                parts = { theirRow, ourRow, ourId, theirsStand ->
                    if (theirsStand) theirPaymentsStand += theirRow.id
                    fun bare(parts: List<TransactionSplitEntity>) = parts.sortedBy { it.position }.map { it.copy(id = 0, transactionId = ourId) }
                    val there = bare(theirSplits[theirRow.id].orEmpty().map { it.copy(categoryId = it.categoryId?.let(categories::get)) })
                    val here = bare(ourRow?.let { ourSplits[it.id] }.orEmpty())
                    val goneThere = (SyncTriggers.BREAKDOWN + theirRow.uid) in deletedThere
                    val goneHere = ourRow != null && (SyncTriggers.BREAKDOWN + ourRow.uid) in deletedHere
                    val stands = when {
                        force -> there
                        theirsStand -> there.ifEmpty { if (goneThere) there else here }
                        else -> here.ifEmpty { if (goneHere) here else there }
                    }
                    if (stands != here) {
                        db.splitDao().deleteFor(ourId)
                        if (stands.isNotEmpty()) db.splitDao().insertAll(stands)
                    }
                    if (stands.isNotEmpty()) {
                        forgetDeletion(SyncTriggers.BREAKDOWN + theirRow.uid)
                        ourRow?.let { forgetDeletion(SyncTriggers.BREAKDOWN + it.uid) }
                    }
                },
            )
        }

        /**
         * [payment]'s fingerprint as this phone would make it. It has the
         * account's number in it, and an account added since pairing has a
         * different number here: kept as it was, the same statement would
         * come in twice, or match a payment on another account.
         */
        private fun fingerprintHere(payment: TransactionEntity, account: Long): String? {
            val hash = payment.importHash ?: return null
            if (account == payment.accountId || hash.startsWith("live:")) return hash
            val type = TransactionType.entries.firstOrNull { type ->
                TransactionFingerprint.of(payment.accountId, payment.date, payment.amountMinor, type, payment.description) == hash
            } ?: return hash
            return TransactionFingerprint.of(account, payment.date, payment.amountMinor, type, payment.description)
        }

        /** Receipts, by their picture: both phones' together, each on the payment the later change puts it on. */
        private suspend fun mergeReceipts() {
            val dao = database.receiptDao()
            fun gone(receipt: ReceiptEntity, deletions: Map<String, Long>) =
                (deletions[SyncTriggers.RECEIPT + receipt.fileName] ?: 0L) >= receipt.addedAt
            val ours = dao.getAll()
            ours.filter { gone(it, deletedThere) }.forEach { dao.delete(it) }
            val here = ours.filterNot { gone(it, deletedThere) }.associateBy { it.fileName }
            serializer.readArray(theirs.optJSONArray(KEY_RECEIPTS), ::receiptFromJson).distinctBy { it.fileName }.forEach { receipt ->
                val payment = transactions[receipt.transactionId] ?: return@forEach
                if (!force && gone(receipt, deletedHere)) return@forEach
                val mine = here[receipt.fileName]
                if (mine == null) {
                    dao.insert(receipt.copy(id = 0, transactionId = payment))
                } else if (mine.transactionId != payment && receipt.transactionId in theirPaymentsStand) {
                    dao.moveTo(listOf(mine.id), payment)
                }
            }
        }

        private suspend fun mergeBudget() {
            val dao = database.budgetDao()
            val theirChanges = read(BackupFormat.KEY_BUDGET_CHANGES, serializer::budgetChangeFromJson).groupBy { it.lineId }
            val theirShares = read(BackupFormat.KEY_BUDGET_SHARES, serializer::budgetShareFromJson).groupBy { it.lineId }
            table(
                Rows<BudgetLineEntity>(
                    "budget_lines", { it.id }, { it.uid }, { it.changedAt }, { row, id, uid -> row.copy(id = id, uid = uid) },
                    dao::insertLine, dao::updateLine,
                ),
                incoming = read(BackupFormat.KEY_BUDGET_LINES, serializer::budgetLineFromJson),
                local = dao.getLines(), ids = lines,
                place = { it.copy(categoryId = it.categoryId?.let(categories::get), accountId = it.accountId?.let(accounts::get)) },
                bucket = { Triple(it.name.lowercase(), it.categoryId, it.accountId) },
                // Its shares and month-by-month changes come with it.
                parts = { theirRow, ourRow, ourId, theirsStand ->
                    // The same change on both already: nothing to bring.
                    if (theirsStand && (ourRow == null || theirRow.changedAt != ourRow.changedAt || force)) {
                        sql.execSQL("DELETE FROM budget_changes WHERE line_id = ?", arrayOf<Any>(ourId))
                        sql.execSQL("DELETE FROM budget_shares WHERE line_id = ?", arrayOf<Any>(ourId))
                        theirChanges[theirRow.id].orEmpty().takeIf { it.isNotEmpty() }?.let { changes ->
                            dao.insertChanges(changes.map { it.copy(lineId = ourId) })
                        }
                        theirShares[theirRow.id].orEmpty()
                            .mapNotNull { share -> people[share.personId]?.let { share.copy(lineId = ourId, personId = it) } }
                            .takeIf { it.isNotEmpty() }?.let { dao.insertShares(it) }
                    }
                },
            )
        }

        /**
         * One table's rows. A row of theirs is matched to ours by uid, or
         * failing that by being the same thing made on both phones apart:
         * alike in [bucket], and [rank] says how surely. Then the later of
         * the two stands, with what [blend] keeps of the other. [place] turns
         * their ids into ours, or gives null when the row can't be placed
         * (its account is gone here); [parts] brings what belongs to a row.
         */
        private suspend fun <E : Any> table(
            rows: Rows<E>,
            incoming: List<E>,
            local: List<E>,
            ids: MutableMap<Long, Long>,
            place: (E) -> E?,
            bucket: ((E) -> Any?)? = null,
            rank: (E, E) -> Long? = { _, _ -> 0L },
            blend: (winner: E, loser: E) -> E = { winner, _ -> winner },
            named: Named<E>? = null,
            parts: suspend (theirs: E, ours: E?, ourId: Long, theirsStand: Boolean) -> Unit = { _, _, _, _ -> },
        ) {
            // Deleted here since they last changed it: gone, and nothing's twin.
            val alive = incoming.filterNot { row -> !force && (deletedHere[rows.uid(row)] ?: -1L) >= rows.changed(row) }
            val byUid = local.associateBy(rows.uid)
            val theirUids = alive.map(rows.uid).toSet()
            val twins = if (bucket == null) {
                emptyMap()
            } else {
                // As this phone numbers things, so the two can be compared.
                val placed = alive.filter { rows.uid(it) !in byUid }.mapNotNull(place)
                MergeRules.pairs(placed, local.filter { rows.uid(it) !in theirUids }, rows.uid, bucket, rank)
                    .entries.associate { (theirRow, ourRow) -> rows.uid(theirRow) to ourRow }
            }
            fun oursFor(row: E): E? = byUid[rows.uid(row)] ?: twins[rows.uid(row)]
            fun settled(row: E, ours: E?) = ours?.let { if (rows.uid(it) == rows.uid(row)) rows.uid(it) else MergeRules.settledUid(rows.uid(row), rows.uid(it)) } ?: rows.uid(row)

            val names = named?.let { settleNames(rows, it, alive, local, ::oursFor, ::settled) }.orEmpty()

            for (row in alive) {
                val ours = oursFor(row)
                // Known here whether or not theirs is taken: their rows that
                // point at it point at ours.
                if (ours != null) ids[rows.id(row)] = rows.id(ours)
                val placed = place(row) ?: continue
                val uid = settled(row, ours)
                fun finished(version: E, id: Long): E =
                    rows.numbered(version, id, uid).let { done -> names[uid]?.let { named!!.with(done, it) } ?: done }
                if (ours == null) {
                    val ourId = rows.insert(finished(placed, 0L))
                    ids[rows.id(row)] = ourId
                    forgetDeletion(uid)
                    added++
                    parts(row, null, ourId, true)
                } else {
                    val theirsStand = theirsWins(rows.changed(row), rows.changed(ours))
                    val stands = when {
                        force -> placed
                        theirsStand -> blend(placed, ours)
                        else -> blend(ours, placed)
                    }
                    val done = finished(stands, rows.id(ours))
                    if (done != ours) {
                        rows.update(done)
                        updated++
                    }
                    parts(row, ours, rows.id(ours), theirsStand)
                }
            }
            // One of ours that the other phone doesn't have, giving up its name.
            named?.let { n ->
                local.filter { ours -> alive.none { oursFor(it) == ours } }.forEach { ours ->
                    names[rows.uid(ours)]?.let { rows.update(n.with(ours, it)) }
                }
            }
        }

        /**
         * New names, by uid, for rows that would otherwise share one a table
         * can hold only once — a category renamed here to what another was
         * renamed to there. Names about to be given up are cleared first, so
         * two rows can swap.
         */
        private fun <E : Any> settleNames(
            rows: Rows<E>,
            named: Named<E>,
            incoming: List<E>,
            local: List<E>,
            oursFor: (E) -> E?,
            settled: (E, E?) -> String,
        ): Map<String, String> {
            val paired = incoming.mapNotNull(oursFor).map(rows.id).toSet()
            // Every row there will be: its uid, its name, and what it shares a name within.
            val final = incoming.map { row ->
                val ours = oursFor(row)
                val stands = if (ours == null || theirsWins(rows.changed(row), rows.changed(ours))) row else ours
                Triple(settled(row, ours), named.name(stands), named.within(stands))
            } + local.filter { rows.id(it) !in paired }.map { Triple(rows.uid(it), named.name(it), named.within(it)) }
            val changes = final.groupBy { it.third }.values.flatMap { group ->
                MergeRules.renamed(group.map { it.first to it.second }).entries
            }.associate { it.key to it.value }

            val finalNames = final.associate { it.first to (changes[it.first] ?: it.second) }
            incoming.mapNotNull { row -> oursFor(row)?.let { settled(row, it) to it } }
                .plus(local.filter { rows.id(it) !in paired }.map { rows.uid(it) to it })
                .filter { (uid, ours) -> finalNames[uid] != named.name(ours) }
                .forEach { (uid, ours) ->
                    sql.execSQL("UPDATE `${rows.table}` SET name = ? WHERE id = ?", arrayOf<Any>("~$uid", rows.id(ours)))
                }
            return changes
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

        /**
         * What they deleted after it last changed here goes here too, before
         * anything is brought in. Noted here as well, so a bill's payment
         * they deleted isn't added again. The first sync only notes it.
         */
        private fun applyDeletions() {
            val list = theirs.optJSONArray(KEY_DELETIONS)
            val there = mutableMapOf<String, Long>()
            for (i in 0 until (list?.length() ?: 0)) {
                val d = list?.optJSONObject(i) ?: continue
                val uid = d.optString("uid").takeIf { it.isNotBlank() } ?: continue
                val table = d.optString("table")
                val at = d.optLong("at", 0L)
                there[uid] = at
                if (force) {
                    note(uid, table, at)
                    continue
                }
                val (from, key, value) = when (table) {
                    "receipt_item_choices" -> Triple(table, "item_key", uid.removePrefix("choice:"))
                    in SyncTriggers.SYNCED_TABLES -> Triple(table, "uid", uid)
                    // A breakdown or a receipt: seen to with its payment.
                    else -> {
                        note(uid, table, at)
                        continue
                    }
                }
                val ourChange = number("SELECT changed_at FROM `$from` WHERE `$key` = ?", value)
                // An account used here since they deleted it stays, with all its payments.
                val used = if (table != "accounts" || ourChange == null) {
                    null
                } else {
                    number("SELECT MAX(changed_at) FROM transactions WHERE account_id = (SELECT id FROM accounts WHERE uid = ?)", value)
                }
                if (ourChange != null && maxOf(ourChange, used ?: 0L) > at) continue
                if (ourChange != null) {
                    sql.execSQL("DELETE FROM `$from` WHERE `$key` = ?", arrayOf<Any>(value))
                    deleted++
                }
                note(uid, table, at)
            }
            deletedThere = there
        }

        private fun number(query: String, value: String): Long? = sql.query(query, arrayOf<Any>(value)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }

        /** Keeps the later date if both deleted it. */
        private fun note(uid: String, table: String, at: Long) {
            sql.execSQL("INSERT OR IGNORE INTO deleted_records (uid, table_name, deleted_at) VALUES (?, ?, ?)", arrayOf<Any>(uid, table, at))
            sql.execSQL("UPDATE deleted_records SET deleted_at = MAX(deleted_at, ?) WHERE uid = ?", arrayOf<Any>(at, uid))
        }

        private fun forgetDeletion(uid: String) = sql.execSQL("DELETE FROM deleted_records WHERE uid = ?", arrayOf<Any>(uid))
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
