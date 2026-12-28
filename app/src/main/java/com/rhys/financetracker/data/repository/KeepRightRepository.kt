package com.rhys.financetracker.data.repository

import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.sync.byItself
import com.rhys.financetracker.di.IoDispatcher
import com.rhys.financetracker.domain.report.BillsTold
import com.rhys.financetracker.domain.report.DoubleCheck
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps everything sorted and accounted for without being asked: what Sort
 * everything and Double check do, run in the background after a statement or
 * an alert comes in, when the app starts, and once a day.
 *
 * What it can be sure of it does. What it can't is counted for Needs a look,
 * with the page to decide on. It never puts away a payment the bank told of,
 * or one somebody typed or changed: only bills the app added by itself.
 */
@Singleton
class KeepRightRepository @Inject constructor(
    private val database: AppDatabase,
    private val tidyUp: TidyUpRepository,
    private val repayments: RepaymentRepository,
    private val doubleCheck: DoubleCheckRepository,
    private val bankTold: BankToldRepository,
    private val history: ImportHistoryRepository,
    private val settingsRepository: SettingsRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    private val oneAtATime = Mutex()

    /** Once started it's finished, though another alert asks for the next: stopped half-way, something put away could go unsaid. */
    suspend fun run(today: LocalDate = DateUtils.today()) = withContext(ioDispatcher + NonCancellable) {
        oneAtATime.withLock { database.byItself { goOver(today) } }
    }

    private suspend fun goOver(today: LocalDate) {
        // Whatever happens to the rest: a file whose account has gone goes too.
        runCatching { history.clearUpFiles() }
        settingsRepository.keepNotesFor(database.transactionDao().getAll().map { it.id }.toSet())
        // Bills first: a loan paid twice over looks paid off early.
        bankTold.nameTaps()
        bankTold.bills(today)
        bankTold.lines()
        tidyUp.sortEverything(setUpBills = false)
        repayments.countOnce(today)
        // What sorting has just tied to a loan or a card may now be a bill's.
        bankTold.bills(today)
        settingsRepository.setDoubleCheckCounts(checkEveryone(today))
    }

    /** Each person's double check: bills that never happened put away, and the rest counted. */
    private suspend fun checkEveryone(today: LocalDate): Map<Long, Int> = buildMap {
        for (person in database.personDao().getAll().filter { !it.isArchived }) {
            var report = doubleCheck.check(person.id, today).getOrNull()?.report ?: continue
            val never = report.findings.filterIsInstance<DoubleCheck.NotOnStatement>()
                .filter { it.sure && BillsTold.isGuess(it.payment) && bankTold.isBare(it.payment) }.map { it.payment }
            if (never.isNotEmpty()) {
                val away = doubleCheck.putAway(payments = never).getOrNull()
                if (away != null) {
                    settingsRepository.noteKeptRight(
                        never.map { it.id to "${it.description} ${Money.format(it.amountMinor)} on ${DateUtils.formatShort(it.date)} isn't on the statement" },
                    )
                }
                report = doubleCheck.check(person.id, today).getOrNull()?.report ?: report
            }
            // Missing statements have a line of their own in Needs a look.
            val count = report.findings.count { it !is DoubleCheck.MissingMonths && it !is DoubleCheck.NoStatements && it !is DoubleCheck.QuietStretch }
            if (count > 0) put(person.id, count)
        }
    }

    /** "Put them back": they count again, and being changed since, aren't taken for a guess any more. */
    suspend fun putBack() = withContext(ioDispatcher) {
        val now = Instant.now().toEpochMilli()
        settingsRepository.keptRight.first().forEach { (id, _) ->
            val row = database.transactionDao().getById(id)?.takeIf { it.isArchived } ?: return@forEach
            database.transactionDao().update(BillsTold.saidRight(row.copy(isArchived = false), now))
            settingsRepository.markDoubleCheckRight("row:${row.uid}")
        }
        settingsRepository.clearKeptRight()
    }
}
