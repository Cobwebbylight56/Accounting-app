package com.rhys.financetracker.data.local

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.backup.BackupManager
import com.rhys.financetracker.data.backup.BackupSerializer
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.BudgetLineEntity
import com.rhys.financetracker.data.local.entity.BudgetShareEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.ReceiptEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.local.entity.TransactionSplitEntity
import com.rhys.financetracker.data.local.migration.Migrations
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.repository.SeedRepository
import com.rhys.financetracker.data.sync.HouseholdSync
import com.rhys.financetracker.data.sync.SyncIds
import com.rhys.financetracker.data.sync.SyncTriggers
import com.rhys.financetracker.domain.model.AccountType
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.domain.model.Frequency
import com.rhys.financetracker.domain.model.RecordSource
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

    // ---------------------------------------------------- the review's cases

    /** Two phones that have paired: one household with an account and two categories. */
    private suspend fun paired(name: String): Pair<Phone, Phone> {
        val one = Phone("$name-1")
        val two = Phone("$name-2")
        val sam = one.db.personDao().insert(PersonEntity(name = "Sam", colorHex = "#000000"))
        one.db.accountDao().insert(AccountEntity(name = "Current account", type = AccountType.CURRENT, personId = sam, colorHex = "#000000"))
        one.db.categoryDao().insert(CategoryEntity(name = "Food", kind = CategoryKind.EXPENSE, colorHex = "#000000"))
        one.db.categoryDao().insert(CategoryEntity(name = "Fuel", kind = CategoryKind.EXPENSE, colorHex = "#000000"))
        one.db.pay(one.account(), "TESCO", 4_860, 1)
        val adopted = two.sync.adopt(one.sync.snapshot(one.device), two.device)
        assertTrue("$adopted", adopted is AppResult.Success)
        return one to two
    }

    private suspend fun Phone.account() = db.accountDao().getAll().first { it.name == "Current account" }.id
    private suspend fun Phone.category(name: String) = db.categoryDao().getAll().first { it.name == name }
    private suspend fun Phone.payment(what: String) = db.transactionDao().getAll().first { it.description == what }

    /** Both send what they have, then each takes in the other's. */
    private suspend fun together(one: Phone, two: Phone): Pair<HouseholdSync.Outcome, HouseholdSync.Outcome> {
        val fromOne = one.sync.snapshot(one.device)
        val fromTwo = two.sync.snapshot(two.device)
        val here = one.sync.merge(fromTwo, one.device)
        val there = two.sync.merge(fromOne, two.device)
        assertEquals("both phones hold the same", one.holds(), two.holds())
        return here to there
    }

    /** What a phone holds, by uid rather than by its own numbers. */
    private suspend fun Phone.holds(): List<String> {
        val people = db.personDao().getAll().associate { it.id to it.name }
        val accounts = db.accountDao().getAll().associate { it.id to it.uid }
        val categories = db.categoryDao().getAll().associate { it.id to it.name }
        val payments = db.transactionDao().getAll().associateBy { it.id }
        return (
            db.personDao().getAll().map { "person ${it.uid} ${it.name}" } +
                db.accountDao().getAll().map { "account ${it.uid} ${it.name} ${it.personId?.let(people::get)} ${it.openingBalanceMinor}" } +
                db.categoryDao().getAll().map { "category ${it.uid} ${it.name}" } +
                db.recurringRuleDao().getAll().map { "rule ${it.uid} ${it.name} ${it.amountMinor} ${it.nextDueDate}" } +
                payments.values.map {
                    "payment ${it.uid} ${it.description} ${it.amountMinor} ${it.date} ${accounts[it.accountId]} ${it.categoryId?.let(categories::get)} ${it.source} ${it.changedAt}"
                } +
                db.splitDao().getAll().map { "part ${payments[it.transactionId]?.uid} ${it.label} ${it.amountMinor}" } +
                db.receiptDao().getAll().map { "receipt ${payments[it.transactionId]?.uid} ${it.fileName}" }
            ).sorted()
    }

    @Test
    fun `syncing again with nothing changed changes nothing`() = runBlocking {
        val (one, two) = paired("quiet")
        together(one, two)
        val (here, there) = together(one, two)
        assertEquals(0, here.added + here.updated + here.deleted)
        assertEquals(0, there.added + there.updated + there.deleted)
    }

    @Test
    fun `one name used for two categories is settled, and the rest still syncs`() = runBlocking {
        val (one, two) = paired("names")
        // Food becomes Treats on one phone, Fuel becomes Treats on the other.
        one.db.categoryDao().update(one.category("Food").copy(name = "Treats"))
        two.db.categoryDao().update(two.category("Fuel").copy(name = "Treats"))
        one.db.pay(one.account(), "CINEMA", 1_800, 5)
        together(one, two)
        assertEquals(listOf("Treats", "Treats (2)"), two.db.categoryDao().getAll().map { it.name }.filter { it.startsWith("Treats") }.sorted())
        assertEquals(listOf("CINEMA", "TESCO"), two.payments())
        // Two that swap names just swap.
        val (a, b) = two.category("Treats") to two.category("Treats (2)")
        two.db.categoryDao().update(a.copy(name = "x"))
        two.db.categoryDao().update(b.copy(name = "Treats"))
        two.db.categoryDao().update(a.copy(name = "Treats (2)"))
        together(one, two)
        assertEquals(b.uid, one.category("Treats").uid)
    }

    @Test
    fun `an account added on each phone, with the same number, doesn't mix their statements`() = runBlocking {
        val (one, two) = paired("accounts")
        suspend fun Phone.add(name: String) =
            db.accountDao().insert(AccountEntity(name = name, type = AccountType.SAVINGS, personId = null, colorHex = "#000000"))
        suspend fun Phone.line(account: Long) = db.transactionDao().insert(
            TransactionEntity(
                amountMinor = 120, type = TransactionType.INCOME, date = LocalDate.of(2026, 12, 3), description = "INTEREST", accountId = account,
                source = RecordSource.STATEMENT,
                importHash = TransactionFingerprint.of(account, LocalDate.of(2026, 12, 3), 120, TransactionType.INCOME, "INTEREST"),
            ),
        )
        one.line(one.add("Saver"))
        two.line(two.add("Holiday pot"))
        together(one, two)
        assertEquals("one each, on its own account", 2, one.payments().count { it == "INTEREST" })
        // The same statement brought in on the other phone now is known there.
        val saver = two.db.accountDao().getAll().first { it.name == "Saver" }.id
        val hash = TransactionFingerprint.of(saver, LocalDate.of(2026, 12, 3), 120, TransactionType.INCOME, "INTEREST")
        assertEquals(1, two.db.transactionDao().getAll().count { it.importHash == hash })
    }

    @Test
    fun `an alert on one phone and the statement on the other are one payment`() = runBlocking {
        val (one, two) = paired("twins")
        one.db.transactionDao().insert(
            TransactionEntity(
                amountMinor = 450, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 12, 10), description = "Costa", accountId = one.account(),
                source = RecordSource.LIVE, importHash = "live:co.uk.Nationwide.Mobile:1000:450:EXPENSE",
                categoryId = one.category("Food").id, categoryByUser = true,
            ),
        )
        two.db.transactionDao().insert(
            TransactionEntity(
                amountMinor = 450, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 12, 11), description = "COSTA LEEDS 221", accountId = two.account(),
                source = RecordSource.STATEMENT, importHash = "abc",
            ),
        )
        together(one, two)
        assertEquals(listOf("COSTA LEEDS 221", "TESCO"), one.payments())
        assertEquals("filed by hand: kept", one.category("Food").id, one.payment("COSTA LEEDS 221").categoryId)
    }

    @Test
    fun `a breakdown and a receipt survive the other phone's later edit, and go when they're taken off`() = runBlocking {
        val (one, two) = paired("parts")
        val tesco = one.payment("TESCO")
        one.db.splitDao().insertAll(listOf(TransactionSplitEntity(transactionId = tesco.id, categoryId = null, amountMinor = 185, label = "Drink")))
        one.db.receiptDao().insert(ReceiptEntity(transactionId = tesco.id, fileName = "one.jpg"))
        Thread.sleep(5)
        two.db.receiptDao().insert(ReceiptEntity(transactionId = two.payment("TESCO").id, fileName = "two.jpg"))
        two.db.transactionDao().update(two.payment("TESCO").copy(notes = "big shop"))
        val (_, there) = together(one, two)
        assertEquals("the picture to fetch", true, "one.jpg" in there.receiptFilesNamed)
        for (phone in listOf(one, two)) {
            assertEquals("big shop", phone.payment("TESCO").notes)
            assertEquals(listOf("Drink"), phone.db.splitDao().getAll().map { it.label })
            assertEquals(listOf("one.jpg", "two.jpg"), phone.db.receiptDao().getAll().map { it.fileName }.sorted())
        }
        // Taken off on one phone: off on both.
        two.db.splitDao().deleteFor(two.payment("TESCO").id)
        two.db.receiptDao().getAll().first { it.fileName == "one.jpg" }.let { two.db.receiptDao().delete(it) }
        together(one, two)
        assertEquals(0, one.db.splitDao().getAll().size)
        assertEquals(listOf("two.jpg"), one.db.receiptDao().getAll().map { it.fileName })
    }

    @Test
    fun `an account deleted on one phone but used since on the other stays, with its payments`() = runBlocking {
        val (one, two) = paired("used")
        one.db.accountDao().delete(one.db.accountDao().getAll().single())
        Thread.sleep(5)
        two.db.pay(two.account(), "FUEL", 5_000, 6)
        together(one, two)
        assertEquals(listOf("FUEL", "TESCO"), one.payments())
        // Deleted and not used: gone from both.
        one.db.accountDao().delete(one.db.accountDao().getAll().single())
        together(one, two)
        assertEquals(emptyList<String>(), two.payments())
    }

    @Test
    fun `a bill added on both phones is one payment, keeps a correction, and once deleted stays deleted`() = runBlocking {
        val (one, two) = paired("bills")
        val ruleId = one.db.recurringRuleDao().insert(
            RecurringRuleEntity(
                name = "Gym", amountMinor = 3_000, type = TransactionType.EXPENSE, frequency = Frequency.MONTHLY,
                startDate = LocalDate.of(2026, 12, 2), nextDueDate = LocalDate.of(2026, 12, 2), accountId = one.account(),
            ),
        )
        together(one, two)
        val rule = one.db.recurringRuleDao().getAll().first { it.id == ruleId }
        val uid = SyncIds.ruleOccurrence(rule.uid, LocalDate.of(2026, 12, 2))
        suspend fun Phone.add() = db.transactionDao().insert(
            TransactionEntity(
                amountMinor = 3_000, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 12, 2), description = "Gym", accountId = account(),
                recurringRuleId = db.recurringRuleDao().getAll().single().id, uid = uid,
            ),
        )
        one.add()
        one.db.transactionDao().update(one.payment("Gym").copy(amountMinor = 2_500))
        // Opened later, the other phone adds it as the bill says.
        Thread.sleep(5)
        two.add()
        together(one, two)
        assertEquals(2_500L, two.payment("Gym").amountMinor)

        one.db.transactionDao().delete(one.payment("Gym"))
        together(one, two)
        assertEquals("known to have been, so not added again", 1, two.db.transactionDao().countWithUid(uid))
        assertEquals(listOf("TESCO"), two.payments())
    }

    @Test
    fun `what the app does by itself on one phone doesn't undo what a person did on the other`() = runBlocking {
        val (one, two) = paired("housekeeping")
        one.db.accountDao().update(one.db.accountDao().getAll().single().copy(name = "Joint account", isShared = true))
        one.db.transactionDao().update(one.payment("TESCO").copy(notes = "party food"))
        Thread.sleep(5)
        // The bank's balance, and a payment sorted by the app, later.
        two.db.accountDao().setBalanceAsOf(two.account(), 90_000, LocalDate.of(2026, 12, 20), System.currentTimeMillis())
        two.db.transactionDao().setCategory(listOf(two.payment("TESCO").id), two.category("Food").id, System.currentTimeMillis())
        together(one, two)
        for (phone in listOf(one, two)) {
            val account = phone.db.accountDao().getAll().single()
            assertEquals("Joint account" to 90_000L, account.name to account.openingBalanceMinor)
            assertEquals("party food", phone.payment("TESCO").notes)
            assertEquals(phone.category("Food").id, phone.payment("TESCO").categoryId)
        }
    }

    @Test
    fun `if one thing can't go in, nothing does, and it says so`() = runBlocking {
        val (one, two) = paired("whole")
        one.db.pay(one.account(), "CINEMA", 1_800, 5)
        val broken = one.sync.snapshot(one.device)
        two.db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse BEFORE INSERT ON transactions BEGIN SELECT RAISE(ABORT, 'no'); END")
        val before = two.holds()
        val failed = runCatching { two.sync.merge(broken, two.device) }
        assertTrue("not passed over in silence", failed.isFailure)
        assertEquals(before, two.holds())
        // And changes are still tracked afterwards.
        two.db.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse")
        val id = two.db.pay(two.account(), "FUEL", 5_000, 6)
        assertTrue(two.db.transactionDao().getById(id)!!.changedAt > 0)
    }

    @Test
    fun `a sync only one phone finished is finished by the next, deletions and all`() = runBlocking {
        val (one, two) = paired("half")
        suspend fun Phone.costa(source: RecordSource, hash: String) = db.transactionDao().insert(
            TransactionEntity(
                amountMinor = 450, type = TransactionType.EXPENSE, date = LocalDate.of(2026, 12, 10), description = "COSTA", accountId = account(),
                source = source, importHash = hash,
            ),
        )
        one.costa(RecordSource.LIVE, "live:co.uk.Nationwide.Mobile:1000:450:EXPENSE")
        two.costa(RecordSource.STATEMENT, "abc")
        // The link drops before the other phone has put anything in.
        one.sync.merge(two.sync.snapshot(two.device), one.device)
        assertEquals(listOf("COSTA", "TESCO"), one.payments())
        Thread.sleep(5)
        one.db.transactionDao().delete(one.payment("COSTA"))
        together(one, two)
        assertEquals("deleted under either name", listOf("TESCO"), two.payments())
        together(one, two)
        assertEquals(listOf("TESCO"), one.payments())
    }

    @Test
    fun `a transfer keeps its other end when that account's deletion is overruled`() = runBlocking {
        val (one, two) = paired("ends")
        val savings = one.db.accountDao().insert(AccountEntity(name = "Savings", type = AccountType.SAVINGS, personId = null, colorHex = "#000000"))
        one.db.transactionDao().insert(
            TransactionEntity(
                amountMinor = 20_000, type = TransactionType.TRANSFER, date = LocalDate.of(2026, 12, 2), description = "To savings",
                accountId = one.account(), transferAccountId = savings,
            ),
        )
        together(one, two)
        two.db.accountDao().delete(two.db.accountDao().getAll().first { it.name == "Savings" })
        Thread.sleep(5)
        one.db.transactionDao().insert(
            TransactionEntity(amountMinor = 100, type = TransactionType.INCOME, date = LocalDate.of(2026, 12, 6), description = "Interest", accountId = savings),
        )
        together(one, two)
        for (phone in listOf(one, two)) {
            assertEquals(phone.db.accountDao().getAll().first { it.name == "Savings" }.id, phone.payment("To savings").transferAccountId)
        }
    }

    @Test
    fun `deleting a person doesn't undo the budget the other phone changed`() = runBlocking {
        val (one, two) = paired("budget")
        val alex = one.db.personDao().insert(PersonEntity(name = "Alex", colorHex = "#000000"))
        val line = one.db.budgetDao().insertLine(BudgetLineEntity(name = "Food", amountMinor = 40_000))
        one.db.budgetDao().insertShares(listOf(BudgetShareEntity(line, alex, 20_000)))
        together(one, two)
        one.db.budgetDao().updateLine(one.db.budgetDao().getLines().single().copy(amountMinor = 55_000))
        Thread.sleep(5)
        two.db.personDao().delete(two.db.personDao().getAll().first { it.name == "Alex" })
        together(one, two)
        for (phone in listOf(one, two)) assertEquals(55_000L, phone.db.budgetDao().getLines().single().amountMinor)
    }
}
