package com.rhys.financetracker.data.sync

import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.entity.TransactionSplitEntity
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Which of two phones' records are one, and what the one says: the same answer on either phone. */
class MergeRulesTest {

    private val bank = "co.uk.Nationwide.Mobile"
    private val wallet = "com.google.android.apps.walletnfcrel"

    private fun pay(
        uid: String,
        what: String = "COSTA",
        day: Int = 10,
        source: RecordSource = RecordSource.MANUAL,
        hash: String? = null,
        account: Long = 1,
        rule: Long? = null,
    ) = TransactionEntity(
        amountMinor = 450, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 12, day), description = what,
        accountId = account, source = source, importHash = hash, recurringRuleId = rule, uid = uid,
    )

    private fun alerted(uid: String, app: String, at: Long, what: String = "COSTA", account: Long = 1) =
        pay(uid, what, source = RecordSource.LIVE, hash = "live:$app:$at:450:EXPENSE", account = account)

    /** Asked from each side: it has to say the same. */
    private fun same(a: TransactionEntity, b: TransactionEntity): Boolean {
        assertEquals("either way round", MergeRules.samePayment(a, b), MergeRules.samePayment(b, a))
        return MergeRules.samePayment(a, b) != null
    }

    @Test
    fun `one alert heard by both phones is one payment, two people's taps are two`() {
        assertEquals(true, same(alerted("a", bank, 1_000_000), alerted("b", bank, 1_020_000)))
        assertEquals("another coffee later", false, same(alerted("a", bank, 1_000_000), alerted("b", bank, 1_400_000)))
        assertEquals("each their own wallet", false, same(alerted("a", wallet, 1_000_000), alerted("b", wallet, 1_020_000)))
        assertEquals("the wallet here, the bank there", true, same(alerted("a", wallet, 1_000_000), alerted("b", bank, 9_000_000)))
        assertEquals("another account", false, same(alerted("a", bank, 1_000_000), alerted("b", bank, 1_000_000, account = 2)))
    }

    @Test
    fun `an alert or a bill on one phone and its statement line on the other are one`() {
        val statement = pay("a", "COSTA LEEDS 221", day = 12, source = RecordSource.STATEMENT, hash = "abc")
        assertEquals(true, same(alerted("b", bank, 1_000_000), statement))
        assertEquals(false, same(alerted("b", bank, 1_000_000, what = "GREGGS"), statement))
        assertEquals("typed in: not assumed", false, same(pay("b"), statement))
        val bill = pay("rule:r1:2026-12-10", "Gym", rule = 5)
        assertEquals("tied to the same bill", true, same(bill, pay("c", "PUREGYM LTD", day = 11, source = RecordSource.LIVE, hash = "live:$bank:1:450:EXPENSE", rule = 5)))
        assertEquals("next month's", false, same(bill, pay("c", "PUREGYM LTD", day = 25, rule = 5)))
        assertEquals("another bill", false, same(bill, pay("c", "PUREGYM LTD", rule = 6)))
    }

    @Test
    fun `two of the same on both phones pair off, the same way on each`() {
        val here = listOf(pay("a2", hash = "h", source = RecordSource.STATEMENT), pay("a1", hash = "h", source = RecordSource.STATEMENT))
        val there = listOf(pay("b1", hash = "h", source = RecordSource.STATEMENT), pay("b2", hash = "h", source = RecordSource.STATEMENT))
        val bucket = { p: TransactionEntity -> p.amountMinor }
        val fromHere = MergeRules.pairs(there, here, { it.uid }, bucket, MergeRules::samePayment).map { (t, o) -> setOf(t.uid, o.uid) }.toSet()
        val fromThere = MergeRules.pairs(here, there, { it.uid }, bucket, MergeRules::samePayment).map { (t, o) -> setOf(t.uid, o.uid) }.toSet()
        assertEquals(2, fromHere.size)
        assertEquals(fromHere, fromThere)
        // Three here and two there: one left over.
        assertEquals(2, MergeRules.pairs(there, here + pay("a3", hash = "h", source = RecordSource.STATEMENT), { it.uid }, bucket, MergeRules::samePayment).size)
    }

    @Test
    fun `the later change stands, but not over the bank's figures or a category somebody chose`() {
        val statement = pay("a", "COSTA LEEDS 221", day = 12, source = RecordSource.STATEMENT, hash = "abc").copy(categoryId = 7, categoryByUser = true)
        val alert = alerted("a", bank, 1).copy(notes = "with Alex", categoryId = 8)
        val one = MergeRules.blend(winner = alert, loser = statement)
        assertEquals("COSTA LEEDS 221", one.description)
        assertEquals(RecordSource.STATEMENT, one.source)
        assertEquals("kept, or the statement would come in twice", "abc", one.importHash)
        assertEquals(7L, one.categoryId)
        assertEquals("with Alex", one.notes)
        // Both chose: the later choice.
        assertEquals(8L, MergeRules.blend(alert.copy(categoryByUser = true), statement).categoryId)
    }

    @Test
    fun `a balance is the one read last, and a bill is on from wherever either phone got to`() {
        val account = AccountEntity(name = "Current", type = AccountType.CURRENT, personId = null, colorHex = "#000000", openingBalanceMinor = 100, balanceReadAt = 5)
        val read = account.copy(name = "Old name", openingBalanceMinor = 900, balanceReadAt = 9)
        assertEquals("Current" to 900L, MergeRules.blend(account, read).let { it.name to it.openingBalanceMinor })
        assertEquals(900L, MergeRules.blend(read, account).openingBalanceMinor)

        val start = LocalDate.of(2026, 1, 1)
        val rule = RecurringRuleEntity(
            name = "Gym", amountMinor = 3_000, type = TransactionType.EXPENSE, frequency = Frequency.MONTHLY,
            startDate = start, nextDueDate = LocalDate.of(2026, 12, 1), accountId = 1,
        )
        val further = rule.copy(amountMinor = 2_500, nextDueDate = LocalDate.of(2027, 1, 1), lastGeneratedDate = LocalDate.of(2026, 12, 1))
        val one = MergeRules.blend(rule, further)
        assertEquals(3_000L to LocalDate.of(2027, 1, 1), one.amountMinor to one.nextDueDate)
        assertNotNull(one.lastGeneratedDate)
        assertEquals("moved to another day: its own", LocalDate.of(2026, 12, 1), MergeRules.blend(rule.copy(startDate = start.plusDays(3)), further).nextDueDate)
    }

    @Test
    fun `a name two records both want goes to the lower uid`() {
        assertEquals(mapOf("b" to "Holiday (2)"), MergeRules.renamed(listOf("b" to "Holiday", "a" to "Holiday", "c" to "Food")))
        assertEquals(mapOf("b" to "Holiday (3)"), MergeRules.renamed(listOf("b" to "Holiday", "a" to "Holiday", "c" to "Holiday (2)")))
        assertEquals("rule:r:1", MergeRules.settledUid("0a", "rule:r:1"))
        assertEquals("0a", MergeRules.settledUid("0b", "0a"))
        assertNull(MergeRules.renamed(listOf("a" to "x"))["a"])
    }

    @Test
    fun `one bill set up on both phones is one payment a month, and a wage is the one the bank told of`() {
        val here = pay("rule:r1:2026-12-03", "Netflix", rule = 5)
        assertEquals(true, same(here, pay("rule:r2:2026-12-03", "Netflix", rule = 5)))
        assertEquals("the month after", false, same(here, pay("rule:r2:2027-01-03", "Netflix", rule = 5)))

        val usual = pay("rule:w:2026-12-25", "Wage", day = 25, rule = 7).copy(type = TransactionType.INCOME, amountMinor = 200_000)
        val told = usual.copy(uid = "b", description = "ACME LTD", date = LocalDate.of(2026, 12, 23), amountMinor = 205_000, source = RecordSource.LIVE, importHash = "live:$bank:1:x")
        assertEquals(true, same(usual, told))
        assertEquals("not a bill's payment for another amount", false, same(usual.copy(type = TransactionType.EXPENSE), told.copy(type = TransactionType.EXPENSE)))
        assertEquals("the bank's figure, whichever was touched last", 205_000L, MergeRules.blend(usual, told).amountMinor)
        assertEquals(205_000L, MergeRules.blend(told, usual).amountMinor)
    }

    @Test
    fun `what a deletion emptied is filled back in, and a line keeps its statement's mark`() {
        val move = pay("a").copy(type = TransactionType.TRANSFER, changedAt = 9)
        assertEquals(4L, MergeRules.blend(move, move.copy(transferAccountId = 4)).transferAccountId)
        assertEquals("a category taken off later stays off", null, MergeRules.blend(pay("a").copy(changedAt = 9, categoryByUser = true), pay("a").copy(changedAt = 8, categoryId = 3)).categoryId)

        val renamed = pay("a", "Coffee with Alex", source = RecordSource.STATEMENT, hash = MergeRules.ELSEWHERE + "h")
        assertEquals("h", MergeRules.blend(renamed, alerted("b", bank, 1)).importHash)
        assertEquals("remade", MergeRules.blend(renamed, pay("a", source = RecordSource.STATEMENT, hash = "remade")).importHash)
        assertEquals("h", MergeRules.fresh(renamed).importHash)
    }

    @Test
    fun `a breakdown follows an amount put right`() {
        fun part(label: String, pence: Long) = TransactionSplitEntity(transactionId = 1, categoryId = null, amountMinor = pence, label = label)
        val parts = listOf(part("Wine", 3_000), part(TransactionSplitEntity.REST, 7_000))
        assertEquals(listOf(3_000L, 9_000L), MergeRules.addingUp(parts, 12_000).map { it.amountMinor })
        assertEquals(parts, MergeRules.addingUp(parts, 10_000))
        assertEquals("the wine alone is more", emptyList<TransactionSplitEntity>(), MergeRules.addingUp(parts, 2_000))
    }

    @Test
    fun `categories inside each other are taken apart at one place`() {
        assertEquals(setOf("a"), MergeRules.ringsBroken(mapOf("a" to "b", "b" to "a", "c" to "b", "d" to null)))
        assertEquals(setOf("a", "x"), MergeRules.ringsBroken(mapOf("b" to "c", "c" to "a", "a" to "b", "x" to "y", "y" to "x")))
        assertEquals(emptySet<String>(), MergeRules.ringsBroken(mapOf("a" to "b", "b" to "c", "c" to null)))
    }
}
