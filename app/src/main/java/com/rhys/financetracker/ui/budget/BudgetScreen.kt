package com.rhys.financetracker.ui.budget

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.BudgetLineEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.repository.BudgetColumn
import com.rhys.financetracker.data.repository.BudgetLineView
import com.rhys.financetracker.data.repository.BudgetOverview
import com.rhys.financetracker.data.repository.DraftLine
import com.rhys.financetracker.domain.budget.BudgetShares
import com.rhys.financetracker.domain.budget.BudgetSource
import com.rhys.financetracker.domain.budget.Grade
import com.rhys.financetracker.domain.budget.LineStatus
import com.rhys.financetracker.domain.budget.MonthScore
import com.rhys.financetracker.domain.budget.Suggestion
import com.rhys.financetracker.domain.model.CategoryKind
import com.rhys.financetracker.ui.components.AmountField
import com.rhys.financetracker.ui.components.CategoryPicker
import com.rhys.financetracker.ui.theme.FinanceTheme
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * The household budget: how this month is going against it, how earlier
 * months did, and every line — set up from the spreadsheet the app started
 * from, or from what's been spent lately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetScreen(
    /** Null when Budget is a tab, with nothing to go back to. */
    onBack: (() -> Unit)? = null,
    viewModel: BudgetViewModel = hiltViewModel(),
) {
    val month by viewModel.month.collectAsStateWithLifecycle()
    val overview by viewModel.overview.collectAsStateWithLifecycle()
    val setup by viewModel.setup.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val splitJoint by viewModel.splitJoint.collectAsStateWithLifecycle()
    val figure by viewModel.figure.collectAsStateWithLifecycle()

    var menuOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<BudgetLineView?>(null) }
    var adding by remember { mutableStateOf(false) }
    /** A person's usual part being changed: the line, and the person's column. */
    var share by remember { mutableStateOf<Pair<BudgetLineView, BudgetColumn>?>(null) }
    /** Leaving the setup without saving, waiting to be sure. */
    var leaving by remember { mutableStateOf(false) }

    val pickSheet = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let(viewModel::setUpFromSheet)
    }
    val openSheet = { pickSheet.launch(SPREADSHEET_TYPES) }

    val current = setup
    // Checking a whole spreadsheet's lines is work: never lost to one back press.
    if (current != null) BackHandler { leaving = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (current == null) "Budget" else "Set up your budget") },
                navigationIcon = {
                    if (current != null || onBack != null) {
                        IconButton(onClick = { if (current != null) leaving = true else onBack?.invoke() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (current == null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(text = { Text("Add a line") }, onClick = { menuOpen = false; adding = true })
                                DropdownMenuItem(text = { Text("Set up from my spreadsheet") }, onClick = { menuOpen = false; openSheet() })
                                DropdownMenuItem(text = { Text("Set up from what we spend") }, onClick = { menuOpen = false; viewModel.setUpFromSpending() })
                                DropdownMenuItem(
                                    text = { Text(if (splitJoint) "Give joint money its own column" else "Share joint money between you") },
                                    onClick = { menuOpen = false; viewModel.setSplitJoint(!splitJoint) },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                current != null -> SetupReview(
                    setup = current,
                    categories = categories,
                    accounts = accounts,
                    hasBudget = overview?.lines?.isNotEmpty() == true,
                    onChange = viewModel::changeDraft,
                    onSave = viewModel::saveSetup,
                )
                overview == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                overview!!.lines.isEmpty() -> EmptyBudget(onSheet = openSheet, onSpending = viewModel::setUpFromSpending, onAdd = { adding = true })
                else -> BudgetPage(
                    overview = overview!!,
                    canGoForward = viewModel.canGoForward,
                    onPrevious = viewModel::previousMonth,
                    onNext = viewModel::nextMonth,
                    onMonth = viewModel::showMonth,
                    onLine = { editing = it },
                    onFigure = viewModel::showPayments,
                    onAdd = { adding = true },
                    onAccept = viewModel::accept,
                    onDismiss = viewModel::dismiss,
                )
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }

    if (editing != null || adding) {
        LineEditor(
            view = editing,
            month = month,
            categories = categories,
            accounts = accounts,
            onDismiss = {
                editing = null
                adding = false
            },
            onSave = { line, thisMonthOnly, clear ->
                viewModel.saveLine(line, thisMonthOnly, clear)
                editing = null
                adding = false
            },
            onDelete = { id ->
                viewModel.deleteLine(id)
                editing = null
            },
        )
    }

    figure?.let { shown ->
        PaymentsSheet(
            shown = shown,
            month = month,
            splitJoint = overview?.splitJoint == true,
            onDismiss = viewModel::paymentsShown,
            onChangePart = { column ->
                viewModel.paymentsShown()
                share = shown.view to column
            },
            onChangeLine = {
                viewModel.paymentsShown()
                editing = shown.view
            },
        )
    }

    share?.let { (view, column) ->
        val personId = column.personId ?: return@let
        val people = overview?.columns?.mapNotNull { it.personId }.orEmpty()
        ShareDialog(
            person = column.name,
            line = view.line.name,
            // Their usual part, not this month's: a line not split yet is shared evenly.
            current = view.shares[personId] ?: BudgetShares.evenly(view.line.amountMinor, people)[personId] ?: 0L,
            onDismiss = { share = null },
            onSave = { amount ->
                viewModel.setPersonShare(view.line.id, personId, amount)
                share = null
            },
        )
    }

    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Leave without saving?") },
            text = { Text("The lines you've checked here aren't saved yet. Your budget stays as it was.") },
            confirmButton = {
                TextButton(onClick = {
                    leaving = false
                    viewModel.cancelSetup()
                }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep checking") } },
        )
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = viewModel::messageShown,
            confirmButton = { TextButton(onClick = viewModel::messageShown) { Text("OK") } },
            text = { Text(text) },
        )
    }
}

@Composable
private fun EmptyBudget(onSheet: () -> Unit, onSpending: () -> Unit, onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.Savings, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
        Text("Your household budget", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            "Set what each thing should cost a month, and see how well you keep to it — month by month, with a score.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("From your spreadsheet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Choose the household spreadsheet you started with. Its outgoings — everyone's figures added up — " +
                        "become the budget, each matched to where its money goes. You check them before anything is saved.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onSheet, modifier = Modifier.fillMaxWidth()) { Text("Choose my spreadsheet") }
            }
        }
        OutlinedButton(onClick = onSpending, modifier = Modifier.fillMaxWidth()) { Text("Start from what we spend instead") }
        TextButton(onClick = onAdd) { Text("Or add lines one by one") }
        Text(
            "Bills are limits: keep under them. Fuel and the food shop are aims: up to a fifth over still counts as kept, " +
                "and further over only costs half marks.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BudgetPage(
    overview: BudgetOverview,
    canGoForward: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onMonth: (YearMonth) -> Unit,
    onLine: (BudgetLineView) -> Unit,
    onFigure: (BudgetLineView, BudgetColumn?) -> Unit,
    onAdd: () -> Unit,
    onAccept: (Suggestion) -> Unit,
    onDismiss: (Suggestion) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious) { Icon(Icons.Filled.ChevronLeft, contentDescription = "Month before") }
                // Said aloud when it changes, so moving month is heard.
                Column(
                    Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(monthName(overview.month), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (overview.inProgress) {
                        Text("So far", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = onNext, enabled = canGoForward) { Icon(Icons.Filled.ChevronRight, contentDescription = "Month after") }
            }
        }
        item {
            ScoreCard(
                overview.score,
                overview.streak,
                people = overview.columns.zip(overview.columnScores).filter { it.first.personId != null }
                    .map { (column, score) -> column.name to score },
            )
        }
        item { BudgetSheet(overview, onLine = onLine, onFigure = onFigure) }
        if (overview.history.size > 1) {
            item { BudgetGraph(overview.history, overview.month, onMonth) }
        }
        items(overview.suggestions, key = { "s${it.lineId}" }) { suggestion ->
            SuggestionCard(suggestion, onAccept = { onAccept(suggestion) }, onDismiss = { onDismiss(suggestion) })
        }
        item {
            Text(
                "Limits: keep under them. Aims, like fuel: up to a fifth over still counts as kept, and further over only costs half marks. " +
                    "Putting aside: reach it. Tap a line to change it, or a figure to see the payments in it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("Add a line") } }
    }
}

@Composable
private fun ScoreCard(score: MonthScore, streak: Int, people: List<Pair<String, MonthScore>> = emptyList()) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    score.percent?.let { "$it%" } ?: "—",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = gradeColourOf(score.grade),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        when {
                            !score.hasPayments -> "Nothing in for this month"
                            score.grade == null -> "Nothing to score yet"
                            else -> score.grade.label + if (score.inProgress) " so far" else ""
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (score.counted > 0) {
                        Text(
                            "Kept to ${score.kept} of ${score.counted} " + if (score.counted == 1) "line" else "lines",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (!score.hasPayments) {
                Text(
                    "No payments are in the app for this month yet — import a statement and it's scored.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (score.budgetMinor > 0) {
                // The lines kept and the money can tell different stories: say both.
                val left = score.leftMinor
                Text(
                    "${Money.format(score.spentMinor)} spent of ${Money.format(score.budgetMinor)} — " +
                        when {
                            left >= 0 && score.inProgress -> "${Money.format(left)} left"
                            left >= 0 -> "${Money.format(left)} under budget in total"
                            score.wentOver -> "${Money.format(-left)} over in total"
                            else -> "${Money.format(-left)} over, but within what the aims allow"
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (score.wentOver) FinanceTheme.colors.negative else MaterialTheme.colorScheme.onSurface,
                )
            }
            // Each of you, against your own part.
            if (people.isNotEmpty() && score.hasPayments) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    people.forEach { (name, theirs) ->
                        Text(
                            "$name ${theirs.percent?.let { "$it%" } ?: "—"}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = gradeColourOf(theirs.grade),
                        )
                    }
                }
            }
            if (streak > 0) {
                Text(
                    if (streak == 1) "Last month was within budget" else "Within budget $streak months in a row",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                "An aim up to a fifth over still counts as kept; further over counts half.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The payments behind a figure: a person's own, or everyone's for the
 * line, with a way to change their part or the line.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaymentsSheet(
    shown: FigurePayments,
    month: YearMonth,
    splitJoint: Boolean,
    onDismiss: () -> Unit,
    onChangePart: (BudgetColumn) -> Unit,
    onChangeLine: () -> Unit,
) {
    val view = shown.view
    val column = shown.column
    val person = column?.takeIf { it.personId != null }?.name
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                listOfNotNull(person ?: column?.name, view.line.name).joinToString(" — "),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                monthName(month) + (view.countsLabel?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val payments = shown.payments
            when {
                payments == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                payments.isEmpty() -> Text(
                    if (person != null) "Nothing from $person's own accounts for this line this month." else "No payments for this line this month.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> {
                    payments.take(MAX_PAYMENTS).forEach { payment ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                payment.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.UK)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(52.dp),
                            )
                            Text(
                                payment.description,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(Money.format(payment.amountMinor), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (payments.size > MAX_PAYMENTS) {
                        Text("and ${payments.size - MAX_PAYMENTS} more", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (person != null && splitJoint) {
                Text(
                    "Their figure on the sheet also has their part of what was paid jointly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            if (column?.personId != null) {
                Button(onClick = { onChangePart(column) }, modifier = Modifier.fillMaxWidth()) { Text("Change ${column.name}'s part") }
            }
            OutlinedButton(onClick = onChangeLine, modifier = Modifier.fillMaxWidth()) { Text("Change ${view.line.name}") }
        }
    }
}

@Composable
private fun SuggestionCard(suggestion: Suggestion, onAccept: () -> Unit, onDismiss: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "${suggestion.name}: ${Money.format(suggestion.fromMinor)} → ${Money.format(suggestion.toMinor)}?",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(suggestion.why, style = MaterialTheme.typography.bodyMedium)
            Row {
                val onCard = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
                TextButton(onClick = onAccept, colors = onCard) { Text(if (suggestion.raise) "Raise it" else "Lower it") }
                TextButton(onClick = onDismiss, colors = onCard) { Text("Leave it") }
            }
        }
    }
}

/** The month's score card, with each person's, as the top of the Budget tab shows it. */
@Composable
internal fun BudgetScoreCard(overview: BudgetOverview) = ScoreCard(
    overview.score,
    overview.streak,
    people = overview.columns.zip(overview.columnScores).filter { it.first.personId != null }.map { (column, score) -> column.name to score },
)

/** One person's usual part of a line. */
@Composable
private fun ShareDialog(person: String, line: String, current: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var amount by remember { mutableStateOf(Money.formatPlain(current)) }
    val parsed = Money.parseOrNull(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$person — $line") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$person's usual part, every month. The line's total changes with it.", style = MaterialTheme.typography.bodyMedium)
                AmountField(
                    label = "$person's usual part, every month",
                    value = amount,
                    onValueChange = { amount = it },
                    error = if (parsed == null) "That isn't an amount" else null,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = { parsed?.let(onSave) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The kind of line, as chosen when setting one up. */
private enum class LineKind(val label: String, val hint: String) {
    LIMIT("A limit", "Bills and the like: keep under it."),
    AIM("An aim", "Like fuel or the food shop: going over isn't a big problem."),
    PUT_ASIDE("Putting aside", "A saver or loan: reach it."),
}

/** Adds a line, or changes one: its amount, kind, what counts, and this month only. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LineEditor(
    view: BudgetLineView?,
    month: YearMonth,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onSave: (BudgetLineEntity, Long?, Boolean) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val line = view?.line
    var name by remember { mutableStateOf(line?.name.orEmpty()) }
    var amount by remember { mutableStateOf(line?.amountMinor?.let { Money.formatPlain(it) }.orEmpty()) }
    var kind by remember {
        mutableStateOf(
            when {
                line?.isPutAside == true -> LineKind.PUT_ASIDE
                line?.isAim == true -> LineKind.AIM
                else -> LineKind.LIMIT
            },
        )
    }
    var categoryId by remember { mutableStateOf(line?.categoryId) }
    var accountId by remember { mutableStateOf(line?.accountId) }
    var follow by remember { mutableStateOf(line?.followAverage == true) }
    val changed = view?.result?.source == BudgetSource.THIS_MONTH_ONLY
    var thisMonth by remember { mutableStateOf(if (changed) Money.formatPlain(view!!.result.budgetMinor) else "") }
    var deleting by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (line == null) "Add a line" else line.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Called") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val parsed = Money.parseOrNull(amount)
            AmountField(
                label = "Usual amount, every month",
                value = amount,
                onValueChange = { amount = it },
                error = when {
                    amount.isBlank() -> null
                    parsed == null -> "That isn't an amount"
                    parsed <= 0 -> "More than £0, or use \"just for this month\" below"
                    else -> null
                },
            )
            if (line != null) {
                Text(
                    "Changing it counts from this month on: months already scored keep the budget they had.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.selectableGroup()) {
            LineKind.entries.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = kind == option, role = Role.RadioButton, onClick = { kind = option }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = kind == option, onClick = null)
                    Column {
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                        Text(option.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            }
            if (kind == LineKind.PUT_ASIDE && accounts.isNotEmpty()) {
                AccountChoice(accounts, accountId) {
                    accountId = it
                    if (it != null) categoryId = null
                }
            }
            if (kind != LineKind.PUT_ASIDE || accountId == null) {
                CategoryPicker(
                    label = "What counts",
                    categories = categories.filter { if (kind == LineKind.PUT_ASIDE) it.kind == CategoryKind.SAVING else it.kind == CategoryKind.EXPENSE },
                    selectedId = categoryId,
                    onSelect = { categoryId = it?.id },
                    placeholder = "Choose a category",
                )
            }
            if (kind == LineKind.AIM) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = follow, role = Role.Switch, onValueChange = { follow = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Follow what we usually spend", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "The aim each month is the average of the last three.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = follow, onCheckedChange = null)
                }
            }
            HorizontalDivider()
            Text("Just for ${monthName(month)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "A long trip, a birthday: change it for this month only, and the usual amount comes back after. " +
                    "£0 leaves it out of this month's score.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Blank is "usual"; anything else must be an amount, so a typo never quietly undoes a change.
            val only = Money.parseOrNull(thisMonth)
            val onlyBad = thisMonth.isNotBlank() && (only == null || only < 0)
            AmountField(
                label = "Just for ${monthName(month)} (optional)",
                value = thisMonth,
                onValueChange = { thisMonth = it },
                error = if (onlyBad) "That isn't an amount" else null,
            )
            if (changed) TextButton(onClick = { thisMonth = "" }) { Text("Back to the usual amount") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = name.isNotBlank() && parsed != null && parsed > 0 && !onlyBad,
                    onClick = {
                        val putAside = kind == LineKind.PUT_ASIDE
                        val saved = (line ?: BudgetLineEntity(name = name, amountMinor = 0)).copy(
                            name = name.trim(),
                            amountMinor = parsed ?: 0,
                            isAim = kind == LineKind.AIM,
                            isPutAside = putAside,
                            followAverage = kind == LineKind.AIM && follow,
                            accountId = if (putAside) accountId else null,
                            categoryId = if (putAside && accountId != null) null else categoryId,
                        )
                        val forMonth = only.takeIf { thisMonth.isNotBlank() }
                        onSave(saved, forMonth, changed && thisMonth.isBlank())
                    },
                ) { Text("Save") }
                if (line != null) TextButton(onClick = { deleting = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }

    if (deleting && line != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${line.name}?") },
            text = { Text("It comes off the budget, with any month it was changed for. Payments aren't touched.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    onDelete(line.id)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun AccountChoice(accounts: List<AccountEntity>, selectedId: Long?, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(accounts.firstOrNull { it.id == selectedId }?.let { "Paid into ${it.name}" } ?: "Paid into a saver or loan…")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("None — use a category") }, onClick = { onSelect(null); open = false })
            accounts.forEach { account ->
                DropdownMenuItem(text = { Text(account.name) }, onClick = { onSelect(account.id); open = false })
            }
        }
    }
}

/** The lines offered by the spreadsheet or by what's been spent, to keep, change or leave out. */
@Composable
private fun SetupReview(
    setup: BudgetSetup,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    hasBudget: Boolean,
    onChange: (Int, DraftLine) -> Unit,
    onSave: () -> Unit,
) {
    val kept = setup.drafts.filter { it.include }
    val unmatched = kept.count { !it.matched }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (setup.fromSheet) "From your spreadsheet" else "From what you've spent lately",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    (if (setup.fromSheet) "Each outgoing, with everyone's figures added up. " else "Each category's average over the last few months. ") +
                        "Untick what you don't want, and check where each one's money goes. Fuel and food are aims: going over isn't a big problem.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (setup.unknownColumns.isNotEmpty()) {
                    Text(
                        "Not anyone in the app: " + setup.unknownColumns.joinToString(", ") +
                            ". Their figures are in the totals but not shown as anyone's part — add them under People to split by them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        itemsIndexed(setup.drafts) { index, draft ->
            DraftRow(draft, categories, accounts) { onChange(index, it) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${kept.size} lines · ${Money.format(kept.filter { !it.isPutAside }.sumOf { it.amountMinor })} a month spending" +
                        kept.filter { it.isPutAside }.sumOf { it.amountMinor }.takeIf { it > 0 }?.let { ", ${Money.format(it)} put aside" }.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (unmatched > 0) {
                    Text(
                        "$unmatched ${if (unmatched == 1) "line doesn't" else "lines don't"} count anything yet — choose a category for " +
                            "${if (unmatched == 1) "it" else "them"}, or they can't be scored.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (hasBudget) {
                    Text("This replaces the budget you have now.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = onSave, enabled = kept.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Save this budget") }
            }
        }
    }
}

@Composable
private fun DraftRow(draft: DraftLine, categories: List<CategoryEntity>, accounts: List<AccountEntity>, onChange: (DraftLine) -> Unit) {
    var amount by remember(draft.name) { mutableStateOf(Money.formatPlain(draft.amountMinor)) }
    val parsed = Money.parseOrNull(amount)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = draft.include, role = Role.Checkbox, onValueChange = { onChange(draft.copy(include = it)) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = draft.include, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(draft.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    draft.sharesText?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (draft.include && !draft.matched) {
                        Text("Choose what counts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (draft.include) {
                AmountField(
                    label = "Usual amount, every month",
                    value = amount,
                    onValueChange = { text ->
                        amount = text
                        Money.parseOrNull(text)?.let { onChange(draft.copy(amountMinor = it)) }
                    },
                    error = if (parsed == null) "That isn't an amount — ${Money.format(draft.amountMinor)} is kept" else null,
                )
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !draft.isAim && !draft.isPutAside, onClick = { onChange(draft.copy(isAim = false, isPutAside = false, accountId = null)) }, label = { Text("Limit") })
                    FilterChip(selected = draft.isAim && !draft.isPutAside, onClick = { onChange(draft.copy(isAim = true, isPutAside = false, accountId = null)) }, label = { Text("Aim") })
                    FilterChip(selected = draft.isPutAside, onClick = { onChange(draft.copy(isPutAside = true, isAim = false)) }, label = { Text("Put aside") })
                }
                if (draft.isPutAside && accounts.isNotEmpty()) {
                    AccountChoice(accounts, draft.accountId) { onChange(draft.copy(accountId = it, categoryId = if (it != null) null else draft.categoryId)) }
                }
                if (!draft.isPutAside || draft.accountId == null) {
                    CategoryPicker(
                        label = "What counts",
                        categories = categories.filter { if (draft.isPutAside) it.kind == CategoryKind.SAVING else it.kind == CategoryKind.EXPENSE },
                        selectedId = draft.categoryId,
                        onSelect = { onChange(draft.copy(categoryId = it?.id)) },
                        placeholder = "Choose a category",
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(2.dp))
}

private fun monthName(month: YearMonth): String =
    "${month.month.getDisplayName(TextStyle.FULL, Locale.UK)} ${month.year}"

/** Payments listed behind a figure before "and N more". */
private const val MAX_PAYMENTS = 40

private val SPREADSHEET_TYPES = arrayOf(
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-excel",
    "text/csv",
    "text/comma-separated-values",
    "application/*",
)
