package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import com.rhys.financetracker.data.importer.SpreadsheetImporter
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.recurrence.RecurringTransactionGenerator
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A wage the app pays in itself lands on the working day, as the bank pays it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WagePaydayTest {

    private val context = RuntimeEnvironment.getApplication()
    private val name = "wage-payday-test.db"
    private var database: AppDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(name)
    }

    @Test
    fun `a wage due on a Sunday is paid in on the Friday, once`() = runBlocking {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
            .also { database = it }
        val account = db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = null, colorHex = "#000000"))
        val sunday = LocalDate.of(2026, 6, 28)
        val friday = LocalDate.of(2026, 6, 26)
        db.recurringRuleDao().insert(
            RecurringRuleEntity(
                name = "Sam's wage",
                amountMinor = 200_000,
                type = TransactionType.INCOME,
                frequency = Frequency.MONTHLY,
                startDate = sunday,
                nextDueDate = sunday,
                accountId = account,
                notes = SpreadsheetImporter.WAGE_MARKER,
            ),
        )
        val generator = RecurringTransactionGenerator(db.recurringRuleDao(), db.transactionDao())

        generator.generateDue(through = friday.minusDays(1))
        assertEquals("not before the Friday", 0, db.transactionDao().getAll().size)

        generator.generateDue(through = friday)
        assertEquals(listOf(friday), db.transactionDao().getAll().map { it.date })

        // Sunday comes: still the one wage.
        generator.generateDue(through = sunday)
        assertEquals(1, db.transactionDao().getAll().size)
    }
}
