package com.rhys.financetracker.domain.report

import com.rhys.financetracker.data.importer.StatementPriority
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.recurrence.RecurrenceCalculator
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Everything uploaded for one person, gone over again: what's missing,
 * what's in twice, and what the statements prove is right.
 *
 * The strongest check is the bank's own arithmetic. One statement's closing
 * balance, plus every payment after it, should come to the next statement's
 * closing balance. When it does, nothing between them is missing or doubled,
 * so two look-alike payments there are two payments. When it doesn't, the
 * difference says how much to look for.
 *
 * It only ever points things out; nothing is changed until the person says.
 */
object DoubleCheck {

    /** One of the person's accounts. [monthly]: its bank sends a statement every month. */
    data class Account(val id: Long, val uid: String, val name: String, val monthly: Boolean)

    sealed interface Finding {
        val accountId: Long

        /** What saying "it's right" is remembered under. */
        val key: String
    }

    /** Months with no statement in. */
    data class MissingMonths(override val accountId: Long, val months: List<YearMonth>) : Finding {
        override val key = "months:$accountId"
    }

    /** An account whose bank sends statements, with none in at all. */
    data class NoStatements(override val accountId: Long, override val key: String) : Finding

    /**
     * The payments between two statements don't come to the change in the
     * bank's balance. [offByMinor] is what the bank has beyond the app: below
     * nothing, more went out than is here.
     */
    data class DoesNotAddUp(
        override val accountId: Long,
        val from: LocalDate,
        val to: LocalDate,
        val offByMinor: Long,
        /** The one payment that would explain it if it went the other way. */
        val turnRound: TransactionEntity?,
        override val key: String,
    ) : Finding

    /** One payment held twice: [extra] is the one to put away. */
    data class Doubled(
        override val accountId: Long,
        val keep: TransactionEntity,
        val extra: TransactionEntity,
        /** False when they could well be two payments. */
        val sure: Boolean,
    ) : Finding {
        override val key = "pair:" + listOf(keep.uid, extra.uid).sorted().joinToString(":")
    }

    /** Much of one account's statement is on another account too. */
    data class OnTwoAccounts(
        override val accountId: Long,
        val otherAccountId: Long,
        val payments: Int,
        val from: LocalDate,
        val to: LocalDate,
        override val key: String,
    ) : Finding

    /** Counted in the app, but the statement for its date doesn't have it. */
    data class NotOnStatement(override val accountId: Long, val payment: TransactionEntity) : Finding {
        override val key = "row:${payment.uid}"
    }

    /** A regular payment that is usually there, and isn't, on days a statement covers. */
    data class BillMissing(
        override val accountId: Long,
        val name: String,
        val amountMinor: Long,
        val dates: List<LocalDate>,
        override val key: String,
    ) : Finding

    /** Payments a statement brought in that have been deleted since. */
    data class DeletedSince(
        override val accountId: Long,
        val fileName: String,
        val count: Int,
        override val key: String,
    ) : Finding

    /** A stretch the bank's own balances prove: nothing missing, nothing twice. */
    data class Proven(val accountId: Long, val from: LocalDate, val to: LocalDate)

    data class CheckReport(
        val findings: List<Finding>,
        val proven: List<Proven>,
        val payments: Int,
        val statements: Int,
        val from: LocalDate?,
        val to: LocalDate?,
    )

