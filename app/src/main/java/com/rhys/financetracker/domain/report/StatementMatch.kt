package com.rhys.financetracker.domain.report

import com.rhys.financetracker.data.importer.StatementPriority
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.data.local.entity.StatementLineEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * An account's payments against what its statements say, line for line.
 *
 * Each line is one payment and each payment one line: £4.50 at Costa twice on
 * a statement needs two in the app, and one in the app answers for only one
 * of them. What's left over on either side is what's missing or shouldn't be
 * there.
 */
object StatementMatch {

    data class Matched(
        /** Line to the payment it is. */
        val payments: Map<StatementLineEntity, TransactionEntity>,
        /** On a statement, with no payment here. */
        val linesLeft: List<StatementLineEntity>,
        /** Payments no line answers for. */
        val paymentsLeft: List<TransactionEntity>,
    )

    /** What [line] does to its account's balance. */
    fun effect(line: StatementLineEntity): Long = if (line.isIn) line.amountMinor else -line.amountMinor

    /**
     * Each line once, though two files may both cover its day: the same
     * month as a PDF and a CSV, or statements that overlap. [files] is each
     * file's lines. A line already said by another file is the same money the
     * same day, however it's worded, or the same payee a day or so apart on
     * days both files cover: one gives the day it was bought, the other the
     * day it was taken. Two the same in one file are always two.
     */
    fun once(files: List<List<StatementLineEntity>>): List<StatementLineEntity> {
        val kept = mutableListOf<StatementLineEntity>()
        val days = files.filter { it.isNotEmpty() }.associate { lines -> lines.first().batchId to lines.minOf { it.date }..lines.maxOf { it.date } }
        for (lines in files.filter { it.isNotEmpty() }.sortedBy { it.first().batchId }) {
            val before = kept.groupBy(::effect)
            val spokenFor = mutableSetOf<StatementLineEntity>()
            val new = mutableListOf<StatementLineEntity>()
            // Same day first, so a near one doesn't take its place.
            for (line in lines) {
                val same = before[effect(line)].orEmpty().firstOrNull { it !in spokenFor && it.date == line.date }
                if (same != null) spokenFor += same else new += line
            }
            for (line in new) {
                val near = before[effect(line)].orEmpty().filter { old ->
                    old !in spokenFor && abs(ChronoUnit.DAYS.between(old.date, line.date)) <= SAME_LINE_DAYS &&
                        old.date in days.getValue(line.batchId) && line.date in days.getValue(old.batchId) &&
                        StatementPriority.payeesAgree(old.description, line.description)
                }.minByOrNull { abs(ChronoUnit.DAYS.between(it.date, line.date)) }
                if (near != null) spokenFor += near else kept += line
            }
        }
        return kept.sortedWith(compareBy({ it.date }, { it.batchId }, { it.position }))
    }

    /**
     * Pairs [lines] with [payments], every payment on the account, put away
     * or not left out by the caller. The surest pairs first: the very line it
     * was read from, then the same payee a few days apart, then the same
     * money at the same time whatever each calls it.
     */
    fun match(accountId: Long, lines: List<StatementLineEntity>, payments: List<TransactionEntity>): Matched {
        data class Candidate(val line: StatementLineEntity, val payment: TransactionEntity, val rank: Long)
        val byEffect = payments.groupBy { DoubleCheck.effect(it, accountId) }
        val candidates = lines.flatMap { line ->
            byEffect[effect(line)].orEmpty().mapNotNull { payment -> rank(accountId, line, payment)?.let { Candidate(line, payment, it) } }
        }.sortedWith(compareBy({ it.rank }, { it.line.date }, { it.line.batchId }, { it.line.position }, { it.payment.id }))
        val found = LinkedHashMap<StatementLineEntity, TransactionEntity>()
        val taken = mutableSetOf<Long>()
        for (c in candidates) {
            if (c.line in found || c.payment.id in taken) continue
            found[c.line] = c.payment
            taken += c.payment.id
        }
        return Matched(found, lines.filter { it !in found }, payments.filter { it.id !in taken })
    }

    private fun rank(accountId: Long, line: StatementLineEntity, payment: TransactionEntity): Long? {
        val gap = abs(ChronoUnit.DAYS.between(line.date, payment.date))
        if (gap > FAR_DAYS) return null
        // An alert comes as the money goes: the statement has it that day or
        // later, never days before.
        if (payment.source == RecordSource.LIVE && payment.date.isAfter(line.date.plusDays(1))) return null
        if (payment.importHash != null && payment.importHash == fingerprint(accountId, line)) return 0
        val agree = StatementPriority.payeesAgree(line.description, payment.description)
        return when {
            agree -> 10 + gap
            // A move is dated and named by whichever account's statement came first.
            payment.type == TransactionType.TRANSFER -> 100 + gap
            gap <= NEAR_DAYS -> 1_000 + gap
            else -> null
        }
    }

    private fun fingerprint(accountId: Long, line: StatementLineEntity) = TransactionFingerprint.of(
        accountId, line.date, line.amountMinor, if (line.isIn) TransactionType.INCOME else TransactionType.EXPENSE, line.description,
    )

    /** How far a payment's own date can be from the day the statement gives it. */
    const val FAR_DAYS = 6L

    /** How far apart two files can date one payment. */
    private const val SAME_LINE_DAYS = 3L

    /** With nothing but the amount to go by. */
    private const val NEAR_DAYS = 2L
}
