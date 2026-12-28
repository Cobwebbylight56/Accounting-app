package com.rhys.financetracker.ui.inbox

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.importer.SubscriptionTracker
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.prefs.SettingsRepository
import com.rhys.financetracker.data.repository.AccountRepository
import com.rhys.financetracker.data.repository.BillFinderRepository
import com.rhys.financetracker.data.repository.ResortNote
import com.rhys.financetracker.data.repository.TidyUpRepository
import com.rhys.financetracker.domain.report.StatementGaps
import com.rhys.financetracker.ui.components.SectionCard
import com.rhys.financetracker.ui.transactions.LedgerRequests
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Something that needs a look, and what to do about it. */
data class InboxItem(
    val kind: Kind,
    val title: String,
    val detail: String,
    val action: String,
    /** A second, lesser choice: "Put them back", "Later". */
    val secondAction: String? = null,
    val accountId: Long? = null,
    /** The months a missing statement is for. */
    val months: List<java.time.YearMonth> = emptyList(),
    /** For a price rise: "subscription key:new amount", to say it's been seen. */
    val riseKey: String? = null,
    /** Whose double check it is. */
    val personId: Long? = null,
) {
    enum class Kind { RESORTED, UNSORTED, TO_CHECK, OLD_ALERTS, MISSING_STATEMENT, BALANCE_GAP, SUBSCRIPTION_MISSED, PRICE_RISE, BACKUP, LIVE_NOT_ADDED, KEPT_RIGHT, DOUBLE_CHECK }
}

/** Where an inbox item's action goes; the screen hands these to navigation. */
data class InboxRoutes(
    val sortPayments: () -> Unit,
    val openToCheck: () -> Unit,
    val importStatement: () -> Unit,
    val openAccount: (Long) -> Unit,
    val openBills: () -> Unit,
    val openBackup: () -> Unit,
    val sortEverything: () -> Unit,
    val openLivePayments: () -> Unit = {},
    val openDoubleCheck: (Long) -> Unit = {},
)