    /**
     * @param accounts the person's own accounts.
     * @param rows every payment that counts, on any account.
     * @param batchOf which import brought a payment in, by payment id.
     * @param rules regular payments that are running.
     * @param saidEmpty months said to have had no statement, by account id.
     */
    fun check(
        accounts: List<Account>,
        rows: List<TransactionEntity>,
        batches: List<ImportBatchEntity>,
        batchOf: Map<Long, Long>,
        rules: List<RecurringRuleEntity>,
        saidEmpty: Map<Long, Set<YearMonth>>,
        today: LocalDate,
    ): CheckReport {
        val batchById = batches.associateBy { it.id }
        val findings = mutableListOf<Finding>()
        val proven = mutableListOf<Proven>()
        val paired = mutableSetOf<Long>()
        val books = accounts.map { account ->
            Book(
                account = account,
                rows = rows.filter { it.accountId == account.id || it.transferAccountId == account.id }.sortedWith(compareBy({ it.date }, { it.id })),
                batches = batches.filter { it.accountId == account.id },
                importOf = { row -> batchOf[row.id]?.let(batchById::get) },
            )
        }

        for (book in books) {
            val have = book.months()
            val missing = if (book.account.monthly) {
                StatementGaps.missing(have, YearMonth.from(today).minusMonths(1), WHOLE_HISTORY, saidEmpty[book.account.id].orEmpty())
            } else {
                emptyList()
            }
            if (have.isEmpty() && book.account.monthly) {
                findings += NoStatements(book.account.id, "none:${book.account.uid}")
            }
            if (missing.isNotEmpty()) findings += MissingMonths(book.account.id, missing)
            book.sums(missing, proven, findings)
        }
        for (book in books) book.doubles(proven, paired, findings)
        for (book in books) {
            book.notOnStatement(paired, findings)
            book.missingBills(rules, findings)
            book.deletedSince(batchOf, findings)
        }
        findings += onTwoAccounts(books, rows)

        val theirs = books.flatMap { it.rows }.distinctBy { it.id }
        return CheckReport(
            findings = findings.sortedBy { order(it) },
            proven = proven,
            payments = theirs.size,
            statements = books.sumOf { it.batches.size },
            from = theirs.minOfOrNull { it.date },
            to = theirs.maxOfOrNull { it.date },
        )
    }

    /** The most telling first. */
    private fun order(finding: Finding): Int = when (finding) {
        is DoesNotAddUp -> 0
        is MissingMonths -> 1
        is NoStatements -> 2
        is OnTwoAccounts -> 3
        is Doubled -> if (finding.sure) 4 else 5
        is NotOnStatement -> 6
        is BillMissing -> 7
        is DeletedSince -> 8
    }

    /** What [row] does to [accountId]'s balance. */
    internal fun effect(row: TransactionEntity, accountId: Long): Long = when {
        row.type == TransactionType.INCOME -> row.amountMinor
        row.type == TransactionType.TRANSFER && row.transferAccountId == accountId && row.accountId != accountId -> row.amountMinor
        else -> -row.amountMinor
    }

    /** Read off a statement — including by versions that didn't yet keep where a row came from. */
    internal fun fromStatement(row: TransactionEntity): Boolean =
        row.source == RecordSource.STATEMENT ||
            (row.source == RecordSource.UNKNOWN && row.importHash != null && !row.importHash.startsWith("live:"))

    private fun days(a: LocalDate, b: LocalDate): Long = abs(ChronoUnit.DAYS.between(a, b))

