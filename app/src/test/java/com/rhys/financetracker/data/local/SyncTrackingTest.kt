package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.entity.TransactionSplitEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.data.sync.SyncTriggers
import com.rhys.financetracker.data.sync.withoutTracking
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.TransactionType
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The database noting its own changes, for two phones to sync. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SyncTrackingTest {

    private val context = RuntimeEnvironment.getApplication()
    private val name = "sync-tracking-test.db"
    private var database: AppDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(name)
    }

    /** As the app opens it: with the triggers. */
    private fun open(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) = SyncTriggers.install(db)
                },
            )
            .allowMainThreadQueries()
            .build()
            .also { database = it }

    private fun AppDatabase.changedAt(table: String, id: Long): Long =
        openHelper.readableDatabase.query("SELECT changed_at FROM $table WHERE id = $id").use { it.moveToFirst(); it.getLong(0) }

    @Test
    fun `a new record is stamped, and keeps its uid whatever an edit says`() = runBlocking {
        val db = open()
        val id = db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000"))
        val stored = db.personDao().getById(id)!!
        assertTrue(stored.uid.isNotBlank())
        assertTrue("stamped on insert", db.changedAt("people", id) > 0)

        // Dated long ago by a sync, then edited here with a form that made a fresh object.
        db.withoutTracking { db.openHelper.writableDatabase.execSQL("UPDATE people SET changed_at = 1 WHERE id = $id") }
        db.personDao().update(PersonEntity(id = id, name = "Sam Taylor", colorHex = "#000000"))
        val edited = db.personDao().getById(id)!!
        assertEquals("the uid can't change", stored.uid, edited.uid)
        assertTrue("stamped on change", db.changedAt("people", id) > 1)
    }

    @Test
    fun `a deletion is noted, and taken back if the record returns`() = runBlocking {
        val db = open()
        val id = db.personDao().insert(PersonEntity(name = "Alex", colorHex = "#000000"))
        val alex = db.personDao().getById(id)!!
        db.personDao().delete(alex)
        val noted = db.syncDao().deletions()
        assertEquals(listOf(alex.uid to "people"), noted.map { it.uid to it.tableName })

        db.personDao().insert(alex)
        assertTrue("put back: not deleted after all", db.syncDao().deletions().isEmpty())
    }

    @Test
    fun `the other phone's changes keep their own dates and note nothing`() = runBlocking {
        val db = open()
        db.withoutTracking {
            val id = db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000", changedAt = 5L))
            assertEquals(5L, db.changedAt("people", id))
            db.personDao().delete(db.personDao().getById(id)!!)
        }
        assertTrue(db.syncDao().deletions().isEmpty())
        // And tracking is back on afterwards.
        val later = db.personDao().insert(PersonEntity(name = "Alex", colorHex = "#000000"))
        assertTrue(db.changedAt("people", later) > 5L)
    }

    @Test
    fun `breaking a payment down changes the payment`() = runBlocking {
        val db = open()
        val account = db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = null, colorHex = "#000000"))
        val payment = db.transactionDao().insert(
            TransactionEntity(amountMinor = 4_860, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 12, 1), description = "FUEL", accountId = account),
        )
        db.withoutTracking { db.openHelper.writableDatabase.execSQL("UPDATE transactions SET changed_at = 1 WHERE id = $payment") }
        db.splitDao().insertAll(listOf(TransactionSplitEntity(transactionId = payment, categoryId = null, amountMinor = 185, label = "Drink")))
        assertTrue(db.changedAt("transactions", payment) > 1)
    }
}
