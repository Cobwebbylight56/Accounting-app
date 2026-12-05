package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A balance from the bank today, then a payment the bank alerts afterwards:
 * the payment comes off, and one alerted before the balance isn't taken twice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LiveBalanceTest {

    private val context = RuntimeEnvironment.getApplication()
    private val name = "live-balance-test.db"
    private var database: AppDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(name)
    }

    @Test
    fun `a payment alerted after today's balance comes off it`() = runBlocking {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
            .also { database = it }
        val today = LocalDate.of(2026, 11, 20)
        val account = db.accountDao().insert(
            AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = null, colorHex = "#000000", openingBalanceDate = today.minusDays(5)),
        )
        fun live(amount: Long, hash: String, at: Long) = TransactionEntity(
            amountMinor = amount, type = TransactionType.EXPENSE, date = today, description = "TESCO",
            accountId = account, source = RecordSource.LIVE, importHash = hash, createdAt = at,
        )

        // £12 alerted in the morning, then the bank says £1,000 is left.
        val morning = db.transactionDao().insert(live(1_200, "live:a", at = 1_000L))
        db.accountDao().setBalanceAsOf(account, 100_000, today, 2_000L)
        assertEquals(100_000L, db.accountDao().getBalanceAsOf(account, today))

        // £5 alerted in the afternoon comes off what the bank said.
        db.transactionDao().insert(live(500, "live:b", at = 3_000L))
        assertEquals(99_500L, db.accountDao().getBalanceAsOf(account, today))

        // The statement later replaces the morning's alert: the balance
        // already had it, and still does — nothing moves.
        val replaced = db.transactionDao().getById(morning)!!.copy(source = RecordSource.STATEMENT)
        db.transactionDao().update(replaced)
        assertEquals(99_500L, db.accountDao().getBalanceAsOf(account, today))

        // A balance typed in for yesterday, the next morning: yesterday's
        // alerts, all in before it was read, don't count again.
        db.accountDao().setBalanceAsOf(account, 90_000, today, 4_000L)
        assertEquals(90_000L, db.accountDao().getBalanceAsOf(account, today))
    }
}
