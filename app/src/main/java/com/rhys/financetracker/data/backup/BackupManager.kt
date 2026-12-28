package com.rhys.financetracker.data.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import com.rhys.financetracker.data.sync.withoutTracking
import com.rhys.financetracker.BuildConfig
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.result.runCatchingApp
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.repository.SeedRepository
import com.rhys.financetracker.domain.model.CategoryKind
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Backup, restore and database export.
 *
 * Backups are written through the Storage Access Framework, so they land
 * wherever the user chooses — including Google Drive, OneDrive or Dropbox if
 * those apps are installed, which is how "cloud backup" is supported without
 * the app holding anyone's cloud credentials.
 *
 * A restore **replaces** the current data.  A safety copy of what was there
 * is written into the app's own storage first, so a restore of the wrong file
 * can be undone ([undoRestore]).
 */
@Singleton
class BackupManager @Inject constructor(
    private val context: Context,
    private val database: AppDatabase,
    private val serializer: BackupSerializer,
    private val seedRepository: SeedRepository,
    private val settingsRepository: com.rhys.financetracker.data.prefs.SettingsRepository,
    @com.rhys.financetracker.di.IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    private companion object {
        val FILE_TIMESTAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

        /** How long "Undo the restore" stays possible. */
        const val UNDO_KEPT_MILLIS = 7L * 24 * 60 * 60 * 1000
    }

    /**
     * Builds the backup document. Public so tests can inspect it without
     * touching files. Read in one transaction, so a payment saved while the
     * 2am backup runs can't leave a row pointing at an account the file lacks.
     */
    suspend fun buildBackupJson(): JSONObject = withContext(ioDispatcher) {
        database.withTransaction { buildBackupJsonNow() }
    }

    private suspend fun buildBackupJsonNow(): JSONObject =
        JSONObject().apply {
            put(BackupFormat.KEY_FORMAT_VERSION, BackupFormat.FORMAT_VERSION)
            put(BackupFormat.KEY_APP_VERSION, BuildConfig.VERSION_NAME)
            put(BackupFormat.KEY_CREATED_AT, System.currentTimeMillis())
            put(BackupFormat.KEY_DATABASE_VERSION, AppDatabase.DATABASE_VERSION)

            put(
                BackupFormat.KEY_PEOPLE,
                serializer.writeArray(database.personDao().getAll(), serializer::personToJson),
            )
            put(
                BackupFormat.KEY_ACCOUNTS,
                serializer.writeArray(database.accountDao().getAll(), serializer::accountToJson),
            )
            put(
                BackupFormat.KEY_CATEGORIES,
                serializer.writeArray(database.categoryDao().getAll(), serializer::categoryToJson),
            )
            put(
                BackupFormat.KEY_TRANSACTIONS,
                serializer.writeArray(
                    database.transactionDao().getAll(),
                    serializer::transactionToJson,
                ),
            )
            put(
                BackupFormat.KEY_RECURRING,
                serializer.writeArray(
                    database.recurringRuleDao().getAll(),
                    serializer::recurringToJson,
                ),
            )
            put(
                BackupFormat.KEY_GOALS,
                serializer.writeArray(database.savingsGoalDao().getAll(), serializer::goalToJson),
            )
            put(
                BackupFormat.KEY_SNAPSHOTS,
                serializer.writeArray(
                    database.monthlySnapshotDao().getAll(),
                    serializer::snapshotToJson,
                ),
            )
            put(
                BackupFormat.KEY_INCOME_CHANGES,
                serializer.writeArray(
                    database.incomeChangeDao().getAll(),
                    serializer::incomeChangeToJson,
                ),
            )
            put(
                BackupFormat.KEY_SPLITS,
                serializer.writeArray(database.splitDao().getAll(), serializer::splitToJson),
            )
            put(
                BackupFormat.KEY_BUDGET_LINES,
                serializer.writeArray(database.budgetDao().getLines(), serializer::budgetLineToJson),
            )
            put(
                BackupFormat.KEY_BUDGET_CHANGES,
                serializer.writeArray(database.budgetDao().getChanges(), serializer::budgetChangeToJson),
            )
            put(
                BackupFormat.KEY_BUDGET_SHARES,
                serializer.writeArray(database.budgetDao().getShares(), serializer::budgetShareToJson),
            )
            put(
                BackupFormat.KEY_CASH_POT,
                serializer.writeArray(
                    database.cashPotDao().getAll(),
                    serializer::cashPotEntryToJson,
                ),
            )
            put(
                BackupFormat.KEY_EXTERNAL_DATA,
                serializer.writeArray(
                    database.externalDataDao().getAll(),
                    serializer::externalToJson,
                ),
            )
        }

    /** Writes a backup to a single file the user picked with the system chooser. */
    suspend fun backupToFile(uri: Uri): AppResult<BackupResult> = withContext(ioDispatcher) {
        runCatchingApp("Could not save the backup") {
            val json = buildBackupJson()
            val text = json.toString(2)
            context.contentResolver.openOutputStream(uri, "wt")
                ?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: error("That location could not be written to")

            BackupResult(
                fileName = DocumentFile.fromSingleUri(context, uri)?.name ?: suggestedFileName(),
                sizeBytes = text.length.toLong(),
                transactionCount = database.transactionDao().count(),
            )
        }
    }

    /**
     * Writes a timestamped backup into a folder, and removes the oldest files
     * once there are more than [keepCount].  This is what the automatic backup
     * uses.
     */
    suspend fun backupToFolder(folderUri: String, keepCount: Int): AppResult<BackupResult> =
        withContext(ioDispatcher) {
            runCatchingApp("Could not save the automatic backup") {
                val folder = DocumentFile.fromTreeUri(context, Uri.parse(folderUri))
                    ?: error("The backup folder is no longer available")
                if (!folder.canWrite()) {
                    error("The app no longer has permission to write to the backup folder")
                }

                // Built before any file exists, so a failure leaves nothing behind.
                val text = buildBackupJson().toString()
                val fileName = suggestedFileName(auto = true)
                val file = folder.createFile(BackupFormat.MIME_TYPE, fileName)
                    ?: error("The backup file could not be created")
                val written = runCatching {
                    context.contentResolver.openOutputStream(file.uri)
                        ?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
                }.getOrDefault(false)
                if (!written) {
                    // A half-written file would push a good backup out when pruning.
                    runCatching { file.delete() }
                    error("The backup file could not be written")
                }

                pruneOldBackups(folder, keepCount)

                BackupResult(
                    fileName = fileName,
                    sizeBytes = text.length.toLong(),
                    transactionCount = database.transactionDao().count(),
                )
            }
        }

    /** Reads a backup's header so the user can see what it holds before restoring. */
    suspend fun inspect(uri: Uri): AppResult<BackupSummary> = withContext(ioDispatcher) {
        runCatchingApp("Could not read that backup") {
            val json = readJson(uri)
            BackupSummary(
                fileName = DocumentFile.fromSingleUri(context, uri)?.name ?: "Backup",
                createdAt = json.optLong(BackupFormat.KEY_CREATED_AT, 0L),
                formatVersion = json.optInt(BackupFormat.KEY_FORMAT_VERSION, 0),
                appVersion = json.optString(BackupFormat.KEY_APP_VERSION, "unknown"),
                peopleCount = json.optJSONArray(BackupFormat.KEY_PEOPLE)?.length() ?: 0,
                accountCount = json.optJSONArray(BackupFormat.KEY_ACCOUNTS)?.length() ?: 0,
                transactionCount = json.optJSONArray(BackupFormat.KEY_TRANSACTIONS)?.length() ?: 0,
                recurringCount = json.optJSONArray(BackupFormat.KEY_RECURRING)?.length() ?: 0,
                goalCount = json.optJSONArray(BackupFormat.KEY_GOALS)?.length() ?: 0,
            )
        }
    }

    /**
     * Replaces everything with the contents of the backup.
     *
     * Rows keep their original ids so that all the references between them —
     * a transaction's account, a rule's category — survive intact.
     */
    suspend fun restore(uri: Uri): AppResult<RestoreResult> = withContext(ioDispatcher) {
        runCatchingApp("Could not restore that backup") {
            val json = readJson(uri)
            // What's there now, kept so the restore can be undone.
            safetyFile().writeText(buildBackupJson().toString(), Charsets.UTF_8)
            unfinishedFile().delete()
            restoreJson(json)
        }
    }

    /**
     * Replaces everything with [json], a backup made elsewhere — the other
     * phone's household, on the first sync. A copy of what was here is kept
     * first, as for any restore, so "Undo the restore" can put it back. When
     * pairing is tried again after stopping part-way, what's here is already
     * the other phone's: the copy from the first try is the one to keep.
     */
    suspend fun replaceWith(json: JSONObject): AppResult<RestoreResult> = withContext(ioDispatcher) {
        runCatchingApp("Could not take the other phone's household") {
            if (!unfinishedFile().exists() || !canUndoRestore()) {
                safetyFile().writeText(buildBackupJson().toString(), Charsets.UTF_8)
            }
            restoreJson(json, anotherPhones = true).also { unfinishedFile().createNewFile() }
        }
    }

    /** The household taken by [replaceWith] is all in, and both phones know it. */
    fun replacementFinished() {
        unfinishedFile().delete()
    }

    /**
     * Whether there's a copy from before the last restore to go back to. It's
     * the whole household's data, so it isn't kept for ever: a week on, the
     * restore has stood and the copy is deleted.
     */
    fun canUndoRestore(): Boolean {
        val file = safetyFile()
        if (!file.exists() || file.length() == 0L) return false
        if (System.currentTimeMillis() - file.lastModified() > UNDO_KEPT_MILLIS) {
            file.delete()
            return false
        }
        return true
    }

    /** Deletes the copy from before the last restore — part of "delete everything". */
    fun forgetUndoCopy() {
        safetyFile().delete()
        unfinishedFile().delete()
    }

    /** Puts back what the app held before the last restore. */
    suspend fun undoRestore(): AppResult<RestoreResult> = withContext(ioDispatcher) {
        runCatchingApp("Could not put the earlier data back") {
            val file = safetyFile()
            if (!file.exists()) error("There's nothing to put back")
            val result = restoreJson(JSONObject(file.readText(Charsets.UTF_8)))
            forgetUndoCopy()
            result
        }
    }

    private fun unfinishedFile() = java.io.File(context.filesDir, "pairing-unfinished")

    private fun safetyFile() = java.io.File(context.filesDir, "before-restore.json")

    /** [anotherPhones]: [json] is another phone's, where the same number and name can be a different account. */
    private suspend fun restoreJson(json: JSONObject, anotherPhones: Boolean = false): RestoreResult {
            val formatVersion = json.optInt(BackupFormat.KEY_FORMAT_VERSION, 0)
            if (formatVersion > BackupFormat.FORMAT_VERSION) {
                error(
                    "That backup was made by a newer version of the app. " +
                        "Update Finance Tracker and try again.",
                )
            }

            val people = serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_PEOPLE),
                serializer::personFromJson,
            )
            val accountsJson = json.optJSONArray(BackupFormat.KEY_ACCOUNTS)
            val storedAccounts = serializer.readArray(accountsJson, serializer::accountFromJson)
            val legacyCashIds = serializer.readArray(accountsJson) { item ->
                item.optLong("id", 0L).takeIf { serializer.isLegacyCashAccount(item) }
            }.filterNotNull().toSet()
            // Groups before what's in them: each category's parent must already
            // be there when it goes in, whatever order they were sorted in.
            val categories = parentsFirst(
                serializer.readArray(
                    json.optJSONArray(BackupFormat.KEY_CATEGORIES),
                    serializer::categoryFromJson,
                ),
            )
            // A backup from before the cash pot stored it as accounts; those
            // are turned into pot entries the same way upgrading does.
            val converted = LegacyCashConversion.convert(
                cashAccountIds = legacyCashIds,
                accounts = storedAccounts,
                transactions = serializer.readArray(
                    json.optJSONArray(BackupFormat.KEY_TRANSACTIONS),
                    serializer::transactionFromJson,
                ),
                rules = serializer.readArray(
                    json.optJSONArray(BackupFormat.KEY_RECURRING),
                    serializer::recurringFromJson,
                ),
                goals = serializer.readArray(
                    json.optJSONArray(BackupFormat.KEY_GOALS),
                    serializer::goalFromJson,
                ),
                snapshots = serializer.readArray(
                    json.optJSONArray(BackupFormat.KEY_SNAPSHOTS),
                    serializer::snapshotFromJson,
                ),
                cashCategoryId = categories.firstOrNull { it.kind == CategoryKind.CASH }?.id,
            )
            val accounts = converted.accounts
            val transactions = converted.transactions
            val rules = converted.rules
            val goals = converted.goals
            val snapshots = converted.snapshots
            val payHistory = serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_INCOME_CHANGES),
                serializer::incomeChangeFromJson,
            ).filter { change -> people.any { it.id == change.personId } }
            val cashPot = converted.potEntries + serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_CASH_POT),
                serializer::cashPotEntryFromJson,
            )
            val external = serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_EXTERNAL_DATA),
                serializer::externalFromJson,
            )
            // Split payments: only parts whose payment came back too.
            val transactionIds = transactions.map { it.id }.toSet()
            val categoryIds = categories.map { it.id }.toSet()
            val splits = serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_SPLITS),
                serializer::splitFromJson,
            ).filter { it.transactionId in transactionIds }
                .map { part -> part.copy(categoryId = part.categoryId?.takeIf { it in categoryIds }) }
            // The budget: lines keep what they count only if it came back too.
            val accountIds = accounts.map { it.id }.toSet()
            val budgetLines = serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_BUDGET_LINES),
                serializer::budgetLineFromJson,
            ).filter { it.name.isNotBlank() }
                .map { line ->
                    line.copy(
                        categoryId = line.categoryId?.takeIf { it in categoryIds },
                        accountId = line.accountId?.takeIf { it in accountIds },
                    )
                }
            val budgetLineIds = budgetLines.map { it.id }.toSet()
            val budgetChanges = serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_BUDGET_CHANGES),
                serializer::budgetChangeFromJson,
            ).filter { it.lineId in budgetLineIds && it.month.isNotBlank() }
            val personIds = people.map { it.id }.toSet()
            val budgetShares = serializer.readArray(
                json.optJSONArray(BackupFormat.KEY_BUDGET_SHARES),
                serializer::budgetShareFromJson,
            ).filter { it.lineId in budgetLineIds && it.personId in personIds }

            if (accounts.isEmpty() && transactions.isEmpty()) {
                error("That file does not look like a Finance Tracker backup")
            }

            // What isn't in a backup — receipts, import history, receipt items
            // learned — kept wherever what it belongs to comes back the same.
            val accountsBefore = database.accountDao().getAll().associate { it.id to (it.name to it.personId) }
            val uidsBefore = database.accountDao().getAll().associate { it.id to it.uid }
            val paymentsBefore = database.transactionDao().getAll().associate { it.id to (it.amountMinor to it.date) }
            val categoriesBefore = database.categoryDao().getAll().associate { it.id to it.name }
            val receiptsBefore = database.receiptDao().getAll()
            val batchesBefore = database.importBatchDao().getAll()
            val linesBefore = database.importBatchDao().getAllLines()
            val entriesBefore = database.importBatchDao().getAllEntries()
            val itemsBefore = database.splitDao().itemChoices()

            // The whole restore runs inside one database transaction, so a
            // failure halfway through rolls back rather than leaving a mixture
            // of the old data and the new.  `withTransaction` is the suspend-safe
            // form; `runInTransaction` cannot call suspend DAOs. The whole
            // household is replaced, not changed: nothing is noted for the
            // other phone (see withoutTracking), and what had been noted as
            // deleted no longer means anything.
            database.withoutTracking {
                database.syncDao().forgetDeletions()
                // Children before parents when deleting, parents before children
                // when inserting, so foreign keys hold at every step.
                database.splitDao().deleteAll()
                database.budgetDao().deleteAllLines()
                database.transactionDao().deleteAll()
                database.recurringRuleDao().deleteAll()
                database.savingsGoalDao().deleteAll()
                database.monthlySnapshotDao().deleteAll()
                database.accountDao().deleteAll()
                database.categoryDao().deleteAll()
                database.personDao().deleteAll()
                database.externalDataDao().deleteAll()
                database.cashPotDao().deleteAll()
                database.incomeChangeDao().deleteAll()

                database.personDao().insertAll(people)
                database.categoryDao().insertAll(categories)
                database.accountDao().insertAll(accounts)
                database.savingsGoalDao().insertAll(goals)
                database.recurringRuleDao().insertAll(rules)
                database.transactionDao().insertAll(transactions)
                database.splitDao().insertAll(splits)
                database.monthlySnapshotDao().insertAll(snapshots)
                database.externalDataDao().upsertAll(external)
                database.cashPotDao().insertAll(cashPot)
                database.incomeChangeDao().insertAll(payHistory)
                database.budgetDao().insertLines(budgetLines)
                database.budgetDao().insertChanges(budgetChanges)
                database.budgetDao().insertShares(budgetShares)

                val samePayment = transactions.filter { paymentsBefore[it.id] == (it.amountMinor to it.date) }.map { it.id }.toSet()
                val sameAccount = accounts
                    .filter { if (anotherPhones) uidsBefore[it.id] == it.uid else accountsBefore[it.id] == (it.name to it.personId) }
                    .map { it.id }.toSet()
                val sameCategory = categories.filter { categoriesBefore[it.id] == it.name }.map { it.id }.toSet()
                database.receiptDao().insertAll(receiptsBefore.filter { it.transactionId in samePayment })
                val batches = batchesBefore.filter { it.accountId in sameAccount }
                database.importBatchDao().insertAll(batches)
                val batchIds = batches.map { it.id }.toSet()
                database.importBatchDao().insertLines(linesBefore.filter { it.batchId in batchIds })
                database.importBatchDao().insertEntries(
                    entriesBefore.filter { it.batchId in batchIds && it.transactionId in samePayment },
                )
                database.splitDao().rememberItems(itemsBefore.filter { it.categoryId in sameCategory })
            }

            // Settings that point at an account by its number: kept only where
            // that number is still the same account, so a card's alerts never
            // land on someone else's account after a restore.
            val changedAccounts = accountsBefore.keys.filter { id ->
                accounts.firstOrNull { it.id == id }?.let { it.name to it.personId } != accountsBefore[id]
            }.toSet()
            settingsRepository.forgetAccounts(changedAccounts)

            // A backup from before categories existed would leave the app
            // without any; re-seed defaults if so.
            seedRepository.seedIfEmpty()

            return RestoreResult(
                peopleRestored = people.size,
                accountsRestored = accounts.size,
                categoriesRestored = categories.size,
                transactionsRestored = transactions.size,
                recurringRestored = rules.size,
                goalsRestored = goals.size,
            )
    }

    /** A manual backup's name; an automatic one's has its own prefix, so pruning never touches the manual ones. */
    fun suggestedFileName(auto: Boolean = false): String =
        "${if (auto) BackupFormat.AUTO_FILE_PREFIX else BackupFormat.FILE_PREFIX}-${LocalDateTime.now().format(FILE_TIMESTAMP)}" +
            ".${BackupFormat.FILE_EXTENSION}"

    private fun readJson(uri: Uri): JSONObject {
        val text = context.contentResolver.openInputStream(uri)
            ?.use { it.bufferedReader().readText() }
            ?: error("That file could not be opened")
        if (text.isBlank()) error("That file is empty")
        return runCatching { JSONObject(text) }
            .getOrElse { error("That file is not a valid backup") }
    }

    /**
     * Keeps the newest [keepCount] automatic backups in [folder] and deletes
     * the older ones. Only automatic ones that hold something count: an empty
     * file never pushes a good backup out, and backups saved by hand are left alone.
     */
    private fun pruneOldBackups(folder: DocumentFile, keepCount: Int) {
        val backups = folder.listFiles()
            .filter { it.name?.startsWith(BackupFormat.AUTO_FILE_PREFIX) == true && it.length() > 0 }
            .sortedByDescending { it.lastModified() }
        backups.drop(keepCount.coerceAtLeast(1)).forEach { runCatching { it.delete() } }
    }
}

/**
 * [categories] with every group before what's in it. A parent missing
 * from the file leaves its category at the top level rather than failing
 * the whole restore.
 */
internal fun parentsFirst(
    categories: List<com.rhys.financetracker.data.local.entity.CategoryEntity>,
): List<com.rhys.financetracker.data.local.entity.CategoryEntity> {
    val ids = categories.map { it.id }.toSet()
    val fixed = categories.map { if (it.parentId != null && it.parentId !in ids) it.copy(parentId = null) else it }
    val byId = fixed.associateBy { it.id }
    fun depth(category: com.rhys.financetracker.data.local.entity.CategoryEntity): Int {
        var d = 0
        var at = category.parentId
        val seen = mutableSetOf(category.id)
        while (at != null && seen.add(at) && d < 50) {
            d++
            at = byId[at]?.parentId
        }
        return d
    }
    return fixed.sortedBy(::depth)
}