    /** One account's payments and statements. */
    private class Book(
        val account: Account,
        val rows: List<TransactionEntity>,
        val batches: List<ImportBatchEntity>,
        val importOf: (TransactionEntity) -> ImportBatchEntity?,
    ) {
        private val statementRows = rows.filter(::fromStatement)

        /** The stretches statements cover, joined where one leads into the next. */
        private val covered: List<ClosedRange<LocalDate>> = buildList {
            val spans = batches.mapNotNull { b -> if (b.firstDate != null && b.lastDate != null) b.firstDate..b.lastDate else null } +
                // From before imports were listed, or from the other phone.
                runs(statementRows.filter { it.accountId == account.id && importOf(it) == null }.map { it.date }, QUIET_DAYS)
            for (span in spans.sortedBy { it.start }) {
                val last = lastOrNull()
                if (last != null && !span.start.isAfter(last.endInclusive.plusDays(JOIN_DAYS))) {
                    this[lastIndex] = last.start..maxOf(last.endInclusive, span.endInclusive)
                } else {
                    add(span)
                }
            }
        }

        private fun runs(dates: List<LocalDate>, quiet: Long): List<ClosedRange<LocalDate>> {
            val found = mutableListOf<ClosedRange<LocalDate>>()
            for (date in dates.sorted()) {
                val last = found.lastOrNull()
                if (last != null && !date.isAfter(last.endInclusive.plusDays(quiet))) found[found.lastIndex] = last.start..date else found += date..date
            }
            return found
        }

        /** Whether a statement would show a payment on [date], given a few days to reach it. */
        fun isCovered(date: LocalDate): Boolean =
            covered.any { !date.isBefore(it.start) && !date.isAfter(it.endInclusive.minusDays(SETTLE_DAYS)) }

        fun months(): Set<YearMonth> =
            statementRows.map { YearMonth.from(it.date) }.toSet() +
                batches.flatMap { b ->
                    if (b.firstDate == null || b.lastDate == null) return@flatMap emptyList()
                    generateSequence(YearMonth.from(b.firstDate)) { it.plusMonths(1) }.takeWhile { !it.isAfter(YearMonth.from(b.lastDate)) }.toList()
                }

        // ------------------------------------------- one statement to the next

        private inner class Closing(val batch: ImportBatchEntity, val date: LocalDate, val balanceMinor: Long) {
            /** Whether [row] is already inside this balance. On its own day, one a later statement brought isn't. */
            fun holds(row: TransactionEntity): Boolean {
                if (row.date != date) return row.date.isBefore(date)
                val import = importOf(row) ?: return true
                val later = import.accountId == account.id && import.importedAt > batch.importedAt && import.lastDate?.isAfter(date) == true
                return !later
            }
        }

        /** The balances statements closed on: only where the import set the account's balance from its own. */
        private fun closings(): List<Closing> = batches.mapNotNull { b ->
            val balance = b.balanceAfterMinor ?: return@mapNotNull null
            val date = b.lastDate ?: return@mapNotNull null
            if (b.balanceDateAfter != date) return@mapNotNull null
            if (b.balanceBeforeMinor == balance && b.balanceDateBefore == b.balanceDateAfter) return@mapNotNull null
            Closing(b, date, balance)
        }.groupBy { it.date }.map { (_, same) -> same.maxBy { it.batch.importedAt } }.sortedBy { it.date }

        fun sums(missing: List<YearMonth>, proven: MutableList<Proven>, findings: MutableList<Finding>) {
            for ((a, b) in closings().zipWithNext()) {
                // With a whole month not in, of course it doesn't add up: that's said already.
                if (missing.any { it.atDay(1).isAfter(a.date) && it.atEndOfMonth().isBefore(b.date) }) continue
                val between = rows.filter { b.holds(it) && !a.holds(it) }
                val change = b.balanceMinor - a.balanceMinor
                val onStatements = between.filter(::fromStatement)
                val off = change - onStatements.sumOf { effect(it, account.id) }
                if (off == 0L) {
                    // Runs on from the stretch before it.
                    val last = proven.lastOrNull()
                    if (last != null && last.accountId == account.id && last.to == a.date) {
                        proven[proven.lastIndex] = last.copy(to = b.date)
                    } else {
                        proven += Proven(account.id, a.date, b.date)
                    }
                    continue
                }
                // Money moved from an account whose own statement isn't in yet
                // is here from an alert or by hand: it adds up with those.
                if (change == between.sumOf { effect(it, account.id) }) continue
                if (change == between.filter { fromStatement(it) || it.type == TransactionType.TRANSFER }.sumOf { effect(it, account.id) }) continue
                // A move is dated by the account it left, which can put it the
                // other side of the statement's edge.
                val slipped = rows.any { row ->
                    row.type == TransactionType.TRANSFER &&
                        ((row !in between && effect(row, account.id) == off) || (row in between && effect(row, account.id) == -off)) &&
                        minOf(days(row.date, a.date), days(row.date, b.date)) <= EDGE_DAYS
                }
                if (slipped) continue
                findings += DoesNotAddUp(
                    accountId = account.id,
                    from = a.date,
                    to = b.date,
                    offByMinor = off,
                    turnRound = onStatements.filter { it.type != TransactionType.TRANSFER && -2 * effect(it, account.id) == off }.singleOrNull(),
                    key = "sum:${account.uid}:${a.date}:${b.date}:$off",
                )
            }
        }

        // ------------------------------------------------------------- twice

        private inner class Pair(val a: TransactionEntity, val b: TransactionEntity, val sure: Boolean)

        fun doubles(proven: List<Proven>, paired: MutableSet<Long>, findings: MutableList<Finding>) {
            val pairs = mutableListOf<Pair>()
            // Only the same money the same way can be the same payment.
            for (same in rows.groupBy { effect(it, account.id) }.values) {
                for (i in same.indices) {
                    for (j in i + 1 until same.size) {
                        if (days(same[i].date, same[j].date) > FAR_DAYS) break
                        alike(same[i], same[j], proven)?.let { pairs += Pair(same[i], same[j], it) }
                    }
                }
            }
            // The surest and nearest first, and each payment in one pair only.
            for (pair in pairs.sortedWith(compareBy({ !it.sure }, { days(it.a.date, it.b.date) }, { it.a.id }, { it.b.id }))) {
                if (pair.a.id in paired || pair.b.id in paired) continue
                paired += pair.a.id
                paired += pair.b.id
                val keep = keeper(pair.a, pair.b)
                findings += Doubled(account.id, keep, if (keep === pair.a) pair.b else pair.a, pair.sure)
            }
        }

        /** Whether two payments of the same amount are one: true for surely, false for maybe, null for no. */
        private fun alike(a: TransactionEntity, b: TransactionEntity, proven: List<Proven>): Boolean? {
            val gap = days(a.date, b.date)
            // Two goes of one regular payment are two payments.
            if (a.recurringRuleId != null && a.recurringRuleId == b.recurringRuleId && gap > 0) return null
            val agree = StatementPriority.payeesAgree(a.description, b.description)
            // A move, and the same money told again from the other side.
            val moveAndTold = (a.type == TransactionType.TRANSFER) != (b.type == TransactionType.TRANSFER)
            if (!agree && !(moveAndTold && gap <= NEAR_DAYS)) return null
            val aRead = fromStatement(a)
            val bRead = fromStatement(b)
            return when {
                aRead && bRead -> {
                    // The balances say both are real.
                    if (proven.any { it.accountId == account.id && a.date.isAfter(it.from) && b.date.isAfter(it.from) && !a.date.isAfter(it.to) && !b.date.isAfter(it.to) }) return null
                    // Word for word the same: the importer counted them against
                    // the file, so the file had two.
                    if (a.importHash != null && a.importHash == b.importHash) return null
                    val from = importOf(a)
                    val other = importOf(b)
                    when {
                        from != null && other != null && from.id == other.id -> null
                        // Two files that both cover both days would each have
                        // had both, if there were two.
                        from != null && other != null && from.accountId == other.accountId ->
                            if (gap <= NEAR_DAYS && covers(from, b.date) && covers(other, a.date)) agree else null
                        gap == 0L || (moveAndTold && gap <= NEAR_DAYS) -> false
                        else -> null
                    }
                }
                aRead || bRead -> {
                    val remembered = if (aRead) b else a
                    val reach = if (remembered.recurringRuleId != null || remembered.source == RecordSource.SPREADSHEET) FAR_DAYS else NEAR_DAYS
                    when {
                        gap > reach -> null
                        isCovered(remembered.date) -> agree && gap <= NEAR_DAYS
                        gap <= 1 -> false
                        else -> null
                    }
                }
                // Neither has been seen on a statement.
                a.source == RecordSource.LIVE && b.source == RecordSource.LIVE ->
                    if (gap == 0L && appOf(a) != appOf(b)) false else null
                (a.recurringRuleId != null) != (b.recurringRuleId != null) -> if (gap <= NEAR_DAYS) false else null
                a.source != b.source -> if (gap <= 1) false else null
                else -> if (gap == 0L) false else null
            }
        }

        private fun appOf(row: TransactionEntity) = row.importHash.orEmpty().split(':').getOrNull(1).orEmpty()

        private fun covers(batch: ImportBatchEntity, date: LocalDate) =
            batch.firstDate != null && batch.lastDate != null && !date.isBefore(batch.firstDate) && !date.isAfter(batch.lastDate)

        /** The one to keep: a move knows both its accounts, a statement knows best, then whatever's been filed. */
        private fun keeper(a: TransactionEntity, b: TransactionEntity): TransactionEntity =
            maxOf(a, b, compareBy({ it.type == TransactionType.TRANSFER }, ::fromStatement, { it.categoryByUser }, { it.categoryId != null }, { -it.id }))

        // ------------------------------------------------------- not on them

        fun notOnStatement(paired: Set<Long>, findings: MutableList<Finding>) {
            rows.filter { it.accountId == account.id && !fromStatement(it) && it.id !in paired && isCovered(it.date) }
                .sortedByDescending { it.date }
                .forEach { findings += NotOnStatement(account.id, it) }
        }

        fun missingBills(rules: List<RecurringRuleEntity>, findings: MutableList<Finding>) {
            for (rule in rules) {
                if (rule.accountId != account.id || rule.type == TransactionType.INCOME || rule.frequency in TOO_OFTEN) continue
                fun isIt(row: TransactionEntity, due: LocalDate): Boolean {
                    val gap = days(row.date, due)
                    return row.accountId == account.id && row.type != TransactionType.INCOME && gap <= BILL_DAYS &&
                        (row.recurringRuleId == rule.id || StatementPriority.payeesAgree(rule.name, row.description) || (row.amountMinor == rule.amountMinor && gap <= SETTLE_DAYS))
                }
                val due = generateSequence(0) { it + 1 }.take(MAX_DUE)
                    .map { RecurrenceCalculator.occurrenceDate(rule.startDate, rule.frequency, rule.interval, it) }
                    .takeWhile { date -> covered.lastOrNull()?.let { !date.isAfter(it.endInclusive) } == true && (rule.endDate == null || !date.isAfter(rule.endDate)) }
                    // Its day, and the days either side it could have gone out on.
                    .filter { date -> covered.any { !date.minusDays(BILL_DAYS).isBefore(it.start) && !date.plusDays(BILL_DAYS).isAfter(it.endInclusive) } }
                    .toList()
                val (seen, unseen) = due.partition { date -> rows.any { isIt(it, date) } }
                // Never seen at all, the statement probably calls it something else.
                if (seen.isEmpty() || unseen.isEmpty()) continue
                findings += BillMissing(account.id, rule.name, rule.amountMinor, unseen, "bill:${rule.uid}:${unseen.joinToString(",")}")
            }
        }

        fun deletedSince(batchOf: Map<Long, Long>, findings: MutableList<Finding>) {
            val left = batchOf.values.groupingBy { it }.eachCount()
            for (batch in batches) {
                val gone = batch.rowsAdded - (left[batch.id] ?: 0)
                if (gone > 0) findings += DeletedSince(account.id, batch.fileName, gone, "gone:${batch.importedAt}:$gone")
            }
        }
    }

