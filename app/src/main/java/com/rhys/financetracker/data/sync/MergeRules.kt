package com.rhys.financetracker.data.sync

import com.rhys.financetracker.data.live.BankAlertParser
import com.rhys.financetracker.data.live.BankApps
import com.rhys.financetracker.data.live.LiveTwins
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.BudgetLineEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.SavingsGoalEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.entity.TransactionSplitEntity
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * How two phones' versions of one household become one.
 *
 * Each phone does this for itself, from the same two sets, so every rule here
 * has to give the same answer whichever phone asks: nothing may depend on
 * which side is "ours" or on the order rows come in.
 */
object MergeRules {

    /** The uid two records found to be one go by from now on: a bill's own, so it isn't added again, or the lower. */
    fun settledUid(a: String, b: String): String {
        val billA = a.startsWith(BILL)
        val billB = b.startsWith(BILL)
        return if (billA != billB) (if (billA) a else b) else minOf(a, b)
    }

    /**
     * Pairs records made on each phone apart that are really one. [rank] says
     * how sure a pair is, lowest surest, or null when it isn't one; the
     * surest pairs are made first, each record in one pair at most. Only
     * records with the same [bucket] are compared.
     */
    fun <E> pairs(theirs: List<E>, ours: List<E>, uid: (E) -> String, bucket: (E) -> Any?, rank: (E, E) -> Long?): Map<E, E> {
        if (theirs.isEmpty() || ours.isEmpty()) return emptyMap()
        data class Candidate(val theirs: E, val ours: E, val rank: Long, val low: String, val high: String)
        val ourBuckets = ours.groupBy(bucket)
        val candidates = theirs.flatMap { t ->
            ourBuckets[bucket(t)].orEmpty().mapNotNull { o ->
                rank(t, o)?.let { Candidate(t, o, it, minOf(uid(t), uid(o)), maxOf(uid(t), uid(o))) }
            }
        }.sortedWith(compareBy({ it.rank }, { it.low }, { it.high }))
        val taken = mutableSetOf<String>()
        val paired = LinkedHashMap<E, E>()
        for (c in candidates) {
            if ("t" + uid(c.theirs) in taken || "o" + uid(c.ours) in taken) continue
            taken += "t" + uid(c.theirs)
            taken += "o" + uid(c.ours)
            paired[c.theirs] = c.ours
        }
        return paired
    }

    /**
     * Names for records that can't share one, by uid. The lowest uid keeps
     * the name and the others become "Holiday (2)", the same on both phones.
     * [rows] is uid to name; only those that change are returned.
     */
    fun renamed(rows: List<Pair<String, String>>): Map<String, String> {
        val used = rows.map { it.second }.toMutableSet()
        val changes = mutableMapOf<String, String>()
        rows.groupBy { it.second }.filterValues { it.size > 1 }.toSortedMap().forEach { (name, same) ->
            same.map { it.first }.sorted().drop(1).forEach { uid ->
                var n = 2
                while ("$name ($n)" in used) n++
                changes[uid] = "$name ($n)"
                used += "$name ($n)"
            }
        }
        return changes
    }

    /**
     * How sure it is that two payments with different uids are one, or null
     * when they're two: [a] and [b] with their accounts and bills as this
     * phone numbers them.
     */
    fun samePayment(a: TransactionEntity, b: TransactionEntity): Long? {
        if (a.accountId != b.accountId || a.type != b.type || a.isArchived != b.isArchived) return null
        val days = abs(ChronoUnit.DAYS.between(a.date, b.date))
        val billA = a.uid.startsWith(BILL)
        val billB = b.uid.startsWith(BILL)
        val sameBill = a.recurringRuleId != null && a.recurringRuleId == b.recurringRuleId
        // One bill, set up on both phones and added by each for the same day.
        if (billA && billB) return if (sameBill && a.uid.substringAfterLast(':') == b.uid.substringAfterLast(':')) 0 else null
        if (a.amountMinor != b.amountMinor) {
            // A wage isn't the same each time: the usual one added on one
            // phone is the one the bank told the other of.
            val alike = a.amountMinor <= b.amountMinor * 2 && b.amountMinor <= a.amountMinor * 2
            return if (a.type == TransactionType.INCOME && billA != billB && sameBill && alike && days <= SAME_BILL_DAYS) STATEMENTS + days else null
        }
        val alertA = alert(a)
        val alertB = alert(b)

        // The same line of the same statement, brought in on both phones.
        if (a.importHash != null && a.importHash == b.importHash) return 0
        val agree = LiveTwins.payeesAgree(a.description, b.description) || a.description.equals(b.description, ignoreCase = true)

        // One payment alerted on both phones.
        if (alertA != null && alertB != null) {
            val gap = abs(alertA.postedAt - alertB.postedAt)
            val nameless = BankAlertParser.isNameless(a.description) || BankAlertParser.isNameless(b.description)
            return when {
                // A tap is told on the phone that was tapped, and no other.
                alertA.app == alertB.app && alertA.app in BankApps.CARD_TAP_APPS -> null
                // The bank telling both phones, at the same moment.
                alertA.app == alertB.app -> gap.takeIf { it <= SAME_ALERT_MILLIS && (agree || nameless) }?.let { 1 + it }
                // The wallet on one phone and the bank on the other.
                alertA.app in BankApps.ALSO_TOLD_BY_BANK || alertB.app in BankApps.ALSO_TOLD_BY_BANK ->
                    gap.takeIf { (it <= LiveTwins.TOLD_TWICE_MILLIS && agree) || (it <= LiveTwins.SAME_PAYMENT_MILLIS && nameless) }
                        ?.let { ALERTS + it }
                else -> null
            }
        }

        // The bill the app added on one phone; on the other, the statement or
        // alert that came first and was tied to the same bill.
        if (billA != billB && sameBill && days <= SAME_BILL_DAYS) return STATEMENTS + days
        // Alerted, or added as a bill, on one phone; on the other, its line on the statement.
        val statementA = a.source == RecordSource.STATEMENT
        val statementB = b.source == RecordSource.STATEMENT
        val early = (statementA && (alertB != null || billB)) || (statementB && (alertA != null || billA))
        // Added as a bill on one and alerted on the other.
        val billAlerted = (billA && alertB != null) || (billB && alertA != null)
        return if ((early || billAlerted) && agree && days <= SETTLES_WITHIN_DAYS) STATEMENTS + days else null
    }

