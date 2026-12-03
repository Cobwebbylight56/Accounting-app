package com.rhys.financetracker.data.local

import android.app.Application
import android.net.Uri
import androidx.room.Room
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.backup.BackupManager
import com.rhys.financetracker.data.backup.BackupSerializer
import com.rhys.financetracker.data.backup.parentsFirst
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.entity.ReceiptEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.repository.SeedRepository
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.domain.model.TransactionType
import java.io.File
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

/** A backup restored on a real database: nothing refused, nothing lost that still fits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BackupRestoreTest {

    private val context = RuntimeEnvironment.getApplication()
    private val name = "backup-restore-test.db"
    private var database: AppDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(name)
    }

    private fun open(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
            .also { database = it }

    @Test
    fun `groups go in before what's in them, whatever their order`() {
        val gym = CategoryEntity(id = 2, name = "Gym", kind = CategoryKind.EXPENSE, colorHex = "#000000", parentId = 1, sortOrder = 0)
        val health = CategoryEntity(id = 1, name = "Health", kind = CategoryKind.EXPENSE, colorHex = "#000000", sortOrder = 6)
        val orphan = CategoryEntity(id = 3, name = "Lost", kind = CategoryKind.EXPENSE, colorHex = "#000000", parentId = 99)
        val ordered = parentsFirst(listOf(gym, health, orphan))
        assertTrue(ordered.indexOfFirst { it.id == 1L } < ordered.indexOfFirst { it.id == 2L })
        assertEquals(null, ordered.first { it.id == 3L }.parentId)
    }

    @Test
    fun `a backup restores with a sub-category made after its group, and keeps the receipt`() = runBlocking {
        val db = open()
        val settings = SettingsRepository(context)
        val manager = BackupManager(context, db, BackupSerializer(), SeedRepository(db, settings), settings, Dispatchers.Unconfined)
        // A group sorted after the category inside it, as one made in the editor is.
        val health = db.categoryDao().insert(CategoryEntity(name = "Health", kind = CategoryKind.EXPENSE, colorHex = "#000000", sortOrder = 6))
        val gym = db.categoryDao().insert(CategoryEntity(name = "Gym", kind = CategoryKind.EXPENSE, colorHex = "#000000", parentId = health, sortOrder = 0))
        val account = db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = null, colorHex = "#000000"))
        val payment = db.transactionDao().insert(
            TransactionEntity(amountMinor = 3_000, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 11, 3), description = "GYM", accountId = account, categoryId = gym),
        )
        db.receiptDao().insert(ReceiptEntity(transactionId = payment, fileName = "r1.jpg"))

        val file = File(context.filesDir, "test-backup.json").apply { writeText(manager.buildBackupJson().toString()) }
        val result = manager.restore(Uri.fromFile(file))
        assertTrue("restore worked: $result", result is AppResult.Success)

        assertEquals(health, db.categoryDao().getAll().first { it.name == "Gym" }.parentId)
        assertEquals(1, db.transactionDao().getAll().size)
        assertEquals("the receipt stays with its payment", 1, db.receiptDao().getAll().size)
        assertTrue("the restore can be undone", manager.canUndoRestore())
        assertTrue(manager.undoRestore() is AppResult.Success)
        assertEquals(1, db.transactionDao().getAll().size)
    }
}
