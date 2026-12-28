package com.rhys.financetracker.ui.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.local.entity.TransactionEntity
import com.rhys.financetracker.data.repository.DoubleCheckRepository
import com.rhys.financetracker.data.repository.PersonDoubleCheck
import com.rhys.financetracker.data.repository.PutAway
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.report.DoubleCheck
import com.rhys.financetracker.ui.components.ConfirmDialog
import com.rhys.financetracker.ui.components.SectionCard
import com.rhys.financetracker.ui.navigation.Routes
import com.rhys.financetracker.ui.theme.FinanceTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DoubleCheckState(
    val isChecking: Boolean = true,
    val result: PersonDoubleCheck? = null,
    val error: String? = null,
    val message: String? = null,
    /** What the last tap did, while it can be taken back. */
    val putAway: PutAway? = null,
    val saidRight: DoubleCheck.Finding? = null,
)

@HiltViewModel
class DoubleCheckViewModel @Inject constructor(
    private val doubleCheck: DoubleCheckRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val personId: Long = savedStateHandle.get<String>(Routes.ARG_ID)?.toLongOrNull() ?: Routes.NEW_ID
    private val _state = MutableStateFlow(DoubleCheckState())
    val state: StateFlow<DoubleCheckState> = _state

    /** The check running, so an older one can't finish last and bring back what's been dealt with. */
    private var checking: Job? = null

    /** A tap being carried out: a second one meanwhile would find it done, and lose its Undo. */
    private var acting: Job? = null

    /** On opening, and on coming back from a payment, an account or an import. */
    fun check() {
        checking?.cancel()
        checking = viewModelScope.launch {
            _state.update { it.copy(isChecking = true) }
            val result = doubleCheck.check(personId)
            _state.update {
                when (result) {
                    is AppResult.Success -> it.copy(isChecking = false, result = result.data, error = null)
                    is AppResult.Failure -> it.copy(isChecking = false, error = result.message)
                }
            }
        }
    }

    private fun act(what: suspend () -> Unit) {
        if (acting?.isActive == true) return
        checking?.cancel()
        acting = viewModelScope.launch {
            what()
            check()
        }
    }

    fun putAway(doubles: List<DoubleCheck.Doubled> = emptyList(), payments: List<TransactionEntity> = emptyList()) {
        act {
            when (val away = doubleCheck.putAway(doubles, payments)) {
                is AppResult.Success -> if (away.data.count > 0) {
                    val count = away.data.count
                    _state.update {
                        it.copy(message = if (count == 1) "Put away: it no longer counts" else "$count put away: they no longer count", putAway = away.data, saidRight = null)
                    }
                }
                is AppResult.Failure -> _state.update { it.copy(message = away.message, putAway = null, saidRight = null) }
            }
        }
    }

    fun itsRight(finding: DoubleCheck.Finding) {
        act {
            doubleCheck.itsRight(finding)
            _state.update { it.copy(message = "Won't be pointed out again", putAway = null, saidRight = finding) }
        }
    }

    fun add(missing: DoubleCheck.LineMissing) {
        act {
            val added = doubleCheck.add(missing)
            _state.update {
                it.copy(
                    message = (added as? AppResult.Failure)?.message ?: if (missing.putAway != null) "Put back: it counts again" else "Added to your payments",
                    putAway = null, saidRight = null,
                )
            }
        }
    }

    fun statementNoteRight(accountId: Long) {
        act { doubleCheck.statementNoteRight(accountId) }
    }

    fun undo(state: DoubleCheckState) {
        act {
            state.putAway?.let { away ->
                (doubleCheck.putBack(away) as? AppResult.Failure)?.let { failed -> _state.update { it.copy(message = failed.message) } }
            }
            state.saidRight?.let { doubleCheck.notRightAfterAll(it) }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null, putAway = null, saidRight = null) }
}

