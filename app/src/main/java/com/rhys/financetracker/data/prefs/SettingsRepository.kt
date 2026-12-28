package com.rhys.financetracker.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.domain.model.LockMethod
import com.rhys.financetracker.domain.model.ThemeMode
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * User preferences.
 *
 * Preferences are kept apart from the database so that clearing or restoring
 * financial data never changes how the app looks or how it is locked.  Nothing
 * secret is stored here — the PIN hash lives in encrypted storage; see
 * [com.rhys.financetracker.security.PinStore].
 */
@Singleton
class SettingsRepository @Inject constructor(
    private val context: Context,
) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val CURRENCY_CODE = stringPreferencesKey("currency_code")
        val LOCK_METHOD = stringPreferencesKey("lock_method")
        val AUTO_LOCK_MINUTES = intPreferencesKey("auto_lock_minutes")
        val NOTIFY_BILLS = booleanPreferencesKey("notify_bills")
        val NOTIFY_OVERDUE = booleanPreferencesKey("notify_overdue")
        val NOTIFY_GOALS = booleanPreferencesKey("notify_goals")
        val NOTIFY_LOW_BALANCE = booleanPreferencesKey("notify_low_balance")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val AUTO_BACKUP_FOLDER_URI = stringPreferencesKey("auto_backup_folder_uri")
        val AUTO_BACKUP_KEEP = intPreferencesKey("auto_backup_keep")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val EXTERNAL_DATA_ENABLED = booleanPreferencesKey("external_data_enabled")
        val LAST_ROLLOVER_MONTH = stringPreferencesKey("last_rollover_month")
        val START_DESTINATION = stringPreferencesKey("start_destination")
        val WEEK_START_MONDAY = booleanPreferencesKey("week_start_monday")
        val SHOW_ARCHIVED = booleanPreferencesKey("show_archived")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val DEFAULT_ACCOUNT_ID = longPreferencesKey("default_account_id")
        val LARGE_TEXT = booleanPreferencesKey("large_text")
        val SHOW_INTRO = booleanPreferencesKey("show_intro")
        val SHARED_PEOPLE = stringPreferencesKey("shared_people")
        val PAYEES_KEPT = stringSetPreferencesKey("payees_kept_as_people")
        val PAYEES_HIDDEN = stringSetPreferencesKey("payees_not_people")
        val NOTIFICATIONS_ASKED = booleanPreferencesKey("notifications_asked")
        val HOME_TRIMMED = booleanPreferencesKey("home_trimmed")
        val CARD_VIEWS = stringPreferencesKey("card_views")
        val CATEGORY_PAYEES_CHOSEN = stringSetPreferencesKey("category_payees_chosen")
        val RESORTED_RULES_VERSION = intPreferencesKey("resorted_rules_version")
        val LAST_RESORT_SUMMARY = stringPreferencesKey("last_resort_summary")
        val LAST_RESORT_UNDO = stringPreferencesKey("last_resort_undo")
        val BACKUP_NUDGE_SNOOZED_UNTIL = longPreferencesKey("backup_nudge_snoozed_until")
        val LIVE_NOT_ADDED_SEEN = longPreferencesKey("live_not_added_seen")
        val BALANCE_GAPS = stringPreferencesKey("balance_gaps")
        val LIVE_ALERTS = booleanPreferencesKey("live_alerts")
        val LIVE_ALERT_ACCOUNTS = stringPreferencesKey("live_alert_accounts")
        val LIVE_ALERT_APPS = stringSetPreferencesKey("live_alert_apps")
        val LIVE_ALERT_SEEN = stringSetPreferencesKey("live_alert_seen")
        val LIVE_ALERT_LAST = stringPreferencesKey("live_alert_last")
        val LIVE_ALERT_LOG = stringPreferencesKey("live_alert_log")
        val SUBSCRIPTION_PLANS = stringPreferencesKey("subscription_plans")
        val PROGRESS_REPORTS = stringPreferencesKey("progress_reports")
        val PROGRESS_UNSEEN = stringSetPreferencesKey("progress_unseen")
        val PROGRESS_CHECKED = stringPreferencesKey("progress_checked")
        val LIVE_LISTENER_AT = longPreferencesKey("live_listener_at")
        val LIVE_TEST_HEARD = longPreferencesKey("live_test_heard")
        val LAST_SEEN_VERSION = stringPreferencesKey("last_seen_version")
        val CATEGORY_GROUPS = intPreferencesKey("category_groups_version")
        val LIVE_STATEMENT_NUDGE = booleanPreferencesKey("live_statement_nudge")
        val LIVE_CARD_ACCOUNTS = stringPreferencesKey("live_card_accounts")
        val SETUP_HIDDEN = booleanPreferencesKey("setup_checklist_hidden")
        val NEEDS_LOOK_SNOOZED_UNTIL = longPreferencesKey("needs_look_snoozed_until")
        val STATEMENT_GAPS_OK = stringSetPreferencesKey("statement_gaps_ok")
        val DOUBLE_CHECK_RIGHT = stringSetPreferencesKey("double_check_right")
        val DOUBLE_CHECK_COUNTS = stringPreferencesKey("double_check_counts")
        val KEPT_RIGHT = stringPreferencesKey("kept_right")
        val TIPS_ON = booleanPreferencesKey("tips_on")
        val NEW_OFF_AT = stringPreferencesKey("new_pointers_off_at")
        val TIPS_SEEN = stringSetPreferencesKey("tips_seen")
        val PROGRESS_POPUP = booleanPreferencesKey("progress_popup")
        val NEEDS_LOOK_POPUP = booleanPreferencesKey("needs_look_popup")
        val BACKUP_REMINDER = booleanPreferencesKey("backup_reminder")
        val PRICE_RISES_SEEN = stringSetPreferencesKey("price_rises_seen")
        val BUDGET_SUGGESTIONS_SEEN = stringSetPreferencesKey("budget_suggestions_seen")
        val BUDGET_SPLIT_JOINT = booleanPreferencesKey("budget_split_joint")
        val STATEMENT_ACCOUNTS = stringPreferencesKey("statement_accounts")
    }

    /** Defaults chosen so a fresh install is immediately usable and private. */
    object Defaults {
        val THEME_MODE = ThemeMode.SYSTEM

        // Off, so the app has its own look — the soft blue, sage and pink of
        // the home screen — rather than whatever the wallpaper suggests.
        const val DYNAMIC_COLOR = false
        val LOCK_METHOD = LockMethod.NONE
        const val AUTO_LOCK_MINUTES = 2
        const val NOTIFY_BILLS = true
        const val NOTIFY_OVERDUE = true
        const val NOTIFY_GOALS = false
        const val NOTIFY_LOW_BALANCE = true
        const val REMINDER_HOUR = 9
        const val AUTO_BACKUP_ENABLED = false
        const val AUTO_BACKUP_KEEP = 10
        const val EXTERNAL_DATA_ENABLED = false
        const val WEEK_START_MONDAY = true
        const val SHOW_ARCHIVED = false
        const val LARGE_TEXT = false
    }

    /** Three years of reports: two a month, for the household and two people. */
    private val PROGRESS_REPORTS_KEPT = 216

    /**
     * A read that survives a corrupted preferences file: rather than crashing
     * on launch, the app falls back to defaults.
     */
    private val preferences: Flow<Preferences> = context.dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }

    val settings: Flow<AppSettings> = preferences.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.toThemeMode() ?: Defaults.THEME_MODE,
            useDynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: Defaults.DYNAMIC_COLOR,
            currencyCode = prefs[Keys.CURRENCY_CODE] ?: Money.DEFAULT_CURRENCY_CODE,
            lockMethod = prefs[Keys.LOCK_METHOD]?.toLockMethod() ?: Defaults.LOCK_METHOD,
            autoLockMinutes = prefs[Keys.AUTO_LOCK_MINUTES] ?: Defaults.AUTO_LOCK_MINUTES,
            notifyBills = prefs[Keys.NOTIFY_BILLS] ?: Defaults.NOTIFY_BILLS,
            notifyOverdue = prefs[Keys.NOTIFY_OVERDUE] ?: Defaults.NOTIFY_OVERDUE,
            notifyGoals = prefs[Keys.NOTIFY_GOALS] ?: Defaults.NOTIFY_GOALS,
            notifyLowBalance = prefs[Keys.NOTIFY_LOW_BALANCE] ?: Defaults.NOTIFY_LOW_BALANCE,
            reminderHour = prefs[Keys.REMINDER_HOUR] ?: Defaults.REMINDER_HOUR,
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP_ENABLED] ?: Defaults.AUTO_BACKUP_ENABLED,
            autoBackupFolderUri = prefs[Keys.AUTO_BACKUP_FOLDER_URI],
            autoBackupKeep = prefs[Keys.AUTO_BACKUP_KEEP] ?: Defaults.AUTO_BACKUP_KEEP,
            lastBackupAt = prefs[Keys.LAST_BACKUP_AT],
            externalDataEnabled = prefs[Keys.EXTERNAL_DATA_ENABLED]
                ?: Defaults.EXTERNAL_DATA_ENABLED,
            lastRolloverMonth = prefs[Keys.LAST_ROLLOVER_MONTH],
            startDestination = prefs[Keys.START_DESTINATION],
            weekStartsMonday = prefs[Keys.WEEK_START_MONDAY] ?: Defaults.WEEK_START_MONDAY,
            showArchived = prefs[Keys.SHOW_ARCHIVED] ?: Defaults.SHOW_ARCHIVED,
            onboardingComplete = prefs[Keys.ONBOARDING_COMPLETE] ?: false,
            defaultAccountId = prefs[Keys.DEFAULT_ACCOUNT_ID]?.takeIf { it > 0L },
            largeText = prefs[Keys.LARGE_TEXT] ?: Defaults.LARGE_TEXT,
            showIntro = prefs[Keys.SHOW_INTRO] ?: true,
            sharedPeopleIds = prefs[Keys.SHARED_PEOPLE]?.let { stored ->
                stored.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
            },
            payeesKeptAsPeople = prefs[Keys.PAYEES_KEPT].orEmpty(),
            payeesNotPeople = prefs[Keys.PAYEES_HIDDEN].orEmpty(),
            notificationsAsked = prefs[Keys.NOTIFICATIONS_ASKED] ?: false,
            homeTrimmed = prefs[Keys.HOME_TRIMMED] ?: false,
            categoryPayeesChosen = prefs[Keys.CATEGORY_PAYEES_CHOSEN].orEmpty(),
            resortedRulesVersion = prefs[Keys.RESORTED_RULES_VERSION] ?: 0,
            lastResortSummary = prefs[Keys.LAST_RESORT_SUMMARY].orEmpty(),
            lastResortUndo = prefs[Keys.LAST_RESORT_UNDO].orEmpty(),
            cardViews = prefs[Keys.CARD_VIEWS].orEmpty().split(';')
                .mapNotNull { pair -> pair.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
                .toMap(),
            backupNudgeSnoozedUntil = prefs[Keys.BACKUP_NUDGE_SNOOZED_UNTIL],
            liveNotAddedSeenAt = prefs[Keys.LIVE_NOT_ADDED_SEEN] ?: 0L,
            liveAlerts = prefs[Keys.LIVE_ALERTS] ?: false,
            liveAlertAccounts = prefs[Keys.LIVE_ALERT_ACCOUNTS].orEmpty().split(';')
                .mapNotNull { pair ->
                    val parts = pair.split('=')
                    if (parts.size != 2) return@mapNotNull null
                    parts[1].toLongOrNull()?.let { parts[0] to it }
                }
                .toMap(),
            liveAlertApps = prefs[Keys.LIVE_ALERT_APPS].orEmpty(),
            liveAlertSeen = prefs[Keys.LIVE_ALERT_SEEN].orEmpty(),
            liveAlertLast = prefs[Keys.LIVE_ALERT_LAST].orEmpty(),
            liveStatementNudge = prefs[Keys.LIVE_STATEMENT_NUDGE] ?: true,
            liveCardAccounts = cardAccountsOf(prefs[Keys.LIVE_CARD_ACCOUNTS]),
            setupChecklistHidden = prefs[Keys.SETUP_HIDDEN] ?: false,
            needsLookSnoozedUntil = prefs[Keys.NEEDS_LOOK_SNOOZED_UNTIL],
            statementGapsOk = prefs[Keys.STATEMENT_GAPS_OK].orEmpty(),
            tipsOn = prefs[Keys.TIPS_ON] ?: true,
            newPointersOffAt = prefs[Keys.NEW_OFF_AT],
            tipsSeen = prefs[Keys.TIPS_SEEN].orEmpty(),
            progressPopup = prefs[Keys.PROGRESS_POPUP] ?: true,
            needsLookPopup = prefs[Keys.NEEDS_LOOK_POPUP] ?: true,
            backupReminder = prefs[Keys.BACKUP_REMINDER] ?: true,
            priceRisesSeen = prefs[Keys.PRICE_RISES_SEEN].orEmpty(),
            budgetSuggestionsSeen = prefs[Keys.BUDGET_SUGGESTIONS_SEEN].orEmpty(),
            budgetSplitJoint = prefs[Keys.BUDGET_SPLIT_JOINT] ?: true,
            statementAccounts = cardAccountsOf(prefs[Keys.STATEMENT_ACCOUNTS]),
            liveAlertLog = LiveAlertLogEntry.parse(prefs[Keys.LIVE_ALERT_LOG]),
            subscriptionPlans = com.rhys.financetracker.data.importer.SubscriptionPlan.parse(prefs[Keys.SUBSCRIPTION_PLANS]),
            progressReports = com.rhys.financetracker.domain.report.ProgressReportCodec.read(prefs[Keys.PROGRESS_REPORTS]),
            progressUnseen = prefs[Keys.PROGRESS_UNSEEN].orEmpty(),
            progressChecked = prefs[Keys.PROGRESS_CHECKED],
            liveListenerAt = prefs[Keys.LIVE_LISTENER_AT],
            liveTestHeardAt = prefs[Keys.LIVE_TEST_HEARD],
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) = put(Keys.THEME_MODE, mode.name)
    suspend fun setDynamicColor(enabled: Boolean) = put(Keys.DYNAMIC_COLOR, enabled)
    suspend fun setCurrencyCode(code: String) = put(Keys.CURRENCY_CODE, code)
    suspend fun setLockMethod(method: LockMethod) = put(Keys.LOCK_METHOD, method.name)
    suspend fun setAutoLockMinutes(minutes: Int) =
        put(Keys.AUTO_LOCK_MINUTES, minutes.coerceIn(0, 120))

    suspend fun setNotifyBills(enabled: Boolean) = put(Keys.NOTIFY_BILLS, enabled)
    suspend fun setNotifyOverdue(enabled: Boolean) = put(Keys.NOTIFY_OVERDUE, enabled)
    suspend fun setNotifyGoals(enabled: Boolean) = put(Keys.NOTIFY_GOALS, enabled)
    suspend fun setNotifyLowBalance(enabled: Boolean) = put(Keys.NOTIFY_LOW_BALANCE, enabled)
    suspend fun setReminderHour(hour: Int) = put(Keys.REMINDER_HOUR, hour.coerceIn(0, 23))

    suspend fun setAutoBackupEnabled(enabled: Boolean) = put(Keys.AUTO_BACKUP_ENABLED, enabled)
    suspend fun setAutoBackupFolderUri(uri: String?) {
        context.dataStore.edit { prefs ->
            if (uri == null) prefs.remove(Keys.AUTO_BACKUP_FOLDER_URI)
            else prefs[Keys.AUTO_BACKUP_FOLDER_URI] = uri
        }
    }

    /**
     * Forgets everything kept about the household rather than the app: the
     * alerts log, card endings, statement accounts, reports and choices made
     * about payees. Part of "clear all data"; how the app looks and locks stays.
     */
    suspend fun forgetHousehold() {
        context.dataStore.edit { prefs ->
            listOf(
                Keys.SHARED_PEOPLE, Keys.PAYEES_KEPT, Keys.PAYEES_HIDDEN, Keys.CATEGORY_PAYEES_CHOSEN,
                Keys.LAST_RESORT_SUMMARY, Keys.LAST_RESORT_UNDO, Keys.LIVE_ALERT_ACCOUNTS,
                Keys.LIVE_ALERT_SEEN, Keys.LIVE_ALERT_LAST, Keys.LIVE_ALERT_LOG, Keys.SUBSCRIPTION_PLANS,
                Keys.PROGRESS_REPORTS, Keys.PROGRESS_UNSEEN, Keys.PROGRESS_CHECKED, Keys.LIVE_CARD_ACCOUNTS,
                Keys.STATEMENT_GAPS_OK, Keys.PRICE_RISES_SEEN, Keys.BUDGET_SUGGESTIONS_SEEN,
                Keys.STATEMENT_ACCOUNTS, Keys.DEFAULT_ACCOUNT_ID, Keys.BALANCE_GAPS, Keys.DOUBLE_CHECK_RIGHT,
                Keys.DOUBLE_CHECK_COUNTS, Keys.KEPT_RIGHT,
            ).forEach { prefs.remove(it) }
        }
    }

    /**
     * After a restore: forgets every setting pointing at one of [accountIds]
     * (accounts whose number now means a different account) — card endings,
     * apps, statements and the default account — and the last re-sort's undo,
     * which named payments that may no longer be the same.
     */
    suspend fun forgetAccounts(accountIds: Set<Long>) {
        context.dataStore.edit { prefs ->
            fun pruned(key: androidx.datastore.preferences.core.Preferences.Key<String>) {
                val kept = prefs[key].orEmpty().split(';').filter { pair ->
                    val id = pair.substringAfter('=', "").toLongOrNull()
                    pair.contains('=') && id != null && id !in accountIds
                }
                if (kept.isEmpty()) prefs.remove(key) else prefs[key] = kept.joinToString(";")
            }
            pruned(Keys.LIVE_CARD_ACCOUNTS)
            pruned(Keys.LIVE_ALERT_ACCOUNTS)
            pruned(Keys.STATEMENT_ACCOUNTS)
            if (prefs[Keys.DEFAULT_ACCOUNT_ID] in accountIds) prefs.remove(Keys.DEFAULT_ACCOUNT_ID)
            prefs.remove(Keys.LAST_RESORT_UNDO)
            prefs.remove(Keys.LAST_RESORT_SUMMARY)
            prefs.remove(Keys.KEPT_RIGHT)
            prefs.remove(Keys.DOUBLE_CHECK_COUNTS)
            val gaps = readGaps(prefs[Keys.BALANCE_GAPS]).filterKeys { it !in accountIds }
            if (gaps.isEmpty()) prefs.remove(Keys.BALANCE_GAPS) else prefs[Keys.BALANCE_GAPS] = writeGaps(gaps)
        }
    }

    /**
     * Statements whose running balance didn't add up when they came in: what
     * looked missing, per account. Kept for Needs a look, so a gap seen on
     * the review screen isn't forgotten the moment Import is pressed.
     */
    val balanceGaps: Flow<Map<Long, String>> = preferences.map { readGaps(it[Keys.BALANCE_GAPS]) }

    /** Notes a gap on [accountId]'s latest statement; null clears it (one that adds up, or dismissed). */
    suspend fun setBalanceGap(accountId: Long, text: String?) {
        context.dataStore.edit { prefs ->
            val gaps = readGaps(prefs[Keys.BALANCE_GAPS]).toMutableMap()
            if (text == null) gaps.remove(accountId) else gaps[accountId] = text.replace('\n', ' ')
            if (gaps.isEmpty()) prefs.remove(Keys.BALANCE_GAPS) else prefs[Keys.BALANCE_GAPS] = writeGaps(gaps)
        }
    }

    private fun readGaps(stored: String?): Map<Long, String> =
        stored.orEmpty().split('\n').mapNotNull { line ->
            val id = line.substringBefore(':', "").toLongOrNull() ?: return@mapNotNull null
            id to line.substringAfter(':')
        }.toMap()

    private fun writeGaps(gaps: Map<Long, String>): String =
        gaps.entries.joinToString("\n") { (id, text) -> "$id:$text" }

    suspend fun setAutoBackupKeep(count: Int) = put(Keys.AUTO_BACKUP_KEEP, count.coerceIn(1, 100))
    suspend fun setLastBackupAt(timestamp: Long) = put(Keys.LAST_BACKUP_AT, timestamp)
    suspend fun setExternalDataEnabled(enabled: Boolean) = put(Keys.EXTERNAL_DATA_ENABLED, enabled)
    suspend fun setLastRolloverMonth(yearMonth: String) = put(Keys.LAST_ROLLOVER_MONTH, yearMonth)
    suspend fun setStartDestination(route: String) = put(Keys.START_DESTINATION, route)
    suspend fun setWeekStartsMonday(enabled: Boolean) = put(Keys.WEEK_START_MONDAY, enabled)
    suspend fun setShowArchived(enabled: Boolean) = put(Keys.SHOW_ARCHIVED, enabled)
    suspend fun setOnboardingComplete(complete: Boolean) = put(Keys.ONBOARDING_COMPLETE, complete)
    suspend fun setDefaultAccountId(id: Long?) = put(Keys.DEFAULT_ACCOUNT_ID, id ?: 0L)
    suspend fun setLargeText(enabled: Boolean) = put(Keys.LARGE_TEXT, enabled)

    suspend fun setShowIntro(enabled: Boolean) = put(Keys.SHOW_INTRO, enabled)

    /** Who the Shared tab on Home covers; see [AppSettings.sharedPeopleIds]. */
    suspend fun setSharedPeople(ids: Set<Long>) =
        put(Keys.SHARED_PEOPLE, ids.sorted().joinToString(","))

    /** Keeps what was said about one subscription, in place of anything said before. */
    suspend fun saveSubscriptionPlan(plan: com.rhys.financetracker.data.importer.SubscriptionPlan) {
        context.dataStore.edit { prefs ->
            val plans = com.rhys.financetracker.data.importer.SubscriptionPlan.parse(prefs[Keys.SUBSCRIPTION_PLANS]) + (plan.key to plan)
            prefs[Keys.SUBSCRIPTION_PLANS] = com.rhys.financetracker.data.importer.SubscriptionPlan.write(plans.values)
        }
    }

    /**
     * Keeps a period's progress reports, newest first, and marks them to be
     * shown; the period is done with even when there was nothing to compare.
     */
    suspend fun addProgressReports(periodKey: String, reports: List<com.rhys.financetracker.domain.report.ProgressReport>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PROGRESS_CHECKED] = periodKey
            if (reports.isEmpty()) return@edit
            val kept = com.rhys.financetracker.domain.report.ProgressReportCodec.read(prefs[Keys.PROGRESS_REPORTS])
            val keys = reports.map { it.key }.toSet()
            prefs[Keys.PROGRESS_REPORTS] = com.rhys.financetracker.domain.report.ProgressReportCodec.write(
                (reports + kept.filterNot { it.key in keys }).take(PROGRESS_REPORTS_KEPT),
            )
            prefs[Keys.PROGRESS_UNSEEN] = prefs[Keys.PROGRESS_UNSEEN].orEmpty() + keys
        }
    }

    /** The progress pop-up was seen: it doesn't come back for these. */
    suspend fun markProgressSeen() {
        context.dataStore.edit { it.remove(Keys.PROGRESS_UNSEEN) }
    }

    /** Forgets the 1.34 list of payees the user filed, once it has been turned into marks. */
    suspend fun clearCategoryPayeesChosen() {
        context.dataStore.edit { it.remove(Keys.CATEGORY_PAYEES_CHOSEN) }
    }

    /**
     * Records a re-sort: which rules it used, and — when it moved anything —
     * what to say on Home and how to put it back.
     */
    suspend fun setResorted(rulesVersion: Int, summary: String, undo: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.RESORTED_RULES_VERSION] = rulesVersion
            if (summary.isNotEmpty()) {
                prefs[Keys.LAST_RESORT_SUMMARY] = summary
                prefs[Keys.LAST_RESORT_UNDO] = undo
            }
        }
    }

    /** Takes the re-sort note off Home. */
    suspend fun clearResortNote() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.LAST_RESORT_SUMMARY)
            prefs.remove(Keys.LAST_RESORT_UNDO)
        }
    }

    /** Remembers how a card is drawn — chart, bars, tiles or list — by the card's key. */
    suspend fun setCardView(card: String, view: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CARD_VIEWS].orEmpty().split(';')
                .mapNotNull { pair -> pair.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
                .toMap()
            prefs[Keys.CARD_VIEWS] = (current + (card to view)).entries.joinToString(";") { "${it.key}=${it.value}" }
        }
    }

    /** Records that Home's repeated cards have been switched off once; see DashboardViewModel. */
    suspend fun setHomeTrimmed() = put(Keys.HOME_TRIMMED, true)

    /** Hides the backup reminder on Home until [until] (epoch millis). */
    suspend fun snoozeBackupNudge(until: Long) = put(Keys.BACKUP_NUDGE_SNOOZED_UNTIL, until)

    /** The alerts not added so far have been seen; only newer ones are mentioned. */
    suspend fun markLiveNotAddedSeen(at: Long) = put(Keys.LIVE_NOT_ADDED_SEEN, at)

    /** Adding payments from banking apps' alerts, on or off. */
    suspend fun setLiveAlerts(enabled: Boolean) = put(Keys.LIVE_ALERTS, enabled)

    /** Which account [app]'s alerts go to; null goes back to choosing automatically. */
    suspend fun setLiveAlertAccount(app: String, accountId: Long?) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.LIVE_ALERT_ACCOUNTS].orEmpty().split(';')
                .mapNotNull { pair -> pair.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
                .toMap()
            val updated = if (accountId == null) current - app else current + (app to accountId.toString())
            prefs[Keys.LIVE_ALERT_ACCOUNTS] = updated.entries.joinToString(";") { "${it.key}=${it.value}" }
        }
    }

    /** Lets alerts from [app], which is not a known bank, be read — or stops it. */
    suspend fun setLiveAlertAppAllowed(app: String, allowed: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.LIVE_ALERT_APPS].orEmpty()
            prefs[Keys.LIVE_ALERT_APPS] = if (allowed) current + app else current - app
        }
    }

    /**
     * Remembers that [app] (shown as [label]) sent something that read like
     * a payment, so Live payments can offer it. Only the app's name is kept,
     * never what the alert said.
     */
    suspend fun noteLiveAlertApp(app: String, label: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.LIVE_ALERT_SEEN].orEmpty()
            if (current.none { it.substringBefore('|') == app }) {
                prefs[Keys.LIVE_ALERT_SEEN] = current + "$app|${label.replace('|', ' ')}"
            }
        }
    }

    /** Which account the card ending [ending] belongs to; null forgets the card. */
    suspend fun setLiveCardAccount(ending: String, accountId: Long?) {
        context.dataStore.edit { prefs ->
            val current = cardAccountsOf(prefs[Keys.LIVE_CARD_ACCOUNTS])
            val updated = if (accountId == null) current - ending else current + (ending to accountId)
            prefs[Keys.LIVE_CARD_ACCOUNTS] = updated.entries.joinToString(";") { "${it.key}=${it.value}" }
        }
    }


    private fun cardAccountsOf(stored: String?): Map<String, Long> =
        stored.orEmpty().split(';').mapNotNull { pair ->
            val parts = pair.split('=')
            if (parts.size != 2) return@mapNotNull null
            parts[1].toLongOrNull()?.let { parts[0] to it }
        }.toMap()

    /** Keeps the Needs a look pop-up from opening with the app until [until] (epoch millis). */
    suspend fun snoozeNeedsALook(until: Long) = put(Keys.NEEDS_LOOK_SNOOZED_UNTIL, until)

    /** Says [keys] ("accountId:2026-10") had no statement to import. */
    suspend fun markStatementGapsOk(keys: Collection<String>) {
        context.dataStore.edit { it[Keys.STATEMENT_GAPS_OK] = it[Keys.STATEMENT_GAPS_OK].orEmpty() + keys }
    }

    suspend fun unmarkStatementGapsOk(keys: Collection<String>) {
        context.dataStore.edit { it[Keys.STATEMENT_GAPS_OK] = it[Keys.STATEMENT_GAPS_OK].orEmpty() - keys.toSet() }
    }

    suspend fun unmarkDoubleCheckRight(key: String) {
        context.dataStore.edit { it[Keys.DOUBLE_CHECK_RIGHT] = it[Keys.DOUBLE_CHECK_RIGHT].orEmpty() - key }
    }

    /** How many things each person's double check has to look at, by person id: kept up in the background. */
    val doubleCheckCounts: Flow<Map<Long, Int>> = preferences.map { prefs ->
        readGaps(prefs[Keys.DOUBLE_CHECK_COUNTS]).mapNotNull { (id, count) -> count.toIntOrNull()?.let { id to it } }.toMap()
    }

    suspend fun setDoubleCheckCounts(counts: Map<Long, Int>) {
        context.dataStore.edit { it[Keys.DOUBLE_CHECK_COUNTS] = writeGaps(counts.mapValues { (_, count) -> count.toString() }) }
    }

    /** Payments put away in the background, with why, until they've been seen: see KeepRightRepository. */
    val keptRight: Flow<Map<Long, String>> = preferences.map { readGaps(it[Keys.KEPT_RIGHT]) }

    suspend fun noteKeptRight(notes: List<Pair<Long, String>>) {
        if (notes.isEmpty()) return
        context.dataStore.edit { prefs ->
            prefs[Keys.KEPT_RIGHT] = writeGaps(readGaps(prefs[Keys.KEPT_RIGHT]) + notes.map { (id, why) -> id to why.replace('\n', ' ') })
        }
    }

    /** Drops notes about payments that have since been deleted. */
    suspend fun keepNotesFor(payments: Set<Long>) {
        context.dataStore.edit { prefs ->
            val notes = readGaps(prefs[Keys.KEPT_RIGHT])
            if (notes.keys.any { it !in payments }) prefs[Keys.KEPT_RIGHT] = writeGaps(notes.filterKeys { it in payments })
        }
    }

    suspend fun clearKeptRight() {
        context.dataStore.edit { it.remove(Keys.KEPT_RIGHT) }
    }

    /** What a person's double check pointed out and they said was right: see DoubleCheck. */
    val doubleCheckRight: Flow<Set<String>> = preferences.map { it[Keys.DOUBLE_CHECK_RIGHT].orEmpty() }

    suspend fun markDoubleCheckRight(key: String) {
        context.dataStore.edit { it[Keys.DOUBLE_CHECK_RIGHT] = it[Keys.DOUBLE_CHECK_RIGHT].orEmpty() + key }
    }

    suspend fun setTipsOn(on: Boolean) = put(Keys.TIPS_ON, on)

    /** "What's new" pointers on, or off from [version] on — later versions' are still shown. */
    suspend fun setNewPointersOn(on: Boolean, version: String) {
        context.dataStore.edit { if (on) it.remove(Keys.NEW_OFF_AT) else it[Keys.NEW_OFF_AT] = version }
    }

    suspend fun markTipSeen(id: String) {
        context.dataStore.edit { it[Keys.TIPS_SEEN] = it[Keys.TIPS_SEEN].orEmpty() + id }
    }

    /** Every tip and pointer shown again, and both switched on. */
    suspend fun showTipsAgain() {
        context.dataStore.edit {
            it.remove(Keys.TIPS_SEEN)
            it.remove(Keys.NEW_OFF_AT)
            it[Keys.TIPS_ON] = true
        }
    }

    suspend fun setProgressPopup(on: Boolean) = put(Keys.PROGRESS_POPUP, on)

    suspend fun setNeedsLookPopup(on: Boolean) = put(Keys.NEEDS_LOOK_POPUP, on)

    suspend fun setBackupReminder(on: Boolean) = put(Keys.BACKUP_REMINDER, on)

    /** Remembers that statements with these [keys] (StatementIdentity) are [accountId]'s. */
    suspend fun rememberStatementAccount(keys: List<String>, accountId: Long) {
        if (keys.isEmpty()) return
        context.dataStore.edit { prefs ->
            val updated = cardAccountsOf(prefs[Keys.STATEMENT_ACCOUNTS]) + keys.associateWith { accountId }
            prefs[Keys.STATEMENT_ACCOUNTS] = updated.entries.joinToString(";") { "${it.key}=${it.value}" }
        }
    }

    /** A price rise seen, so Needs a look stops saying so. */
    suspend fun markPriceRiseSeen(key: String) {
        context.dataStore.edit { it[Keys.PRICE_RISES_SEEN] = it[Keys.PRICE_RISES_SEEN].orEmpty() + key }
    }

    /** On the budget sheet, joint spending shared between the people rather than a column of its own. */
    suspend fun setBudgetSplitJoint(on: Boolean) = put(Keys.BUDGET_SPLIT_JOINT, on)

    /** A budget suggestion turned down, as "line id:amount", so it isn't offered again. */
    suspend fun markBudgetSuggestionSeen(key: String) {
        context.dataStore.edit { it[Keys.BUDGET_SUGGESTIONS_SEEN] = it[Keys.BUDGET_SUGGESTIONS_SEEN].orEmpty() + key }
    }

    /** Hides the Get set up checklist on Home for good. */
    suspend fun hideSetupChecklist() = put(Keys.SETUP_HIDDEN, true)

    /** Whether a bank's "statement ready" alert brings a reminder to import it. */
    suspend fun setLiveStatementNudge(enabled: Boolean) = put(Keys.LIVE_STATEMENT_NUDGE, enabled)

    /** What was added last, for the Live payments page. */
    suspend fun setLiveAlertLast(summary: String) = put(Keys.LIVE_ALERT_LAST, summary)

    /** Notes what was heard from a banking app and what came of it, newest first, keeping the last few. */
    suspend fun logLiveAlert(entry: LiveAlertLogEntry) {
        context.dataStore.edit { prefs ->
            val kept = listOf(entry) + LiveAlertLogEntry.parse(prefs[Keys.LIVE_ALERT_LOG])
            prefs[Keys.LIVE_ALERT_LOG] = LiveAlertLogEntry.write(kept.take(LiveAlertLogEntry.KEPT))
        }
    }

    suspend fun clearLiveAlertLog() {
        context.dataStore.edit { it.remove(Keys.LIVE_ALERT_LOG) }
    }

    /** When Android last connected the alert reader: proof it is running. */
    suspend fun setLiveListenerAt(time: Long) = put(Keys.LIVE_LISTENER_AT, time)

    /** When the reader last heard the app's own test alert. */
    suspend fun setLiveTestHeard(time: Long) = put(Keys.LIVE_TEST_HEARD, time)

    /** The version whose What's new has been seen; null before the first. */
    suspend fun lastSeenVersion(): String? = preferences.first()[Keys.LAST_SEEN_VERSION]

    suspend fun setLastSeenVersion(version: String) = put(Keys.LAST_SEEN_VERSION, version)

    /** Which DefaultData.GROUPS the categories were last put into; 0 before the first. */
    suspend fun categoryGroupsVersion(): Int = preferences.first()[Keys.CATEGORY_GROUPS] ?: 0

    suspend fun setCategoryGroupsVersion(version: Int) = put(Keys.CATEGORY_GROUPS, version)

    /** Records that Android has been asked once for permission to show reminders. */
    suspend fun setNotificationsAsked() = put(Keys.NOTIFICATIONS_ASKED, true)

    /**
     * Settles whether a payee is a person, overriding the app's own guess:
     * true keeps them on the people pages, false takes them off, null goes
     * back to guessing. [key] is PayeeNames.personKey of their name.
     */
    suspend fun setPayeeIsPerson(key: String, isPerson: Boolean?) {
        context.dataStore.edit { prefs ->
            val kept = prefs[Keys.PAYEES_KEPT].orEmpty() - key
            val hidden = prefs[Keys.PAYEES_HIDDEN].orEmpty() - key
            prefs[Keys.PAYEES_KEPT] = if (isPerson == true) kept + key else kept
            prefs[Keys.PAYEES_HIDDEN] = if (isPerson == false) hidden + key else hidden
        }
    }

    private suspend fun <T> put(key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }

    private fun String.toThemeMode(): ThemeMode =
        runCatching { ThemeMode.valueOf(this) }.getOrDefault(Defaults.THEME_MODE)

    private fun String.toLockMethod(): LockMethod =
        runCatching { LockMethod.valueOf(this) }.getOrDefault(Defaults.LOCK_METHOD)
}

