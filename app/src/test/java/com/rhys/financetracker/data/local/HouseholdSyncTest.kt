package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.backup.BackupManager
import com.rhys.financetracker.data.backup.BackupSerializer
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.entity.TransactionSplitEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.repository.SeedRepository
import com.rhys.financetracker.data.sync.HouseholdSync
import com.rhys.financetracker.data.sync.SyncTriggers
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.TransactionType
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Two phones, one household: what each ends up holding after they sync. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HouseholdSyncTest {

    private val context = RuntimeEnvironment.getApplication()
    private val opened = mutableListOf<Pair<String, AppDatabase>>()

    @After
    fun tearDown() {
        opened.forEach { (name, db) -> db.close(); context.deleteDatabase(name) }
    }

    private inner class Phone(val device: String) {
        val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "$device.db")
            .addMigrations(*Migrations.ALL)
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) = SyncTriggers.install(db)
                },
            )
            .allowMainThreadQueries()
            .build()
            .also { opened += "$device.db" to it }
        private val settings = SettingsRepository(context)
        private val serializer = BackupSerializer()
        private val backups = BackupManager(context, db, serializer, SeedRepository(db, settings), settings, Dispatchers.Unconfined)
        val sync = HouseholdSync(db, serializer, backups)

        suspend fun payments() = db.transactionDao().getAll().map { it.description }.sorted()
    }

    private suspend fun AppDatabase.pay(account: Long, what: String, pence: Long, day: Int) =
        transactionDao().insert(
            TransactionEntity(amountMinor = pence, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 12, day), description = what, accountId = account),
        )

    @Test
    fun `the first sync gives the other phone this household, then both keep each other's changes`() = runBlocking {
        val sams = Phone("phone-a")
        val alexs = Phone("phone-b")
        // Sam's phone has the household; Alex's has a start of its own.
        val sam = sams.db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000"))
        val current = sams.db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = sam, colorHex = "#000000"))
        val tesco = sams.db.pay(current, "TESCO", 4_860, 1)
        sams.db.splitDao().insertAll(listOf(TransactionSplitEntity(transactionId = tesco, categoryId = null, amountMinor = 185, label = "Drink")))
        val gym = sams.db.pay(current, "GYM", 3_000, 2)
        val lunch = sams.db.pay(current, "LUNCH", 650, 3)
        alexs.db.personDao().insert(PersonEntity(name = "Alex", colorHex = "#000000"))

        val first = alexs.sync.adopt(sams.sync.snapshot("phone-a"), "phone-b")
        assertTrue("adopted: $first", first is AppResult.Success)
        assertEquals(listOf("Sam"), alexs.db.personDao().getAll().map { it.name })
        assertEquals(listOf("GYM", "LUNCH", "TESCO"), alexs.payments())
        assertEquals("the breakdown came too", 1, alexs.db.splitDao().getAll().size)
        assertEquals(
            sams.db.transactionDao().getAll().map { it.uid }.toSet(),
            alexs.db.transactionDao().getAll().map { it.uid }.toSet(),
        )

        // Apart: each adds one; Sam deletes the gym; both change lunch, Alex later.
        sams.db.pay(current, "FUEL", 5_000, 4)
        val alexsCurrent = alexs.db.accountDao().getAll().single().id
        alexs.db.pay(alexsCurrent, "CINEMA", 1_800, 5)
        sams.db.transactionDao().delete(sams.db.transactionDao().getById(gym)!!)
        val samsLunch = sams.db.transactionDao().getById(lunch)!!
        sams.db.transactionDao().update(samsLunch.copy(description = "LUNCH (Sam)"))
        Thread.sleep(5)
        val alexsLunch = alexs.db.transactionDao().getAll().first { it.uid == samsLunch.uid }
        alexs.db.transactionDao().update(alexsLunch.copy(description = "LUNCH (Alex)"))

        // Together: each sends what it has, each merges the other's.
        val fromSam = sams.sync.snapshot("phone-a")
        val fromAlex = alexs.sync.snapshot("phone-b")
        sams.sync.merge(fromAlex, "phone-a")
        alexs.sync.merge(fromSam, "phone-b")

        val both = listOf("CINEMA", "FUEL", "LUNCH (Alex)", "TESCO")
        assertEquals(both, sams.payments())
        assertEquals(both, alexs.payments())
        assertEquals(1, sams.db.splitDao().getAll().size)
        assertEquals(1, alexs.db.splitDao().getAll().size)
    }

    @Test
    fun `a person both phones added apart is one person`() = runBlocking {
        val sams = Phone("phone-c")
        val alexs = Phone("phone-d")
        sams.db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000"))
        alexs.sync.adopt(sams.sync.snapshot("phone-c"), "phone-d")
        // Both add a child, called the same, before they next meet.
        sams.db.personDao().insert(PersonEntity(name = "Robin", colorHex = "#000000"))
        alexs.db.personDao().insert(PersonEntity(name = "Robin", colorHex = "#111111"))

        val fromSam = sams.sync.snapshot("phone-c")
        val fromAlex = alexs.sync.snapshot("phone-d")
        sams.sync.merge(fromAlex, "phone-c")
        alexs.sync.merge(fromSam, "phone-d")

        assertEquals(listOf("Robin", "Sam"), sams.db.personDao().getAll().map { it.name }.sorted())
        assertEquals(listOf("Robin", "Sam"), alexs.db.personDao().getAll().map { it.name }.sorted())
        assertEquals(
            sams.db.personDao().getAll().map { it.uid }.toSet(),
            alexs.db.personDao().getAll().map { it.uid }.toSet(),
        )
    }
}
