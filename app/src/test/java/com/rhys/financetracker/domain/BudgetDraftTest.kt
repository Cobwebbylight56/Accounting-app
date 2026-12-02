package com.rhys.financetracker.domain

import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.data.repository.DraftLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A line read from the spreadsheet, while it's being checked. */
class BudgetDraftTest {

    private val names = mapOf(1L to "Sam", 2L to "Alex")

    @Test
    fun `parts as read stay as read, even with a joint part`() {
        // £250 on the sheet: Sam £100, Alex £100, and £50 that's no one's in particular.
        val draft = DraftLine("Food", 25_000, shares = mapOf(1L to 10_000L, 2L to 10_000L), names = names)
        assertEquals(mapOf(1L to 10_000L, 2L to 10_000L), draft.shownShares)
        assertEquals("Sam ${Money.format(10_000)} · Alex ${Money.format(10_000)}", draft.sharesText)
    }

    @Test
    fun `a total changed while checking changes every part alike, the joint part too`() {
        val draft = DraftLine("Food", 25_000, shares = mapOf(1L to 10_000L, 2L to 10_000L), names = names)
            .copy(amountMinor = 50_000)
        assertEquals(mapOf(1L to 20_000L, 2L to 20_000L), draft.shownShares)
        // What's shown follows the new total, not the sheet's.
        assertEquals("Sam ${Money.format(20_000)} · Alex ${Money.format(20_000)}", draft.sharesText)
    }

    @Test
    fun `changed back, the parts are as read`() {
        val draft = DraftLine("Fuel", 20_000, shares = mapOf(1L to 12_000L, 2L to 8_000L), names = names)
            .copy(amountMinor = 30_000).copy(amountMinor = 20_000)
        assertEquals(mapOf(1L to 12_000L, 2L to 8_000L), draft.shownShares)
    }

    @Test
    fun `a line that's no one's says so, and one with nothing to count isn't matched`() {
        val draft = DraftLine("Window cleaner", 1_500)
        assertNull(draft.sharesText)
        assertFalse(draft.matched)
        assertTrue(draft.copy(categoryId = 3L).matched)
        assertTrue(draft.copy(accountId = 4L).matched)
    }
}
