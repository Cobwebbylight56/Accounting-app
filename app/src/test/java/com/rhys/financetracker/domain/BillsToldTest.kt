package com.rhys.financetracker.domain

import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.report.BillsTold
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a bill the app added gives way to the bank's own payment, and when it doesn't. */
class BillsToldTest {

    private val accounts = listOf(
        Triple(1L, "Current account", AccountType.CURRENT), Triple(5L, "car", AccountType.LOAN), Triple(6L, "Zopa", AccountType.CREDIT_CARD),
        Triple(7L, "Moneybox LISA", AccountType.SAVINGS), Triple(8L, "Personal loan", AccountType.LOAN), Triple(9L, "Klarna", AccountType.PAY_LATER),
    ).associate { (id, name, type) -> id to AccountEntity(id = id, name = name, type = type, personId = null, colorHex = "#000000") }
    private var nextId = 0L

    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day)

    private fun rule(id: Long, name: String, pence: Long, day: Int = 1, to: Long? = null, variable: Boolean = false, frequency: Frequency = Frequency.MONTHLY) =
        RecurringRuleEntity(
            id = id, uid = "r$id", name = name, amountMinor = pence, type = if (to != null) TransactionType.TRANSFER else TransactionType.EXPENSE,
            frequency = frequency, startDate = day(1, day), nextDueDate = day(12, day), accountId = 1, transferAccountId = to, isVariableAmount = variable,
        )

    private fun guess(rule: RecurringRuleEntity, date: LocalDate) = TransactionEntity(
        id = ++nextId, uid = "rule:${rule.uid}:$date", amountMinor = rule.amountMinor, type = rule.type, date = date, description = rule.name,
        accountId = 1, transferAccountId = rule.transferAccountId, recurringRuleId = rule.id, createdAt = 5, updatedAt = 5,
    )

    private fun bank(date: LocalDate, what: String, pence: Long, to: Long? = null, source: RecordSource = RecordSource.LIVE) = TransactionEntity(
        id = ++nextId, uid = "b$nextId", amountMinor = pence, type = if (to != null) TransactionType.TRANSFER else TransactionType.EXPENSE, date = date,
        description = what, accountId = 1, transferAccountId = to, source = source, importHash = "h$nextId",
    )

    private fun plan(rules: List<RecurringRuleEntity>, vararg rows: TransactionEntity, on: LocalDate = day(12, 28), keep: Set<String> = emptySet()) =
        BillsTold.plan(rows.toList(), rules, accounts, keep, on)

    private fun BillsTold.Result.pairs() = joins.map { it.guess.date to it.bank.date }

    private val car = rule(1, "car payment", 22_201, to = 5)

    @Test
    fun `the loan set up for the 1st and taken on the 18th is that one payment`() {
        val december = guess(car, day(12, 1))
        assertEquals(listOf(day(12, 1) to day(12, 18)), plan(listOf(car), december, bank(day(12, 18), "NBS PERSONAL LOAN", 22_201, to = 5)).pairs())
        // The bank doesn't always say where it went: a loan, to the penny, is the loan.
        assertEquals(1, plan(listOf(car), december, bank(day(12, 18), "NBS PERSONAL LOAN", 22_201)).joins.size)
        // Not next month's, though the 1st of January is nearer.
        assertEquals(
            listOf(day(12, 1) to day(12, 18)),
            plan(listOf(car), december, guess(car, day(1, 1).plusYears(1)), bank(day(12, 18), "NBS PERSONAL LOAN", 22_201, to = 5)).pairs(),
        )
    }

    @Test
    fun `going to another account, a person says`() {
        val result = plan(listOf(car), guess(car, day(12, 1)), bank(day(12, 18), "NBS PERSONAL LOAN", 22_201, to = 8))
        assertTrue(result.joins.isEmpty())
        assertEquals(1, result.maybes.size)
    }

    @Test
    fun `two real payments both stay, and a round sum proves nothing`() {
        // Two of the same from the bank: one is the bill, and neither goes.
        val result = plan(listOf(car), guess(car, day(12, 1)), bank(day(12, 3), "CAR", 22_201, to = 5), bank(day(12, 18), "CAR", 22_201, to = 5))
        assertEquals(listOf(day(12, 1) to day(12, 3)), result.pairs())
        val moneybox = rule(2, "Moneybox", 10_000, to = 7)
        assertTrue(plan(listOf(moneybox), guess(moneybox, day(12, 1)), bank(day(12, 9), "CASH WITHDRAWAL", 10_000)).joins.isEmpty())
        assertEquals(1, plan(listOf(moneybox), guess(moneybox, day(12, 1)), bank(day(12, 3), "MONEYBOX SAVE", 10_000)).joins.size)
    }

    @Test
    fun `a card's direct debit is whatever it was that month, once it's had time to come`() {
        val zopa = rule(3, "Zopa Credit Card", 10_127, day = 27, to = 6, variable = true)
        val rows = arrayOf(guess(zopa, day(10, 27)), bank(day(11, 6), "Direct debit ZOPA CREDIT", 899, to = 6, source = RecordSource.STATEMENT))
        assertEquals(listOf(day(10, 27) to day(11, 6)), plan(listOf(zopa), *rows).pairs())
        assertTrue("too soon to say", plan(listOf(zopa), *rows, on = day(10, 30)).joins.isEmpty())
        assertTrue("not a set amount", plan(listOf(zopa.copy(isVariableAmount = false)), *rows).joins.isEmpty())
    }

    @Test
    fun `one somebody has touched is left alone`() {
        val told = bank(day(12, 18), "CAR", 22_201, to = 5)
        val made = guess(car, day(12, 1))
        assertTrue(plan(listOf(car), made.copy(updatedAt = 9), told).joins.isEmpty())
        assertTrue(plan(listOf(car), made.copy(source = RecordSource.LIVE, importHash = "live:x"), told).joins.isEmpty())
        assertTrue(plan(listOf(car), made, told, keep = setOf(made.uid)).joins.isEmpty())
        assertTrue("another bill's payment", plan(listOf(car), made, told.copy(recurringRuleId = 9)).joins.isEmpty())
    }

    @Test
    fun `weekly ones only match their own week, and yearly ones their own month`() {
        val weekly = rule(4, "Cleaner", 2_550, frequency = Frequency.WEEKLY)
        assertTrue(plan(listOf(weekly), guess(weekly, day(12, 3)), bank(day(12, 7), "CLEANER", 2_550)).joins.isEmpty())
        assertEquals(1, plan(listOf(weekly), guess(weekly, day(12, 3)), bank(day(12, 4), "CLEANER", 2_550)).joins.size)
        val yearly = rule(5, "TV licence", 17_450, frequency = Frequency.YEARLY)
        assertEquals(1, plan(listOf(yearly), guess(yearly, day(10, 1)), bank(day(10, 20), "TV LICENCE", 17_450)).joins.size)
        assertTrue(plan(listOf(yearly), guess(yearly, day(10, 1)), bank(day(11, 20), "TV LICENCE", 17_450)).joins.isEmpty())
    }

    @Test
    fun `the bill's day moves once the bank has taken it on another twice running`() {
        val november = bank(day(11, 18), "CAR", 22_201)
        val december = bank(day(12, 20), "CAR", 22_201)
        assertEquals(18, BillsTold.realDay(car, listOf(november, december)))
        assertNull(BillsTold.realDay(car, listOf(december)))
        assertNull("a month between them", BillsTold.realDay(car, listOf(bank(day(10, 18), "CAR", 22_201), december)))
        assertNull("near enough its day", BillsTold.realDay(car, listOf(bank(day(11, 3), "CAR", 1), bank(day(12, 1), "CAR", 1))))
        assertNull("the 31st is next to the 1st", BillsTold.realDay(car, listOf(bank(day(7, 31), "CAR", 1), bank(day(8, 31), "CAR", 1))))
    }

    @Test
    fun `the same odd amount in a shop is a shop, and a person is asked`() {
        val klarna = rule(6, "Klarna", 2_499, to = 9)
        val result = plan(listOf(klarna), guess(klarna, day(12, 1)), bank(day(12, 10), "AMAZON MKTPLACE", 2_499))
        assertTrue(result.joins.isEmpty())
        assertEquals(1, result.maybes.size)
        assertTrue(plan(listOf(car), guess(car, day(12, 1)), bank(day(12, 18), "LEEDS CYCLES", 22_201)).joins.isEmpty())
    }

    @Test
    fun `said to be right, it's no guess on either phone`() {
        val made = guess(car, day(12, 1))
        val said = BillsTold.saidRight(made, now = 5)
        assertTrue(BillsTold.isGuess(made) && !BillsTold.isGuess(said))
        assertEquals("once is enough", said, BillsTold.saidRight(said, now = 9))
    }

    @Test
    fun `moving to its real day, a bill only leaves behind what will be added again`() {
        val rows = (3..12).map { guess(car, day(it, 1)) }
        // Next goes out on 18 December: that takes 1 December's place, and no other's.
        assertEquals(listOf(day(12, 1)), BillsTold.leftBehind(car, rows, after = day(2, 18), next = day(12, 18)).map { it.date })
        assertEquals(listOf(day(11, 1), day(12, 1)), BillsTold.leftBehind(car, rows, after = day(2, 18), next = day(11, 18)).map { it.date })
    }

    @Test
    fun `a day set by hand stands until the bank says otherwise twice since`() {
        val november = bank(day(11, 18), "CAR", 22_201)
        val december = bank(day(12, 18), "CAR", 22_201)
        val since = java.time.ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertNull(BillsTold.realDay(car.copy(changedAt = since), listOf(november, december)))
    }
}