    /** The version of a payment that stands: [winner], the later change, with what the other knows better. */
    fun blend(winner: TransactionEntity, loser: TransactionEntity): TransactionEntity {
        var row = winner
        val fromStatement = loser.source == RecordSource.STATEMENT && winner.source != RecordSource.STATEMENT
        val toldByBank = loser.source == RecordSource.LIVE && winner.uid.startsWith(BILL) &&
            winner.source != RecordSource.STATEMENT && winner.source != RecordSource.LIVE
        if (fromStatement || toldByBank) {
            // The bank's own figures, however late the other version was touched.
            // Losing the fingerprint would let the statement come in twice.
            row = row.copy(
                date = loser.date, amountMinor = loser.amountMinor, description = loser.description,
                importHash = loser.importHash, source = loser.source, isCleared = loser.isCleared,
            )
        } else if (BankAlertParser.isNameless(winner.description) && !BankAlertParser.isNameless(loser.description)) {
            row = row.copy(description = loser.description)
        }
        // What a person filed it under beats what the app made of it.
        val theirChoice = loser.categoryByUser && !winner.categoryByUser
        val onlyOne = winner.categoryId == null && !winner.categoryByUser
        if (winner.type == loser.type && loser.categoryId != null && (theirChoice || onlyOne)) {
            row = row.copy(categoryId = loser.categoryId, categoryByUser = loser.categoryByUser)
        }
        val even = winner.changedAt == loser.changedAt
        return row.copy(
            importHash = mark(listOf(row.importHash, winner.importHash, loser.importHash), row.source),
            recurringRuleId = row.recurringRuleId ?: loser.recurringRuleId,
            // A move with nowhere to go to is money lost.
            transferAccountId = row.transferAccountId ?: loser.transferAccountId.takeIf { even || winner.type == TransactionType.TRANSFER },
            categoryId = row.categoryId ?: loser.categoryId.takeIf { even },
            personId = row.personId ?: loser.personId.takeIf { even },
        )
    }

    /**
     * What says where a payment came from, of what both versions have: for a
     * statement's, its fingerprint before an alert's mark, or the statement
     * would come in twice; and one with this phone's own number in it first.
     */
    private fun mark(marks: List<String?>, source: RecordSource): String? {
        val known = marks.filterNotNull()
        val first = if (source == RecordSource.STATEMENT) known.filterNot { it.startsWith("live:") }.ifEmpty { known } else known
        return (first.firstOrNull { !it.startsWith(ELSEWHERE) } ?: first.firstOrNull())?.removePrefix(ELSEWHERE)
    }

    /** [row] as it goes in when the other phone had it and this one didn't. */
    fun fresh(row: TransactionEntity): TransactionEntity = row.copy(importHash = row.importHash?.removePrefix(ELSEWHERE))

    // Records last changed at the same moment are the same record, but for
    // what one phone's database emptied: the category, person or account it
    // named was deleted there. When that deletion was overruled, what it
    // named is back, and the version that still names it is the right one.

    fun blend(winner: CategoryEntity, loser: CategoryEntity): CategoryEntity =
        if (winner.changedAt != loser.changedAt) winner else winner.copy(parentId = winner.parentId ?: loser.parentId)

    fun blend(winner: SavingsGoalEntity, loser: SavingsGoalEntity): SavingsGoalEntity =
        if (winner.changedAt != loser.changedAt) {
            winner
        } else {
            winner.copy(accountId = winner.accountId ?: loser.accountId, personId = winner.personId ?: loser.personId)
        }

