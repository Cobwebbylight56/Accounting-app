package com.rhys.financetracker.domain

import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.StatementLineEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.report.DoubleCheck
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Double check button finds, and what it knows better than to flag. */
class DoubleCheckTest {

    private val current = DoubleCheck.Account(1, "acc-1", "Current account", monthly = true)
    private val saver = DoubleCheck.Account(2, "acc-2", "Saver", monthly = false)
    private val today = LocalDate.of(2026, 4, 10)

    private var nextId = 0L
    private val rows = mutableListOf<TransactionEntity>()
    private val batches = mutableListOf<ImportBatchEntity>()
    private val batchOf = mutableMapOf<Long, Long>()
    private val lines = mutableListOf<StatementLineEntity>()
    private val putAway = mutableListOf<TransactionEntity>()

    /** A line of a statement that's kept: money out, or in when [pence] is above nothing and [isIn]. */
    private fun line(batch: Long, date: LocalDate, what: String, pence: Long, isIn: Boolean = false) {
        lines += StatementLineEntity(id = lines.size + 1L, batchId = batch, position = lines.size, date = date, amountMinor = pence, isIn = isIn, description = what)
    }

    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day)

    private fun row(
        date: LocalDate,
        what: String,
        pence: Long,
        batch: Long? = null,
        source: RecordSource = if (batch != null) RecordSource.STATEMENT else RecordSource.MANUAL,
        type: TransactionType = TransactionType.EXPENSE,
        account: Long = 1,
        to: Long? = null,
        hash: String? = null,
        rule: Long? = null,
    ): TransactionEntity {
        val id = ++nextId
        batch?.let { batchOf[id] = it }
        return TransactionEntity(
            id = id, uid = "u$id", amountMinor = pence, type = type, date = date, description = what, accountId = account,
            transferAccountId = to, source = source, importHash = hash ?: if (source == RecordSource.STATEMENT) "h$id" else null, recurringRuleId = rule,
        ).also { rows += it }
    }

    /** A statement; [closing] is the balance it set the account to. */
    private fun statement(id: Long, first: LocalDate, last: LocalDate, closing: Long? = null, account: Long = 1, added: Int? = null) {
        batches += ImportBatchEntity(
            id = id, accountId = account, fileName = "statement-$id.pdf", importedAt = id * 1_000, firstDate = first, lastDate = last,
            rowsAdded = added ?: 0, rowsUpdated = 0, balanceBeforeMinor = -1, balanceDateBefore = LocalDate.of(2025, 1, 1),
            balanceAfterMinor = closing ?: -1, balanceDateAfter = if (closing != null) last else LocalDate.of(2025, 1, 1),
        )
    }

    private fun check(
        accounts: List<DoubleCheck.Account> = listOf(current),
        rules: List<RecurringRuleEntity> = emptyList(),
        said: Map<Long, Set<YearMonth>> = emptyMap(),
        on: LocalDate = today,
    ) = DoubleCheck.check(accounts, rows, batches, batchOf, rules, said, on, lines, putAway)

    private inline fun <reified T : DoubleCheck.Finding> DoubleCheck.CheckReport.all() = findings.filterIsInstance<T>()

    /** January to March, £1,000 falling by what's spent. */
    private fun threeGoodMonths() {
        statement(1, day(1, 2), day(1, 30), closing = 100_000)
        statement(2, day(2, 1), day(2, 27), closing = 95_000)
        statement(3, day(3, 1), day(3, 31), closing = 93_000)
        row(day(1, 2), "RENT", 50_000, batch = 1)
        row(day(1, 30), "TESCO", 4_000, batch = 1)
        row(day(2, 1), "RENT", 3_000, batch = 2)
        row(day(2, 27), "TESCO", 2_000, batch = 2)
        row(day(3, 1), "BOOTS", 1_500, batch = 3)
        row(day(3, 31), "TESCO", 500, batch = 3)
    }

    @Test
    fun `statements that lead into each other are proved right, with nothing to look at`() {
        threeGoodMonths()
        val report = check()
        assertEquals(emptyList<DoubleCheck.Finding>(), report.findings)
        assertEquals(listOf(DoubleCheck.Proven(1, day(1, 30), day(3, 31))), report.proven)
        assertEquals(6, report.payments)
        assertEquals(3, report.statements)
    }

    @Test
    fun `a payment gone from between two statements shows as the amount missing`() {
        threeGoodMonths()
        rows.removeAll { it.description == "BOOTS" }
        val off = check().all<DoubleCheck.DoesNotAddUp>().single()
        assertEquals("£15 more went out than is here", -1_500L, off.offByMinor)
        assertEquals(day(2, 27), off.from)
        assertEquals(day(3, 31), off.to)
        assertNull(off.turnRound)
    }

    @Test
    fun `a payment read the wrong way round is named`() {
        threeGoodMonths()
        val i = rows.indexOfFirst { it.description == "BOOTS" }
        rows[i] = rows[i].copy(type = TransactionType.INCOME)
        assertEquals("BOOTS", check().all<DoubleCheck.DoesNotAddUp>().single().turnRound?.description)
    }

    @Test
    fun `a missing month is said once, not as money missing too`() {
        threeGoodMonths()
        rows.removeAll { it.date.monthValue == 2 }
        batches.removeAll { it.id == 2L }
        val report = check()
        assertEquals(listOf(YearMonth.of(2026, 2)), report.all<DoubleCheck.MissingMonths>().single().months)
        assertTrue(report.all<DoubleCheck.DoesNotAddUp>().isEmpty())
        // Said to have been empty: not asked about again.
        assertTrue(check(said = mapOf(1L to setOf(YearMonth.of(2026, 2)))).all<DoubleCheck.MissingMonths>().isEmpty())
    }

    @Test
    fun `a payment typed in and on the statement is in twice, and the statement's is kept`() {
        statement(1, day(3, 1), day(3, 31))
        val typed = row(day(3, 9), "Virgin media", 4_650)
        val read = row(day(3, 11), "VIRGIN MEDIA PAYMENTS 9981", 4_650, batch = 1)
        row(day(3, 31), "TESCO", 500, batch = 1)
        val pair = check().all<DoubleCheck.Doubled>().single()
        assertTrue(pair.sure)
        assertEquals(read.id, pair.keep.id)
        assertEquals(typed.id, pair.extra.id)
        // Paired, so it isn't also listed as not on the statement.
        assertTrue(check().all<DoubleCheck.NotOnStatement>().isEmpty())
    }

    @Test
    fun `one file brought in twice with other wording holds it all twice`() {
        statement(1, day(3, 1), day(3, 31))
        statement(2, day(3, 1), day(3, 31))
        for ((d, a, b) in listOf(Triple(3, "TESCO STORES 3294 LEEDS", "Tesco Stores"), Triple(9, "BOOTS 0114 LEEDS", "Boots"), Triple(20, "SHELL ROUNDHAY", "Shell"))) {
            row(day(3, d), a, 2_000L + d, batch = 1)
            row(day(3, d), b, 2_000L + d, batch = 2)
        }
        val pairs = check().all<DoubleCheck.Doubled>()
        assertEquals(3, pairs.size)
        assertTrue(pairs.all { it.sure })
    }

    @Test
    fun `a payment the first file missed is only maybe a double`() {
        // Downloaded on the 11th, before the 10th's had reached the bank's list.
        statement(1, day(3, 1), day(3, 11))
        statement(2, day(3, 1), day(3, 31))
        row(day(3, 9), "TESCO STORES 3294", 1_000, batch = 1)
        row(day(3, 11), "BOOTS", 700, batch = 1)
        row(day(3, 10), "TESCO STORES 3294", 1_000, batch = 2)
        row(day(3, 31), "RENT", 50_000, batch = 2)
        assertFalse(check().all<DoubleCheck.Doubled>().single().sure)
    }

    @Test
    fun `days between two files aren't covered by either`() {
        statement(1, day(1, 1), day(1, 24))
        statement(2, day(1, 31), day(2, 28))
        row(day(1, 24), "TESCO PUMP", 4_000, batch = 1)
        row(day(2, 28), "RENT", 50_000, batch = 2)
        row(day(1, 27), "CAR SERVICE", 25_000, source = RecordSource.LIVE, hash = "live:bank:1")
        row(day(1, 27), "TESCO PUMP", 4_000, source = RecordSource.LIVE, hash = "live:bank:2")
        val report = check(on = day(3, 10))
        assertTrue(report.all<DoubleCheck.NotOnStatement>().isEmpty())
        assertTrue(report.all<DoubleCheck.Doubled>().none { it.sure })
    }

    @Test
    fun `another account's statement doesn't cover this one`() {
        // Moves off the saver's statement, on the other phone, where imports aren't listed.
        listOf(2, 9, 16, 23, 30).forEach { d ->
            row(day(3, d), "TO SAVER", 2_000, source = RecordSource.STATEMENT, type = TransactionType.TRANSFER, to = 2)
        }
        row(day(3, 12), "DENTIST", 6_000, source = RecordSource.LIVE, hash = "live:bank:1")
        val report = check()
        assertTrue(report.all<DoubleCheck.NotOnStatement>().isEmpty())
        assertEquals(1, report.all<DoubleCheck.NoStatements>().size)
    }

    @Test
    fun `a statement missing from the 15th to the 14th is noticed`() {
        statement(1, day(1, 15), day(2, 14))
        statement(2, day(3, 15), day(4, 14))
        listOf(day(1, 15) to 1L, day(2, 14) to 1L, day(3, 15) to 2L, day(4, 14) to 2L).forEach { (d, b) -> row(d, "SHOP $d", 1_000, batch = b) }
        val report = check(on = day(5, 2))
        assertTrue(report.all<DoubleCheck.MissingMonths>().isEmpty())
        val quiet = report.all<DoubleCheck.QuietStretch>().single()
        assertEquals(day(2, 14), quiet.from)
        assertEquals(day(3, 15), quiet.to)
    }

    @Test
    fun `a repayment either side of the card's balance day isn't offered`() {
        val card = DoubleCheck.Account(2, "acc-2", "Capital One", monthly = true, balanceDate = day(3, 10))
        statement(1, day(3, 1), day(3, 31))
        row(day(3, 9), "CAPITAL ONE DD", 5_000, batch = 1, type = TransactionType.TRANSFER, to = 2)
        row(day(3, 11), "PAYMENT THANK YOU", 5_000, source = RecordSource.STATEMENT, type = TransactionType.INCOME, account = 2)
        assertTrue(check(accounts = listOf(current, card)).all<DoubleCheck.Doubled>().isEmpty())
        // Both after it: offered, as maybe.
        assertEquals(1, check(accounts = listOf(current, card.copy(balanceDate = day(3, 1)))).all<DoubleCheck.Doubled>().size)
    }

    @Test
    fun `a payment that reached the bank late isn't money missing`() {
        threeGoodMonths()
        // Dated in January, on February's file: outside January's closing balance.
        val i = rows.indexOfFirst { it.description == "RENT" && it.amountMinor == 3_000L }
        rows[i] = rows[i].copy(date = day(1, 29))
        assertTrue(check().all<DoubleCheck.DoesNotAddUp>().isEmpty())
    }

    @Test
    fun `two real payments the same are left alone`() {
        statement(1, day(3, 1), day(3, 31))
        // Two coffees off one statement.
        row(day(3, 9), "PRET A MANGER", 450, batch = 1)
        row(day(3, 9), "PRET A MANGER", 450, batch = 1)
        // Word for word the same, from before imports were listed.
        row(day(3, 12), "GREGGS", 300, source = RecordSource.STATEMENT, hash = "same")
        row(day(3, 12), "GREGGS", 300, source = RecordSource.STATEMENT, hash = "same")
        // The same amount to somebody else, and the same shop a week apart.
        row(day(3, 15), "BOOTS", 1_000, batch = 1)
        row(day(3, 15), "ARGOS", 1_000, batch = 1)
        assertTrue(check().all<DoubleCheck.Doubled>().isEmpty())
    }

    @Test
    fun `look-alikes the balances prove are not flagged`() {
        statement(1, day(1, 2), day(1, 30), closing = 100_000)
        statement(2, day(2, 1), day(2, 27), closing = 99_000)
        statement(3, day(2, 1), day(2, 27))
        row(day(2, 9), "PRET LEEDS", 500, batch = 2)
        row(day(2, 10), "PRET A MANGER", 500, batch = 3)
        val report = check()
        assertEquals(1, report.proven.size)
        assertTrue(report.all<DoubleCheck.Doubled>().isEmpty())
    }

    @Test
    fun `an alert the statement never showed is pointed out, but not one still on its way`() {
        statement(1, day(3, 1), day(3, 31))
        row(day(3, 1), "RENT", 50_000, batch = 1)
        val never = row(day(3, 10), "HOTEL DEPOSIT", 9_000, source = RecordSource.LIVE, hash = "live:bank:1")
        row(day(3, 30), "PETROL", 4_000, source = RecordSource.LIVE, hash = "live:bank:2")
        row(day(4, 5), "TESCO", 2_000, source = RecordSource.LIVE, hash = "live:bank:3")
        assertEquals(listOf(never.id), check().all<DoubleCheck.NotOnStatement>().map { it.payment.id })
    }

    @Test
    fun `a move and the money arriving told again are maybe one`() {
        statement(1, day(3, 1), day(3, 31))
        val move = row(day(3, 10), "TO SAVER", 20_000, batch = 1, type = TransactionType.TRANSFER, to = 2)
        val arrived = row(day(3, 11), "FROM CURRENT", 20_000, type = TransactionType.INCOME, account = 2)
        val pair = check(accounts = listOf(current, saver)).all<DoubleCheck.Doubled>().single()
        assertEquals(move.id, pair.keep.id)
        assertEquals(arrived.id, pair.extra.id)
        assertFalse(pair.sure)
    }

    @Test
    fun `the same statement on two accounts is one finding`() {
        (1..6).forEach { n ->
            row(day(3, n), "SHOP $n", 1_000L + n, source = RecordSource.STATEMENT)
            row(day(3, n), "SHOP $n", 1_000L + n, source = RecordSource.STATEMENT, account = 2)
        }
        val both = check(accounts = listOf(current, saver)).all<DoubleCheck.OnTwoAccounts>().single()
        assertEquals(6, both.payments)
    }

    @Test
    fun `a bill usually there and not one month is missing`() {
        val sky = RecurringRuleEntity(
            id = 7, uid = "sky", name = "Sky", amountMinor = 3_500, type = TransactionType.EXPENSE, frequency = Frequency.MONTHLY,
            startDate = day(1, 12), nextDueDate = day(4, 12), accountId = 1,
        )
        statement(1, day(1, 1), day(3, 31))
        row(day(1, 12), "SKY DIGITAL", 3_500, batch = 1)
        row(day(3, 13), "SKY DIGITAL", 3_600, batch = 1)
        assertEquals(listOf(day(2, 12)), check(rules = listOf(sky)).all<DoubleCheck.BillMissing>().single().dates)
        // One never seen is probably called something else on the statement.
        assertTrue(check(rules = listOf(sky.copy(name = "Broadband", amountMinor = 1))).all<DoubleCheck.BillMissing>().isEmpty())
    }

    @Test
    fun `payments deleted since a statement came in are counted`() {
        statement(1, day(3, 1), day(3, 31), added = 3)
        row(day(3, 1), "RENT", 50_000, batch = 1)
        assertEquals(2, check().all<DoubleCheck.DeletedSince>().single().count)
    }

    @Test
    fun `an account with nothing in says so`() {
        assertEquals(1, check().all<DoubleCheck.NoStatements>().size)
        assertTrue(check(accounts = listOf(saver)).findings.isEmpty())
    }

    // ------------------------------------------- against every line kept

    @Test
    fun `a line with no payment is missing, and a payment with no line shouldn't be there`() {
        statement(1, day(3, 1), day(3, 31))
        line(1, day(3, 1), "RENT", 50_000)
        line(1, day(3, 9), "TESCO STORES 3012", 4_210)
        line(1, day(3, 18), "NBS PERSONAL LOAN", 22_201)
        line(1, day(3, 31), "NETFLIX", 1_099)
        row(day(3, 1), "RENT", 50_000, batch = 1)
        // Added by the app on the day it was set up for, and by the bank's alert on the day it went.
        val guessed = row(day(3, 5), "car payment", 22_201, type = TransactionType.TRANSFER, to = 9, rule = 4)
        row(day(3, 18), "NBS PERSONAL LOAN", 22_201, source = RecordSource.LIVE, type = TransactionType.TRANSFER, to = 9)
        row(day(3, 31), "Netflix", 1_099)
        val report = check()
        assertEquals(listOf("TESCO STORES 3012"), report.all<DoubleCheck.LineMissing>().map { it.line.description })
        assertEquals(listOf(guessed), report.all<DoubleCheck.NotOnStatement>().map { it.payment })
        assertEquals(4, report.lines)
        assertEquals(1, report.statementsKept)
    }

    @Test
    fun `two the same on the statement need two in the app, and one put away is offered back`() {
        statement(1, day(3, 1), day(3, 31))
        line(1, day(3, 10), "COSTA", 450)
        line(1, day(3, 10), "COSTA", 450)
        line(1, day(3, 31), "NETFLIX", 1_099)
        row(day(3, 10), "COSTA", 450, batch = 1)
        row(day(3, 31), "NETFLIX", 1_099, batch = 1)
        val away = row(day(3, 10), "COSTA", 450, batch = 1).copy(isArchived = true)
        rows.removeAt(rows.lastIndex)
        putAway += away
        val missing = check().all<DoubleCheck.LineMissing>().single()
        assertEquals(away, missing.putAway)
        // Back in, both are real: not one payment in twice.
        rows += away.copy(isArchived = false)
        putAway.clear()
        assertTrue(check().findings.filter { it is DoubleCheck.LineMissing || it is DoubleCheck.Doubled || it is DoubleCheck.NotOnStatement }.isEmpty())
    }

    @Test
    fun `the same month kept as a PDF and a CSV is one month`() {
        statement(1, day(3, 1), day(3, 31))
        statement(2, day(3, 1), day(3, 31))
        for ((batch, prefix) in listOf(1L to "Contactless Payment ", 2L to "")) {
            line(batch, day(3, 1), prefix + "RENT", 50_000)
            line(batch, day(3, 12), prefix + "FRIERS STORE", 600)
            line(batch, day(3, 31), prefix + "NETFLIX", 1_099)
        }
        row(day(3, 1), "RENT", 50_000, batch = 1)
        row(day(3, 12), "FRIERS STORE", 600, batch = 1)
        row(day(3, 31), "NETFLIX", 1_099, batch = 1)
        val report = check()
        assertEquals(3, report.lines)
        assertTrue(report.all<DoubleCheck.LineMissing>().isEmpty())
        assertTrue(report.all<DoubleCheck.NotOnStatement>().isEmpty())
    }

    @Test
    fun `a payment near the end of a statement may be on the next one`() {
        statement(1, day(3, 1), day(3, 28))
        line(1, day(3, 1), "RENT", 50_000)
        line(1, day(3, 28), "NETFLIX", 1_099)
        row(day(3, 1), "RENT", 50_000, batch = 1)
        row(day(3, 28), "NETFLIX", 1_099, batch = 1)
        row(day(3, 27), "SHELL", 4_000, source = RecordSource.LIVE)
        assertTrue(check().all<DoubleCheck.NotOnStatement>().isEmpty())
    }

    @Test
    fun `one payment dated a day apart by two files is one line, and doesn't take the next payment`() {
        statement(1, day(3, 1), day(3, 31))
        statement(2, day(3, 1), day(3, 31))
        for (batch in listOf(1L, 2L)) {
            line(batch, day(3, 1), "RENT", 50_000)
            line(batch, if (batch == 1L) day(3, 28) else day(3, 29), "COSTA LEEDS", 450)
            line(batch, day(3, 31), "NETFLIX", 1_099)
        }
        row(day(3, 1), "RENT", 50_000, batch = 1)
        row(day(3, 28), "COSTA LEEDS", 450, batch = 1)
        row(day(3, 31), "NETFLIX", 1_099, batch = 1)
        row(day(4, 2), "Costa", 450, source = RecordSource.LIVE)
        val report = check()
        assertEquals(3, report.lines)
        assertTrue(report.all<DoubleCheck.LineMissing>().isEmpty())
    }

    @Test
    fun `the last of one month and the first of the next are two, on statements that run on`() {
        statement(1, day(2, 1), day(2, 28))
        statement(2, day(3, 1), day(3, 31))
        line(1, day(2, 1), "RENT", 50_000)
        line(1, day(2, 28), "COSTA", 450)
        line(2, day(3, 1), "COSTA", 450)
        line(2, day(3, 31), "NETFLIX", 1_099)
        assertEquals(4, check().lines)
    }
}
