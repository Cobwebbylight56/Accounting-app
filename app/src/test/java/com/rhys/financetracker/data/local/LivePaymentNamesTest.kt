package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import com.rhys.financetracker.data.live.LivePaymentRepository
import com.rhys.financetracker.data.live.LivePaymentRepository.Outcome
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.notify.Notifier
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What a payment from an alert is called and filed under, told once or twice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LivePaymentNamesTest {

    private val context = RuntimeEnvironment.getApplication()
    private val name = "live-names-test.db"
    private lateinit var db: AppDatabase
    private lateinit var live: LivePaymentRepository

    private val bank = "co.uk.Nationwide.Mobile"
    private val wallet = "com.google.android.apps.walletnfcrel"

    @Before
    fun setUp() = runBlocking {
        db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        val settings = SettingsRepository(context)
        settings.setLiveAlerts(true)
        live = LivePaymentRepository(db.transactionDao(), db.accountDao(), db.categoryDao(), settings, Notifier(context))
        db.accountDao().insert(
            AccountEntity(
                name = "Nationwide", type = AccountType.CURRENT, personId = null, colorHex = "#000000",
                openingBalanceDate = LocalDate.now().minusDays(5),
            ),
        )
        listOf("Groceries" to CategoryKind.EXPENSE, "Card spending" to CategoryKind.EXPENSE, "Transfers & payments" to CategoryKind.TRANSFER)
            .forEach { (category, kind) -> db.categoryDao().insert(CategoryEntity(name = category, kind = kind, colorHex = "#000000")) }
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(name)
    }

    private suspend fun only() = db.transactionDao().getAll().single()
    private suspend fun categoryOf(id: Long?) = id?.let { db.categoryDao().getById(it)?.name }

    @Test
    fun `the wallet names the shop when the bank's alert came first and didn't`() = runBlocking {
        val now = Instant.now().toEpochMilli()
        assertEquals(Outcome.ADDED, live.record(bank, "Nationwide", "Nationwide", "Card payment of £5.00", now))
        assertEquals("Card spending", categoryOf(only().categoryId))
        assertEquals(Outcome.ALREADY_ADDED, live.record(wallet, "Google Wallet", "Tesco Express", "£5.00 with Visa •••• 1234", now + 1))
        assertEquals("Tesco Express", only().description)
        assertEquals("Groceries", categoryOf(only().categoryId))
    }

    @Test
    fun `a category the user chose is left alone, and a name isn't lost to a nameless alert`() = runBlocking {
        val now = Instant.now().toEpochMilli()
        live.record(bank, "Nationwide", "Nationwide", "Card payment of £5.00", now)
        val chosen = db.categoryDao().getAll().first { it.name == "Transfers & payments" }.id
        db.transactionDao().setCategoryByUser(listOf(only().id), chosen, now)
        live.record(wallet, "Google Wallet", "Tesco Express", "£5.00 with Visa •••• 1234", now + 1)
        assertEquals("Tesco Express", only().description)
        assertEquals(chosen, only().categoryId)
        live.record(bank, "Nationwide", "Nationwide", "Card payment of £5.00", now + 2)
        assertEquals("Tesco Express", only().description)
    }

    @Test
    fun `money sent to somebody is filed as money with them`() = runBlocking {
        live.record(bank, "Nationwide", "Nationwide", "You sent £30.00 to Alex Smith", Instant.now().toEpochMilli())
        assertEquals("Transfers & payments", categoryOf(only().categoryId))
    }
}
