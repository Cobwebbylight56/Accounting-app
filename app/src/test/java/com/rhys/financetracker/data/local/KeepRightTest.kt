package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rhys.financetracker.data.importer.SpreadsheetImporter
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.StatementLineEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.repository.AccountRepository
import com.rhys.financetracker.data.repository.BankToldRepository
import com.rhys.financetracker.data.repository.BillFinderRepository
import com.rhys.financetracker.data.repository.CategoryRepository
import com.rhys.financetracker.data.repository.DoubleCheckRepository
import com.rhys.financetracker.data.repository.ImportHistoryRepository
import com.rhys.financetracker.data.repository.IncomeRepository
import com.rhys.financetracker.data.repository.KeepRightRepository
import com.rhys.financetracker.data.repository.RepaymentRepository
import com.rhys.financetracker.data.repository.StatementRepairRepository
import com.rhys.financetracker.data.repository.TidyUpRepository
import com.rhys.financetracker.data.repository.TransactionRepository
import com.rhys.financetracker.data.statements.StatementStore
import com.rhys.financetracker.data.sync.SyncTriggers
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.recurrence.toTransaction
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Everything the background run does, in the order it does it, on one household. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class KeepRightTest {

    private val context = RuntimeEnvironment.getApplication()
    private val io = Dispatchers.Unconfined
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .addCallback(
            object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) = SyncTriggers.install(db)
            },
        )
        .allowMainThreadQueries().build()
    private val settings = SettingsRepository(context)
    private val doubleCheck = DoubleCheckRepository(db, settings, io)
    private val keepRight: KeepRightRepository

    init {
        val categories = CategoryRepository(db.categoryDao())
        val importer = SpreadsheetImporter(
            context, db.personDao(), db.accountDao(), db.categoryDao(), db.recurringRuleDao(), db.transactionDao(), db.cashPotDao(), categories, io,
        )
        val tidyUp = TidyUpRepository(
            db.transactionDao(), db.accountDao(), db.categoryDao(), categories,
            AccountRepository(db.accountDao(), db.personDao(), db.categoryDao(), db.transactionDao(), db.recurringRuleDao()),
            IncomeRepository(db.incomeChangeDao(), db.personDao(), db.recurringRuleDao(), db.transactionDao(), categories),
            importer,
            BillFinderRepository(db.transactionDao(), db.recurringRuleDao(), db.categoryDao(), db.accountDao(), settings),
            settings,
            TransactionRepository(db.transactionDao(), db.splitDao(), db.receiptDao(), db.importBatchDao()),
            StatementRepairRepository(db, db.transactionDao(), db.accountDao(), db.categoryDao(), db.recurringRuleDao(), settings),
            db.personDao(),
        )
        keepRight = KeepRightRepository(
            db, tidyUp, RepaymentRepository(db, db.transactionDao(), db.accountDao(), db.categoryDao(), importer), doubleCheck,
            BankToldRepository(db, settings, io),
            ImportHistoryRepository(db, db.importBatchDao(), db.transactionDao(), db.accountDao(), StatementStore(context, io)), settings, io,
        )
    }

    @Before
    fun setUp() = runBlocking { settings.forgetHousehold() }

    @After
    fun tearDown() = db.close()

    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day)

    private var sam = 0L
    private var current = 0L

    private suspend fun household() {
        sam = db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000"))
        current = account("Current account", AccountType.CURRENT)
        for ((name, kind) in listOf(
            "Groceries" to CategoryKind.EXPENSE, "Card spending" to CategoryKind.EXPENSE, "Credit & loans" to CategoryKind.EXPENSE,
            "Eating out" to CategoryKind.EXPENSE, "Savings" to CategoryKind.SAVING, "Transfers & payments" to CategoryKind.TRANSFER,
        )) db.categoryDao().insert(CategoryEntity(name = name, kind = kind, colorHex = "#000000"))
    }

    private suspend fun account(name: String, type: AccountType) = db.accountDao().insert(
        AccountEntity(name = name, type = type, personId = sam, colorHex = "#000000", openingBalanceDate = day(9, 1), openingBalanceMinor = if (type == AccountType.CURRENT) 500_000 else -500_000),
    )

    private suspend fun rule(name: String, pence: Long, day: Int, to: Long?, category: Long? = null): RecurringRuleEntity {
        val id = db.recurringRuleDao().insert(
            RecurringRuleEntity(
                name = name, amountMinor = pence, type = if (to != null) TransactionType.TRANSFER else TransactionType.EXPENSE, frequency = Frequency.MONTHLY,
                startDate = day(10, day), nextDueDate = day(12, day), accountId = current, transferAccountId = to, categoryId = category,
            ),
        )
        return db.recurringRuleDao().getById(id)!!
    }

    private suspend fun live(date: LocalDate, what: String, pence: Long) = db.transactionDao().insert(
        TransactionEntity(
            amountMinor = pence, type = TransactionType.EXPENSE, date = date, description = what, accountId = current, source = RecordSource.LIVE,
            importHash = "live:co.uk.Nationwide.Mobile:${date.toEpochDay()}$pence:$pence:EXPENSE",
        ),
    )

    private suspend fun row(id: Long) = db.transactionDao().getById(id)!!

    @Test
    fun `a loan in twice, a shop to sort, and nothing left to do the second time`() = runBlocking {
        household()
        val car = account("car", AccountType.LOAN)
        // Set up as spending on a loan: sorting makes it a move, and it's still the app's guess.
        val loans = db.categoryDao().getAll().first { it.name == "Credit & loans" }.id
        val guess = db.transactionDao().insert(rule("car loan", 22_201, 1, to = null, category = loans).toTransaction(day(12, 1)))
        val real = live(day(12, 18), "NBS CAR LOAN", 22_201)
        val pub = live(day(12, 23), "Riverside Sports Bar", 600)
        val klarna = account("Klarna", AccountType.PAY_LATER)
        val instalment = db.transactionDao().insert(rule("Klarna", 2_499, 1, to = klarna).toTransaction(day(12, 1)))
        val shop = live(day(12, 10), "AMAZON MKTPLACE", 2_499)

        keepRight.run(day(12, 28))
        assertTrue("the guess gave way", row(guess).isArchived)
        assertFalse(row(real).isArchived)
        assertEquals("Eating out", db.categoryDao().getById(row(pub).categoryId!!)!!.name)
        assertEquals("shopping stays shopping", TransactionType.EXPENSE, row(shop).type)
        assertFalse(row(instalment).isArchived)
        assertEquals(500_000L - 22_201 - 600 - 2_499 - 2_499, db.accountDao().getBalanceAsOf(current, day(12, 28)))
        assertTrue(db.accountDao().getBalanceAsOf(car, day(12, 28))!! >= -500_000L)

        val before = db.transactionDao().getAll()
        val rules = db.recurringRuleDao().getAll()
        keepRight.run(day(12, 28))
        assertEquals(before, db.transactionDao().getAll())
        assertEquals(rules, db.recurringRuleDao().getAll())

        // Put back by a person, it stays.
        keepRight.putBack()
        assertFalse(row(guess).isArchived)
        keepRight.run(day(12, 28))
        assertFalse(row(guess).isArchived)
    }

    @Test
    fun `a bill the kept statements don't show is put away, and one they do is not`() = runBlocking {
        household()
        val zopa = account("Zopa", AccountType.CREDIT_CARD)
        val card = rule("Zopa Credit Card", 10_127, 10, to = zopa)
        val never = db.transactionDao().insert(card.toTransaction(day(10, 10)))
        val later = db.transactionDao().insert(card.toTransaction(day(12, 10)))
        val typed = db.transactionDao().insert(
            TransactionEntity(amountMinor = 1_234, type = TransactionType.EXPENSE, date = day(10, 11), description = "Cash to Alex", accountId = current),
        )
        val batch = db.importBatchDao().insert(
            ImportBatchEntity(
                accountId = current, fileName = "Oct.pdf", importedAt = 1, firstDate = day(10, 1), lastDate = day(10, 31), rowsAdded = 0, rowsUpdated = 0,
                balanceBeforeMinor = null, balanceDateBefore = null, balanceAfterMinor = null, balanceDateAfter = null,
            ),
        )
        db.importBatchDao().insertLines(
            listOf(
                StatementLineEntity(batchId = batch, position = 0, date = day(10, 1), amountMinor = 65_000, isIn = false, description = "RENT"),
                StatementLineEntity(batchId = batch, position = 1, date = day(10, 31), amountMinor = 899, isIn = false, description = "SPOTIFY"),
            ),
        )
        keepRight.run(day(12, 28))
        assertTrue(row(never).isArchived)
        assertFalse("no statement for December yet", row(later).isArchived)
        assertFalse("typed in: for a person to say", row(typed).isArchived)
        assertEquals("the two lines with no payment, and the one typed in", mapOf(sam to 3), settings.doubleCheckCounts.first())
        assertEquals(setOf(never), settings.keptRight.first().keys)
    }

    @Test
    fun `what the app does by itself never beats what a person did`() = runBlocking {
        household()
        val pub = live(day(12, 23), "Riverside Sports Bar", 600)
        val stamped = row(pub).changedAt
        val guess = db.transactionDao().insert(rule("Gym", 3_133, 1, to = null).toTransaction(day(12, 1)))
        val made = row(guess).changedAt
        live(day(12, 9), "GYM", 3_133)
        Thread.sleep(20)
        keepRight.run(day(12, 28))
        assertTrue(row(guess).isArchived)
        assertTrue("only just after what it changed: ${row(guess).changedAt - made}", row(guess).changedAt - made in 1..5)
        assertTrue(row(pub).changedAt - stamped <= 5)
        // A person's change is dated now, straight after.
        db.transactionDao().update(row(pub).copy(notes = "Alex's birthday"))
        assertTrue(row(pub).changedAt - stamped >= 20)
    }
}