/** Every user preference in one immutable object. */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = false,
    val currencyCode: String = Money.DEFAULT_CURRENCY_CODE,
    val lockMethod: LockMethod = LockMethod.NONE,
    val autoLockMinutes: Int = 2,
    val notifyBills: Boolean = true,
    val notifyOverdue: Boolean = true,
    val notifyGoals: Boolean = false,
    val notifyLowBalance: Boolean = true,
    val reminderHour: Int = 9,
    val autoBackupEnabled: Boolean = false,
    val autoBackupFolderUri: String? = null,
    val autoBackupKeep: Int = 10,
    val lastBackupAt: Long? = null,
    val externalDataEnabled: Boolean = false,
    val lastRolloverMonth: String? = null,
    val startDestination: String? = null,
    val weekStartsMonday: Boolean = true,
    val showArchived: Boolean = false,
    val onboardingComplete: Boolean = false,
    val defaultAccountId: Long? = null,
    val largeText: Boolean = false,
    /** The short animation when the app opens. */
    val showIntro: Boolean = true,
    /**
     * The people the Shared tab on Home covers. Null until chosen, which
     * means everybody.
     */
    val sharedPeopleIds: Set<Long>? = null,
    /** Payees the user said are people, whatever the app guessed. */
    val payeesKeptAsPeople: Set<String> = emptySet(),
    /** Payees the user said are not people — PayPal, a shop. */
    val payeesNotPeople: Set<String> = emptySet(),
    /** True once Android has been asked for permission to show reminders. */
    val notificationsAsked: Boolean = false,
    /** True once Home's repeated cards have been switched off for this install. */
    val homeTrimmed: Boolean = false,
    /**
     * Payees, lowercase, the user filed in 1.34, before entries carried a
     * mark of their own. Turned into marks on the first re-sort, then cleared.
     */
    val categoryPayeesChosen: Set<String> = emptySet(),
    /** The MerchantCategoriser.RULES_VERSION everything was last re-sorted by. */
    val resortedRulesVersion: Int = 0,
    /** What the last automatic re-sort moved, for Home; see TidyUpRepository.ResortNote. */
    val lastResortSummary: String = "",
    /** "id:categoryId" pairs to put the last re-sort back. */
    val lastResortUndo: String = "",
    /** How each card is drawn, by card key; see setCardView. */
    val cardViews: Map<String, String> = emptyMap(),
    /** The backup reminder stays hidden until then (epoch millis). */
    val backupNudgeSnoozedUntil: Long? = null,
    /** When the bank alerts that couldn't be added were last looked at. */
    val liveNotAddedSeenAt: Long = 0L,
    /** Payments are added the moment a banking app's alert says money moved. */
    val liveAlerts: Boolean = false,
    /** The account each app's alerts go to, by package name; the rest are chosen automatically. */
    val liveAlertAccounts: Map<String, Long> = emptyMap(),
    /** Apps, by package name, the user allowed besides the known banks. */
    val liveAlertApps: Set<String> = emptySet(),
    /** "package|label" for other apps whose alerts read like payments. */
    val liveAlertSeen: Set<String> = emptySet(),
    /** What was last added from an alert. */
    val liveAlertLast: String = "",
    /** A bank's "statement ready" alert brings a reminder to import it. */
    val liveStatementNudge: Boolean = true,
    /** The account each card belongs to, by its last four digits: how a Google Wallet tap finds its account. */
    val liveCardAccounts: Map<String, Long> = emptyMap(),
    /** The Get set up checklist was put away. */
    val setupChecklistHidden: Boolean = false,
    /** The Needs a look pop-up stays away until then (epoch millis). */
    val needsLookSnoozedUntil: Long? = null,
    /** "accountId:2026-10": months said to have had no statement, so not missing. */
    val statementGapsOk: Set<String> = emptySet(),
    /** Short tips on each page; see TipBook. */
    val tipsOn: Boolean = true,
    /**
     * The version "what's new" pointers were turned off in, or null while on.
     * Things added in later versions are still pointed out.
     */
    val newPointersOffAt: String? = null,
    /** Tips and pointers already seen, by id. */
    val tipsSeen: Set<String> = emptySet(),
    /** The "How you're doing" pop-up at the start and middle of each month. */
    val progressPopup: Boolean = true,
    /** The Needs a look pop-up when the app opens. */
    val needsLookPopup: Boolean = true,
    /** The reminder to back up, when nothing has been backed up for a while. */
    val backupReminder: Boolean = true,
    /** Price rises already noted, as "subscription key:new amount". */
    val priceRisesSeen: Set<String> = emptySet(),
    /** Budget suggestions turned down, as "line id:amount". */
    val budgetSuggestionsSeen: Set<String> = emptySet(),
    /** Joint spending shared between the people on the budget sheet, not a column of its own. */
    val budgetSplitJoint: Boolean = true,
    /** The account each statement went to, by its numbers; see StatementIdentity. */
    val statementAccounts: Map<String, Long> = emptyMap(),
    /** What the alert reader heard lately from banking apps and what came of it, newest first. */
    val liveAlertLog: List<LiveAlertLogEntry> = emptyList(),
    /** When each subscription started, how long it runs or that it was cancelled, by its key. */
    val subscriptionPlans: Map<String, com.rhys.financetracker.data.importer.SubscriptionPlan> = emptyMap(),
    /** How each month went, and each half-month, newest first. */
    val progressReports: List<com.rhys.financetracker.domain.report.ProgressReport> = emptyList(),
    /** The keys of progress reports not yet shown in the pop-up. */
    val progressUnseen: Set<String> = emptySet(),
    /** The last period reports were made for. */
    val progressChecked: String? = null,
    /** When Android last connected the alert reader (epoch millis). */
    val liveListenerAt: Long? = null,
    /** When the alert reader last heard the test alert (epoch millis). */
    val liveTestHeardAt: Long? = null,
) {
    val isLockEnabled: Boolean get() = lockMethod != LockMethod.NONE
    val requiresPin: Boolean
        get() = lockMethod == LockMethod.PIN || lockMethod == LockMethod.PIN_AND_BIOMETRIC
    val allowsBiometric: Boolean
        get() = lockMethod == LockMethod.BIOMETRIC || lockMethod == LockMethod.PIN_AND_BIOMETRIC
}

/**
 * One alert the reader heard from a banking app, for the Live payments page:
 * when, from which app, and what came of it — "Added: £12.50 · TESCO", "Not
 * a payment". Kept on the phone only, the last [KEPT] of them.
 */
data class LiveAlertLogEntry(val at: Long, val app: String, val outcome: String, val detail: String) {
    companion object {
        const val KEPT = 20

        fun parse(stored: String?): List<LiveAlertLogEntry> =
            stored.orEmpty().lines().mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 4) return@mapNotNull null
                parts[0].toLongOrNull()?.let { LiveAlertLogEntry(it, parts[1], parts[2], parts[3]) }
            }

        fun write(entries: List<LiveAlertLogEntry>): String =
            entries.joinToString("\n") { entry ->
                listOf(entry.at.toString(), entry.app, entry.outcome, entry.detail)
                    .joinToString("\t") { it.replace(Regex("""[\t\n\r]+"""), " ") }
            }
    }
}
