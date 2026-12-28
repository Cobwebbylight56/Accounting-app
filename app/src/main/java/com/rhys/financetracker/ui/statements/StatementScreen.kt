package com.rhys.financetracker.ui.statements

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.local.dao.AccountDao
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.local.entity.ImportBatchEntity
import com.rhys.financetracker.data.local.entity.StatementLineEntity
import com.rhys.financetracker.data.repository.ImportHistoryRepository
import com.rhys.financetracker.domain.report.StatementMatch
import com.rhys.financetracker.ui.navigation.Routes
import com.rhys.financetracker.ui.theme.FinanceTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class StatementState(
    val isLoading: Boolean = true,
    val accountName: String = "",
    val batch: ImportBatchEntity? = null,
    /** Each line, with the payment here that it is: null when there's none. */
    val lines: List<Pair<StatementLineEntity, Long?>> = emptyList(),
    val file: File? = null,
)

/** One statement as the bank sent it, with each line ticked off against the app. */
@HiltViewModel
class StatementViewModel @Inject constructor(
    private val history: ImportHistoryRepository,
    private val accountDao: AccountDao,
    private val transactionDao: TransactionDao,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val batchId: Long = savedStateHandle.get<String>(Routes.ARG_ID)?.toLongOrNull() ?: Routes.NEW_ID
    private val _state = MutableStateFlow(StatementState())
    val state: StateFlow<StatementState> = _state

    fun load() {
        viewModelScope.launch {
            val batch = history.get(batchId)
            if (batch == null) {
                _state.value = StatementState(isLoading = false)
                return@launch
            }
            val lines = history.linesOf(batchId)
            val payments = transactionDao.getAll()
                .filter { !it.isArchived && (it.accountId == batch.accountId || it.transferAccountId == batch.accountId) }
            val matched = StatementMatch.match(batch.accountId, lines, payments).payments
            _state.value = StatementState(
                isLoading = false,
                accountName = accountDao.getById(batch.accountId)?.name.orEmpty(),
                batch = batch,
                lines = lines.map { it to matched[it]?.id },
                file = history.fileOf(batch),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatementScreen(
    onBack: () -> Unit,
    onOpenPayment: (Long) -> Unit,
    viewModel: StatementViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.load() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Statement" + state.accountName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.isLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            StatementContent(
                state = state,
                onOpenPayment = onOpenPayment,
                onOpenFile = { file ->
                    if (!openStatement(context, file)) scope.launch { snackbar.showSnackbar("No app on this phone can open that file") }
                },
            )
        }
    }
}

@Composable
internal fun StatementContent(state: StatementState, onOpenPayment: (Long) -> Unit, onOpenFile: (File) -> Unit) {
    val batch = state.batch
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                if (batch == null) {
                    if (!state.isLoading) Text("That statement isn't here any more.", style = MaterialTheme.typography.bodyMedium)
                    return@Column
                }
                Text(batch.fileName, style = MaterialTheme.typography.titleMedium)
                val missing = state.lines.count { it.second == null }
                Text(
                    text = when {
                        state.lines.isEmpty() -> "This came in before the app kept statements whole. Import it again, once, and its lines are kept. Nothing goes in twice."
                        missing == 0 -> "✓ All ${state.lines.size} lines are in the app."
                        else -> "${state.lines.size - missing} of ${state.lines.size} lines are in the app. Double check, on the person's page, can add the rest."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.lines.isNotEmpty() && missing == 0) FinanceTheme.colors.positive else MaterialTheme.colorScheme.onSurface,
                )
                state.file?.let { file -> OutlinedButton(onClick = { onOpenFile(file) }) { Text("Open the file") } }
            }
        }
        items(state.lines, key = { it.first.id }) { (line, payment) -> LineRow(line, payment, onOpenPayment) }
    }
}

@Composable
private fun LineRow(line: StatementLineEntity, payment: Long?, onOpenPayment: (Long) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (payment != null) Modifier.clickable(onClickLabel = "Open payment") { onOpenPayment(payment) } else Modifier)
            .semantics(mergeDescendants = true) {}
            .heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(line.description, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = DateUtils.format(line.date) + if (payment == null) " · not in the app" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (payment == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = (if (line.isIn) "+" else "−") + Money.format(line.amountMinor),
            style = MaterialTheme.typography.bodyMedium,
            color = if (line.isIn) FinanceTheme.colors.positive else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Opens the statement in whatever reads such files on this phone; false when nothing does. */
private fun openStatement(context: Context, file: File): Boolean {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "text/plain"
    val open = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
        // Apart from this app, so it can't be come back to past the lock, and
        // not left showing among recent apps.
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    return try {
        context.startActivity(open)
        true
    } catch (none: ActivityNotFoundException) {
        false
    }
}
