package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.ReceiptEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.entity.TransactionSplitEntity
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.repository.DoubleCheckRepository
import com.rhys.financetracker.data.repository.PersonDoubleCheck
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.domain.model.RecordSource
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.report.DoubleCheck
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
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

/** A person's double check on a real database: what's put away, and put back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DoubleCheckPutAwayTest {

    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val repository = DoubleCheckRepository(db, SettingsRepository(context), Dispatchers.Unconfined)

    @After
    fun tearDown() = db.close()

    private fun <T> AppResult<T>.get(): T = (this as? AppResult.Success<T>)?.data ?: error("failed: $this")

    private fun PersonDoubleCheck.doubles() = report.findings.filterIsInstance<DoubleCheck.Doubled>()

    @Test
    fun `the extra copy is put away with its filing moved over, and comes back whole`() = runBlocking {
        val sam = db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000"))
        val alex = db.personDao().insert(PersonEntity(name = "Alex", colorHex = "#000000"))
        val account = db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = sam, colorHex = "#000000"))
        val phone = db.categoryDao().insert(CategoryEntity(name = "Phone and TV", kind = CategoryKind.EXPENSE, colorHex = "#000000"))
        fun payment(day: Int, what: String, source: RecordSource, category: Long? = null) = TransactionEntity(
            amountMinor = 4_650, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 3, day), description = what, accountId = account,
            source = source, importHash = if (source == RecordSource.STATEMENT) "hash-$day-$what" else null, categoryId = category, categoryByUser = category != null,
        )
        // Statement rows either side, so the days between are covered.
        db.transactionDao().insert(payment(2, "RENT", RecordSource.STATEMENT))
        val typed = db.transactionDao().insert(payment(9, "Virgin media", RecordSource.MANUAL, phone))
        val read = db.transactionDao().insert(payment(11, "VIRGIN MEDIA PAYMENTS 9981", RecordSource.STATEMENT))
        db.transactionDao().insert(payment(20, "ARGOS", RecordSource.STATEMENT))
        db.receiptDao().insert(ReceiptEntity(transactionId = typed, fileName = "r.jpg"))
        db.splitDao().insertAll(listOf(TransactionSplitEntity(transactionId = typed, categoryId = null, amountMinor = 4_650, label = "All")))

        val today = LocalDate.of(2026, 4, 10)
        assertTrue("nothing of Alex's", repository.check(alex, today).get().report.findings.isEmpty())
        val pair = repository.check(sam, today).get().doubles().single()
        assertEquals(read, pair.keep.id)

        val away = repository.putAway(doubles = listOf(pair)).get()
        assertEquals(1, away.count)
        assertEquals("a second tap finds nothing left to do", 0, repository.putAway(doubles = listOf(pair)).get().count)
        assertTrue(db.transactionDao().getById(typed)!!.isArchived)
        assertEquals("filed as it was by hand", phone, db.transactionDao().getById(read)!!.categoryId)
        assertEquals(read, db.receiptDao().getAll().single().transactionId)
        assertEquals(read, db.splitDao().getAll().single().transactionId)
        assertTrue(repository.check(sam, today).get().doubles().isEmpty())

        repository.putBack(away).get()
        assertFalse(db.transactionDao().getById(typed)!!.isArchived)
        assertEquals(null, db.transactionDao().getById(read)!!.categoryId)
        assertEquals(typed, db.receiptDao().getAll().single().transactionId)
        assertEquals(typed, db.splitDao().getAll().single().transactionId)

        // Changed since: Undo brings the extra back and leaves the change.
        val again = repository.putAway(doubles = listOf(pair)).get()
        db.transactionDao().update(db.transactionDao().getById(read)!!.copy(notes = "Mine", updatedAt = again.at + 1))
        repository.putBack(again).get()
        assertFalse(db.transactionDao().getById(typed)!!.isArchived)
        assertEquals("Mine", db.transactionDao().getById(read)!!.notes)

        // Both real: not pointed out again, until that's taken back.
        repository.itsRight(pair)
        assertTrue(repository.check(sam, today).get().doubles().isEmpty())
        repository.notRightAfterAll(pair)
        assertEquals(1, repository.check(sam, today).get().doubles().size)
    }
}
