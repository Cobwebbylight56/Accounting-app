package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.StatementLineEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.repository.BankToldRepository
import com.rhys.financetracker.data.repository.ImportHistoryRepository
import com.rhys.financetracker.data.statements.StatementStore
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.recurrence.toTransaction
import com.rhys.financetracker.domain.report.BillsTold
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The bank's own payments taking the place of what the app only guessed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BankToldTest {

    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val settings = SettingsRepository(context)
    private val told = BankToldRepository(db, settings, Dispatchers.Unconfined)

    @After
    fun tearDown() = db.close()

    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day)

    private suspend fun account(name: String, type: AccountType, balance: Long = 0) = db.accountDao().insert(
        AccountEntity(name = name, type = type, personId = null, colorHex = "#000000", openingBalanceMinor = balance, openingBalanceDate = day(10, 1)),
    )

    private suspend fun live(account: Long, date: LocalDate, what: String, pence: Long, app: String = "co.uk.Nationwide.Mobile") =
        db.transactionDao().insert(
            TransactionEntity(
                amountMinor = pence, type = TransactionType.EXPENSE, date = date, description = what, accountId = account,
                source = RecordSource.LIVE, importHash = "live:$app:${date.toEpochDay()}:$pence:EXPENSE", isCleared = false,
            ),
        )

    @Test
    fun `a loan guessed for the 1st and taken on the 18th counts once, and moves to the 18th`() = runBlocking {
        settings.clearKeptRight()
        val current = account("Current account", AccountType.CURRENT, 100_000)
        val car = account("car", AccountType.LOAN, -500_000)
        val ruleId = db.recurringRuleDao().insert(
            RecurringRuleEntity(
                name = "car payment", amountMinor = 22_201, type = TransactionType.TRANSFER, frequency = Frequency.MONTHLY,
                startDate = day(10, 1), nextDueDate = day(12, 1), accountId = current, transferAccountId = car,
            ),
        )
        val rule = db.recurringRuleDao().getById(ruleId)!!
        val november = db.transactionDao().insert(rule.toTransaction(day(11, 1)))
        val real = live(current, day(11, 18), "NBS PERSONAL LOAN", 22_201)

        told.bills(day(11, 20))
        assertTrue(db.transactionDao().getById(november)!!.isArchived)
        val bank = db.transactionDao().getById(real)!!
        assertEquals("into the loan, as the bill is", TransactionType.TRANSFER to car, bank.type to bank.transferAccountId)
        assertEquals("once is not yet a habit", 1, db.recurringRuleDao().getById(ruleId)!!.startDate.dayOfMonth)
        assertEquals(-500_000L + 22_201, db.accountDao().getBalanceAsOf(car, day(11, 30)))
        assertEquals(100_000L - 22_201, db.accountDao().getBalanceAsOf(current, day(11, 30)))
        assertEquals(setOf(november), settings.keptRight.first().keys)

        val december = db.transactionDao().insert(rule.toTransaction(day(12, 1)))
        live(current, day(12, 18), "NBS PERSONAL LOAN", 22_201)
        told.bills(day(12, 20))
        assertTrue(db.transactionDao().getById(december)!!.isArchived)
        val moved = db.recurringRuleDao().getById(ruleId)!!
        assertEquals(LocalDate.of(2027, 1, 18), moved.nextDueDate)

        // Again changes nothing.
        val before = db.transactionDao().getAll()
        told.bills(day(12, 20))
        assertEquals(before, db.transactionDao().getAll())
    }

    @Test
    fun `an alert on a kept statement takes the statement's word, and a tap named after its card gets its shop`() = runBlocking {
        val current = account("Nationwide Current Account", AccountType.CURRENT)
        val tap = live(current, day(11, 5), "Nationwide FlexDirect", 1_800, app = "com.google.android.apps.walletnfcrel")
        val shop = live(current, day(11, 6), "Tesco Express", 840)
        val other = live(current, day(11, 7), "Boots", 500)
        val batch = db.importBatchDao().insert(
            ImportBatchEntity(
                accountId = current, fileName = "Nov.pdf", importedAt = 1, firstDate = day(11, 1), lastDate = day(11, 30), rowsAdded = 0, rowsUpdated = 0,
                balanceBeforeMinor = null, balanceDateBefore = null, balanceAfterMinor = null, balanceDateAfter = null,
            ),
        )
        db.importBatchDao().insertLines(
            listOf(
                StatementLineEntity(batchId = batch, position = 0, date = day(11, 6), amountMinor = 1_800, isIn = false, description = "THE RED LION LEEDS"),
                StatementLineEntity(batchId = batch, position = 1, date = day(11, 7), amountMinor = 840, isIn = false, description = "TESCO STORES 3012"),
                StatementLineEntity(batchId = batch, position = 2, date = day(11, 8), amountMinor = 500, isIn = false, description = "GREGGS"),
            ),
        )
        told.nameTaps()
        told.lines()
        val rows = db.transactionDao().getAll().associateBy { it.id }
        assertEquals("THE RED LION LEEDS", rows.getValue(tap).description)
        assertEquals(RecordSource.STATEMENT to day(11, 7), rows.getValue(shop).let { it.source to it.date })
        assertEquals("another shop for the same money: left", RecordSource.LIVE, rows.getValue(other).source)
        assertFalse(rows.values.any { it.isArchived })
    }

    @Test
    fun `undoing the import that replaced a bill brings the bill back`() = runBlocking {
        val current = account("Current account", AccountType.CURRENT, 100_000)
        val ruleId = db.recurringRuleDao().insert(
            RecurringRuleEntity(
                name = "Gym", amountMinor = 3_133, type = TransactionType.EXPENSE, frequency = Frequency.MONTHLY,
                startDate = day(12, 1), nextDueDate = day(1, 1).plusYears(1), accountId = current,
            ),
        )
        val guess = db.transactionDao().insert(db.recurringRuleDao().getById(ruleId)!!.toTransaction(day(12, 1)))
        val line = db.transactionDao().insert(
            TransactionEntity(
                amountMinor = 3_133, type = TransactionType.EXPENSE, date = day(12, 9), description = "GYM LEEDS", accountId = current,
                source = RecordSource.STATEMENT, importHash = "h",
            ),
        )
        val history = ImportHistoryRepository(db, db.importBatchDao(), db.transactionDao(), db.accountDao(), StatementStore(context, Dispatchers.Unconfined))
        val batch = history.record(current, "Dec.pdf", listOf(line), 0, day(12, 1), day(12, 31), null, null).batchId
        told.bills(day(12, 31))
        assertTrue(db.transactionDao().getById(guess)!!.isArchived)
        history.undo(batch)
        val back = db.transactionDao().getById(guess)!!
        assertFalse(back.isArchived)
        assertEquals("as it was", null, back.notes)
        assertTrue("and still only a guess", BillsTold.isGuess(back))
    }
}