    /** The same statement put into two accounts: one of them has another's payments. */
    private fun onTwoAccounts(books: List<Book>, all: List<TransactionEntity>): List<Finding> {
        fun name(row: TransactionEntity) =
            listOf(row.date, row.amountMinor, row.type, TransactionFingerprint.normaliseDescription(row.description))
        val read = all.filter { fromStatement(it) && it.type != TransactionType.TRANSFER }.groupBy { it.accountId }
        val said = mutableSetOf<Set<Long>>()
        val found = mutableListOf<Finding>()
        for (book in books) {
            val mine = read[book.account.id].orEmpty()
            for ((other, theirs) in read) {
                if (other == book.account.id || setOf(other, book.account.id) in said) continue
                val names = theirs.map(::name).toSet()
                val shared = mine.filter { name(it) in names }
                if (shared.size < SAME_STATEMENT) continue
                val from = shared.minOf { it.date }
                val to = shared.maxOf { it.date }
                val then = minOf(mine.count { it.date in from..to }, theirs.count { it.date in from..to })
                if (shared.size < then * SAME_SHARE) continue
                said += setOf(other, book.account.id)
                found += OnTwoAccounts(book.account.id, other, shared.size, from, to, "two:${book.account.uid}:$other:$from:$to")
            }
        }
        return found
    }

    /** Months looked back over: all of them. */
    private const val WHOLE_HISTORY = 1_200L

    /** How long a card payment can take to reach the statement. */
    private const val SETTLE_DAYS = 5L

    /** Two tellings of one payment are this close… */
    private const val NEAR_DAYS = 3L

    /** …or this, for one added on its usual day or written down by hand in a sheet. */
    private const val FAR_DAYS = 7L

    /** One statement's last payment to the next one's first. */
    private const val JOIN_DAYS = 7L

    /** The longest quiet spell inside one statement. */
    private const val QUIET_DAYS = 10L

    /** How far a move's date can be from the statement's edge. */
    private const val EDGE_DAYS = 5L

    /** How far from its day a regular payment can go out. */
    private const val BILL_DAYS = 8L
    private const val MAX_DUE = 600

    /** This many payments the same on two accounts, and this share of them, is one statement. */
    private const val SAME_STATEMENT = 5
    private const val SAME_SHARE = 0.6

    /** Too frequent for a missed one to be told from an early or late one. */
    private val TOO_OFTEN = setOf(Frequency.ONE_OFF, Frequency.DAILY, Frequency.WEEKLY, Frequency.FORTNIGHTLY, Frequency.CUSTOM_DAYS)
}
