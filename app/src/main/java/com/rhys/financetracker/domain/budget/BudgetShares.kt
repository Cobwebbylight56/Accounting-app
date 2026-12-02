package com.rhys.financetracker.domain.budget

/**
 * Each person's part of a budget line — the columns of the household sheet:
 *
 * ```
 *              Rhys    Hannah    both
 *  fuel         120        80     200
 * ```
 *
 * A line's total is everyone's shares plus anything not anyone's in
 * particular. A line with no shares is split evenly between the people,
 * and a month whose budget differs from usual (changed for the month, or
 * an aim following its average) scales every share alike.
 */
object BudgetShares {

    /** Each person's part of a month's budget, and the joint part no one person has. */
    data class MonthSplit(val byPerson: Map<Long, Long>, val joint: Long)

    /**
     * A month whose budget is [monthTotal], for a line usually [usualTotal]
     * split as [shares], shared between [people]: everyone's part and the
     * joint part, in whole pennies that add up to [monthTotal] exactly. A
     * line with no shares is split evenly; a share of someone no longer in
     * [people] counts as joint.
     */
    fun splitFor(shares: Map<Long, Long>, usualTotal: Long, monthTotal: Long, people: List<Long>): MonthSplit {
        if (people.isEmpty()) return MonthSplit(emptyMap(), monthTotal)
        if (shares.isEmpty() || usualTotal <= 0L) return MonthSplit(evenly(monthTotal, people), 0L)
        val theirs = people.associateWith { shares[it] ?: 0L }
        val joint = (usualTotal - theirs.values.sum()).coerceAtLeast(0L)
        val parts = apportion(monthTotal, theirs + (JOINT to joint))
        return MonthSplit(parts - JOINT, parts[JOINT] ?: 0L)
    }

    /**
     * [total] shared out in proportion to [weights], in whole pennies that
     * add up to [total] exactly: each gets its rounded-down part, and the
     * pennies left go to the largest fractions.
     */
    fun apportion(total: Long, weights: Map<Long, Long>): Map<Long, Long> {
        if (weights.isEmpty()) return emptyMap()
        val sum = weights.values.sum()
        if (sum <= 0L) return evenly(total, weights.keys.toList())
        val exact = weights.mapValues { (_, weight) -> total.toDouble() * weight / sum }
        val parts = exact.mapValues { kotlin.math.floor(it.value).toLong() }.toMutableMap()
        var left = total - parts.values.sum()
        for (key in exact.entries.sortedByDescending { it.value - kotlin.math.floor(it.value) }.map { it.key }) {
            if (left <= 0L) break
            parts[key] = parts.getValue(key) + 1
            left--
        }
        return parts
    }

    /** [total] split evenly between [people], the odd pennies to the first. */
    fun evenly(total: Long, people: List<Long>): Map<Long, Long> {
        if (people.isEmpty()) return emptyMap()
        val each = total / people.size
        val left = total - each * people.size
        return people.mapIndexed { i, id -> id to each + if (i.toLong() < left) 1L else 0L }.toMap()
    }

    /**
     * [personId]'s share changed to [amount]: the new shares and the line's
     * new total. A line that wasn't split yet is split evenly first, so the
     * others keep what they had; the joint part — whatever no share covers —
     * stays as it was.
     */
    fun withPerson(shares: Map<Long, Long>, total: Long, people: List<Long>, personId: Long, amount: Long): Pair<Map<Long, Long>, Long> {
        val start = if (shares.isEmpty()) evenly(total, people) else shares
        val joint = (total - start.values.sum()).coerceAtLeast(0L)
        val updated = start + (personId to amount.coerceAtLeast(0L))
        return updated to updated.values.sum() + joint
    }

    /** [shares] scaled so the line comes to [newTotal], the joint part scaled alike, adding up exactly. */
    fun scaled(shares: Map<Long, Long>, oldTotal: Long, newTotal: Long): Map<Long, Long> {
        if (shares.isEmpty() || oldTotal <= 0L) return shares
        val joint = (oldTotal - shares.values.sum()).coerceAtLeast(0L)
        return apportion(newTotal, shares + (JOINT to joint)) - JOINT
    }

    /** Stands for the joint part among people's ids while sharing out. */
    private const val JOINT = Long.MIN_VALUE
}
