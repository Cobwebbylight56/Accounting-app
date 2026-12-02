package com.rhys.financetracker.domain

import com.rhys.financetracker.domain.budget.BudgetShares
import org.junit.Assert.assertEquals
import org.junit.Test

/** Each person's column of the budget, always adding up to the penny. */
class BudgetSharesTest {

    private val sam = 1L
    private val alex = 2L
    private val people = listOf(sam, alex)

    @Test
    fun `a month's split is each person's share, a line with none is even, and a different month scales them`() {
        assertEquals(BudgetShares.MonthSplit(mapOf(sam to 12_000L, alex to 8_000L), 0L), BudgetShares.splitFor(mapOf(sam to 12_000L, alex to 8_000L), 20_000, 20_000, people))
        assertEquals(BudgetShares.MonthSplit(mapOf(sam to 10_001L, alex to 10_000L), 0L), BudgetShares.splitFor(emptyMap(), 20_001, 20_001, people))
        // Changed to £300 for the month: £180 and £120.
        assertEquals(BudgetShares.MonthSplit(mapOf(sam to 18_000L, alex to 12_000L), 0L), BudgetShares.splitFor(mapOf(sam to 12_000L, alex to 8_000L), 20_000, 30_000, people))
        // Someone not on the sheet has nothing; what no one has is joint.
        assertEquals(BudgetShares.MonthSplit(mapOf(sam to 12_000L, alex to 0L), 8_000L), BudgetShares.splitFor(mapOf(sam to 12_000L), 20_000, 20_000, people))
    }

    @Test
    fun `scaling never gains or loses a penny`() {
        // £50 and £50, to £100.01.
        val up = BudgetShares.splitFor(mapOf(sam to 5_000L, alex to 5_000L), 10_000, 10_001, people)
        assertEquals(10_001L, up.byPerson.values.sum() + up.joint)
        // £50, £50 and a penny joint, to £150.
        val odd = BudgetShares.splitFor(mapOf(sam to 5_000L, alex to 5_000L), 10_001, 15_000, people)
        assertEquals(15_000L, odd.byPerson.values.sum() + odd.joint)
        val scaled = BudgetShares.scaled(mapOf(sam to 5_000L, alex to 5_000L), 10_000, 10_001)
        assertEquals(10_001L, scaled.values.sum())
        assertEquals(mapOf(sam to 15_000L, alex to 7_500L), BudgetShares.scaled(mapOf(sam to 10_000L, alex to 5_000L), 20_000, 30_000).let { it })
        assertEquals(mapOf(1L to 34L, 2L to 33L, 3L to 33L), BudgetShares.apportion(100, mapOf(1L to 1L, 2L to 1L, 3L to 1L)))
    }

    @Test
    fun `changing one person's share keeps the others and the joint part`() {
        // Not split yet: £100 each, then Sam's is £120.
        assertEquals(mapOf(sam to 12_000L, alex to 10_000L) to 22_000L, BudgetShares.withPerson(emptyMap(), 20_000, people, sam, 12_000))
        // Split with £50 joint: the joint part stays.
        assertEquals(
            mapOf(sam to 10_000L, alex to 2_000L) to 17_000L,
            BudgetShares.withPerson(mapOf(sam to 10_000L, alex to 5_000L), 20_000, people, alex, 2_000),
        )
        // Someone no longer in the app keeps their share, and it isn't counted twice.
        assertEquals(
            mapOf(sam to 10_000L, 9L to 10_000L, alex to 5_000L) to 25_000L,
            BudgetShares.withPerson(mapOf(sam to 10_000L, 9L to 10_000L), 20_000, people, alex, 5_000),
        )
    }
}
