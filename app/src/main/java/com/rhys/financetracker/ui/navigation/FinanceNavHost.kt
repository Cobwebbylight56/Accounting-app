package com.rhys.financetracker.ui.navigation

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.rhys.financetracker.data.export.ExportedFile
import com.rhys.financetracker.ui.accounts.AccountDetailScreen
import com.rhys.financetracker.ui.accounts.AccountEditScreen
import com.rhys.financetracker.ui.accounts.AccountsScreen
import com.rhys.financetracker.ui.categories.CategoriesScreen
import com.rhys.financetracker.ui.categories.CategoryEditScreen
import com.rhys.financetracker.ui.dashboard.DashboardScreen
import com.rhys.financetracker.ui.importer.ImportScreen
import com.rhys.financetracker.ui.insights.InsightsScreen
import com.rhys.financetracker.ui.people.PeopleScreen
import com.rhys.financetracker.ui.people.PersonEditScreen
import com.rhys.financetracker.ui.people.PersonHubScreen
import com.rhys.financetracker.ui.people.SetupScreen
import com.rhys.financetracker.ui.recurring.RecurringEditScreen
import com.rhys.financetracker.ui.recurring.RecurringScreen
import com.rhys.financetracker.ui.reports.ReportsScreen
import com.rhys.financetracker.ui.savings.SavingsEditScreen
import com.rhys.financetracker.ui.savings.SavingsScreen
import com.rhys.financetracker.ui.settings.AppearanceSettingsScreen
import com.rhys.financetracker.ui.settings.BackupSettingsScreen
import com.rhys.financetracker.ui.settings.DashboardLayoutScreen
import com.rhys.financetracker.ui.settings.ExternalDataSettingsScreen
import com.rhys.financetracker.ui.settings.NotificationSettingsScreen
import com.rhys.financetracker.ui.settings.SecuritySettingsScreen
import com.rhys.financetracker.ui.settings.SettingsScreen
import com.rhys.financetracker.ui.spending.SentToPeopleScreen
import com.rhys.financetracker.ui.spending.SortSpendingScreen
import com.rhys.financetracker.ui.theme.FinanceTheme
import com.rhys.financetracker.ui.tidy.SortEverythingScreen
import com.rhys.financetracker.ui.transactions.TransactionEditScreen
import com.rhys.financetracker.ui.transactions.TransactionListScreen

/**
 * The whole navigation graph.
 *
 * The bottom bar is only shown on the five top-level destinations; every other
 * screen is a full-page push with its own back arrow, so the user always knows
 * whether they are "somewhere" or "in something".
 */
@Composable
fun FinanceNavHost(
    onShareFile: (ExportedFile) -> Unit,
    importFile: Uri? = null,
    onImportFileHandled: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
) {
    // A statement opened from outside the app goes straight to the importer,
    // wherever the user happened to be.
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(importFile) {
        if (importFile == null) return@LaunchedEffect
        // A picture, words shared from an email or a web page, or a PDF that
        // reads like a receipt or an invoice is a receipt; anything else is a
        // statement.
        val type = runCatching { context.contentResolver.getType(importFile) }.getOrNull().orEmpty()
        val sharedWords = importFile.scheme == "file" && importFile.path.orEmpty().endsWith(".txt")
        val pdfReceipt = (type == "application/pdf" || importFile.path.orEmpty().endsWith(".pdf", ignoreCase = true)) &&
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(importFile)?.use { input ->
                        com.rhys.financetracker.data.receipts.EReceipts.looksLikeReceipt(
                            com.rhys.financetracker.data.importer.PdfStatementReader.extractTextForDiagnostics(input),
                        )
                    }
                }.getOrNull() == true
            }
        if (type.startsWith("image/") || sharedWords || pdfReceipt) {
            navController.navigate(Routes.receiptScan(image = importFile))
            onImportFileHandled()
        } else {
            navController.navigate(Routes.importForAccount())
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isTopLevel = TopLevelDestination.fromRoute(currentRoute) != null

    Scaffold(
        bottomBar = {
            if (isTopLevel) {
                SoftBottomBar(
                    currentRoute = currentRoute,
                    onSelect = { navController.navigateToTab(it.route) },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding()),
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.DASHBOARD,
                modifier = Modifier.fillMaxSize(),
                // A page opening glides in a little from the side and fades
                // up; going back reverses it. Short, so it never holds you up.
                enterTransition = {
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                        slideIntoContainer(
                            androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.Start,
                            androidx.compose.animation.core.tween(260),
                            initialOffset = { it / 10 },
                        )
                },
                exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) },
                popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) },
                popExitTransition = {
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                        slideOutOfContainer(
                            androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.End,
                            androidx.compose.animation.core.tween(240),
                            targetOffset = { it / 10 },
                        )
                },
            ) {
                topLevelDestinations(navController, onShareFile)
                editorDestinations(navController, importFile, onImportFileHandled)
                settingsDestinations(navController)
            }
        }
    }
}

