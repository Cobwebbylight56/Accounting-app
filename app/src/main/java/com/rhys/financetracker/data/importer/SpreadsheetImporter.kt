package com.rhys.financetracker.data.importer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.result.runCatchingApp
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.local.dao.AccountDao
import com.rhys.financetracker.data.local.dao.CashPotDao
import com.rhys.financetracker.data.local.dao.CategoryDao
import com.rhys.financetracker.data.local.dao.PersonDao
import com.rhys.financetracker.data.local.dao.RecurringRuleDao
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.CashPotEntryEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.seed.DefaultData
import com.rhys.financetracker.data.repository.CategoryRepository
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Turns a spreadsheet into records in the app.
 *
 * The import is a three-step conversation, not a single button:
 *  1. **Read** the file into a [WorkbookData] grid ([readWorkbook]).
 *  2. **Map** columns to meanings, with a first guess from [ColumnDetector]
 *     that the user can correct ([buildCandidates]).
 *  3. **Apply** only the rows the user ticked ([applyCandidates]).
 *
 * Nothing is written until step 3, so a wrong guess costs nothing.  Existing
 * people, accounts and categories are matched by name and reused, so importing
 * the same workbook again next month tops the data up rather than duplicating
 * it.
 */
@Singleton
class SpreadsheetImporter @Inject constructor(
    private val context: Context,
    private val personDao: PersonDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val recurringRuleDao: RecurringRuleDao,
    private val transactionDao: TransactionDao,
    private val cashPotDao: CashPotDao,
    private val categoryRepository: CategoryRepository,
    @com.rhys.financetracker.di.IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    /** Reads the file the user picked. The format is chosen by file extension. */
    suspend fun readWorkbook(uri: Uri): AppResult<WorkbookData> = withContext(ioDispatcher) {
        runCatchingApp("Could not open that file") {
            val name = DocumentFile.fromSingleUri(context, uri)?.name ?: "Spreadsheet"
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("The file could not be opened. Try copying it to your device first.")

            stream.use { input ->
                when {
                    name.endsWith(".xlsx", ignoreCase = true) ||
                        name.endsWith(".xlsm", ignoreCase = true) ->
                        XlsxReader.read(input, name)

                    name.endsWith(".csv", ignoreCase = true) ||
                        name.endsWith(".txt", ignoreCase = true) ||
                        name.endsWith(".tsv", ignoreCase = true) ->
                        CsvReader.read(input, name)

                    name.endsWith(".pdf", ignoreCase = true) ->
                        PdfStatementReader.read(input, name)

                    name.endsWith(".xls", ignoreCase = true) ->
                        error(
                            "That is an older .xls workbook. Open it in Excel or Google " +
                                "Sheets and save it as .xlsx or .csv first.",
                        )

                    else -> error("Choose a .pdf, .csv or .xlsx file")
                }
            }.also { workbook ->
                if (workbook.isEmpty) error("That file did not contain any data")
            }
        }
    }

    /**
     * Suggests a mapping for [sheet] — a starting point the user edits on the
     * import screen.
     */
    fun suggestMapping(sheet: SheetData, target: ImportTarget): ImportMapping {
        val headerRow = ColumnDetector.detectHeaderRow(sheet)
        val firstDataRow = (headerRow?.plus(1)) ?: 0
        val sampleRows = sheet.nonEmptyRows()
            .filter { it >= firstDataRow }
            .take(20)

        return ImportMapping(
            sheetName = sheet.name,
            headerRow = headerRow ?: -1,
            firstDataRow = firstDataRow,
            lastDataRow = sheet.rowCount - 1,
            columnRoles = ColumnDetector.detect(sheet, headerRow, sampleRows),
            target = target,
        )
    }

    /**
     * Looks for the household layout — a column of figures per person, in
     * blocks — and returns everything needed to import the whole sheet at once.
     * Returns null when the sheet is not that shape, in which case the user
     * maps the columns by hand as before.
     */
    /**
     * The raw text of a PDF, for showing when it could not be read.
     *
     * Read on the failure path only, so the ordinary import pays nothing for
     * it. Returns null for anything that is not a PDF.
     */
    suspend fun readPdfText(uri: Uri): String? = withContext(ioDispatcher) {
        // Judged by what the file is, not only its name: a statement shared
        // from a banking app often arrives with no ".pdf" on the end at all.
        val name = DocumentFile.fromSingleUri(context, uri)?.name.orEmpty()
        val isPdf = name.endsWith(".pdf", ignoreCase = true) ||
            context.contentResolver.getType(uri) == "application/pdf" ||
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val head = ByteArray(PDF_MAGIC.length)
                    input.read(head) == head.size && String(head, Charsets.US_ASCII) == PDF_MAGIC
                }
            }.getOrNull() == true
        if (!isPdf) return@withContext null
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                PdfStatementReader.extractTextForDiagnostics(input)
            }
        }.getOrNull()
    }

    fun detectHouseholdLayout(sheet: SheetData): DetectedLayout? =
        HouseholdLayoutDetector.detect(sheet)?.takeIf { it.isUsable }

    /**
     * The mapping for a downloaded bank statement, or null when the sheet is
     * not one. [accountName] is the account the rows will be filed against.
     */
    fun detectStatement(sheet: SheetData, accountName: String? = null): ImportMapping? =
        StatementDetector.detect(sheet, accountName)

    /**
     * Builds the candidates for every person and every block in one pass.
     *
     * Rows that fail to read are kept and flagged rather than dropped, so the
     * preview shows the whole sheet and nothing disappears silently.
     */
    fun buildCandidatesForLayout(
        sheet: SheetData,
        layout: DetectedLayout,
    ): List<ImportCandidate> =
        HouseholdLayoutDetector.mappingsFor(layout)
            .flatMap { mapping -> buildCandidates(sheet, mapping) }
            // The same row appears once per person; keep them together so the
            // review list reads down the sheet rather than by person.
            .sortedWith(compareBy({ it.sourceRow }, { it.sourceColumn }))

    /**
     * Interprets the mapped rows without saving them, so the user can review
     * exactly what would be created.
     */
    fun buildCandidates(sheet: SheetData, mapping: ImportMapping): List<ImportCandidate> {
        val roleColumns = mapping.columnRoles.entries
            .groupBy({ it.value }, { it.key })

        fun columnFor(role: ColumnRole): Int? = roleColumns[role]?.firstOrNull()

        val nameColumn = columnFor(ColumnRole.NAME)
        val amountColumns = roleColumns[ColumnRole.AMOUNT].orEmpty()
        val dateColumn = columnFor(ColumnRole.DATE)
        val categoryColumn = columnFor(ColumnRole.CATEGORY)
        val personColumn = columnFor(ColumnRole.PERSON)
        val accountColumn = columnFor(ColumnRole.ACCOUNT)
        val notesColumn = columnFor(ColumnRole.NOTES)
        val frequencyColumn = columnFor(ColumnRole.FREQUENCY)
        val dayColumn = columnFor(ColumnRole.DAY_OF_MONTH)
        val moneyInColumn = columnFor(ColumnRole.MONEY_IN)
        val moneyOutColumn = columnFor(ColumnRole.MONEY_OUT)
        val balanceColumn = columnFor(ColumnRole.BALANCE)

        val range = mapping.firstDataRow..mapping.lastDataRow.coerceAtMost(sheet.rowCount - 1)

        return range.mapNotNull { row ->
            val name = nameColumn?.let { sheet.cell(row, it) }?.trim().orEmpty()

            // A statement puts the direction in which column the figure is in;
            // everything else carries it in the sign, or not at all.
            val statementAmount = readStatementAmount(sheet, row, moneyInColumn, moneyOutColumn)
            val amountColumn = statementAmount?.column
                ?: amountColumns.firstOrNull { sheet.cell(row, it).isNotBlank() }
            val amountText = statementAmount?.text
                ?: amountColumn?.let { sheet.cell(row, it) }.orEmpty()
            val signedAmount = statementAmount?.minor ?: Money.parseOrNull(amountText)

            // A row with neither a name nor a figure is a spacer, not data.
            if (name.isBlank() && signedAmount == null) return@mapNotNull null

            // Amounts are stored positive with the direction held separately,
            // so a signed figure is split into the two here.
            val directionFromSign = when {
                statementAmount != null -> statementAmount.type
                mapping.amountSignIsDirection && signedAmount != null ->
                    if (signedAmount < 0L) TransactionType.EXPENSE else TransactionType.INCOME
                else -> null
            }
            val amount = when {
                statementAmount != null -> statementAmount.minor
                mapping.amountSignIsDirection -> signedAmount?.let { kotlin.math.abs(it) }
                else -> signedAmount
            }

            val problem = when {
                name.isBlank() -> "No name in this row"
                amount == null -> "\"$amountText\" is not an amount"
                amount == 0L && mapping.skipZeroAmounts -> "The amount is zero"
                amount < 0L && mapping.target != ImportTarget.ACCOUNT_BALANCE ->
                    "Negative amounts are not expected here"
                else -> null
            }

            ImportCandidate(
                sourceRow = row,
                sourceColumn = amountColumn ?: -1,
                name = name.ifBlank { "Row ${row + 1}" },
                amountMinor = amount ?: 0L,
                target = mapping.target,
                personName = personColumn?.let { sheet.cell(row, it) }?.trim()
                    ?.takeIf { it.isNotBlank() } ?: mapping.defaultPersonName,
                accountName = accountColumn?.let { sheet.cell(row, it) }?.trim()
                    ?.takeIf { it.isNotBlank() } ?: mapping.defaultAccountName,
                // The account chosen for the whole file, by id: two people can
                // each have a "Current account", and a name alone once filed
                // one person's statement on the other's. A row naming its own
                // account (a household sheet) still goes by that name.
                accountId = mapping.defaultAccountId.takeIf {
                    accountColumn?.let { column -> sheet.cell(row, column) }?.trim().isNullOrBlank()
                },
                categoryName = categoryColumn?.let { sheet.cell(row, it) }?.trim()
                    ?.takeIf { it.isNotBlank() } ?: mapping.defaultCategoryName,
                notes = notesColumn?.let { sheet.cell(row, it) }?.trim()?.takeIf { it.isNotBlank() },
                dayOfMonth = dayColumn?.let { sheet.cell(row, it) }?.trim()?.toIntOrNull(),
                dateIso = dateColumn?.let { parseDate(sheet.cell(row, it)) }?.toString(),
                frequencyName = frequencyColumn?.let { normaliseFrequency(sheet.cell(row, it)) }
                    ?: mapping.defaultFrequency,
                transactionType = directionFromSign,
                // The statement's own running balance after this row, where it
                // prints one: what proves the whole statement was read, and
                // what the account's balance is set to afterwards.
                balanceMinor = balanceColumn?.let { Money.parseOrNull(sheet.cell(row, it)) },
                problem = problem,
                isSelected = problem == null,
            )
        }
    }

    /**
     * Candidates with the ones already in the ledger marked and deselected.
     *
     * Statements overlap, so this is what makes importing "the last three
     * months" every month safe. Rows already held are still shown — seeing
     * that 58 of 71 rows were already there is how you know the import
     * worked, whereas silently dropping them looks like a failure.
     */
    suspend fun buildCandidatesWithDuplicates(
        sheet: SheetData,
        mapping: ImportMapping,
    ): List<ImportCandidate> = withContext(ioDispatcher) {
        val candidates = categorise(buildCandidates(sheet, mapping))
            .map { it.copy(source = RecordSource.STATEMENT) }
        val accountId = resolveTargetAccount(mapping)
            ?: return@withContext candidates
        linkOwnAccounts(markCorrections(markDuplicates(candidates, accountId), accountId), accountId)
    }

    /**
     * Re-checks duplicates and corrections after the directions have changed.
     *
     * Which way the money went is part of the fingerprint that recognises a
     * re-import, so flipping a row makes every earlier verdict about it stale.
     * Both are worked out again from scratch rather than adjusted, because a
     * row that was a duplicate may no longer be one and the other way round.
     */
    suspend fun refreshAgainstLedger(
        candidates: List<ImportCandidate>,
        mapping: ImportMapping,
    ): List<ImportCandidate> = withContext(ioDispatcher) {
        val cleared = candidates.map {
            it.copy(
                isAlreadyPresent = false,
                corrects = null,
                // Ticks you changed stay; only rows that were "already in"
                // are looked at afresh.
                isSelected = if (it.isAlreadyPresent || it.corrects != null) it.isImportable else it.isSelected,
                transferAccountId = null,
                transferAccountName = null,
                alreadyNote = null,
            )
        }
        val accountId = resolveTargetAccount(mapping) ?: return@withContext cleared
        linkOwnAccounts(markCorrections(markDuplicates(cleared, accountId), accountId), accountId)
    }

    /**
     * The account an import is filing against, when it is already known.
     *
     * By id where one was chosen — names are only unique per person, so a name
     * cannot identify an account on its own any more. Null when the account is
     * about to be created, which is also the answer to "what does it already
     * hold": nothing.
     */
    private suspend fun resolveTargetAccount(mapping: ImportMapping): Long? =
        mapping.defaultAccountId
            ?: mapping.defaultAccountName?.takeIf { it.isNotBlank() }
                ?.let { accountDao.getByName(it) }?.id

    /**
     * Whether these rows look like they belong to a different account.
     *
     * Separate from building the candidates because it is advice rather than
     * part of the reading: the import is identical either way, and only the
     * user can say whether the odd-looking account is the right one.
     */
    suspend fun checkAccountFit(
        candidates: List<ImportCandidate>,
        accountId: Long,
    ): AccountFitCheck.Verdict? = withContext(ioDispatcher) {
        AccountFitCheck.check(candidates, accountId, transactionDao.payeesByAccount())
    }

    /**
     * Marks rows that are the bank's version of something already recorded.
     *
     * Only the span the file actually covers is looked at, so importing one
     * month never reads a year of history to compare against.
     */
    internal suspend fun markCorrections(
        candidates: List<ImportCandidate>,
        accountId: Long,
    ): List<ImportCandidate> {
        val dates = candidates
            .filter { it.isImportable && it.target == ImportTarget.TRANSACTION }
            .mapNotNull { it.dateIso?.let(DateUtils::parseIsoOrNull) }
        val first = dates.minOrNull() ?: return candidates
        val last = dates.maxOrNull() ?: return candidates

        // Widened by the matching window, or a payment at either end of the
        // statement could not reach the entry it corrects.
        val existing = transactionDao.correctableBetween(
            accountId = accountId,
            from = first.minusDays(CORRECTION_MARGIN_DAYS),
            to = last.plusDays(CORRECTION_MARGIN_DAYS),
        )
        val corrections = StatementPriority.corrections(candidates, existing)
        val corrected = candidates.map { candidate ->
            // Already matched to its own earlier reading; see markRereads.
            if (candidate.corrects != null) return@map candidate
            val correction = corrections[candidate.id] ?: return@map candidate
            candidate.copy(
                corrects = StatementCorrection(
                    existingId = correction.existing.id,
                    existingDescription = correction.existing.description,
                    existingDateIso = correction.existing.date.toString(),
                    payeesAgreed = correction.payeesAgreed,
                ),
            )
        }
        return matchWages(corrected, accountId, first, last)
    }

    /**
     * Pairs the wage on the statement with the one the app paid in by itself.
     *
     * The amounts need not agree — overtime, a bonus, a tax change — so the
     * ordinary exact-amount match never finds it, and the month would count
     * two wages. Money in within a few days of the app's wage, and not wildly
     * different from it, is taken to be the real one and replaces it.
     */
    private suspend fun matchWages(
        candidates: List<ImportCandidate>,
        accountId: Long,
        first: java.time.LocalDate,
        last: java.time.LocalDate,
    ): List<ImportCandidate> {
        val wages = transactionDao.wageEntriesBetween(
            accountId = accountId,
            marker = WAGE_MARKER,
            from = first.minusDays(WAGE_MARGIN_DAYS),
            to = last.plusDays(WAGE_MARGIN_DAYS),
        ).toMutableList()
        if (wages.isEmpty()) return candidates
        val claimed = candidates.mapNotNull { it.corrects?.existingId }.toSet()
        wages.removeAll { it.id in claimed }
        // Every row that could be each wage, best first — worded like pay,
        // nearest the amount, nearest the day — so £1,000 from Alex the day
        // before payday doesn't take the wage's place from the salary itself.
        data class WageMatch(val index: Int, val wage: com.rhys.financetracker.data.local.projection.ExistingEntry, val score: Long)
        val pairs = candidates.flatMapIndexed { index, candidate ->
            if (!candidate.isImportable || candidate.corrects != null || candidate.isAlreadyPresent ||
                candidate.transactionType != TransactionType.INCOME
            ) {
                return@flatMapIndexed emptyList()
            }
            val date = candidate.dateIso?.let(DateUtils::parseIsoOrNull) ?: return@flatMapIndexed emptyList()
            val payLike = PAY_WORDS.containsMatchIn(candidate.name.lowercase())
            wages.filter { entry ->
                kotlin.math.abs(entry.date.toEpochDay() - date.toEpochDay()) <= WAGE_MARGIN_DAYS &&
                    candidate.amountMinor * 2 >= entry.amountMinor &&
                    candidate.amountMinor <= entry.amountMinor * 2
            }.map { entry ->
                val days = kotlin.math.abs(entry.date.toEpochDay() - date.toEpochDay())
                val off = kotlin.math.abs(entry.amountMinor - candidate.amountMinor)
                WageMatch(index, entry, (if (payLike) 0L else 1_000_000_000L) + off + days * 1_000L)
            }
        }.sortedBy { it.score }
        val chosen = mutableMapOf<Int, com.rhys.financetracker.data.local.projection.ExistingEntry>()
        val used = mutableSetOf<Long>()
        pairs.forEach { pair ->
            if (pair.index !in chosen && pair.wage.id !in used) {
                chosen[pair.index] = pair.wage
                used += pair.wage.id
            }
        }
        return candidates.mapIndexed { index, candidate ->
            val wage = chosen[index] ?: return@mapIndexed candidate
            candidate.copy(
                categoryName = candidate.categoryName ?: SALARY_CATEGORY,
                correctsWage = true,
                corrects = StatementCorrection(
                    existingId = wage.id,
                    existingDescription = wage.description,
                    existingDateIso = wage.date.toString(),
                    payeesAgreed = false,
                ),
            )
        }
    }

    private val PAY_WORDS = Regex("""\b(salary|wages?|pay|payroll|bgc|ltd|limited|plc|nhs|council|hmrc)\b""")

    /**
     * The person's other accounts a row on [accountId]'s statement could be
     * moving money to or from: their own, and anything held jointly.
     */
    suspend fun ownAccountTargets(accountId: Long): List<OwnAccountMatcher.Target> =
        withContext(ioDispatcher) {
            val account = accountDao.getById(accountId) ?: return@withContext emptyList()
            val joint = personDao.getAll().filter { it.isShared }.map { it.id }.toSet()
            val payments = recurringRuleDao.getAllActive()
                .filter { it.type == TransactionType.TRANSFER && it.transferAccountId != null }
                .associateBy { it.transferAccountId }
            accountDao.getAllActive()
                .filter { other ->
                    other.id != accountId && (
                        account.personId == null || other.personId == account.personId ||
                            other.isShared || other.personId in joint
                        )
                }
                .map { other ->
                    val rule = payments[other.id]
                    OwnAccountMatcher.Target(
                        id = other.id,
                        name = other.name,
                        type = other.type,
                        holding = other.holding,
                        monthlyPaymentMinor = rule?.amountMinor,
                        paymentDay = rule?.nextDueDate?.dayOfMonth,
                    )
                }
        }

    /**
     * Finds the rows that move money between the person's own accounts.
     *
     * Each is checked against what is already held first, because the same
     * movement can arrive twice: once from each account's statement, or once
     * as the automatic loan payment and again from the bank. What is already
     * recorded is marked and skipped; what the other account's own statement
     * already has is left as an ordinary entry, since both sides agree; and
     * the rest become transfers to the account they name.
     */
    internal suspend fun linkOwnAccounts(
        candidates: List<ImportCandidate>,
        accountId: Long,
    ): List<ImportCandidate> {
        val targets = ownAccountTargets(accountId)
        val dates = candidates
            .filter { it.isImportable && it.target == ImportTarget.TRANSACTION }
            .mapNotNull { it.dateIso?.let(DateUtils::parseIsoOrNull) }
        val first = dates.minOrNull() ?: return candidates
        val last = dates.maxOrNull() ?: return candidates
        val held = transactionDao.transfersTouching(
            accountId,
            first.minusDays(TRANSFER_MARGIN_DAYS),
            last.plusDays(TRANSFER_MARGIN_DAYS),
        ).toMutableList()
        val names = accountDao.getAll().associate { it.id to it.name }
        val learned = transactionDao.transferLinks(accountId, LEARNED_PAYEE_LIMIT)
            .mapNotNull { link ->
                val other = if (link.accountId == accountId) link.transferAccountId else link.accountId
                other?.let { TransactionFingerprint.normaliseDescription(link.description) to it }
            }
            .toMap()
        val savingsNames = categoryDao.getAll()
            .filter { it.kind == CategoryKind.SAVING }
            .map { it.name.lowercase() }
            .toSet()

        // Moves whose own statement row is already in (matched above by its
        // fingerprint or as a correction) are spoken for, not free to claim.
        candidates.filter { it.isAlreadyPresent || it.corrects != null }.forEach { done ->
            val doneDate = done.dateIso?.let(DateUtils::parseIsoOrNull) ?: return@forEach
            held.firstOrNull { it.amountMinor == done.amountMinor && it.date == doneDate &&
                TransactionFingerprint.normaliseDescription(it.description) == TransactionFingerprint.normaliseDescription(done.name) }
                ?.let { held.remove(it) }
        }

        return candidates.map { candidate ->
            if (!candidate.isImportable || candidate.target != ImportTarget.TRANSACTION ||
                candidate.isAlreadyPresent || candidate.corrects != null
            ) {
                return@map candidate
            }
            val date = candidate.dateIso?.let(DateUtils::parseIsoOrNull) ?: return@map candidate
            val out = (candidate.transactionType ?: TransactionType.EXPENSE) == TransactionType.EXPENSE

            // A move already held for this row: same amount, near the day,
            // the right way — and worded like it, so a £50 cash withdrawal
            // isn't taken for the £50 to the saver two days before.
            val existing = held.firstOrNull { transfer ->
                transfer.amountMinor == candidate.amountMinor &&
                    kotlin.math.abs(transfer.date.toEpochDay() - date.toEpochDay()) <= TRANSFER_MARGIN_DAYS &&
                    (if (out) transfer.accountId == accountId else transfer.transferAccountId == accountId) &&
                    looksLikeTheMove(candidate.name, transfer.description, names[if (out) transfer.transferAccountId else transfer.accountId])
            }
            if (existing != null) {
                held.remove(existing)
                val other = if (out) existing.transferAccountId else existing.accountId
                return@map candidate.copy(
                    isAlreadyPresent = true,
                    isSelected = false,
                    alreadyNote = "Already recorded as money " +
                        (if (out) "to " else "from ") + (names[other] ?: "another account"),
                )
            }

            val target = OwnAccountMatcher.match(
                description = candidate.name,
                amountMinor = candidate.amountMinor,
                date = date,
                isMoneyOut = out,
                isSavings = candidate.categoryName?.lowercase() in savingsNames,
                targets = targets,
                learned = learned,
            ) ?: return@map candidate

            // The other account's own statement already has this movement:
            // both sides are recorded, so a transfer would count it twice.
            val mirrored = transactionDao.sameMovement(
                accountId = target.id,
                type = (if (out) TransactionType.INCOME else TransactionType.EXPENSE).name,
                amountMinor = candidate.amountMinor,
                from = date.minusDays(TRANSFER_MARGIN_DAYS),
                to = date.plusDays(TRANSFER_MARGIN_DAYS),
            )
            if (mirrored.isNotEmpty()) return@map candidate

            candidate.copy(transferAccountId = target.id, transferAccountName = target.name)
        }
    }

    /**
     * Fills in a category for rows that arrived without one.
     *
     * A category the sheet stated is never overwritten — it was explicit, and
     * a guess should not argue with it.
     */
    internal suspend fun categorise(candidates: List<ImportCandidate>): List<ImportCandidate> {
        if (candidates.none { it.categoryName.isNullOrBlank() }) return candidates

        // Learned only from what a person filed — typed in, or changed after
        // it arrived. Learning from the app's own guesses kept every old
        // mistake alive: Tesco PFS filed as Groceries once was Groceries for
        // ever after, however the rules improved.
        val learned = MerchantCategoriser.learnedFrom(
            transactionDao.getUserFiledDescriptions(LEARNED_PAYEE_LIMIT).map { it.description to it.categoryName },
        )

        return candidates.map { candidate ->
            if (!candidate.categoryName.isNullOrBlank()) return@map candidate
            val category = MerchantCategoriser.categoryFor(
                description = candidate.name,
                type = candidate.transactionType ?: TransactionType.EXPENSE,
                learned = learned,
            )
            if (category == null) candidate else candidate.copy(categoryName = category, categoryGuessed = true)
        }
    }

    /**
     * Marks candidates that the ledger already holds.
     *
     * Occurrences are counted on both sides rather than matched one at a time:
     * if the file holds three identical rows and two are stored, the third is
     * genuinely new and stays selected.
     */
    internal suspend fun markDuplicates(
        candidates: List<ImportCandidate>,
        accountId: Long,
    ): List<ImportCandidate> {
        val fingerprints = candidates.map { candidate ->
            if (!candidate.isImportable || candidate.target != ImportTarget.TRANSACTION) {
                null
            } else {
                TransactionFingerprint.of(
                    accountId = accountId,
                    date = candidate.dateIso?.let { DateUtils.parseIsoOrNull(it) }
                        ?: return@map null,
                    amountMinor = candidate.amountMinor,
                    type = candidate.transactionType ?: TransactionType.EXPENSE,
                    description = candidate.name,
                )
            }
        }

        val distinct = fingerprints.filterNotNull().distinct()
        if (distinct.isEmpty()) return candidates

        // IN () has a limit, so ask in batches.
        val stored = mutableMapOf<String, Int>()
        distinct.chunked(FINGERPRINT_BATCH).forEach { batch ->
            transactionDao.countByFingerprint(batch).forEach { row ->
                stored[row.hash] = row.occurrences
            }
        }

        val remaining = stored.toMutableMap()
        val marked = candidates.mapIndexed { index, candidate ->
            val fingerprint = fingerprints[index] ?: return@mapIndexed candidate
            val left = remaining[fingerprint] ?: 0
            if (left <= 0) {
                candidate
            } else {
                remaining[fingerprint] = left - 1
                candidate.copy(isAlreadyPresent = true, isSelected = false)
            }
        }
        return markRereads(marked, accountId)
    }

    /**
     * Recognises a payment this app already read from the same statement, when
     * the reader has since learned to read more of it.
     *
     * Card payments used to arrive as a bare "Contactless Payment"; they now
     * carry the shop from the line below. Re-importing the statement should
     * give the entry already held its shop's name, not add the payment a
     * second time under the fuller one. Same account, day, amount and
     * direction, and the old description is the start of the new one.
     */
    private suspend fun markRereads(
        candidates: List<ImportCandidate>,
        accountId: Long,
    ): List<ImportCandidate> {
        val claimed = mutableSetOf<Long>()
        return candidates.map { candidate ->
            if (!candidate.isImportable || candidate.target != ImportTarget.TRANSACTION ||
                candidate.isAlreadyPresent || candidate.corrects != null
            ) {
                return@map candidate
            }
            val date = candidate.dateIso?.let(DateUtils::parseIsoOrNull) ?: return@map candidate
            val type = candidate.transactionType ?: TransactionType.EXPENSE
            val name = TransactionFingerprint.normaliseDescription(candidate.name)
            val earlier = transactionDao.sameMovement(accountId, type.name, candidate.amountMinor, date, date)
                .firstOrNull { entry ->
                    val old = TransactionFingerprint.normaliseDescription(entry.description)
                    // Either reading's wording inside the other's: a PDF's
                    // "Contactless Payment FRIERS STORE" and the CSV's "FRIERS STORE".
                    entry.id !in claimed && entry.source == RecordSource.STATEMENT &&
                        old.isNotBlank() && name.isNotBlank() && old != name &&
                        (name.startsWith("$old ") || " $name ".contains(" $old ") || " $old ".contains(" $name "))
                } ?: return@map candidate
            claimed += earlier.id
            candidate.copy(
                corrects = StatementCorrection(
                    existingId = earlier.id,
                    existingDescription = earlier.description,
                    existingDateIso = earlier.date.toString(),
                    payeesAgreed = true,
                ),
            )
        }
    }

    /**
     * Writes the selected candidates.
     *
     * People, accounts and categories named in the sheet are created on demand,
     * which is what makes a one-click import of a hand-built spreadsheet
     * possible at all.
     */
    suspend fun applyCandidates(
        candidates: List<ImportCandidate>,
        startMonth: YearMonth = DateUtils.currentYearMonth(),
    ): AppResult<ImportOutcome> = withContext(ioDispatcher) {
        runCatchingApp("Could not complete the import") {
            var outcome = ImportOutcome()
            val problems = mutableListOf<String>()

            for (candidate in candidates) {
                if (candidate.isSelected && candidate.isImportable && candidate.corrects != null) {
                    outcome = try {
                        correctExisting(candidate, candidate.corrects, outcome)
                    } catch (error: IllegalStateException) {
                        problems += "Row ${candidate.sourceRow + 1}: ${error.message}"
                        outcome.copy(skipped = outcome.skipped + 1)
                    }
                    continue
                }
                if (candidate.isAlreadyPresent) {
                    outcome = outcome.copy(duplicatesSkipped = outcome.duplicatesSkipped + 1)
                    continue
                }
                if (!candidate.isSelected || !candidate.isImportable) {
                    outcome = outcome.copy(skipped = outcome.skipped + 1)
                    continue
                }
                try {
                    outcome = when (candidate.target) {
                        ImportTarget.ACCOUNT_BALANCE -> importAccount(candidate, outcome)
                        ImportTarget.RECURRING_EXPENSE ->
                            importRule(candidate, TransactionType.EXPENSE, startMonth, outcome)
                        ImportTarget.RECURRING_INCOME ->
                            importRule(candidate, TransactionType.INCOME, startMonth, outcome)
                        ImportTarget.TRANSACTION -> importTransaction(candidate, outcome)
                    }
                } catch (error: IllegalStateException) {
                    problems += "Row ${candidate.sourceRow + 1}: ${error.message}"
                    outcome = outcome.copy(skipped = outcome.skipped + 1)
                }
            }
            outcome.copy(problems = problems)
        }
    }

    // ------------------------------------------------------------- writers

    /**
     * Applies the bank's version of a payment to the entry already held.
     *
     * The date, the payee and the fingerprint are taken from the statement,
     * because that is the point of the exercise. The category is not: a
     * category is a decision somebody made, and a guess should not overrule
     * one. And the old wording is kept in the notes, so a correction never
     * costs information — only the app's confidence about which version is
     * right, which is what is being fixed.
     */
    private suspend fun correctExisting(
        candidate: ImportCandidate,
        correction: StatementCorrection,
        outcome: ImportOutcome,
    ): ImportOutcome {
        val existing = transactionDao.getById(correction.existingId)
            ?: error("the entry it was going to update has since been deleted")
        var running = outcome
        val type = candidate.transactionType ?: TransactionType.EXPENSE
        // "Card spending" only says a card was used; the statement's fuller
        // reading can say what on, so it gives way like no category at all.
        // So does the app's own guess from an alert, when the statement's
        // wording says what the payment was and the alert's didn't.
        val guessed = existing.source == RecordSource.LIVE && !existing.categoryByUser &&
            !candidate.categoryName.isNullOrBlank() && candidate.categoryName !in VAGUE_CATEGORIES
        val keptCategory = existing.categoryId?.takeIf { id ->
            !guessed && categoryDao.getById(id)?.name !in VAGUE_CATEGORIES
        }
        // A move isn't spending: the statement's idea of what it was spent on doesn't apply.
        val categoryId = keptCategory ?: if (existing.type == TransactionType.TRANSFER) null else run {
            val (resolved, afterCategory) = resolveCategory(candidate.categoryName, type, running)
            running = afterCategory
            resolved
        }
        val date = candidate.dateIso?.let { DateUtils.parseIsoOrNull(it) } ?: existing.date

        transactionDao.applyStatementVersion(
            id = existing.id,
            date = date,
            // The bank's figure. Only ever different for a wage the app paid
            // in by itself, where the statement's amount includes overtime.
            amountMinor = candidate.amountMinor,
            description = candidate.name,
            categoryId = categoryId,
            notes = mergedNotes(existing.description, existing.notes, candidate),
            importHash = TransactionFingerprint.of(
                accountId = existing.accountId,
                date = date,
                amountMinor = candidate.amountMinor,
                type = type,
                description = candidate.name,
            ),
            updatedAt = System.currentTimeMillis(),
        )
        // A wage from the statement already includes any overtime typed in
        // for that month, so those entries are folded into it rather than
        // counted a second time.
        if (candidate.correctsWage) {
            transactionDao.foldOvertimeIntoWage(
                accountId = existing.accountId,
                overtimeCategory = OVERTIME_CATEGORY,
                from = date.minusDays(WAGE_PERIOD_DAYS),
                to = date.plusDays(WAGE_MARGIN_DAYS),
                updatedAt = System.currentTimeMillis(),
            )
        }
        return running.copy(transactionsUpdated = running.transactionsUpdated + 1)
    }

    /**
     * The notes to keep on a corrected entry.
     *
     * Whatever was already written stays. The old payee is added only when the
     * statement actually renames it, since "Was recorded as TESCO STORES" under
     * an entry that still says TESCO STORES is noise.
     */
    private fun mergedNotes(
        previousDescription: String,
        previousNotes: String?,
        candidate: ImportCandidate,
    ): String? {
        val before = TransactionFingerprint.normaliseDescription(previousDescription)
        val after = TransactionFingerprint.normaliseDescription(candidate.name)
        // Only the shop's name added to the end is not worth a note.
        val renamed = before != after && !after.startsWith("$before ")
        return listOfNotNull(
            previousNotes?.takeIf { it.isNotBlank() },
            candidate.notes?.takeIf { it.isNotBlank() },
            if (renamed) "Was recorded as \"$previousDescription\"" else null,
        ).joinToString("\n").takeIf { it.isNotBlank() }
    }

    private suspend fun importAccount(
        candidate: ImportCandidate,
        outcome: ImportOutcome,
    ): ImportOutcome {
        // The owner is resolved first because a name alone no longer identifies
        // an account: two people can each have a "Main account", and looking up
        // by name would let one person's balance overwrite the other's.
        val personResult = resolvePerson(candidate.personName, outcome)
        if (AccountNaming.isCashPot(candidate.name)) {
            // Notes and coins are the household's cash pot, not an account.
            // Replacing what the last import of this row put there keeps a
            // re-import from counting the same tin twice.
            val note = "$CASH_POT_NOTE ${candidate.name}"
            cashPotDao.deleteByNote(note)
            if (candidate.amountMinor != 0L) {
                cashPotDao.insert(
                    CashPotEntryEntity(
                        date = DateUtils.today(),
                        amountMinor = kotlin.math.abs(candidate.amountMinor),
                        isIn = candidate.amountMinor > 0L,
                        note = note,
                    ),
                )
            }
            return personResult.second
        }
        val existing = accountDao.getByNameForPerson(candidate.name, personResult.first)
        if (existing != null) {
            // A sheet states what is in the account *now*, so that is the
            // balance as of today: entries before today are already in it.
            accountDao.setBalanceAsOf(
                existing.id,
                candidate.amountMinor,
                DateUtils.today(),
                java.time.Instant.now().toEpochMilli(),
            )
            return personResult.second
        }
        accountDao.insert(
            AccountEntity(
                name = candidate.name,
                type = guessAccountType(candidate.name),
                personId = personResult.first,
                openingBalanceMinor = candidate.amountMinor,
                openingBalanceDate = DateUtils.today(),
                colorHex = DefaultData.PALETTE.random(),
                notes = candidate.notes,
            ),
        )
        return personResult.second.copy(accountsCreated = personResult.second.accountsCreated + 1)
    }

    private suspend fun importRule(
        candidate: ImportCandidate,
        type: TransactionType,
        startMonth: YearMonth,
        outcome: ImportOutcome,
    ): ImportOutcome {
        var running = outcome
        val (personId, afterPerson) = resolvePerson(candidate.personName, running)
        running = afterPerson
        val (accountId, afterAccount) = resolveAccount(candidate.accountName, personId, running)
        running = afterAccount
        val (categoryId, afterCategory) = resolveCategory(candidate.categoryName, type, running)
        running = afterCategory

        val dueDate = candidate.dateIso?.let { DateUtils.parseIsoOrNull(it) }
            ?: DateUtils.safeDayOfMonth(startMonth, candidate.dayOfMonth ?: 1)
        val frequency = runCatching { Frequency.valueOf(candidate.frequencyName) }
            .getOrDefault(Frequency.MONTHLY)

        recurringRuleDao.insert(
            RecurringRuleEntity(
                name = candidate.name,
                amountMinor = candidate.amountMinor,
                type = type,
                frequency = frequency,
                startDate = dueDate,
                nextDueDate = dueDate,
                accountId = accountId,
                categoryId = categoryId,
                personId = personId,
                notes = candidate.notes,
            ),
        )
        return running.copy(recurringCreated = running.recurringCreated + 1)
    }

    private suspend fun importTransaction(
        candidate: ImportCandidate,
        outcome: ImportOutcome,
    ): ImportOutcome {
        var running = outcome
        val (personId, afterPerson) = resolvePerson(candidate.personName, running)
        running = afterPerson
        // A statement is filed against the account the user picked. Names
        // are unique per person now, so a name alone would be ambiguous.
        val accountId: Long
        if (candidate.accountId != null) {
            accountId = candidate.accountId
        } else {
            val (resolved, afterAccount) = resolveAccount(candidate.accountName, personId, running)
            accountId = resolved
            running = afterAccount
        }
        // A statement says which way the money went; a list of bills does not,
        // and there everything is money going out.
        val type = candidate.transactionType ?: TransactionType.EXPENSE
        val (categoryId, afterCategory) = resolveCategory(candidate.categoryName, type, running)
        running = afterCategory

        val date = candidate.dateIso?.let { DateUtils.parseIsoOrNull(it) } ?: DateUtils.today()

        // A move between the person's own accounts: out of this one into the
        // other, or the other way round. Both balances move with one entry.
        val other = candidate.transferAccountId
        val isMove = other != null && other != accountId
        val newId = transactionDao.insert(
            TransactionEntity(
                amountMinor = candidate.amountMinor,
                type = if (isMove) TransactionType.TRANSFER else type,
                date = date,
                description = candidate.name,
                accountId = if (isMove && type == TransactionType.INCOME) other!! else accountId,
                transferAccountId = when {
                    !isMove -> null
                    type == TransactionType.INCOME -> accountId
                    else -> other
                },
                categoryId = categoryId,
                personId = personId,
                notes = candidate.notes,
                // A statement is the bank talking, so rows read from one are
                // marked as such and a later spreadsheet import cannot quietly
                // overwrite them; see RecordSource.
                source = candidate.source,
                // A category written in the user's own spreadsheet is theirs,
                // and the app never re-sorts it. One the app picked, or any on
                // a bank statement, it may.
                categoryByUser = categoryId != null && candidate.source == RecordSource.SPREADSHEET &&
                    !candidate.categoryGuessed,
                // Stamped now so the next statement covering this period
                // recognises the row instead of adding it again.
                importHash = TransactionFingerprint.of(
                    accountId = accountId,
                    date = date,
                    amountMinor = candidate.amountMinor,
                    type = type,
                    description = candidate.name,
                ),
            ),
        )
        return running.copy(
            transactionsCreated = running.transactionsCreated + 1,
            createdTransactionIds = running.createdTransactionIds + newId,
        )
    }

    // ------------------------------------------------------------ resolvers

    private suspend fun resolvePerson(
        name: String?,
        outcome: ImportOutcome,
    ): Pair<Long?, ImportOutcome> {
        if (name.isNullOrBlank()) return null to outcome
        personDao.getByName(name)?.let { return it.id to outcome }
        val id = personDao.insert(
            PersonEntity(name = name.trim(), colorHex = DefaultData.PERSON_COLORS.random()),
        )
        return id to outcome.copy(peopleCreated = outcome.peopleCreated + 1)
    }

    /**
     * Finds or creates the account a row belongs to.  When the sheet names no
     * account — the usual case for a household budget — the person's first
     * account is used, and one is created for them if they have none, because
     * every transaction must live somewhere.
     */
    private suspend fun resolveAccount(
        name: String?,
        personId: Long?,
        outcome: ImportOutcome,
    ): Pair<Long, ImportOutcome> {
        if (!name.isNullOrBlank()) {
            // The owner's account first, since names are unique per person and
            // "Main account" may well exist for more than one of them. Falling
            // back to the name alone keeps sheets that never say who owns what
            // working as they did.
            accountDao.getByNameForPerson(name, personId)?.let { return it.id to outcome }
            if (personId == null) {
                accountDao.getByName(name)?.let { return it.id to outcome }
            }
            val id = accountDao.insert(
                AccountEntity(
                    name = name.trim(),
                    type = guessAccountType(name),
                    personId = personId,
                    colorHex = DefaultData.PALETTE.random(),
                ),
            )
            return id to outcome.copy(accountsCreated = outcome.accountsCreated + 1)
        }

        if (personId != null) {
            accountDao.getAllActive().firstOrNull { it.personId == personId }
                ?.let { return it.id to outcome }
        }
        accountDao.getAllActive().firstOrNull()?.let { return it.id to outcome }

        val id = accountDao.insert(
            AccountEntity(
                name = "Main account",
                type = AccountType.CURRENT,
                personId = personId,
                colorHex = DefaultData.PALETTE.first(),
            ),
        )
        return id to outcome.copy(accountsCreated = outcome.accountsCreated + 1)
    }

    private suspend fun resolveCategory(
        name: String?,
        type: TransactionType,
        outcome: ImportOutcome,
    ): Pair<Long?, ImportOutcome> {
        if (name.isNullOrBlank()) return null to outcome
        // Savings and Cash are their own kinds and belong to both directions.
        // Looking only at income or expense categories never found them, so
        // every row the reader had rightly called "Savings" was filed under a
        // second, ordinary category of the same name — and savings never saw
        // any of it.
        // So is "Transfers & payments": money with people, on either side.
        for (pot in listOf(CategoryKind.SAVING, CategoryKind.CASH, CategoryKind.TRANSFER)) {
            categoryDao.getByNameAndKind(name, pot)?.let { return it.id to outcome }
        }
        val kind = if (type == TransactionType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        categoryDao.getByNameAndKind(name, kind)?.let { return it.id to outcome }
        val created = categoryRepository.findOrCreate(name, kind, DefaultData.PALETTE.random())
        return created.id to outcome.copy(categoriesCreated = outcome.categoriesCreated + 1)
    }

    // -------------------------------------------------------------- helpers

    /** A figure read from a statement, with the direction its column implies. */
    private data class StatementAmount(
        val column: Int,
        val text: String,
        val minor: Long,
        val type: TransactionType,
    )

    /**
     * Reads a row's "paid out" / "paid in" pair.
     *
     * Statements leave the unused side blank, so whichever column holds a
     * figure decides the direction. Banks also write the paid-out column as a
     * negative on occasion, so the magnitude is taken either way. Returns null
     * when this is not a two-column statement or the row is blank in both.
     */
    private fun readStatementAmount(
        sheet: SheetData,
        row: Int,
        moneyInColumn: Int?,
        moneyOutColumn: Int?,
    ): StatementAmount? {
        if (moneyInColumn == null && moneyOutColumn == null) return null

        moneyOutColumn?.let { column ->
            val text = sheet.cell(row, column).trim()
            val minor = Money.parseOrNull(text)
            if (minor != null && minor != 0L) {
                return StatementAmount(column, text, kotlin.math.abs(minor), TransactionType.EXPENSE)
            }
        }
        moneyInColumn?.let { column ->
            val text = sheet.cell(row, column).trim()
            val minor = Money.parseOrNull(text)
            if (minor != null && minor != 0L) {
                return StatementAmount(column, text, kotlin.math.abs(minor), TransactionType.INCOME)
            }
        }
        return null
    }

    /** Reads the date formats a UK spreadsheet is likely to contain. */
    /**
     * Whether a statement row reads like the move already held: they share
     * a word, it names the other account, or it's worded as a move.
     */
    private fun looksLikeTheMove(row: String, held: String, otherAccount: String?): Boolean {
        fun words(text: String?) = text.orEmpty().lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
        val rowWords = words(row)
        if (rowWords.intersect(words(held)).isNotEmpty()) return true
        if (rowWords.intersect(words(otherAccount) - setOf("account", "the", "bank")).isNotEmpty()) return true
        return rowWords.any { it in MOVE_WORDS }
    }

    private val MOVE_WORDS = setOf("tfr", "transfer", "trf", "sto", "standing", "saver", "savings", "save", "isa", "pot", "moved", "internet")

    private val NAMED_DAY_MONTH = Regex("""(?i)(\d{1,2})(?:st|nd|rd|th)?[\s\-/.]+([a-z]{3,9})[\s\-/.,]+(\d{2,4})""")
    private val NAMED_MONTH_DAY = Regex("""(?i)([a-z]{3,9})[\s\-/.]+(\d{1,2})(?:st|nd|rd|th)?[\s\-/.,]+(\d{2,4})""")
    private val MONTH_WORDS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private fun namedDate(day: String, month: String, year: String): LocalDate? {
        val m = MONTH_WORDS.indexOf(month.lowercase().take(3)).takeIf { it >= 0 } ?: return null
        val y = year.toInt().let { if (it < 100) 2000 + it else it }
        return runCatching { LocalDate.of(y, m + 1, day.toInt()) }.getOrNull()
    }

    internal fun parseDate(raw: String): LocalDate? {
        val whole = raw.trim()
        if (whole.isBlank()) return null
        DateUtils.parseIsoOrNull(whole)?.let { return it }
        // A date with a time on it — "2026-03-01 10:15:22", "01/03/2026 09:00".
        val text = whole.substringBefore('T').substringBefore(' ').takeIf { it.isNotBlank() && whole.contains(Regex("""\d:\d""")) } ?: whole
        DateUtils.parseIsoOrNull(text)?.let { return it }
        // An Excel day number left as a number: 45000 or 45000.5.
        text.toDoubleOrNull()?.takeIf { it in 20_000.0..80_000.0 }?.let { return LocalDate.of(1899, 12, 30).plusDays(it.toLong()) }
        // Months in words: "01 Mar 2026", "1-Mar-26", "March 1, 2026".
        NAMED_DAY_MONTH.matchEntire(text)?.let { m ->
            return namedDate(m.groupValues[1], m.groupValues[2], m.groupValues[3])
        }
        NAMED_MONTH_DAY.matchEntire(text)?.let { m ->
            return namedDate(m.groupValues[2], m.groupValues[1], m.groupValues[3])
        }

        val parts = text.split('/', '-', '.')
        if (parts.size != 3) return null
        val numbers = parts.mapNotNull { it.trim().toIntOrNull() }
        if (numbers.size != 3) return null

        val (first, second, third) = numbers
        // A four-digit first number is a year; otherwise assume day/month/year,
        // which is what a UK spreadsheet will hold.
        val (year, month, day) = when {
            parts[0].length == 4 -> Triple(first, second, third)
            third < 100 -> Triple(2000 + third, second, first)
            else -> Triple(third, second, first)
        }
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    /** Maps the words people use to the app's frequency names. */
    internal fun normaliseFrequency(raw: String): String {
        val text = raw.trim().lowercase()
        return when {
            text.isBlank() -> Frequency.MONTHLY.name
            text.contains("fortnight") || text.contains("2 week") ||
                text.contains("two week") -> Frequency.FORTNIGHTLY.name
            text.contains("4 week") || text.contains("four week") -> Frequency.FOUR_WEEKLY.name
            text.contains("week") -> Frequency.WEEKLY.name
            text.contains("quarter") || text.contains("3 month") -> Frequency.QUARTERLY.name
            text.contains("6 month") || text.contains("half") -> Frequency.HALF_YEARLY.name
            text.contains("year") || text.contains("annual") -> Frequency.YEARLY.name
            text.contains("day") || text.contains("daily") -> Frequency.DAILY.name
            text.contains("once") || text.contains("one") -> Frequency.ONE_OFF.name
            else -> Frequency.MONTHLY.name
        }
    }

    /**
     * Picks a sensible account type from the name the sheet uses.
     *
     * The savings test is the whole [PotWords.SAVINGS] list rather than a
     * couple of words, because "saver" and "saving" between them miss most of
     * what the banks actually call these accounts. "START TO SAVE" contains
     * neither, so a Nationwide saver came out as a current account — and a
     * current account is spendable, so a month's savings were counted as
     * money to spend.
     */
    internal fun guessAccountType(name: String): AccountType = AccountNaming.typeFor(name)

    companion object {
        /** How every PDF file begins. */
        private const val PDF_MAGIC = "%PDF-"

        /** Marks the regular payment that is somebody's wage; see IncomeRepository. */
        const val WAGE_MARKER = "Wage — paid in by the app each month until a statement replaces it."

        /** The category overtime typed in by hand is filed under. */
        const val OVERTIME_CATEGORY = "Overtime"

        /** Categories that say only that a card was used, not what on. */
        private val VAGUE_CATEGORIES = setOf("Card spending")
        const val SALARY_CATEGORY = "Salary"

        /** How far from its usual day a wage can land and still be the same one. */
        private const val WAGE_MARGIN_DAYS = 5L

        /** The stretch before a wage whose typed-in overtime it includes. */
        private const val WAGE_PERIOD_DAYS = 31L

        /** How far apart two records of the same move between accounts can be dated. */
        const val TRANSFER_MARGIN_DAYS = 3L

        /** Marks cash pot entries a spreadsheet row put there; see [importAccount]. */
        const val CASH_POT_NOTE = "From the spreadsheet:"

        /**
         * How many fingerprints to ask about at once. SQLite caps the
         * number of bound parameters in an IN clause, and a statement can
         * easily carry more rows than that.
         */
        const val FINGERPRINT_BATCH = 400

        /**
         * How many previously filed payees to learn from. Beyond this the tail
         * is one-off payments that will never be seen again.
         */
        const val LEARNED_PAYEE_LIMIT = 2_000

        /**
         * How far either side of the statement to look for entries it might be
         * correcting. Matches the widest window [StatementPriority] allows, so
         * a payment on the first or last day of the file can still reach the
         * entry it belongs to.
         */
        const val CORRECTION_MARGIN_DAYS = 10L
    }
}
