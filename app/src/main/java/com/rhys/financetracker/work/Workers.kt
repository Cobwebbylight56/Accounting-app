package com.rhys.financetracker.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.backup.BackupManager
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.remote.ExternalDataRepository
import com.rhys.financetracker.data.repository.AccountRepository
import com.rhys.financetracker.data.repository.RecurringRepository
import com.rhys.financetracker.data.repository.SavingsRepository
import com.rhys.financetracker.domain.rollover.MonthlyRolloverEngine
import com.rhys.financetracker.notify.Notifier
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

/**
 * Background jobs.
 *
 * Everything here is idempotent and safe to run more than once — WorkManager
 * gives at-least-once delivery, and a phone that has been off for a week will
 * run several of these in quick succession when it comes back.
 */

/**
 * Runs the monthly rollover and generates any recurring transactions that have
 * fallen due.  Scheduled daily rather than monthly so that a phone that is off
 * on the 1st still catches up on the 2nd.
 */
@HiltWorker
class RolloverWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val rolloverEngine: MonthlyRolloverEngine,
    private val settingsRepository: SettingsRepository,
    private val notifier: Notifier,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val result = rolloverEngine.runRollover()
        val summary = result.getOrNull() ?: return Result.retry()

        if (summary.didAnything) {
            notifier.notifyRollover(summary.monthsArchived.size, summary.transactionsGenerated)
        }
        settingsRepository.setLastRolloverMonth(
            DateUtils.yearMonthKey(DateUtils.currentYearMonth()),
        )
        return Result.success()
    }

    companion object {
        const val NAME = "rollover"
    }
}

/**
 * Raises reminders for bills that are due soon or already overdue, and warns
 * about accounts running low.  Runs once a day at the hour the user chose.
 */
@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val recurringRepository: RecurringRepository,
    private val accountRepository: AccountRepository,
    private val savingsRepository: SavingsRepository,
    private val settingsRepository: SettingsRepository,
    private val notifier: Notifier,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.settings.first()
        val today = DateUtils.today()

        if (settings.notifyBills) {
            val upcoming = recurringRepository.observeUpcoming(days = LOOK_AHEAD_DAYS, today = today)
                .first()
                .filter { item ->
                    // Each rule decides how much notice it wants.
                    val notice = (item.rule.reminderDaysBefore ?: DEFAULT_REMINDER_DAYS).toLong()
                    DateUtils.daysBetween(today, item.rule.nextDueDate) <= notice
                }
            if (upcoming.isNotEmpty()) {
                notifier.notifyUpcomingBills(
                    count = upcoming.size,
                    totalMinor = upcoming.sumOf { it.rule.amountMinor },
                    nextDue = upcoming.minOf { it.rule.nextDueDate },
                )
            }
        }

        if (settings.notifyOverdue) {
            val overdue = recurringRepository.observeOverdue(today).first()
            if (overdue.isNotEmpty()) {
                notifier.notifyOverdueBills(
                    count = overdue.size,
                    totalMinor = overdue.sumOf { it.rule.amountMinor },
                )
            }
        }

        // What's been said already, so each is said once, not every day.
        val said = applicationContext.getSharedPreferences(SAID, Context.MODE_PRIVATE)

        if (settings.notifyLowBalance) {
            val low = accountRepository.observeLowBalance().first()
            val lowIds = low.map { it.account.id }.toSet()
            low.filterNot { said.getBoolean("low:${it.account.id}", false) }.forEach { account ->
                notifier.notifyLowBalance(account.account.id, account.account.name, account.balanceMinor)
                said.edit().putBoolean("low:${account.account.id}", true).apply()
            }
            // Back above its line: it can be said again next time it drops.
            said.all.keys.filter { it.startsWith("low:") && it.removePrefix("low:").toLongOrNull() !in lowIds }
                .forEach { said.edit().remove(it).apply() }
        }

        if (settings.notifyGoals) {
            savingsRepository.observeWithProgress().first().forEach { goal ->
                // The highest milestone reached, once each: 25, 50, 75, done.
                val reached = MILESTONES.filter { goal.percentComplete >= it }.maxOrNull() ?: return@forEach
                val key = "goal:${goal.goal.id}"
                if (said.getInt(key, 0) >= reached) return@forEach
                notifier.notifyGoalProgress(goal.goal.id, goal.goal.name, reached)
                said.edit().putInt(key, reached).apply()
            }
        }

        return Result.success()
    }

    companion object {
        const val NAME = "reminders"
        const val DEFAULT_REMINDER_DAYS = 3
        const val LOOK_AHEAD_DAYS = 7L
        private val MILESTONES = setOf(25, 50, 75, 100)
        private const val SAID = "reminders-said"
    }
}

/** Writes an automatic backup to the folder the user picked. */
@HiltWorker
class BackupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val backupManager: BackupManager,
    private val settingsRepository: SettingsRepository,
    private val notifier: Notifier,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.settings.first()
        if (!settings.autoBackupEnabled) return Result.success()
        val folder = settings.autoBackupFolderUri
        if (folder == null) {
            // On but with nowhere to go: say so rather than quietly doing nothing.
            notifier.notifyBackup(success = false, detail = "No backup folder is chosen — choose one in Settings → Backup and restore")
            return Result.success()
        }

        return when (val result = backupManager.backupToFolder(folder, settings.autoBackupKeep)) {
            is com.rhys.financetracker.core.result.AppResult.Success -> {
                settingsRepository.setLastBackupAt(System.currentTimeMillis())
                notifier.notifyBackup(success = true, detail = result.data.fileName)
                Result.success()
            }
            is com.rhys.financetracker.core.result.AppResult.Failure -> {
                // Transient problems (the folder is on a card that is not
                // mounted) are worth one retry; a folder gone or no longer
                // allowed won't come back by retrying, so say so once.
                val permanent = result.message.contains("no longer", ignoreCase = true)
                if (permanent || runAttemptCount == 0) notifier.notifyBackup(success = false, detail = result.message)
                if (permanent || runAttemptCount >= 2) Result.failure() else Result.retry()
            }
        }
    }

    companion object {
        const val NAME = "auto_backup"
    }
}

/** Refreshes the optional external figures, when the user has enabled them. */
@HiltWorker
class ExternalDataWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val externalDataRepository: ExternalDataRepository,
    private val settingsRepository: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.settings.first()
        if (!settings.externalDataEnabled) return Result.success()
        externalDataRepository.refreshAll()
        // A failed refresh is recorded against the individual figure, so the
        // job itself always succeeds; retrying would just spend battery.
        return Result.success()
    }

    companion object {
        const val NAME = "external_data"
    }
}

/**
 * Sorts and checks everything, quietly: soon after something comes in, and
 * once a day. See KeepRightRepository.
 */
@HiltWorker
class SortWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val keepRight: com.rhys.financetracker.data.repository.KeepRightRepository,
) : CoroutineWorker(context, params) {

    // Tried again tomorrow, or when the next payment comes in: never in a loop.
    override suspend fun doWork(): Result = try {
        keepRight.run()
        Result.success()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure()
    }

    companion object {
        const val SOON = "sort-soon"
        const val DAILY = "sort-daily"
    }
}