/** Everything uploaded for one person, gone over again, with a way to act on each thing found. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoubleCheckScreen(
    onBack: () -> Unit,
    onOpenAccount: (Long) -> Unit,
    onOpenPayment: (Long) -> Unit,
    onImportFor: (Long) -> Unit,
    viewModel: DoubleCheckViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.check() }
    // Undo is for now: coming back from another page, the payment may have
    // been changed since.
    DisposableEffect(Unit) { onDispose { viewModel.messageShown() } }
    // Keyed on what was done too: two alike in a row are two messages, each with its own Undo.
    LaunchedEffect(state.message, state.putAway, state.saidRight) {
        val text = state.message ?: return@LaunchedEffect
        val acted = state
        val canUndo = acted.putAway != null || acted.saidRight != null
        val answer = snackbar.showSnackbar(text, actionLabel = if (canUndo) "Undo" else null, duration = SnackbarDuration.Long)
        viewModel.messageShown()
        if (answer == SnackbarResult.ActionPerformed) viewModel.undo(acted)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Double check" + state.result?.personName?.let { " · $it" }.orEmpty(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = { TextButton(onClick = viewModel::check, enabled = !state.isChecking) { Text("Check again") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.isChecking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.result?.let { result ->
                DoubleCheckResult(
                    result = result,
                    onOpenAccount = onOpenAccount,
                    onOpenPayment = onOpenPayment,
                    onImportFor = onImportFor,
                    onPutAway = { doubles, payments -> viewModel.putAway(doubles, payments) },
                    onRight = viewModel::itsRight,
                    onNoteRight = viewModel::statementNoteRight,
                    onAdd = viewModel::add,
                )
            }
        }
    }
}

/** The answer, then what to look at, the most telling first. */
@Composable
internal fun DoubleCheckResult(
    result: PersonDoubleCheck,
    onOpenAccount: (Long) -> Unit,
    onOpenPayment: (Long) -> Unit,
    onImportFor: (Long) -> Unit,
    onPutAway: (List<DoubleCheck.Doubled>, List<TransactionEntity>) -> Unit,
    onRight: (DoubleCheck.Finding) -> Unit,
    onNoteRight: (Long) -> Unit,
    onAdd: (DoubleCheck.LineMissing) -> Unit = {},
) {
    val findings = result.report.findings
    fun name(accountId: Long) = result.accountNames[accountId] ?: "An account"
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Answer(result)

        val sums = findings.filterIsInstance<DoubleCheck.DoesNotAddUp>()
        if (sums.isNotEmpty() || result.statementNotes.isNotEmpty()) {
            SectionCard(title = "Doesn't add up", subtitle = "Against the bank's own balances") {
                Things(sums) { SumRow(it, name(it.accountId), onOpenAccount, onOpenPayment, onRight) }
                if (sums.isNotEmpty() && result.statementNotes.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Things(result.statementNotes.toList()) { (accountId, note) ->
                    Thing(title = name(accountId), detail = "On its last statement: $note") {
                        OutlinedButton(onClick = { onOpenAccount(accountId) }) { Text("Open account") }
                        TextButton(onClick = { onNoteRight(accountId) }) { Text("It's fine") }
                    }
                }
            }
        }

        val months = findings.filterIsInstance<DoubleCheck.MissingMonths>()
        val quiet = findings.filterIsInstance<DoubleCheck.QuietStretch>()
        val none = findings.filterIsInstance<DoubleCheck.NoStatements>()
        if (months.isNotEmpty() || quiet.isNotEmpty() || none.isNotEmpty()) {
            SectionCard(title = "Statements missing") {
                Things(months + quiet + none) { thing ->
                    Thing(
                        title = name(thing.accountId),
                        detail = when (thing) {
                            is DoubleCheck.MissingMonths -> thing.months.joinToString(", ") { DateUtils.formatMonth(it) }
                            is DoubleCheck.QuietStretch -> "Nothing between ${DateUtils.format(thing.from)} and ${DateUtils.format(thing.to)}: long enough for a statement to be missing."
                            else -> "No statements in yet, so there's nothing to check it against."
                        },
                    ) {
                        OutlinedButton(onClick = { onImportFor(thing.accountId) }) { Text("Import") }
                        TextButton(onClick = { onRight(thing) }) {
                            Text(
                                when {
                                    thing !is DoubleCheck.MissingMonths -> "It's fine"
                                    thing.months.size == 1 -> "It was empty"
                                    else -> "They were empty"
                                },
                            )
                        }
                    }
                }
            }
        }

        findings.filterIsInstance<DoubleCheck.OnTwoAccounts>().takeIf { it.isNotEmpty() }?.let { both ->
            SectionCard(title = "On two accounts", subtitle = "The same statement may have gone into both") {
                Things(both) { thing ->
                    Thing(
                        title = "${name(thing.accountId)} and ${name(thing.otherAccountId)}",
                        detail = "${thing.payments} payments from ${DateUtils.formatShort(thing.from)} to ${DateUtils.format(thing.to)} are on both. " +
                            "Open the account they don't belong to and undo that import.",
                    ) {
                        OutlinedButton(onClick = { onOpenAccount(thing.accountId) }) { Text("Open ${name(thing.accountId)}") }
                        OutlinedButton(onClick = { onOpenAccount(thing.otherAccountId) }) { Text("Open ${name(thing.otherAccountId)}") }
                        TextButton(onClick = { onRight(thing) }) { Text("Both are right") }
                    }
                }
            }
        }

        findings.filterIsInstance<DoubleCheck.LineMissing>().takeIf { it.isNotEmpty() }?.let { gone ->
            SectionCard(title = "On a statement, not in the app", subtitle = "The bank says these happened, and they aren't counted here") {
                Things(gone) { thing ->
                    val line = thing.line
                    Thing(
                        title = "${line.description} · ${if (line.isIn) "+" else ""}${Money.format(line.amountMinor)}",
                        detail = "${name(thing.accountId)} · ${DateUtils.format(line.date)}" + if (thing.putAway != null) " · here, but put away" else "",
                    ) {
                        OutlinedButton(onClick = { onAdd(thing) }) { Text(if (thing.putAway != null) "Put it back" else "Add it") }
                        TextButton(onClick = { onRight(thing) }) { Text("Leave it out") }
                    }
                }
            }
        }

        val doubles = findings.filterIsInstance<DoubleCheck.Doubled>()
        doubles.filter { it.sure }.takeIf { it.isNotEmpty() }?.let { sure ->
            SectionCard(title = "In twice", subtitle = "${counted(sure.size, "payment")} · ${Money.format(sure.sumOf { it.extra.amountMinor })} counted once too often") {
                All(
                    label = "Put all ${sure.size} extra copies away",
                    count = sure.size,
                    ask = "The other copy of each stays, so each is counted once. Look down the list first.",
                ) { onPutAway(sure, emptyList()) }
                Things(sure) { DoubledRow(it, name(it.accountId), onOpenPayment, onPutAway, onRight) }
            }
        }
        doubles.filterNot { it.sure }.takeIf { it.isNotEmpty() }?.let { maybe ->
            SectionCard(title = "Maybe in twice", subtitle = "Alike, but they could be two real payments") {
                Things(maybe) { DoubledRow(it, name(it.accountId), onOpenPayment, onPutAway, onRight) }
            }
        }

        findings.filterIsInstance<DoubleCheck.NotOnStatement>().takeIf { it.isNotEmpty() }?.let { stray ->
            SectionCard(title = "Not on the statement", subtitle = "Counted here, but the bank's statement for that day doesn't show it") {
                All(
                    label = "Put all ${stray.size} away",
                    count = stray.size,
                    ask = "All ${stray.size} stop counting towards balances and spending. Look down the list first: one paid from another account, or in cash, belongs here.",
                ) { onPutAway(emptyList(), stray.map { it.payment }) }
                Things(stray) { thing ->
                    val row = thing.payment
                    Thing(
                        title = "${row.description} · ${Money.format(row.amountMinor)}",
                        detail = "${name(thing.accountId)} · ${DateUtils.format(row.date)} · ${origin(row)}",
                        onClick = { onOpenPayment(row.id) },
                    ) {
                        OutlinedButton(onClick = { onPutAway(emptyList(), listOf(row)) }) { Text("Put away") }
                        TextButton(onClick = { onRight(thing) }) { Text("It's right") }
                    }
                }
            }
        }

        findings.filterIsInstance<DoubleCheck.BillMissing>().takeIf { it.isNotEmpty() }?.let { bills ->
            SectionCard(title = "Regular payments missing", subtitle = "Usually there, and not this time") {
                Things(bills) { thing ->
                    Thing(
                        title = "${thing.name} · ${Money.format(thing.amountMinor)}",
                        detail = "${name(thing.accountId)} · nothing around " + thing.dates.joinToString(", ") { DateUtils.format(it) },
                    ) {
                        OutlinedButton(onClick = { onOpenAccount(thing.accountId) }) { Text("Open account") }
                        TextButton(onClick = { onRight(thing) }) { Text("It's right") }
                    }
                }
            }
        }

        findings.filterIsInstance<DoubleCheck.DeletedSince>().takeIf { it.isNotEmpty() }?.let { gone ->
            SectionCard(title = "Deleted since", subtitle = "On a statement you imported, and not here now") {
                Things(gone) { thing ->
                    Thing(
                        title = thing.fileName,
                        detail = "${name(thing.accountId)} · ${counted(thing.count, "payment")} deleted. Importing it again brings " + if (thing.count == 1) "it back." else "them back.",
                    ) {
                        OutlinedButton(onClick = { onImportFor(thing.accountId) }) { Text("Import again") }
                        TextButton(onClick = { onRight(thing) }) { Text("I meant to") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Answer(result: PersonDoubleCheck) {
    val report = result.report
    val unproven = result.checked.filter { account -> report.proven.none { it.accountId == account.id } }
    val count = report.findings.size + result.statementNotes.size
    SectionCard(title = if (count == 0) "✓ Nothing to look at" else "${counted(count, "thing")} to look at") {
        Column(
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = when {
                    result.checked.isEmpty() -> "${result.personName} has no accounts yet, so there's nothing to go over."
                    report.payments == 0 -> "Nothing has been uploaded for ${result.personName} yet."
                    else -> "Went over ${counted(report.payments, "payment")} and ${counted(report.statements, "statement")} on " +
                        "${counted(result.checked.size, "account")}, ${report.from?.let(DateUtils::format)} to ${report.to?.let(DateUtils::format)}." +
                        when {
                            count > 0 -> ""
                            unproven.isEmpty() -> " Nothing missing, and nothing in twice."
                            else -> " Nothing stood out as missing or in twice."
                        }
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (report.statementsKept > 0) {
                Text(
                    text = "Checked ${counted(report.lines, "line")} on ${counted(report.statementsKept, "statement")} against your payments, one by one.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val notKept = report.statements - report.statementsKept
            if (notKept > 0) {
                Text(
                    text = "${counted(notKept, "statement")} came in before the app kept them whole. Import ${if (notKept == 1) "it" else "them"} again, once, " +
                        "to have every line checked. Nothing goes in twice.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (stretch in report.proven) {
                Text(
                    text = "✓ ${result.accountNames[stretch.accountId] ?: "Account"}: every payment from ${DateUtils.format(stretch.from)} to " +
                        "${DateUtils.format(stretch.to)} adds up to the bank's own balances.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = FinanceTheme.colors.positive,
                )
            }
            if (report.payments > 0 && unproven.isNotEmpty()) {
                Text(
                    text = "No bank balances to prove it with: ${unproven.joinToString(", ") { it.name }}. " +
                        "That takes two statements that print a balance, the older one imported first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SumRow(
    thing: DoubleCheck.DoesNotAddUp,
    account: String,
    onOpenAccount: (Long) -> Unit,
    onOpenPayment: (Long) -> Unit,
    onRight: (DoubleCheck.Finding) -> Unit,
) {
    val amount = Money.format(abs(thing.offByMinor))
    val turn = thing.turnRound
    Thing(
        title = "$account · $amount",
        detail = "${DateUtils.format(thing.from)} to ${DateUtils.format(thing.to)}: " + when {
            turn != null -> "it adds up if \"${turn.description}\" (${Money.format(turn.amountMinor)} on ${DateUtils.formatShort(turn.date)}) " +
                "is money ${if (turn.type == TransactionType.INCOME) "out, not in" else "in, not out"}."
            thing.offByMinor < 0L -> "the bank has $amount less than the payments here come to. A payment out may be missing, or money in is here twice."
            else -> "the bank has $amount more than the payments here come to. Money in may be missing, or a payment out is here twice."
        },
    ) {
        if (turn != null) {
            OutlinedButton(onClick = { onOpenPayment(turn.id) }) { Text("Open payment") }
        } else {
            OutlinedButton(onClick = { onOpenAccount(thing.accountId) }) { Text("Open account") }
        }
        TextButton(onClick = { onRight(thing) }) { Text("It's fine") }
    }
}

@Composable
private fun DoubledRow(
    pair: DoubleCheck.Doubled,
    account: String,
    onOpenPayment: (Long) -> Unit,
    onPutAway: (List<DoubleCheck.Doubled>, List<TransactionEntity>) -> Unit,
    onRight: (DoubleCheck.Finding) -> Unit,
) {
    Thing(title = "${Money.format(pair.keep.amountMinor)} · $account", detail = null) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Copy("Keep", pair.keep) { onOpenPayment(pair.keep.id) }
            Copy("Extra", pair.extra) { onOpenPayment(pair.extra.id) }
        }
        OutlinedButton(onClick = { onPutAway(listOf(pair), emptyList()) }) { Text("Put the extra away") }
        TextButton(onClick = { onRight(pair) }) { Text("Both are real") }
    }
}

@Composable
private fun Copy(label: String, row: TransactionEntity, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Open payment", onClick = onOpen).heightIn(min = 48.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(modifier = Modifier.weight(1f)) {
            Text(row.description, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${DateUtils.format(row.date)} · ${origin(row)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A button for every one of a list at once, when there's more than one, checking with [ask] first. */
@Composable
private fun All(label: String, count: Int, ask: String, onAll: () -> Unit) {
    if (count < 2) return
    var asking by remember { mutableStateOf(false) }
    Button(onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) { Text(label) }
    if (asking) {
        ConfirmDialog(
            title = "$label?",
            message = ask,
            confirmLabel = "Put away",
            onConfirm = { asking = false; onAll() },
            onDismiss = { asking = false },
        )
    }
}

/** The first few, and the rest when asked: a long list hid the sections under it. */
@Composable
private fun <T> Things(things: List<T>, row: @Composable (T) -> Unit) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val shown = if (showAll) things else things.take(FIRST_SHOWN)
    shown.forEachIndexed { index, thing ->
        if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        row(thing)
    }
    if (things.size > shown.size) TextButton(onClick = { showAll = true }) { Text("Show all ${things.size}") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Thing(title: String, detail: String?, onClick: (() -> Unit)? = null, actions: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClickLabel = "Open payment", onClick = onClick) else Modifier)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

private fun counted(count: Int, what: String) = "$count $what" + if (count == 1) "" else "s"

private fun origin(row: TransactionEntity): String =
    if (row.recurringRuleId != null && !DoubleCheck.fromStatement(row)) "added by the app on its usual day" else row.source.displayName.lowercase()

private const val FIRST_SHOWN = 5