/**
 * Everything that needs a look, in one list: what used to be a re-sort card
 * and a backup card on Home, a Sort spending page in More, and nothing at
 * all for missing statements or stopped subscriptions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class InboxViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val tidyUp: TidyUpRepository,
    private val ledgerRequests: LedgerRequests,
    transactionDao: TransactionDao,
    accountRepository: AccountRepository,
    private val billFinder: BillFinderRepository,
    private val keepRight: com.rhys.financetracker.data.repository.KeepRightRepository,
    personDao: com.rhys.financetracker.data.local.dao.PersonDao,
) : ViewModel() {

    /** What the background check has done, and what it found that needs a person: name to how many. */
    private val checked = combine(settingsRepository.keptRight, settingsRepository.doubleCheckCounts, personDao.observeActive()) { kept, counts, people ->
        kept.values.toList() to people.mapNotNull { person -> counts[person.id]?.let { Triple(person.id, person.name, it) } }
    }

    /** Regular payments found in the statements: for ones that stopped, and ones that went up. */
    private val subscriptions = MutableStateFlow<List<SubscriptionTracker.Subscription>>(emptyList())

    init {
        viewModelScope.launch {
            subscriptions.value = runCatching { billFinder.subscriptions() }.getOrDefault(emptyList())
        }
    }

    /** Months with no statement, per account that has statements at all: up to last month. */
    private val missingStatements: Flow<List<Triple<Long, String, List<YearMonth>>>> =
        accountRepository.observeActive().flatMapLatest { accounts ->
            if (accounts.isEmpty()) return@flatMapLatest flowOf(emptyList())
            // Only accounts sent a statement every month: a saver's comes once a year.
            val monthly = accounts.filter { StatementGaps.monthly(it.type, it.holding) }
            if (monthly.isEmpty()) return@flatMapLatest flowOf(emptyList())
            combine(
                settingsRepository.settings.map { it.statementGapsOk }.distinctUntilChanged(),
                combine(monthly.map { account -> transactionDao.observeStatementMonths(account.id).map { account to it } }) { it.toList() },
            ) { said, rows ->
                val lastMonth = DateUtils.currentYearMonth().minusMonths(1)
                rows.mapNotNull { (account, months) ->
                    val have = months.mapNotNull { DateUtils.parseYearMonthKey(it) }.toSet()
                    val empty = said.filter { it.startsWith("${account.id}:") }
                        .mapNotNull { DateUtils.parseYearMonthKey(it.substringAfter(':')) }.toSet()
                    StatementGaps.missing(have, lastMonth, LOOK_BACK_MONTHS, empty)
                        .takeIf { it.isNotEmpty() }?.let { Triple(account.id, account.name, it) }
                }
            }
        }

    private val counts = combine(
        // The same count as Sort spending shows, so the two never disagree.
        transactionDao.observeUnsortedCount(com.rhys.financetracker.data.importer.Refiling.VAGUE),
        transactionDao.observeUnconfirmed().map { it.size },
        transactionDao.observeOldLiveCount(DateUtils.today().minusDays(OLD_ALERT_DAYS)),
    ) { unsorted, toCheck, oldAlerts -> Triple(unsorted, toCheck, oldAlerts) }

    val items: StateFlow<List<InboxItem>> = combine(
        settingsRepository.settings,
        accountRepository.observeWithBalances(),
        counts,
        combine(missingStatements, settingsRepository.balanceGaps, checked) { missing, gaps, checked -> Triple(missing, gaps, checked) },
        subscriptions,
    ) { settings, balances, (unsorted, toCheck, oldAlerts), (missing, gaps, checked), regular ->
        val (kept, toLookAt) = checked
        val missed = regular.filter { it.status == SubscriptionTracker.Status.MISSED }
        // Gone up lately, and not yet said OK to.
        val risen = regular.filter { sub ->
            sub.status == SubscriptionTracker.Status.ACTIVE && sub.raisedFrom != null &&
                "${sub.key}:${sub.amountMinor}" !in settings.priceRisesSeen
        }
        buildList {
            ResortNote.decode(settings.lastResortSummary)?.let { note ->
                add(
                    InboxItem(
                        InboxItem.Kind.RESORTED,
                        title = "${note.moved} ${if (note.moved == 1) "payment" else "payments"} re-sorted",
                        detail = "The app now knows more shops, so it moved payments it had filed itself" +
                            (if (note.examples.isEmpty()) "." else ": " + note.examples.joinToString(", ") + ".") +
                            " Anything you filed yourself was left alone.",
                        action = "OK",
                        secondAction = "Put them back",
                    ),
                )
            }
            if (kept.isNotEmpty()) {
                add(
                    InboxItem(
                        InboxItem.Kind.KEPT_RIGHT,
                        title = if (kept.size == 1) "A bill was in twice, or never went out" else "${kept.size} bills were in twice, or never went out",
                        detail = "The app had added ${if (kept.size == 1) "it" else "them"} on the usual day, and the bank says otherwise, so " +
                            "${if (kept.size == 1) "it no longer counts" else "they no longer count"}: " + kept.takeLast(MONTHS_NAMED).joinToString("; ") +
                            (if (kept.size > MONTHS_NAMED) "; and ${kept.size - MONTHS_NAMED} more" else "") + ".",
                        action = "OK",
                        secondAction = if (kept.size == 1) "Put it back" else "Put them back",
                    ),
                )
            }
            toLookAt.forEach { (id, name, count) ->
                add(
                    InboxItem(
                        InboxItem.Kind.DOUBLE_CHECK,
                        title = "$name: $count ${if (count == 1) "thing doesn't" else "things don't"} match the bank",
                        detail = "Double check found payments that may be missing, in twice, or not on the statement.",
                        action = "Look",
                        personId = id,
                    ),
                )
            }
            if (toCheck > 0) {
                add(
                    InboxItem(
                        InboxItem.Kind.TO_CHECK,
                        title = "$toCheck ${if (toCheck == 1) "payment" else "payments"} to check",
                        detail = "Added by a regular payment with an amount that changes — check what it really was.",
                        action = "Check",
                    ),
                )
            }
            if (unsorted > 0) {
                add(
                    InboxItem(
                        InboxItem.Kind.UNSORTED,
                        title = "$unsorted ${if (unsorted == 1) "payment" else "payments"} to sort",
                        detail = "Sort them by who they went to — one tap files every payment to the same place.",
                        action = "Sort",
                    ),
                )
            }
            if (oldAlerts > 0) {
                add(
                    InboxItem(
                        InboxItem.Kind.OLD_ALERTS,
                        title = "$oldAlerts from bank alerts waiting for a statement",
                        detail = "Added from alerts over a month ago and not matched to a statement yet. Import " +
                            "the statement and each is replaced by the bank's line.",
                        action = "Import",
                    ),
                )
            }
            missing.forEach { (id, name, months) ->
                add(
                    InboxItem(
                        InboxItem.Kind.MISSING_STATEMENT,
                        title = "$name: ${if (months.size == 1) "a statement is missing" else "${months.size} statements missing"}",
                        detail = "No statement for " + months.takeLast(MONTHS_NAMED).joinToString(", ") { DateUtils.formatMonth(it) } +
                            (if (months.size > MONTHS_NAMED) " and earlier" else "") + ".",
                        action = "Open",
                        // A statement with no payments in it adds nothing, so its month looks missing.
                        secondAction = if (months.size == 1) "It was empty" else "They were empty",
                        accountId = id,
                        months = months,
                    ),
                )
            }
            // A statement that didn't add up when it came in.
            gaps.forEach { (id, note) ->
                val account = balances.firstOrNull { it.account.id == id }?.account ?: return@forEach
                add(
                    InboxItem(
                        InboxItem.Kind.BALANCE_GAP,
                        title = "${account.name}: the last statement didn't add up",
                        detail = "$note A payment may not have been read — compare the account with the statement.",
                        action = "Open",
                        secondAction = "It's fine",
                        accountId = id,
                    ),
                )
            }
            if (missed.isNotEmpty()) {
                add(
                    InboxItem(
                        InboxItem.Kind.SUBSCRIPTION_MISSED,
                        title = "${missed.size} ${if (missed.size == 1) "regular payment" else "regular payments"} may have stopped",
                        detail = missed.take(MONTHS_NAMED).joinToString(", ") { it.name } + " missed a payment.",
                        action = "See",
                    ),
                )
            }
            risen.forEach { sub ->
                val was = sub.raisedFrom ?: return@forEach
                add(
                    InboxItem(
                        InboxItem.Kind.PRICE_RISE,
                        title = "${sub.name} went up to ${Money.format(sub.amountMinor)}",
                        detail = "It was ${Money.format(was)}" +
                            (sub.riseYearlyMinor?.let { " — ${Money.format(it)} more a year" } ?: "") +
                            ". Still worth it? Cancelling or switching is often easiest now.",
                        action = "See",
                        secondAction = "OK",
                        riseKey = "${sub.key}:${sub.amountMinor}",
                    ),
                )
            }
            val now = System.currentTimeMillis()
            // Bank alerts that came in but couldn't be added, so the money
            // isn't quietly missing from the figures.
            val notAdded = settings.liveAlertLog.filter {
                it.outcome == "Not added" && it.at > maxOf(settings.liveNotAddedSeenAt, now - WEEK_MS)
            }
            if (notAdded.isNotEmpty()) {
                add(
                    InboxItem(
                        InboxItem.Kind.LIVE_NOT_ADDED,
                        title = if (notAdded.size == 1) "A bank alert wasn't added" else "${notAdded.size} bank alerts weren't added",
                        detail = "The app couldn't tell which account " + (if (notAdded.size == 1) "it was" else "they were") +
                            " for. Choose an account for the app, and the next ones go straight in.",
                        action = "Choose",
                        secondAction = "Seen",
                    ),
                )
            }
            val backupDue = settings.backupReminder && balances.isNotEmpty() &&
                (settings.lastBackupAt == null || now - settings.lastBackupAt > BACKUP_AFTER_MS) &&
                (settings.backupNudgeSnoozedUntil == null || now > settings.backupNudgeSnoozedUntil)
            if (backupDue) {
                add(
                    InboxItem(
                        InboxItem.Kind.BACKUP,
                        title = "Back up your money",
                        detail = "Everything is only on this phone. A backup keeps it safe if the phone is lost.",
                        action = "Back up",
                        secondAction = "Later",
                    ),
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun act(item: InboxItem, routes: InboxRoutes) {
        when (item.kind) {
            InboxItem.Kind.RESORTED -> viewModelScope.launch { settingsRepository.clearResortNote() }
            InboxItem.Kind.KEPT_RIGHT -> viewModelScope.launch { settingsRepository.clearKeptRight() }
            InboxItem.Kind.DOUBLE_CHECK -> item.personId?.let(routes.openDoubleCheck)
            InboxItem.Kind.UNSORTED -> routes.sortPayments()
            InboxItem.Kind.TO_CHECK -> {
                ledgerRequests.openToCheck()
                routes.openToCheck()
            }
            InboxItem.Kind.OLD_ALERTS -> routes.importStatement()
            InboxItem.Kind.MISSING_STATEMENT -> item.accountId?.let(routes.openAccount)
            InboxItem.Kind.BALANCE_GAP -> item.accountId?.let(routes.openAccount)
            InboxItem.Kind.SUBSCRIPTION_MISSED -> routes.openBills()
            // Seen once looked at: it isn't news any more.
            InboxItem.Kind.PRICE_RISE -> {
                item.riseKey?.let { key -> viewModelScope.launch { settingsRepository.markPriceRiseSeen(key) } }
                routes.openBills()
            }
            InboxItem.Kind.BACKUP -> routes.openBackup()
            InboxItem.Kind.LIVE_NOT_ADDED -> {
                viewModelScope.launch { settingsRepository.markLiveNotAddedSeen(System.currentTimeMillis()) }
                routes.openLivePayments()
            }
        }
    }

    /** Whether the pop-up may open with the app: not hidden for the week. */
    val popupAllowed: StateFlow<Boolean> = settingsRepository.settings
        .map { s ->
            s.needsLookPopup && (s.needsLookSnoozedUntil == null || System.currentTimeMillis() > s.needsLookSnoozedUntil)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Keeps the pop-up away for a week; Home's line still shows. */
    fun hideForAWeek() {
        viewModelScope.launch { settingsRepository.snoozeNeedsALook(System.currentTimeMillis() + WEEK_MS) }
    }

    fun second(item: InboxItem) {
        when (item.kind) {
            InboxItem.Kind.RESORTED -> viewModelScope.launch { tidyUp.undoLastResort() }
            InboxItem.Kind.KEPT_RIGHT -> viewModelScope.launch { keepRight.putBack() }
            InboxItem.Kind.BACKUP -> viewModelScope.launch {
                settingsRepository.snoozeBackupNudge(System.currentTimeMillis() + SNOOZE_MS)
            }
            InboxItem.Kind.LIVE_NOT_ADDED -> viewModelScope.launch {
                settingsRepository.markLiveNotAddedSeen(System.currentTimeMillis())
            }
            InboxItem.Kind.MISSING_STATEMENT -> viewModelScope.launch {
                val id = item.accountId ?: return@launch
                settingsRepository.markStatementGapsOk(item.months.map { StatementGaps.key(id, it) })
            }
            InboxItem.Kind.PRICE_RISE -> viewModelScope.launch {
                item.riseKey?.let { settingsRepository.markPriceRiseSeen(it) }
            }
            InboxItem.Kind.BALANCE_GAP -> viewModelScope.launch {
                item.accountId?.let { settingsRepository.setBalanceGap(it, null) }
            }
            else -> Unit
        }
    }

    private companion object {
        const val OLD_ALERT_DAYS = 35L
        const val LOOK_BACK_MONTHS = 11L
        const val MONTHS_NAMED = 3
        const val BACKUP_AFTER_MS = 14L * 24 * 60 * 60 * 1000
        const val SNOOZE_MS = 7L * 24 * 60 * 60 * 1000
        const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
    }
}

private fun iconFor(kind: InboxItem.Kind): ImageVector = when (kind) {
    InboxItem.Kind.RESORTED -> Icons.Outlined.AutoFixHigh
    InboxItem.Kind.UNSORTED -> Icons.Outlined.Category
    InboxItem.Kind.TO_CHECK -> Icons.Outlined.FactCheck
    InboxItem.Kind.OLD_ALERTS -> Icons.Outlined.Bolt
    InboxItem.Kind.MISSING_STATEMENT -> Icons.Outlined.CalendarMonth
    InboxItem.Kind.BALANCE_GAP -> Icons.Outlined.FactCheck
    InboxItem.Kind.SUBSCRIPTION_MISSED -> Icons.Outlined.Subscriptions
    InboxItem.Kind.PRICE_RISE -> Icons.AutoMirrored.Outlined.TrendingUp
    InboxItem.Kind.BACKUP -> Icons.Outlined.Backup
    InboxItem.Kind.LIVE_NOT_ADDED -> Icons.Outlined.Bolt
    InboxItem.Kind.KEPT_RIGHT -> Icons.Outlined.AutoFixHigh
    InboxItem.Kind.DOUBLE_CHECK -> Icons.Outlined.FactCheck
}

/** Once per time the app runs: the pop-up does not come back on every visit to Home. */
private object PopupShown {
    var thisRun = false
}

/**
 * Needs a look, as a pop-up when the app opens — after the opening animation
 * and the lock — unless hidden for the week. Each thing is a tap away.
 */
@Composable
fun NeedsALookPopup(
    routes: InboxRoutes,
    onOpenInbox: () -> Unit,
    viewModel: InboxViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val allowed by viewModel.popupAllowed.collectAsStateWithLifecycle()
    val introShowing = com.rhys.financetracker.ui.components.LocalIntroShowing.current
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val turns = com.rhys.financetracker.ui.components.PopupTurns
    androidx.compose.runtime.LaunchedEffect(items.isNotEmpty(), allowed, introShowing, turns.open) {
        if (!PopupShown.thisRun && items.isNotEmpty() && allowed && !introShowing && !turns.open) {
            // A moment for Home to settle before anything pops over it.
            kotlinx.coroutines.delay(POPUP_DELAY_MS)
            if (turns.open) return@LaunchedEffect
            PopupShown.thisRun = true
            turns.open = true
            open = true
        }
    }
    if (!open) return
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { turns.open = false } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(if (items.size == 1) "1 thing needs a look" else "${items.size} things need a look") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items.take(POPUP_SHOWN).forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                open = false
                                // A re-sort note stays in Needs a look, with its
                                // "Put them back", rather than being cleared here.
                                if (item.kind != InboxItem.Kind.RESORTED) viewModel.act(item, routes)
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        InboxIcon(item.kind)
                        Spacer(Modifier.width(10.dp))
                        Text(item.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(item.action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (items.size > POPUP_SHOWN) {
                    TextButton(onClick = {
                        open = false
                        onOpenInbox()
                    }) { Text("See all ${items.size}") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { open = false }) { Text("Not now") }
        },
        dismissButton = {
            TextButton(onClick = {
                viewModel.hideForAWeek()
                open = false
            }) { Text("Hide for a week") }
        },
    )
}

private const val POPUP_SHOWN = 5
private const val POPUP_DELAY_MS = 600L

/** One slim line on Home: how many things need a look, a tap from the list. Nothing when all is well. */
@Composable
fun NeedsALookLine(onOpenInbox: () -> Unit, viewModel: InboxViewModel = hiltViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    if (items.isEmpty()) return
    androidx.compose.material3.Surface(
        onClick = onOpenInbox,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            InboxIcon(items.first().kind)
            Spacer(Modifier.width(12.dp))
            Text(
                if (items.size == 1) "1 thing needs a look" else "${items.size} things need a look",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "See them",
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** The "Needs a look" card on Home: the first few things, and the way to all of them. Nothing when all is well. */
@Composable
fun NeedsALookCard(
    routes: InboxRoutes,
    onOpenInbox: () -> Unit,
    viewModel: InboxViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    if (items.isEmpty()) return
    SectionCard(title = if (items.size == 1) "1 thing needs a look" else "${items.size} things need a look") {
        items.take(HOME_SHOWN).forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.act(item, routes) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InboxIcon(item.kind)
                Spacer(Modifier.width(12.dp))
                Text(item.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(item.action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (items.size > HOME_SHOWN) {
            TextButton(onClick = onOpenInbox) { Text("See all ${items.size}") }
        }
    }
}

private const val HOME_SHOWN = 3

@Composable
private fun InboxIcon(kind: InboxItem.Kind) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(36.dp)) {
        Icon(
            iconFor(kind),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(8.dp),
        )
    }
}

/** Every thing that needs a look, each with what to do about it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    onBack: () -> Unit,
    routes: InboxRoutes,
    viewModel: InboxViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Needs a look") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (items.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("All done", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Nothing needs a look right now.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(items, key = { it.kind.name + it.title }) { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            InboxIcon(item.kind)
                            Spacer(Modifier.width(12.dp))
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            item.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            OutlinedButton(onClick = { viewModel.act(item, routes) }) {
                                Text(item.action)
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                            }
                            item.secondAction?.let { label ->
                                TextButton(onClick = { viewModel.second(item) }) { Text(label) }
                            }
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.size(8.dp))
                Text("Tidy up", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            }
            item {
                TextButton(onClick = routes.sortPayments) { Text("Sort payments by who they went to") }
                TextButton(onClick = routes.sortEverything) { Text("Sort everything again") }
            }
        }
    }
}