/**
 * The bar along the bottom: a floating pill, with the tab you are on lifted
 * into a glowing gradient bubble.
 */
@Composable
internal fun SoftBottomBar(
    currentRoute: String?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    val colors = FinanceTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 12.dp),
    ) {
        // Drawn without clipping, so the raised bubble can stand above the bar.
        val bar = RoundedCornerShape(32.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .shadow(elevation = 8.dp, shape = bar, clip = false)
                .background(colors.navBar, bar)
                .border(BorderStroke(1.dp, colors.navEdge), bar),
        ) {
            Row(
                // Read as a set of tabs, one of them chosen.
                modifier = Modifier.fillMaxSize().selectableGroup(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TopLevelDestination.entries.forEach { destination ->
                    val selected = currentRoute == destination.route
                    // The bubble springs up out of the bar for the tab chosen,
                    // overshooting a little, and sinks back into the last one.
                    val lift by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (selected) 1f else 0f,
                        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 380f),
                        label = "tab bubble",
                    )
                    val shown = lift.coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = androidx.compose.material3.ripple(bounded = false, radius = 26.dp),
                                role = androidx.compose.ui.semantics.Role.Tab,
                            ) { onSelect(destination) }
                            .semantics {
                                this.selected = selected
                                contentDescription = destination.label
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (shown < 1f) {
                            Icon(
                                destination.icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.graphicsLayer { alpha = 1f - shown },
                            )
                        }
                        if (shown > 0f) {
                            // Lifted out of the bar, glowing in its own colours.
                            Box(
                                modifier = Modifier
                                    .graphicsLayer {
                                        translationY = (-16).dp.toPx() * lift
                                        val scale = 0.4f + 0.6f * lift
                                        scaleX = scale
                                        scaleY = scale
                                        alpha = shown
                                    }
                                    .size(52.dp)
                                    .shadow(
                                        elevation = 14.dp,
                                        shape = CircleShape,
                                        ambientColor = colors.navSelected.start,
                                        spotColor = colors.navSelected.end,
                                    )
                                    .background(MaterialTheme.colorScheme.background, CircleShape)
                                    .padding(3.dp)
                                    .background(colors.navSelected.brush, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    destination.icon,
                                    contentDescription = null,
                                    tint = colors.onNavSelected,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The five tabs. */
private fun NavGraphBuilder.topLevelDestinations(
    navController: NavHostController,
    onShareFile: (ExportedFile) -> Unit,
) {
    composable(Routes.DASHBOARD) {
        DashboardScreen(
            onOpenTransaction = { navController.navigate(Routes.transactionView(it)) },
            onAddTransaction = { navController.navigate(Routes.transactionEdit()) },
            addActions = addActions(navController),
            inboxRoutes = inboxRoutes(navController),
            setupRoutes = com.rhys.financetracker.ui.setup.SetupRoutes(
                people = { navController.navigate(Routes.SETUP) },
                accounts = { navController.navigate(Routes.ACCOUNTS) },
                statement = { navController.navigate(Routes.importForAccount()) },
                live = { navController.navigate(Routes.SETTINGS_LIVE_PAYMENTS) },
                backup = { navController.navigate(Routes.SETTINGS_BACKUP) },
            ),
            onOpenInbox = { navController.navigate(Routes.INBOX) },
            onOpenAccounts = { navController.navigate(Routes.ACCOUNTS) },
            onOpenRecurring = { navController.navigate(Routes.RECURRING) },
            onOpenSavings = { navController.navigate(Routes.SAVINGS) },
            onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            onOpenDashboardSettings = { navController.navigate(Routes.SETTINGS_DASHBOARD) },
            onOpenExternalData = { navController.navigate(Routes.SETTINGS_EXTERNAL_DATA) },
            onOpenInsights = { navController.navigate(Routes.INSIGHTS) },
            onOpenSetup = { navController.navigate(Routes.SETUP) },
            onOpenPerson = { navController.navigate(Routes.personHub(it)) },
            onOpenPeople = { navController.navigate(Routes.PEOPLE) },
            onOpenSortSpending = { navController.navigate(Routes.SORT_SPENDING) },
            onOpenSentToPeople = { navController.navigate(Routes.SENT_TO_PEOPLE) },
            onOpenPeopleMoneyFor = { navController.navigate(Routes.sentToPeople(it)) },
            onOpenBackup = { navController.navigate(Routes.SETTINGS_BACKUP) },
            onOpenProgress = { navController.navigate(Routes.PROGRESS) },
        )
    }

    composable(Routes.SPENDING) {
        com.rhys.financetracker.ui.spending.SpendingScreen(
            addActions = addActions(navController),
            onOpenLedger = { navController.navigate(Routes.LEDGER) },
            onOpenSubscriptions = { navController.navigate(Routes.SUBSCRIPTIONS) },
            onOpenPeopleMoney = { navController.navigate(Routes.SENT_TO_PEOPLE) },
            onOpenAdvice = { navController.navigate(Routes.INSIGHTS) },
        )
    }

    composable(
        route = Routes.LEDGER_PATTERN,
        arguments = listOf(
            navArgument(Routes.ARG_DRILL_DOWN) {
                type = NavType.BoolType
                defaultValue = true
            },
        ),
    ) {
        TransactionListScreen(
            onOpenTransaction = { navController.navigate(Routes.transactionView(it)) },
            onAddTransaction = { navController.navigate(Routes.transactionEdit()) },
            onOpenImport = { navController.navigate(Routes.importForAccount()) },
            onShareFile = onShareFile,
            onBack = { navController.popBackStack() },
        )
    }

    composable(Routes.TRANSACTIONS) {
        TransactionListScreen(
            onOpenTransaction = { navController.navigate(Routes.transactionView(it)) },
            onAddTransaction = { navController.navigate(Routes.transactionEdit()) },
            onOpenImport = { navController.navigate(Routes.importForAccount()) },
            onShareFile = onShareFile,
            addActions = addActions(navController),
        )
    }

    composable(Routes.SAVINGS) {
        SavingsScreen(
            onEditGoal = { navController.navigate(Routes.savingsEdit(it)) },
            onAddGoal = { navController.navigate(Routes.savingsEdit()) },
            onOpenAccount = { navController.navigate(Routes.accountView(it)) },
            onBack = { navController.popBackStack() },
        )
    }

    composable(Routes.REPORTS) {
        ReportsScreen(
            onShareFile = onShareFile,
            onOpenLedger = { navController.navigate(Routes.LEDGER) },
            onBack = { navController.popBackStack() },
        )
    }

    composable(Routes.MORE) {
        MoreScreen(
            onOpenInsights = { navController.navigate(Routes.INSIGHTS) },
            onOpenAccounts = { navController.navigate(Routes.ACCOUNTS) },
            onOpenPeople = { navController.navigate(Routes.PEOPLE) },
            onOpenRecurring = { navController.navigate(Routes.RECURRING) },
            onOpenCategories = { navController.navigate(Routes.CATEGORIES) },
            onOpenImport = { navController.navigate(Routes.importForAccount()) },
            onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            onOpenSortSpending = { navController.navigate(Routes.SORT_SPENDING) },
            onOpenSentToPeople = { navController.navigate(Routes.SENT_TO_PEOPLE) },
            onOpenSortEverything = { navController.navigate(Routes.SORT_EVERYTHING) },
            onOpenSubscriptions = { navController.navigate(Routes.SUBSCRIPTIONS) },
            onOpenCards = { navController.navigate(Routes.CARDS) },
            onScanReceipt = { navController.navigate(Routes.receiptScan()) },
            onOpenInbox = { navController.navigate(Routes.INBOX) },
            onOpenReports = { navController.navigate(Routes.REPORTS) },
            onOpenProgress = { navController.navigate(Routes.PROGRESS) },
            onOpenAskClaude = { navController.navigate(Routes.ASK_CLAUDE) },
        )
    }

    composable(Routes.BUDGET) {
        // A tab: nothing to go back to.
        com.rhys.financetracker.ui.budget.BudgetScreen(onBack = null)
    }

    composable(Routes.ASK_CLAUDE) {
        com.rhys.financetracker.ui.claude.AskClaudeScreen(onBack = { navController.popBackStack() })
    }

    composable(Routes.PROGRESS) {
        com.rhys.financetracker.ui.progress.ProgressScreen(onBack = { navController.popBackStack() })
    }

    composable(Routes.SUBSCRIPTIONS) {
        com.rhys.financetracker.ui.subscriptions.BillsScreen(
            onBack = { navController.popBackStack() },
            onOpenLedger = { navController.navigate(Routes.LEDGER) },
            onEditRule = { navController.navigate(Routes.recurringEdit(it)) },
            onAddRule = { navController.navigate(Routes.recurringEdit()) },
            startTab = 0,
        )
    }

    composable(Routes.CARDS) {
        com.rhys.financetracker.ui.accounts.CardsScreen(
            onBack = { navController.popBackStack() },
            onOpenAccount = { navController.navigate(Routes.accountView(it)) },
            onImportStatement = { navController.navigate(Routes.importForAccount(it)) },
            onAddCard = { navController.navigate(Routes.accountEdit()) },
        )
    }

    composable(Routes.SORT_EVERYTHING) {
        SortEverythingScreen(
            onBack = { navController.popBackStack() },
            onOpenSortSpending = { navController.navigate(Routes.SORT_SPENDING) },
        )
    }

    composable(Routes.INBOX) {
        com.rhys.financetracker.ui.inbox.InboxScreen(
            onBack = { navController.popBackStack() },
            routes = inboxRoutes(navController),
        )
    }

    composable(Routes.SORT_SPENDING) {
        SortSpendingScreen(onBack = { navController.popBackStack() })
    }

    composable(
        route = Routes.SENT_TO_PEOPLE_PATTERN,
        arguments = listOf(
            navArgument(Routes.ARG_PERSON_ID) {
                type = NavType.LongType
                defaultValue = Routes.NEW_ID
            },
        ),
    ) { entry ->
        val personId = entry.arguments?.getLong(Routes.ARG_PERSON_ID) ?: Routes.NEW_ID
        SentToPeopleScreen(
            onBack = { navController.popBackStack() },
            onOpenTransaction = { navController.navigate(Routes.transactionView(it)) },
            personId = personId.takeIf { it != Routes.NEW_ID },
        )
    }
}

/** Everything that adds or edits a record. */
private fun NavGraphBuilder.editorDestinations(
    navController: NavHostController,
    importFile: Uri?,
    onImportFileHandled: () -> Unit,
) {
    composable(
        route = Routes.TRANSACTION_EDIT_PATTERN,
        arguments = listOf(
            navArgument(Routes.ARG_ID) { type = NavType.StringType },
            navArgument(Routes.ARG_START_TYPE) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
        ),
    ) {
        TransactionEditScreen(
            onBack = { navController.popBackStack() },
            onSplit = { navController.navigate(Routes.transactionSplit(it)) },
            onScanReceipt = {
                navController.navigate(Routes.receiptScan()) {
                    popUpTo(Routes.TRANSACTION_EDIT_PATTERN) { inclusive = true }
                }
            },
        )
    }

    composable(
        route = Routes.TRANSACTION_VIEW_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        com.rhys.financetracker.ui.transactions.TransactionViewScreen(
            onBack = { navController.popBackStack() },
            onEdit = { navController.navigate(Routes.transactionEdit(it)) },
            onSplit = { navController.navigate(Routes.transactionSplit(it)) },
        )
    }

    composable(
        route = Routes.TRANSACTION_SPLIT_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        com.rhys.financetracker.ui.receipts.SplitScreen(onBack = { navController.popBackStack() })
    }

    composable(
        route = Routes.RECEIPT_SCAN_PATTERN,
        arguments = listOf(
            navArgument(Routes.ARG_ATTACH_TO) {
                type = NavType.LongType
                defaultValue = Routes.NEW_ID
            },
            navArgument(Routes.ARG_IMAGE) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
        ),
    ) {
        com.rhys.financetracker.ui.receipts.ReceiptScanScreen(
            onBack = { navController.popBackStack() },
            onKeptWithPayment = { navController.popBackStack() },
            onSplitPayment = { id ->
                navController.navigate(Routes.transactionSplit(id)) {
                    popUpTo(Routes.RECEIPT_SCAN_PATTERN) { inclusive = true }
                }
            },
            onAddedPayment = { id ->
                navController.navigate(Routes.transactionView(id)) {
                    popUpTo(Routes.RECEIPT_SCAN_PATTERN) { inclusive = true }
                }
            },
        )
    }

    composable(Routes.ACCOUNTS) {
        AccountsScreen(
            // Under More now, so there is somewhere to go back to.
            onBack = { navController.popBackStack() },
            onEditAccount = { navController.navigate(Routes.accountEdit(it)) },
            onAddAccount = { navController.navigate(Routes.accountEdit()) },
            onOpenPeople = { navController.navigate(Routes.PEOPLE) },
            onImportStatement = { navController.navigate(Routes.importForAccount(it)) },
            onOpenAccount = { navController.navigate(Routes.accountView(it)) },
            onOpenSavingsGoals = { navController.navigate(Routes.SAVINGS) },
            onOpenCards = { navController.navigate(Routes.CARDS) },
        )
    }

    composable(
        route = Routes.ACCOUNT_VIEW_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        AccountDetailScreen(
            onBack = { navController.popBackStack() },
            onEdit = { navController.navigate(Routes.accountEdit(it)) },
            onImportStatement = { navController.navigate(Routes.importForAccount(it)) },
            onOpenStatement = { navController.navigate(Routes.statement(it)) },
            onOpenTransaction = { navController.navigate(Routes.transactionView(it)) },
            onOpenLedger = { navController.navigate(Routes.LEDGER) },
        )
    }

    composable(
        route = Routes.ACCOUNT_EDIT_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        AccountEditScreen(onBack = { navController.popBackStack() })
    }

    composable(Routes.PEOPLE) {
        PeopleScreen(
            onBack = { navController.popBackStack() },
            onEditPerson = { navController.navigate(Routes.personHub(it)) },
            // A new person is set up in full — name, pay, accounts, loans —
            // rather than as a name on its own.
            onAddPerson = { navController.navigate(Routes.SETUP) },
        )
    }

    composable(Routes.SETUP) {
        SetupScreen(onFinished = { navController.popBackStack() })
    }

    composable(
        route = Routes.PERSON_HUB_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        PersonHubScreen(
            onBack = { navController.popBackStack() },
            onEditDetails = { navController.navigate(Routes.personEdit(it)) },
            onOpenAccount = { navController.navigate(Routes.accountView(it)) },
            onImportStatement = { navController.navigate(Routes.importForPerson(it)) },
            onOpenPeopleMoney = { navController.navigate(Routes.sentToPeople(it)) },
            onDoubleCheck = { navController.navigate(Routes.doubleCheck(it)) },
        )
    }

    composable(
        route = Routes.STATEMENT_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        com.rhys.financetracker.ui.statements.StatementScreen(
            onBack = { navController.popBackStack() },
            onOpenPayment = { navController.navigate(Routes.transactionView(it)) },
        )
    }

    composable(
        route = Routes.DOUBLE_CHECK_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        com.rhys.financetracker.ui.people.DoubleCheckScreen(
            onBack = { navController.popBackStack() },
            onOpenAccount = { navController.navigate(Routes.accountView(it)) },
            onOpenPayment = { navController.navigate(Routes.transactionView(it)) },
            onImportFor = { navController.navigate(Routes.importForAccount(it)) },
        )
    }

    composable(
        route = Routes.PERSON_EDIT_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        PersonEditScreen(onBack = { navController.popBackStack() })
    }

    composable(Routes.CATEGORIES) {
        CategoriesScreen(
            onBack = { navController.popBackStack() },
            onEditCategory = { navController.navigate(Routes.categoryEdit(it)) },
            onAddCategory = { navController.navigate(Routes.categoryEdit()) },
        )
    }

    composable(
        route = Routes.CATEGORY_EDIT_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        CategoryEditScreen(onBack = { navController.popBackStack() })
    }

    composable(Routes.RECURRING) {
        com.rhys.financetracker.ui.subscriptions.BillsScreen(
            onBack = { navController.popBackStack() },
            onOpenLedger = { navController.navigate(Routes.LEDGER) },
            onEditRule = { navController.navigate(Routes.recurringEdit(it)) },
            onAddRule = { navController.navigate(Routes.recurringEdit()) },
            startTab = 1,
        )
    }

    composable(
        route = Routes.RECURRING_EDIT_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        RecurringEditScreen(onBack = { navController.popBackStack() })
    }

    composable(
        route = Routes.SAVINGS_EDIT_PATTERN,
        arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.StringType }),
    ) {
        SavingsEditScreen(onBack = { navController.popBackStack() })
    }

    composable(Routes.INSIGHTS) {
        InsightsScreen(
            onBack = { navController.popBackStack() },
            onOpenCategory = { _, _ ->
                // A page of its own, so back returns to the advice.
                navController.navigate(Routes.LEDGER)
            },
        )
    }

    composable(
        route = Routes.IMPORT_PATTERN,
        arguments = listOf(
            navArgument(Routes.ARG_ACCOUNT_ID) {
                type = NavType.LongType
                defaultValue = Routes.NEW_ID
            },
            navArgument(Routes.ARG_PERSON_ID) {
                type = NavType.LongType
                defaultValue = Routes.NEW_ID
            },
        ),
    ) { entry ->
        val accountId = entry.arguments?.getLong(Routes.ARG_ACCOUNT_ID) ?: Routes.NEW_ID
        val personId = entry.arguments?.getLong(Routes.ARG_PERSON_ID) ?: Routes.NEW_ID
        ImportScreen(
            onBack = { navController.popBackStack() },
            // Unwind to the dashboard rather than navigating to it.
            // navigateToTab is the tab-switching pattern — popUpTo(start) with
            // saveState, then restoreState — and using it to reach the very
            // destination it is popping to depends on saved-stack keying that
            // is easy to get wrong. Popping says what is meant and nothing else.
            // Back to wherever the import was started — the account's page,
            // a person's page, Money — not all the way to Home.
            onFinished = { navController.popBackStack() },
            preselectedAccountId = accountId.takeIf { it != Routes.NEW_ID },
            expectedPersonId = personId.takeIf { it != Routes.NEW_ID },
            incomingFile = importFile,
            onIncomingFileHandled = onImportFileHandled,
            onKeepAsReceipt = { uri ->
                navController.popBackStack()
                navController.navigate(Routes.receiptScan(image = uri))
            },
            onSortPayments = {
                navController.popBackStack()
                navController.navigate(Routes.SORT_SPENDING)
            },
        )
    }
}

/** Settings and its sub-screens. */
private fun NavGraphBuilder.settingsDestinations(navController: NavHostController) {
    composable(Routes.SETTINGS) {
        SettingsScreen(
            onBack = { navController.popBackStack() },
            onOpenAppearance = { navController.navigate(Routes.SETTINGS_APPEARANCE) },
            onOpenSecurity = { navController.navigate(Routes.SETTINGS_SECURITY) },
            onOpenNotifications = { navController.navigate(Routes.SETTINGS_NOTIFICATIONS) },
            onOpenBackup = { navController.navigate(Routes.SETTINGS_BACKUP) },
            onOpenExternalData = { navController.navigate(Routes.SETTINGS_EXTERNAL_DATA) },
            onOpenDashboardLayout = { navController.navigate(Routes.SETTINGS_DASHBOARD) },
            onOpenCategories = { navController.navigate(Routes.CATEGORIES) },
            onOpenImport = { navController.navigate(Routes.importForAccount()) },
            onOpenSortEverything = { navController.navigate(Routes.SORT_EVERYTHING) },
            onOpenLivePayments = { navController.navigate(Routes.SETTINGS_LIVE_PAYMENTS) },
            onOpenTwoPhones = { navController.navigate(Routes.SETTINGS_TWO_PHONES) },
            onOpenWhatsNew = { navController.navigate(Routes.WHATS_NEW) },
            onOpenTips = { navController.navigate(Routes.SETTINGS_TIPS) },
        )
    }
    composable(Routes.SETTINGS_TIPS) {
        com.rhys.financetracker.ui.settings.TipsSettingsScreen(
            onBack = { navController.popBackStack() },
            onOpenNotifications = { navController.navigate(Routes.SETTINGS_NOTIFICATIONS) },
        )
    }
    composable(Routes.WHATS_NEW) {
        com.rhys.financetracker.ui.whatsnew.WhatsNewScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_TWO_PHONES) {
        com.rhys.financetracker.ui.settings.TwoPhonesScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_LIVE_PAYMENTS) {
        com.rhys.financetracker.ui.settings.LivePaymentsScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_APPEARANCE) {
        AppearanceSettingsScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_SECURITY) {
        SecuritySettingsScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_NOTIFICATIONS) {
        NotificationSettingsScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_BACKUP) {
        BackupSettingsScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_EXTERNAL_DATA) {
        ExternalDataSettingsScreen(onBack = { navController.popBackStack() })
    }
    composable(Routes.SETTINGS_DASHBOARD) {
        DashboardLayoutScreen(onBack = { navController.popBackStack() })
    }
}

/**
 * Switches tabs without growing the back stack: the standard bottom-navigation
 * behaviour, where pressing back from any tab returns to the dashboard rather
 * than walking through every tab visited.
 */
private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** The + sheet's choices, the same wherever it is opened. */
private fun addActions(navController: NavHostController) = com.rhys.financetracker.ui.components.AddActions(
    payment = { navController.navigate(Routes.transactionEdit()) },
    scan = { navController.navigate(Routes.receiptScan()) },
    import = { navController.navigate(Routes.importForAccount()) },
    move = {
        navController.navigate(
            Routes.transactionEdit(startType = com.rhys.financetracker.domain.model.TransactionType.TRANSFER),
        )
    },
)

/** Where "Needs a look" sends each thing. */
private fun inboxRoutes(navController: NavHostController) = com.rhys.financetracker.ui.inbox.InboxRoutes(
    sortPayments = { navController.navigate(Routes.SORT_SPENDING) },
    openToCheck = { navController.navigate(Routes.LEDGER) },
    importStatement = { navController.navigate(Routes.importForAccount()) },
    openAccount = { navController.navigate(Routes.accountView(it)) },
    openBills = { navController.navigate(Routes.SUBSCRIPTIONS) },
    openBackup = { navController.navigate(Routes.SETTINGS_BACKUP) },
    sortEverything = { navController.navigate(Routes.SORT_EVERYTHING) },
    openLivePayments = { navController.navigate(Routes.SETTINGS_LIVE_PAYMENTS) },
    openDoubleCheck = { navController.navigate(Routes.doubleCheck(it)) },
)
