package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.importer.ColumnRole
import com.rhys.financetracker.data.importer.ImportMapping
import com.rhys.financetracker.data.importer.ImportTarget
import com.rhys.financetracker.data.importer.SheetData
import com.rhys.financetracker.data.importer.SpreadsheetImporter
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.data.repository.CategoryRepository
import com.rhys.financetracker.domain.model.AccountType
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

/**
 * A statement goes into the account chosen for it — never another person's
 * account that happens to share its name.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StatementAccountTest {

    private val context = RuntimeEnvironment.getApplication()
    private val name = "statement-account-test.db"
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

    private val sheet = SheetData(
        name = "Statement",
        rows = listOf(
            listOf("Date", "Description", "Paid out", "Paid in"),
            listOf("03/01/2026", "TESCO STORES", "12.50", ""),
            listOf("05/01/2026", "WAGES", "", "1500.00"),
        ),
    )

    private fun mapping(accountId: Long?, accountName: String) = ImportMapping(
        sheetName = "Statement",
        headerRow = 0,
        firstDataRow = 1,
        lastDataRow = 2,
        columnRoles = mapOf(0 to ColumnRole.DATE, 1 to ColumnRole.NAME, 2 to ColumnRole.MONEY_OUT, 3 to ColumnRole.MONEY_IN),
        target = ImportTarget.TRANSACTION,
        defaultAccountName = accountName,
        defaultAccountId = accountId,
    )

    @Test
    fun `two people with a "Current account" each — the statement goes into the one chosen`() = runBlocking {
        val db = open()
        val sam = db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000"))
        val alex = db.personDao().insert(PersonEntity(name = "Alex", colorHex = "#000000"))
        // Sam's first, so a lookup by name alone would find Sam's.
        val samsAccount = db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = sam, colorHex = "#000000"))
        val alexsAccount = db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = alex, colorHex = "#000000"))
        val importer = SpreadsheetImporter(
            context, db.personDao(), db.accountDao(), db.categoryDao(), db.recurringRuleDao(),
            db.transactionDao(), db.cashPotDao(), CategoryRepository(db.categoryDao()), Dispatchers.Unconfined,
        )

        val candidates = importer.buildCandidates(sheet, mapping(alexsAccount, "Current account"))
        assertTrue(candidates.all { it.accountId == alexsAccount })
        val result = importer.applyCandidates(candidates)
        assertTrue(result is AppResult.Success)

        val added = db.transactionDao().getAll()
        assertEquals(2, added.size)
        assertTrue("every row on Alex's account", added.all { it.accountId == alexsAccount })
        assertTrue("nothing on Sam's", added.none { it.accountId == samsAccount })
    }
}
