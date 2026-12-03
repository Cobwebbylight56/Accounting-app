package com.rhys.financetracker.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.ui.components.AmountField
import com.rhys.financetracker.ui.components.CategoryPicker
import com.rhys.financetracker.ui.components.ConfirmDialog
import com.rhys.financetracker.ui.components.DateField
import com.rhys.financetracker.ui.components.DropdownField
import com.rhys.financetracker.ui.components.ErrorBanner
import com.rhys.financetracker.ui.components.LabelledTextField
import com.rhys.financetracker.ui.components.PersonAccountPicker
import com.rhys.financetracker.ui.components.SegmentedChoice
import com.rhys.financetracker.ui.components.colorFromHex

/**
 * The add/edit transaction form.
 *
 * The order of the fields follows how people think about a payment: what it
 * was, how much, when, and only then the bookkeeping details.  Everything below
 * "Notes" is optional.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditScreen(
    onBack: () -> Unit,
    onScanReceipt: () -> Unit = {},
    onSplit: (Long) -> Unit = {},
    viewModel: TransactionEditViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isNew) "New payment" else "Edit payment") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    if (!state.isNew) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            state.form.errorSummary?.let {
                ErrorBanner(message = it, onDismiss = viewModel::clearMessage)
            }
            // What's new on this page first — whose account, One-off — then tips.
            com.rhys.financetracker.ui.components.TipCard(com.rhys.financetracker.domain.tips.TipPlace.PAYMENT_EDIT)

            SegmentedChoice(
                options = TransactionType.entries,
                selected = state.form.type,
                onSelect = viewModel::setType,
                optionLabel = { it.displayName },
            )

            // A transfer is either between the user's own accounts or money
            // with a person — moved, not spent, so left out of spending.
            if (state.form.type == TransactionType.TRANSFER) {
                SegmentedChoice(
                    options = listOf(false, true),
                    selected = state.form.withPerson,
                    onSelect = viewModel::setWithPerson,
                    optionLabel = { if (it) "With a person" else "Between my accounts" },
                )
                if (state.form.withPerson) {
                    SegmentedChoice(
                        options = listOf(false, true),
                        selected = state.form.received,
                        onSelect = viewModel::setReceived,
                        optionLabel = { if (it) "They sent me" else "I sent" },
                    )
                    Text(
                        text = "Money moved to or from someone — it moves your balance but isn't " +
                            "counted as spending or income. Money with people shows who sent what.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            LabelledTextField(
                label = "What was it?",
                value = state.form.description,
                onValueChange = { text -> viewModel.update { it.copy(description = text) } },
                placeholder = "Tesco, salary, car insurance…",
                error = state.form.descriptionError,
            )

            AmountField(
                label = "Amount",
                value = state.form.amountText,
                onValueChange = { text -> viewModel.update { it.copy(amountText = text) } },
                error = state.form.amountError,
            )

            DateField(
                label = "Date",
                date = state.form.date,
                onDateChange = { date -> viewModel.update { it.copy(date = date) } },
                error = state.form.dateError,
            )

            // Whose money, then which of their accounts: two accounts both
            // called "Lloyds Current Account" are never mixed up.
            val betweenAccounts = state.form.type == TransactionType.TRANSFER && !state.form.withPerson
            PersonAccountPicker(
                label = when {
                    state.form.type != TransactionType.TRANSFER -> "Account"
                    !state.form.withPerson -> "From account"
                    state.form.received -> "Into account"
                    else -> "From account"
                },
                people = state.people,
                accounts = state.accounts,
                selectedId = state.form.accountId,
                onSelect = { id -> viewModel.update { it.copy(accountId = id) } },
                everyKind = betweenAccounts,
            )

            if (betweenAccounts) {
                PersonAccountPicker(
                    label = "To account",
                    people = state.people,
                    accounts = state.accounts.filter { it.id != state.form.accountId },
                    selectedId = state.form.transferAccountId,
                    onSelect = { id -> viewModel.update { it.copy(transferAccountId = id) } },
                    everyKind = true,
                )
            }

            CategoryPicker(
                label = "Category",
                categories = state.categories,
                selectedId = state.form.categoryId,
                onSelect = { category -> viewModel.update { it.copy(categoryId = category?.id) } },
            )
            if (state.movesOthers) {
                val chosen = state.categories.firstOrNull { it.id == state.form.categoryId }?.name.orEmpty()
                // A gift from Amazon isn't the household's Amazon shop: the
                // choice of moving them all or only this one.
                SegmentedChoice(
                    options = listOf(false, true),
                    selected = state.form.justThisOne,
                    onSelect = { one -> viewModel.update { it.copy(justThisOne = one) } },
                    optionLabel = { one ->
                        if (one) "Just this one" else if (state.otherPayments > 0) "All ${state.otherPayments + 1} from ${state.payee}" else "All from ${state.payee}"
                    },
                )
                Text(
                    text = when {
                        state.form.justThisOne -> "Only this payment goes under $chosen."
                        state.otherPayments > 0 -> "Every payment to ${state.payee} goes under $chosen — the other " +
                            "${state.otherPayments} move too, and new statements follow."
                        else -> "Payments to ${state.payee} go under $chosen from now on."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // Something bought once — the car — left out of left over.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("One-off", style = MaterialTheme.typography.bodyLarge)
                        com.rhys.financetracker.ui.components.NewBadge("edit-one-off")
                    }
                    Text(
                        text = "A car, a holiday paid in full, a windfall: left out of spending, money in " +
                            "and left over, so the month isn't thrown. Your balance still counts it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.form.isOneOff,
                    onCheckedChange = { checked -> viewModel.update { it.copy(isOneOff = checked) } },
                )
            }

            // The essentials above; who it was for, a goal, notes, tags and
            // whether it has gone through yet are tucked under More details,
            // open when any of them has something in it.
            val hasDetails = state.form.personId != null || state.form.savingsGoalId != null ||
                state.form.notes.isNotBlank() || state.form.tags.isNotBlank() || !state.form.isCleared
            var moreDetails by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            val showDetails = moreDetails || hasDetails
            if (!hasDetails) {
                androidx.compose.material3.TextButton(onClick = { moreDetails = !moreDetails }) {
                    Text(if (moreDetails) "Fewer details" else "More details — person, goal, notes, tags")
                }
            }
            if (showDetails) {
                DropdownField(
                    label = "Who is this for?",
                    options = state.people,
                    selected = state.people.firstOrNull { it.id == state.form.personId },
                    onSelect = { person -> viewModel.update { it.copy(personId = person.id) } },
                    optionLabel = { it.name },
                    optionColor = { colorFromHex(it.colorHex) },
                    placeholder = "The account's owner",
                )

                if (state.savingsGoals.isNotEmpty()) {
                    DropdownField(
                        label = "Put towards a goal",
                        options = state.savingsGoals,
                        selected = state.savingsGoals.firstOrNull { it.id == state.form.savingsGoalId },
                        onSelect = { goal -> viewModel.update { it.copy(savingsGoalId = goal.id) } },
                        optionLabel = { it.name },
                        optionColor = { colorFromHex(it.colorHex) },
                        placeholder = "Not linked to a goal",
                    )
                }

                LabelledTextField(
                    label = "Notes",
                    value = state.form.notes,
                    onValueChange = { text -> viewModel.update { it.copy(notes = text) } },
                    singleLine = false,
                    supportingText = "Anything you might want to search for later",
                )

                LabelledTextField(
                    label = "Tags",
                    value = state.form.tags,
                    onValueChange = { text -> viewModel.update { it.copy(tags = text) } },
                    placeholder = "holiday, birthday",
                    supportingText = "Separate tags with commas",
                    keyboardType = KeyboardType.Text,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Money has left the account", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "Turn this off for a payment you have arranged but that has " +
                                "not gone through yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.form.isCleared,
                        onCheckedChange = { checked ->
                            viewModel.update { it.copy(isCleared = checked) }
                        },
                    )
                }
            }

            // A receipt, photo or screenshot kept with the payment; a new one
            // can be started from a receipt instead of typed in.
            // Receipts and splitting live on the payment's own page, opened
            // before editing; a new one can start from a receipt instead.
            if (state.isNew) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onScanReceipt,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Scan a receipt instead") }
            }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = viewModel::save,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(if (state.isNew) "Add payment" else "Save changes")
            }
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "Delete this payment?",
            message = "It will be removed permanently and your totals will change. " +
                "Archiving keeps it in your history but hides it from lists.",
            confirmLabel = "Delete",
            isDestructive = true,
            alternativeLabel = null,
            onConfirm = viewModel::delete,
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

/**
 * "Break down by category": how the payment is broken down, or how many
 * items its receipt has to break it down by.
 */
@Composable
private fun SplitButton(viewModel: TransactionEditViewModel, onSplit: () -> Unit) {
    val parts by viewModel.splitParts.collectAsStateWithLifecycle(initialValue = emptyList())
    val items by androidx.compose.runtime.produceState(initialValue = 0, parts) { value = viewModel.receiptItemCount() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.compose.material3.OutlinedButton(onClick = onSplit, modifier = Modifier.fillMaxWidth()) {
            Text(
                when {
                    parts.isNotEmpty() -> "Broken down by category — change"
                    items >= 2 -> "Break down by what's on the receipt ($items items)"
                    else -> "Break down by category"
                },
            )
        }
        if (parts.isNotEmpty()) {
            Text(
                com.rhys.financetracker.ui.receipts.groupParts(parts, "Other", null)
                    .joinToString(" · ") { "${it.name} ${com.rhys.financetracker.core.money.Money.format(it.totalMinor)}" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
