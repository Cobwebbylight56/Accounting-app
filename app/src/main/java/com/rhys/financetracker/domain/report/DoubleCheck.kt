package com.rhys.financetracker.domain.report

import com.rhys.financetracker.data.importer.StatementPriority
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.StatementLineEntity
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

    /**
     * One of the person's accounts. [monthly]: its bank sends a statement
     * every month. [balanceDate] and [balanceReadAt] are the day its balance
     * is given for and when that was read, as AccountDao.COUNTS uses them.
     */
    data class Account(
        val id: Long,
        val uid: String,
        val name: String,
        val monthly: Boolean,
        val balanceDate: LocalDate = LocalDate.MIN,
        val balanceReadAt: Long = 0L,
    ) {
        /** Whether [row] moves this account's balance on, or is inside the figure already. */
        internal fun counts(row: TransactionEntity): Boolean =
            row.date.isAfter(balanceDate) || (
                row.date == balanceDate &&
                    (row.source == RecordSource.MANUAL || (row.source == RecordSource.LIVE && row.createdAt > balanceReadAt))
                )
    }

    sealed interface Finding {
        val accountId: Long

        /** What saying "it's right" is remembered under. */
        val key: String
    }

    /** Months with no statement in. */
    data class MissingMonths(override val accountId: Long, val months: List<YearMonth>) : Finding {
        override val key = "months:$accountId"
    }

    /** Longer than a statement's worth between two of them: one from the middle of the month to the next, missing. */
    data class QuietStretch(override val accountId: Long, val from: LocalDate, val to: LocalDate, override val key: String) : Finding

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

    /**
     * On a statement that's kept, and not in the app. [putAway] is the same
     * payment, here but put away, when it is.
     */
    data class LineMissing(
        override val accountId: Long,
        val line: StatementLineEntity,
        val putAway: TransactionEntity?,
        override val key: String,
    ) : Finding

    /** Counted in the app, but the statement for its date doesn't have it. */
    data class NotOnStatement(
        override val accountId: Long,
        val payment: TransactionEntity,
        /** Statements kept, or proved by their balances, speak for every day it could have been. */
        val sure: Boolean = false,
    ) : Finding {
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
        /** Of those, how many the app has every line of. */
        val statementsKept: Int,
        /** Lines on them, each checked against the payments. */
        val lines: Int,
        val from: LocalDate?,
        val to: LocalDate?,
    )

    /**
     * @param accounts the person's own accounts.
     * @param rows every payment that counts, on any account.
     * @param batchOf which import brought a payment in, by payment id.
     * @param rules regular payments that are running.
     * @param saidEmpty months said to have had no statement, by account id.
     * @param lines every line of the statements that are kept.
     * @param putAway payments that no longer count, on any account.
     * @param maybeBills bills the app added that may be a payment the bank told of; see BillsTold.
     */
    fun check(
        accounts: List<Account>,
        rows: List<TransactionEntity>,
        batches: List<ImportBatchEntity>,
        batchOf: Map<Long, Long>,
        rules: List<RecurringRuleEntity>,
        saidEmpty: Map<Long, Set<YearMonth>>,
        today: LocalDate,
        lines: List<StatementLineEntity> = emptyList(),
        putAway: List<TransactionEntity> = emptyList(),
        maybeBills: List<BillsTold.Maybe> = emptyList(),
    ): CheckReport {
        val linesOf = lines.groupBy { it.batchId }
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
                linesOf = linesOf,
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
            if (book.account.monthly) book.quietStretches(missing, proven, findings)
        }
        for (book in books) book.doubles(proven, paired, findings)
        val theirIds = accounts.map { it.id }.toSet()
        for (maybe in maybeBills) {
            if (maybe.bank.accountId !in theirIds || maybe.guess.id in paired || maybe.bank.id in paired) continue
            paired += maybe.guess.id
            paired += maybe.bank.id
            findings += Doubled(maybe.bank.accountId, keep = maybe.bank, extra = maybe.guess, sure = false)
        }
        for (book in books) {
            book.linesMissing(putAway.filter { it.accountId == book.account.id || it.transferAccountId == book.account.id }, findings)
            book.notOnStatement(proven, paired, findings)
            book.missingBills(rules, proven, findings)
            book.deletedSince(batchOf, findings)
        }
        findings += onTwoAccounts(books, rows)

        val theirs = books.flatMap { it.rows }.distinctBy { it.id }
        return CheckReport(
            findings = findings.sortedBy { order(it) },
            proven = proven,
            payments = theirs.size,
            statements = books.sumOf { it.batches.size },
            statementsKept = books.sumOf { it.kept.size },
            lines = books.sumOf { it.lines.size },
            from = theirs.minOfOrNull { it.date },
            to = theirs.maxOfOrNull { it.date },
        )
    }

    /** The most telling first. */
    private fun order(finding: Finding): Int = when (finding) {
        is DoesNotAddUp -> 0
        is MissingMonths -> 1
        is QuietStretch -> 1
        is NoStatements -> 2
        is OnTwoAccounts -> 3
        is Doubled -> if (finding.sure) 4 else 5
        is LineMissing -> 3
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
        linesOf: Map<Long, List<StatementLineEntity>>,
    ) {
        /** This account's statements the app has every line of. */
        val kept: List<ImportBatchEntity> = batches.filter { linesOf[it.id].orEmpty().isNotEmpty() }

        /** What they say, each line once. */
        val lines: List<StatementLineEntity> = StatementMatch.once(kept.map { linesOf.getValue(it.id) })

        private val matched = StatementMatch.match(account.id, lines, rows)

        /** Days a kept statement speaks for whole, give or take what's still on its way at the end of it. */
        private fun isKept(date: LocalDate) = kept.any { b ->
            b.firstDate != null && b.lastDate != null && !date.isBefore(b.firstDate) && !date.isAfter(b.lastDate.minusDays(SETTLE_DAYS))
        }

        /** Payments with no line of their own. */
        private val left = matched.paymentsLeft.map { it.id }.toSet()

        /** Every day statements that are kept speak for, one running into the next. */
        private val keptDays: List<ClosedRange<LocalDate>> = buildList {
            for (b in kept.filter { it.firstDate != null && it.lastDate != null }.sortedBy { it.firstDate }) {
                val last = lastOrNull()
                if (last != null && !b.firstDate!!.isAfter(last.endInclusive.plusDays(BETWEEN_DAYS))) {
                    this[lastIndex] = last.start..maxOf(last.endInclusive, b.lastDate!!)
                } else {
                    add(b.firstDate!!..b.lastDate!!)
                }
            }
        }

        /** Whether the days around [row] are all covered, with no line left over that could be it. */
        private fun isSpokenFor(row: TransactionEntity, proven: List<Proven>): Boolean {
            val from = row.date.minusDays(AROUND_BEFORE)
            val to = row.date.plusDays(AROUND_AFTER)
            val whole = keptDays.any { !from.isBefore(it.start) && !to.isAfter(it.endInclusive) } ||
                proven.any { it.accountId == account.id && from.isAfter(it.from) && !to.isAfter(it.to) }
            return whole && matched.linesLeft.none { it.date in from..to && StatementMatch.effect(it) == effect(row, account.id) }
        }

        /** Lines no payment here answers for: never added, or gone since. */
        fun linesMissing(putAway: List<TransactionEntity>, findings: MutableList<Finding>) {
            val away = StatementMatch.match(account.id, matched.linesLeft, putAway).payments
            for (line in matched.linesLeft) {
                findings += LineMissing(
                    account.id, line, away[line],
                    key = "line:${account.uid}:${line.date}:${StatementMatch.effect(line)}:${TransactionFingerprint.normaliseDescription(line.description)}",
                )
            }
        }

        /**
         * What this account's own statements say. A move read off the other
         * account's statement sits on this one too, and says nothing about
         * whether this one's statement is in.
         */
        private val ownStatementRows = rows.filter { row ->
            fromStatement(row) && if (row.type == TransactionType.TRANSFER) importOf(row)?.accountId == account.id else row.accountId == account.id
        }

        /** The days statements cover, joined only where one runs straight into the next. */
        private val covered: List<ClosedRange<LocalDate>> = joined(1)

        private fun joined(apart: Long): List<ClosedRange<LocalDate>> = buildList {
            val spans = batches.mapNotNull { b -> if (b.firstDate != null && b.lastDate != null) b.firstDate..b.lastDate else null } +
                // From before imports were listed, or from the other phone.
                runs(ownStatementRows.filter { importOf(it) == null }.map { it.date }, QUIET_DAYS)
            for (span in spans.sortedBy { it.start }) {
                val last = lastOrNull()
                if (last != null && !span.start.isAfter(last.endInclusive.plusDays(apart))) {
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

        /**
         * Whether a statement would show a payment on [date], given a few
         * days to reach it. The days between one file's last payment and the
         * next one's first aren't known to be in either, unless the balances
         * prove the stretch.
         */
        private fun isCovered(date: LocalDate, proven: List<Proven>): Boolean =
            covered.any { !date.isBefore(it.start) && !date.isAfter(it.endInclusive.minusDays(SETTLE_DAYS)) } ||
                proven.any { it.accountId == account.id && date.isAfter(it.from) && !date.isAfter(it.to.minusDays(SETTLE_DAYS)) }

        /**
         * A whole statement can go missing without a whole month being bare,
         * when they run from the 15th to the 14th.
         */
        fun quietStretches(missing: List<YearMonth>, proven: List<Proven>, findings: MutableList<Finding>) {
            for ((a, b) in covered.zipWithNext()) {
                val from = a.endInclusive
                val to = b.start
                if (ChronoUnit.DAYS.between(from, to) <= STATEMENT_DAYS) continue
                if (missing.any { !it.atEndOfMonth().isBefore(from) && !it.atDay(1).isAfter(to) }) continue
                if (proven.any { it.accountId == account.id && !it.from.isAfter(from) && !it.to.isBefore(to) }) continue
                findings += QuietStretch(account.id, from, to, "quiet:${account.uid}:$from:$to")
            }
        }

        fun months(): Set<YearMonth> =
            ownStatementRows.map { YearMonth.from(it.date) }.toSet() +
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
                // Around a closing day a payment can be either side of it: one
                // that reached the bank late, in a later file with an earlier
                // date, or an alert the next statement put right.
                fun unsure(closing: Closing) = rows.filter { row ->
                    val import = importOf(row)
                    fromStatement(row) && days(row.date, closing.date) <= QUIET_DAYS && (
                        (!row.date.isAfter(closing.date) && import?.accountId == account.id && import.importedAt > closing.batch.importedAt) ||
                            (row.date == closing.date && import == null)
                        )
                }.map { effect(it, account.id) }
                val before = unsure(a)
                val after = unsure(b).map { -it }
                val explained = setOf(before.sum(), after.sum(), before.sum() + after.sum()) + before + before.map { -it } + after + after.map { -it }
                if (off in explained) continue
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
            // One file brought in twice with every payment worded differently
            // doubles nearly all it shares with the first. A single look-alike
            // between two files is more likely a real one the first missed.
            val sameFile = pairs.mapNotNull { files(it) }.groupingBy { it }.eachCount().filter { (files, shared) ->
                val (one, other) = files.toList().map { id -> batches.first { it.id == id } }
                val from = maxOf(one.firstDate!!, other.firstDate!!)
                val to = minOf(one.lastDate!!, other.lastDate!!)
                val most = files.maxOf { id -> rows.count { it.date in from..to && importOf(it)?.id == id } }
                shared >= SAME_FILE && shared >= most * SAME_SHARE
            }.keys
            for (i in pairs.indices) if (files(pairs[i]) in sameFile) pairs[i] = Pair(pairs[i].a, pairs[i].b, true)
            // The surest and nearest first, and each payment in one pair only.
            for (pair in pairs.sortedWith(compareBy({ !it.sure }, { days(it.a.date, it.b.date) }, { it.a.id }, { it.b.id }))) {
                if (pair.a.id in paired || pair.b.id in paired) continue
                paired += pair.a.id
                paired += pair.b.id
                val keep = keeper(pair.a, pair.b)
                val extra = if (keep === pair.a) pair.b else pair.a
                // Dated either side of the day the balance is given for, the
                // extra is the one that moves it: put away, the balance would
                // be wrong. RepaymentPairing leaves these alone too.
                if (account.counts(extra) && !account.counts(keep)) continue
                findings += Doubled(account.id, keep, extra, pair.sure)
            }
        }

        /** The two files a pair came from, when both are this account's and differ. */
        private fun files(pair: Pair): Set<Long>? {
            val one = importOf(pair.a) ?: return null
            val other = importOf(pair.b) ?: return null
            return setOf(one.id, other.id).takeIf { it.size == 2 && one.accountId == account.id && other.accountId == account.id }
        }

        /** Whether two payments of the same amount are one: true for surely, false for maybe, null for no. */
        private fun alike(a: TransactionEntity, b: TransactionEntity, proven: List<Proven>): Boolean? {
            val gap = days(a.date, b.date)
            // Two goes of one regular payment are two payments.
            if (a.recurringRuleId != null && a.recurringRuleId == b.recurringRuleId && gap > 0) return null
            val agree = StatementPriority.payeesAgree(a.description, b.description)
            // Each with a line of its own on the statement: two payments.
            if (a.id !in left && b.id !in left && isKept(a.date) && isKept(b.date)) return null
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
                        // Two files that both cover both days should each have
                        // had both, if there were two: maybe. See sameFile.
                        from != null && other != null && from.accountId == other.accountId ->
                            if (gap <= NEAR_DAYS && covers(from, b.date) && covers(other, a.date)) false else null
                        gap == 0L || (moveAndTold && gap <= NEAR_DAYS) -> false
                        else -> null
                    }
                }
                aRead || bRead -> {
                    val remembered = if (aRead) b else a
                    val reach = if (remembered.recurringRuleId != null || remembered.source == RecordSource.SPREADSHEET) FAR_DAYS else NEAR_DAYS
                    when {
                        gap > reach -> null
                        isCovered(remembered.date, proven) -> agree && gap <= NEAR_DAYS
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

        fun notOnStatement(proven: List<Proven>, paired: Set<Long>, findings: MutableList<Finding>) {
            rows.filter { it.accountId == account.id && it.id !in paired }
                .filter { row ->
                    when {
                        // On a line of a statement that's kept: there it is.
                        row.id !in left -> false
                        // The statement for that day is kept, and hasn't it.
                        isKept(row.date) -> true
                        else -> !fromStatement(row) && isCovered(row.date, proven)
                    }
                }
                .sortedByDescending { it.date }
                .forEach { findings += NotOnStatement(account.id, it, sure = isSpokenFor(it, proven)) }
        }

        fun missingBills(rules: List<RecurringRuleEntity>, proven: List<Proven>, findings: MutableList<Finding>) {
            // A bill can go out on the quiet day or two between statements.
            val days = joined(BETWEEN_DAYS) + proven.filter { it.accountId == account.id }.map { it.from.plusDays(1)..it.to }
            val end = days.maxOfOrNull { it.endInclusive } ?: return
            for (rule in rules) {
                if (rule.accountId != account.id || rule.type == TransactionType.INCOME || rule.frequency in TOO_OFTEN) continue
                fun isIt(row: TransactionEntity, due: LocalDate): Boolean {
                    val gap = days(row.date, due)
                    return row.accountId == account.id && row.type != TransactionType.INCOME && gap <= BILL_DAYS &&
                        (row.recurringRuleId == rule.id || StatementPriority.payeesAgree(rule.name, row.description) || (row.amountMinor == rule.amountMinor && gap <= SETTLE_DAYS))
                }
                val due = generateSequence(0) { it + 1 }.take(MAX_DUE)
                    .map { RecurrenceCalculator.occurrenceDate(rule.startDate, rule.frequency, rule.interval, it) }
                    .takeWhile { date -> !date.isAfter(end) && (rule.endDate == null || !date.isAfter(rule.endDate)) }
                    // Its day, and the days either side it could have gone out on.
                    .filter { date -> days.any { !date.minusDays(BILL_DAYS).isBefore(it.start) && !date.plusDays(BILL_DAYS).isAfter(it.endInclusive) } }
                    .toList()
                val (seen, unseen) = due.partition { date -> rows.any { isIt(it, date) } }
                // Never seen at all, the statement probably calls it something else.
                if (seen.isEmpty() || unseen.isEmpty()) continue
                findings += BillMissing(account.id, rule.name, rule.amountMinor, unseen, "bill:${rule.uid}:${unseen.joinToString(",")}")
            }
        }

        fun deletedSince(batchOf: Map<Long, Long>, findings: MutableList<Finding>) {
            val left = batchOf.values.groupingBy { it }.eachCount()
            // Where the lines are kept, each one gone is named: see linesMissing.
            for (batch in batches - kept.toSet()) {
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

    /** The days a payment could really have gone out on, around the one it's down for. */
    private const val AROUND_BEFORE = 4L
    private const val AROUND_AFTER = 10L

    /** How long a card payment can take to reach the statement. */
    private const val SETTLE_DAYS = 5L

    /** Two tellings of one payment are this close… */
    private const val NEAR_DAYS = 3L

    /** …or this, for one added on its usual day or written down by hand in a sheet. */
    private const val FAR_DAYS = 7L

    /** One statement's last payment to the next one's first, with nothing likely between. */
    private const val BETWEEN_DAYS = 4L

    /** Longer than this with nothing in, and a month's statement could be missing. */
    private const val STATEMENT_DAYS = 27L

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

    /** This many payments shared between two files, and they may be one file. */
    private const val SAME_FILE = 3

    /** Too frequent for a missed one to be told from an early or late one. */
    private val TOO_OFTEN = setOf(Frequency.ONE_OFF, Frequency.DAILY, Frequency.WEEKLY, Frequency.FORTNIGHTLY, Frequency.CUSTOM_DAYS)
}