    fun blend(winner: BudgetLineEntity, loser: BudgetLineEntity): BudgetLineEntity =
        if (winner.changedAt != loser.changedAt) {
            winner
        } else {
            winner.copy(categoryId = winner.categoryId ?: loser.categoryId, accountId = winner.accountId ?: loser.accountId)
        }

    /**
     * A breakdown made to come to [amountMinor] again, when the amount was
     * put right on one phone and the breakdown made on the other: the rest of
     * the shop takes up the difference, or, when the parts alone come to
     * more, there's none. As SplitRepository.reconcile does on one phone.
     */
    fun addingUp(parts: List<TransactionSplitEntity>, amountMinor: Long): List<TransactionSplitEntity> {
        if (parts.isEmpty() || parts.sumOf { it.amountMinor } == amountMinor) return parts
        val named = parts.filterNot { it.label == TransactionSplitEntity.REST && it.categoryId == null }
        val rest = amountMinor - named.sumOf { it.amountMinor }
        if (rest < 0 || named.isEmpty()) return emptyList()
        val whole = if (rest == 0L) named else named + named.first().copy(categoryId = null, amountMinor = rest, label = TransactionSplitEntity.REST)
        return whole.mapIndexed { i, part -> part.copy(position = i) }
    }

    /**
     * Categories to take out of their group, by uid, given each one's group:
     * where one phone put Food in Kids and the other Kids in Food, each is
     * inside the other and neither is anywhere. The lowest uid in the ring
     * comes out.
     */
    fun ringsBroken(groupOf: Map<String, String?>): Set<String> {
        val out = mutableSetOf<String>()
        val clear = mutableSetOf<String>()
        for (start in groupOf.keys.sorted()) {
            val path = mutableListOf<String>()
            var at: String? = start
            while (at != null && at !in clear && at !in path) {
                path += at
                at = if (at in out) null else groupOf[at]
            }
            if (at != null && at in path) out += path.drop(path.indexOf(at)).min()
            clear += path
        }
        return out
    }

    /** The later change, with whichever balance was read from the bank last. */
    fun blend(winner: AccountEntity, loser: AccountEntity): AccountEntity {
        val row = if (winner.changedAt == loser.changedAt) winner.copy(personId = winner.personId ?: loser.personId) else winner
        if (loser.balanceReadAt <= winner.balanceReadAt) return row
        return row.copy(
            openingBalanceMinor = loser.openingBalanceMinor,
            openingBalanceDate = loser.openingBalanceDate,
            balanceReadAt = loser.balanceReadAt,
        )
    }

    /** The later change, on from wherever either phone has got to with it. */
    fun blend(winner: RecurringRuleEntity, loser: RecurringRuleEntity): RecurringRuleEntity {
        val sameSchedule = winner.frequency == loser.frequency && winner.interval == loser.interval && winner.startDate == loser.startDate
        val even = winner.changedAt == loser.changedAt
        val row = winner.copy(
            transferAccountId = winner.transferAccountId ?: loser.transferAccountId.takeIf { even || winner.type == TransactionType.TRANSFER },
            categoryId = winner.categoryId ?: loser.categoryId.takeIf { even },
            personId = winner.personId ?: loser.personId.takeIf { even },
        )
        if (!sameSchedule) return row
        return row.copy(
            nextDueDate = maxOf(winner.nextDueDate, loser.nextDueDate),
            lastGeneratedDate = listOfNotNull(winner.lastGeneratedDate, loser.lastGeneratedDate).maxOrNull(),
            occurrencesGenerated = maxOf(winner.occurrencesGenerated, loser.occurrencesGenerated),
        )
    }

    private data class Alerted(val app: String, val postedAt: Long)

    /** The alert a payment came from, from its "live:<app>:<posted>:…" mark. */
    private fun alert(row: TransactionEntity): Alerted? {
        if (row.source != RecordSource.LIVE) return null
        val parts = row.importHash?.split(':') ?: return null
        if (parts.size < 3 || parts[0] != "live") return null
        return Alerted(parts[1], parts[2].toLongOrNull() ?: return null)
    }

    private const val BILL = "rule:"

    /** Before a fingerprint with the other phone's number for the account in it, that couldn't be remade with this one's. */
    const val ELSEWHERE = "elsewhere:"

    /** How far apart two phones hear one alert from the bank. */
    private const val SAME_ALERT_MILLIS = 90_000L

    /** How long after an alert or a bill's day the statement can date a payment. */
    private const val SETTLES_WITHIN_DAYS = 4L
    private const val SAME_BILL_DAYS = 10L

    // How sure, in order: an alert heard twice, wallet and bank, then by the day.
    private const val ALERTS = 1_000_000L
    private const val STATEMENTS = 1_000_000_000L
}
