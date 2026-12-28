package com.rhys.financetracker.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import kotlin.math.ceil
import androidx.compose.ui.unit.dp
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.domain.model.ThemeMode
import com.rhys.financetracker.domain.report.FinancialSummary
import com.rhys.financetracker.domain.report.MonthPoint
import com.rhys.financetracker.ui.components.BarGroup
import com.rhys.financetracker.ui.components.BreakdownView
import com.rhys.financetracker.ui.components.ChartEntry
import com.rhys.financetracker.ui.components.ChartLegend
import com.rhys.financetracker.ui.components.DonutChart
import com.rhys.financetracker.ui.components.GroupedBarChart
import com.rhys.financetracker.ui.components.LineChart
import com.rhys.financetracker.ui.components.LineSeries
import com.rhys.financetracker.ui.components.MarkerShape
import com.rhys.financetracker.ui.components.MonthTrend
import com.rhys.financetracker.ui.components.ProgressBarRow
import com.rhys.financetracker.ui.components.SectionCard
import com.rhys.financetracker.ui.components.StatTile
import com.rhys.financetracker.ui.components.TrendLineChart
import com.rhys.financetracker.ui.dashboard.DashboardScope
import com.rhys.financetracker.ui.dashboard.DashboardState
import com.rhys.financetracker.ui.dashboard.HomeHeader
import com.rhys.financetracker.ui.dashboard.HomeTiles
import com.rhys.financetracker.ui.dashboard.MonthList
import com.rhys.financetracker.ui.dashboard.PersonTabs
import com.rhys.financetracker.ui.navigation.Routes
import com.rhys.financetracker.ui.navigation.SoftBottomBar
import com.rhys.financetracker.ui.theme.FinanceTheme
import com.rhys.financetracker.ui.theme.FinanceTrackerTheme
import java.io.File
import java.io.FileOutputStream
import java.time.YearMonth
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of how the app looks, made on the build server so the design can
 * be checked without a phone: Home and the charts, dark and light, with
 * made-up figures. Only made when asked (VISION_SHOTS=1); otherwise skipped.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class, qualifiers = "w400dp-h2000dp-xxhdpi")
class VisionShotsTest {

    private companion object {
        const val SHOT = "shot"
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun onlyWhenAsked() {
        assumeTrue(System.getProperty("visionShots") == "1" || System.getenv("VISION_SHOTS") == "1")
    }

    @Test fun homeDark() = shoot("1-home-dark", ThemeMode.DARK) { Home() }

    @Test fun homeLight() = shoot("2-home-light", ThemeMode.LIGHT) { Home() }

    @Test fun chartsDark() = shoot("3-charts-dark", ThemeMode.DARK) { Charts() }

    @Test fun chartsLight() = shoot("4-charts-light", ThemeMode.LIGHT) { Charts() }

    @Test fun moreDark() = shoot("5-more-dark", ThemeMode.DARK) { More() }

    @Test fun moreLight() = shoot("6-more-light", ThemeMode.LIGHT) { More() }

    // The finished picture, after the light has swept across and before the fade.
    @Test fun intro() = shoot("7-intro", ThemeMode.DARK, advanceMs = 3_700, hold = true) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(760.dp)) {
            com.rhys.financetracker.ui.intro.IntroScreen(onFinished = {})
        }
    }

    @Test fun progressDark() = shoot("8-progress-dark", ThemeMode.DARK) { Progress() }

    @Test fun progressLight() = shoot("9-progress-light", ThemeMode.LIGHT) { Progress() }

    @Test fun tipsDark() = shoot("10-tips-dark", ThemeMode.DARK) { Tips() }

    @Test fun tipsLight() = shoot("11-tips-light", ThemeMode.LIGHT) { Tips() }

    @Test fun budgetDark() = shoot("12-budget-dark", ThemeMode.DARK) { Budget() }

    @Test fun budgetLight() = shoot("13-budget-light", ThemeMode.LIGHT) { Budget() }

    @Test fun doubleCheckDark() = shoot("14-double-check-dark", ThemeMode.DARK) { DoubleChecked() }

    @Test fun doubleCheckLight() = shoot("15-double-check-light", ThemeMode.LIGHT) { DoubleChecked() }

    /** A person's double check, with one of most things found. */
    @Composable
    private fun DoubleChecked() {
        fun day(m: Int, d: Int) = java.time.LocalDate.of(2026, m, d)
        fun paid(id: Long, what: String, pence: Long, date: java.time.LocalDate, source: com.rhys.financetracker.domain.model.RecordSource) =
            com.rhys.financetracker.data.local.entity.TransactionEntity(
                id = id, amountMinor = pence, type = com.rhys.financetracker.domain.model.TransactionType.EXPENSE, date = date,
                description = what, accountId = 1, source = source, importHash = "h$id",
            )
        val read = com.rhys.financetracker.domain.model.RecordSource.STATEMENT
        val typed = com.rhys.financetracker.domain.model.RecordSource.MANUAL
        val alert = com.rhys.financetracker.domain.model.RecordSource.LIVE
        val lines = statementLines()
        com.rhys.financetracker.ui.people.DoubleCheckResult(
            result = com.rhys.financetracker.data.repository.PersonDoubleCheck(
                personName = "Sam",
                report = com.rhys.financetracker.domain.report.DoubleCheck.CheckReport(
                    findings = listOf(
                        com.rhys.financetracker.domain.report.DoubleCheck.DoesNotAddUp(1, day(8, 31), day(9, 30), -1_500, null, "a"),
                        com.rhys.financetracker.domain.report.DoubleCheck.MissingMonths(2, listOf(java.time.YearMonth.of(2026, 6))),
                        com.rhys.financetracker.domain.report.DoubleCheck.Doubled(
                            1, paid(1, "VIRGIN MEDIA PAYMENTS 9981", 4_650, day(9, 11), read), paid(2, "Virgin media", 4_650, day(9, 9), typed), true,
                        ),
                        com.rhys.financetracker.domain.report.DoubleCheck.LineMissing(1, lines[1], null, "l"),
                        com.rhys.financetracker.domain.report.DoubleCheck.NotOnStatement(1, paid(3, "HOTEL DEPOSIT", 9_000, day(9, 10), alert)),
                    ),
                    proven = listOf(com.rhys.financetracker.domain.report.DoubleCheck.Proven(1, day(1, 30), day(8, 31))),
                    payments = 412, statements = 11, statementsKept = 9, lines = 388, from = day(1, 2), to = day(9, 30),
                ),
                accountNames = mapOf(1L to "Current account", 2L to "Zopa card"),
                checked = listOf(com.rhys.financetracker.domain.report.DoubleCheck.Account(1, "a", "Current account", true), com.rhys.financetracker.domain.report.DoubleCheck.Account(2, "b", "Zopa card", true)),
                statementNotes = emptyMap(),
            ),
            onOpenAccount = {}, onOpenPayment = {}, onImportFor = {}, onPutAway = { _, _ -> }, onRight = {}, onNoteRight = {},
        )
    }

    private fun statementLines(): List<com.rhys.financetracker.data.local.entity.StatementLineEntity> {
        fun line(id: Long, day: Int, what: String, pence: Long, isIn: Boolean = false) = com.rhys.financetracker.data.local.entity.StatementLineEntity(
            id = id, batchId = 1, position = id.toInt(), date = java.time.LocalDate.of(2026, 9, day), amountMinor = pence, isIn = isIn, description = what,
        )
        return listOf(
            line(1, 1, "RENT", 65_000), line(2, 4, "TESCO STORES 3012", 4_210), line(3, 11, "VIRGIN MEDIA PAYMENTS 9981", 4_650),
            line(4, 18, "NBS PERSONAL LOAN", 22_201), line(5, 25, "BGC ACME LTD SALARY", 185_000, isIn = true), line(6, 28, "COSTA LEEDS 221", 450),
        )
    }

    @Test fun statementDark() = shoot("16-statement-dark", ThemeMode.DARK) { Statement() }

    @Test fun statementLight() = shoot("17-statement-light", ThemeMode.LIGHT) { Statement() }

    /** One kept statement, line by line. */
    @Composable
    private fun Statement() {
        val lines = statementLines()
        com.rhys.financetracker.ui.statements.StatementContent(
            state = com.rhys.financetracker.ui.statements.StatementState(
                isLoading = false, accountName = "Current account",
                batch = com.rhys.financetracker.data.local.entity.ImportBatchEntity(
                    id = 1, accountId = 1, fileName = "Statement September 2026.pdf", importedAt = 1, firstDate = lines.first().date, lastDate = lines.last().date,
                    rowsAdded = 6, rowsUpdated = 0, balanceBeforeMinor = null, balanceDateBefore = null, balanceAfterMinor = null, balanceDateAfter = null,
                ),
                lines = lines.map { it to it.id.takeIf { id -> id != 2L } },
                file = java.io.File("statement.pdf"),
            ),
            onOpenPayment = {}, onOpenFile = {},
        )
    }

    /** The Budget tab's sheet and graph: a column each, the months that went over in red. */
    @Composable
    private fun Budget() {
        val maths = com.rhys.financetracker.domain.budget.BudgetMaths
        fun line(id: Long, name: String, budget: Long, spent: Long, aim: Boolean = false, putAside: Boolean = false, cells: List<Pair<Long, Long>>): com.rhys.financetracker.data.repository.BudgetLineView {
            val plan = com.rhys.financetracker.domain.budget.BudgetPlan(id, name, budget, aim = aim, goal = if (putAside) com.rhys.financetracker.domain.budget.LineGoal.PUT_ASIDE_AT_LEAST else com.rhys.financetracker.domain.budget.LineGoal.SPEND_AT_MOST)
            return com.rhys.financetracker.data.repository.BudgetLineView(
                line = com.rhys.financetracker.data.local.entity.BudgetLineEntity(id = id, name = name, amountMinor = budget, isAim = aim, isPutAside = putAside, categoryId = id),
                result = maths.result(plan, month, spent, null, emptyList(), inProgress = false),
                countsLabel = name,
                usualMinor = null,
                cells = cells.map { (b, a) -> com.rhys.financetracker.data.repository.BudgetCell(b, a, maths.status(plan, b, a, inProgress = false)) },
            )
        }
        val lines = listOf(
            line(1, "Car", 14_134, 14_134, cells = listOf(6_075L to 6_075L, 8_059L to 8_059L)),
            line(2, "Road tax", 6_168, 6_168, cells = listOf(3_762L to 3_762L, 2_406L to 2_406L)),
            line(3, "Phone", 2_000, 2_499, cells = listOf(2_000L to 2_499L, 0L to 0L)),
            line(4, "Fuel", 20_000, 23_100, aim = true, cells = listOf(12_000L to 15_600L, 8_000L to 7_500L)),
            line(5, "Food shop", 30_000, 28_650, aim = true, cells = listOf(15_000L to 14_000L, 15_000L to 14_650L)),
            line(6, "Lloyds Saver", 20_000, 20_000, putAside = true, cells = listOf(10_000L to 10_000L, 10_000L to 10_000L)),
        )
        val score = maths.score(month, lines.map { it.result }, inProgress = false)
        val columnScores = (0..1).map { c ->
            maths.score(month, lines.map { v -> v.result.copy(budgetMinor = v.cells[c].budgetMinor, actualMinor = v.cells[c].actualMinor, status = v.cells[c].status) }, inProgress = false)
        }
        val history = months.reversed().mapIndexed { i, m ->
            if (m == month) score else com.rhys.financetracker.domain.budget.MonthScore(
                m, false, 5, 6, 72_302, listOf(68_100L, 76_900L, 70_250L, 81_400L, 71_000L)[i - 1], listOf(92, 75, 83, 58, 92)[i - 1], null,
            )
        }
        val overview = com.rhys.financetracker.data.repository.BudgetOverview(
            month = month,
            inProgress = false,
            lines = lines,
            score = score,
            history = history,
            streak = 1,
            suggestions = emptyList(),
            columns = listOf(
                com.rhys.financetracker.data.repository.BudgetColumn(1, "Sam"),
                com.rhys.financetracker.data.repository.BudgetColumn(2, "Alex"),
            ),
            columnScores = columnScores,
        )
        com.rhys.financetracker.ui.budget.BudgetScoreCard(overview)
        com.rhys.financetracker.ui.budget.BudgetSheet(overview, onLine = {}, onFigure = { _, _ -> })
        com.rhys.financetracker.ui.budget.BudgetGraph(overview.history, month, onMonth = {})
    }

    /**
     * [hold] stops the clock at [advanceMs] rather than letting every
     * animation run to its end — for the intro, which ends by fading away.
     */
    private fun shoot(
        name: String,
        mode: ThemeMode,
        advanceMs: Long = 3_000,
        hold: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        if (hold) compose.mainClock.autoAdvance = false
        compose.setContent {
            FinanceTrackerTheme(themeMode = mode) {
                // As a screen's Scaffold does: the page colour, and text on it.
                androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .testTag(SHOT)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) { content() }
                }
            }
        }
        // Let every chart draw itself in, and every figure count up.
        compose.mainClock.advanceTimeBy(advanceMs)
        if (!hold) compose.waitForIdle()
        // Drawn straight into a picture, then cut to what was drawn.
        val bottom = compose.onNodeWithTag(SHOT).fetchSemanticsNode().boundsInRoot.bottom
        val root = compose.activity.findViewById<ViewGroup>(android.R.id.content)
        val full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(full))
        val shot = Bitmap.createBitmap(full, 0, 0, root.width, minOf(root.height, ceil(bottom).toInt()))
        val dir = File("build/vision-shots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val month = YearMonth.of(2026, 10)
    private val months = (5 downTo 0).map { month.minusMonths(it.toLong()) }

    private val state = DashboardState(
        isLoading = false,
        month = month,
        scope = DashboardScope(personIds = setOf(1L), label = "Rhys"),
        people = listOf(
            PersonEntity(id = 1L, name = "Rhys Evans", colorHex = "#7B61FF"),
            PersonEntity(id = 2L, name = "Hannah", colorHex = "#E0457A"),
        ),
        summary = FinancialSummary(
            totalBalanceMinor = 1_284_37,
            totalSavingsMinor = 6_420_00,
            totalLiabilitiesMinor = -1_309_89,
            netWorthMinor = 6_394_48,
            monthIncomeMinor = 2_186_23,
            monthExpenseMinor = 1_642_18,
            committedRecurringMinor = 412_00,
            savingsInMinor = 200_00,
        ),
        monthlyTrend = months.mapIndexed { i, m ->
            MonthPoint(
                yearMonth = m,
                incomeMinor = listOf(2_150_00L, 2_186_23L, 2_420_00L, 2_186_23L, 2_300_00L, 2_186_23L)[i],
                expenseMinor = listOf(1_980_00L, 2_310_00L, 1_640_00L, 1_890_00L, 2_050_00L, 1_642_18L)[i],
                cardMinor = listOf(240_00L, 410_00L, 180_00L, 320_00L, 290_00L, 210_00L)[i],
                subscriptionsMinor = listOf(38_97L, 38_97L, 43_96L, 43_96L, 43_96L, 43_96L)[i],
            )
        },
    )

    @Composable
    private fun Home() {
        HomeHeader(state, onMenu = {}, onAvatar = {}, onCustomise = {})
        PersonTabs(
            individuals = state.people,
            scope = state.scope,
            onPerson = {},
            onShared = {},
            onChooseShared = {},
        )
        HomeTiles(state, onOpenAccounts = {})
        MonthList(state)
        SectionCard(title = "Income against spending", subtitle = "The last 6 months") {
            MonthTrend(points = state.monthlyTrend, view = BreakdownView.LINE, selected = month)
        }
        SoftBottomBar(currentRoute = Routes.DASHBOARD, onSelect = {})
    }

    @Composable
    private fun Charts() {
        SectionCard(title = "Month by month", subtitle = "Money in against money out") {
            MonthTrend(points = state.monthlyTrend, view = BreakdownView.BARS, selected = month)
        }
        val labels = months.map { com.rhys.financetracker.core.time.DateUtils.monthNameShort(it.monthValue) }
        val colors = FinanceTheme.colors
        SectionCard(title = "Categories over time", subtitle = "The 3 biggest, and subscriptions") {
            TrendLineChart(
                labels = labels,
                series = listOf(
                    LineSeries("Groceries", listOf(330_00L, 360_00L, 650_00L, 140_00L, 330_00L, 210_00L), colors.chartSeries[0]),
                    LineSeries("Fuel", listOf(120_00L, 230_00L, 140_00L, 140_00L, 160_00L, 195_00L), colors.chartSeries[1], dashed = true, marker = MarkerShape.SQUARE),
                    LineSeries("Shopping", listOf(85_00L, 10_00L, 380_00L, 30_00L, 115_00L, 85_00L), colors.chartSeries[2]),
                    LineSeries("Subscriptions", listOf(38_97L, 38_97L, 43_96L, 43_96L, 43_96L, 43_96L), colors.subscriptions),
                ),
            )
        }
        SectionCard(title = "Where it went", subtitle = "October") {
            val slices = listOf(
                ChartEntry("Groceries", 412f, colors.chartSeries[0], "£412.00"),
                ChartEntry("Bills", 380f, colors.chartSeries[1], "£380.00"),
                ChartEntry("Fuel", 195f, colors.chartSeries[2], "£195.00"),
                ChartEntry("Eating out", 142f, colors.chartSeries[3], "£142.00"),
                ChartEntry("Shopping", 85f, colors.chartSeries[4], "£85.00"),
                ChartEntry("Subscriptions", 44f, colors.chartSeries[6], "£44.00"),
            )
            DonutChart(entries = slices, centreValue = "£1,258.00", centreLabel = "spent")
            ChartLegend(entries = slices)
        }
    }

    @Composable
    private fun Progress() {
        // The tabs along the top of Payments.
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.rhys.financetracker.ui.components.PillTab("Everyone", selected = false, onClick = {})
            com.rhys.financetracker.ui.components.PillTab("Rhys", selected = true, onClick = {}, dot = FinanceTheme.colors.tileBlue)
            com.rhys.financetracker.ui.components.PillTab("Hannah", selected = false, onClick = {}, dot = FinanceTheme.colors.tileBlush)
            com.rhys.financetracker.ui.components.PillTab("Joint", selected = false, onClick = {})
        }
        val period = com.rhys.financetracker.domain.report.ProgressSchedule.current(java.time.LocalDate.of(2026, 10, 2))
        val together = com.rhys.financetracker.domain.report.ProgressReporter.build(
            period, "Together", "all",
            now = com.rhys.financetracker.domain.report.ProgressFigures(452_000, 301_500, 40_000, -12_000, mapOf("Eating out" to 9_000, "Groceries" to 52_000)),
            before = com.rhys.financetracker.domain.report.ProgressFigures(452_000, 338_000, 20_000, 6_000, mapOf("Eating out" to 24_000, "Groceries" to 55_000)),
            madeOn = java.time.LocalDate.of(2026, 10, 2),
        )!!
        val hannah = com.rhys.financetracker.domain.report.ProgressReporter.build(
            period, "Hannah", "2",
            now = com.rhys.financetracker.domain.report.ProgressFigures(186_000, 171_000, 0, 9_000, mapOf("Shopping" to 46_000)),
            before = com.rhys.financetracker.domain.report.ProgressFigures(186_000, 139_000, 10_000, 0, mapOf("Shopping" to 14_000)),
            madeOn = java.time.LocalDate.of(2026, 10, 2),
        )!!
        // The receipt screen's "Paid from": whose, then which account.
        val personRhys = PersonEntity(id = 1, name = "Rhys Evans", colorHex = "#1F5FD0")
        val personHannah = PersonEntity(id = 2, name = "Hannah", colorHex = "#B4307A")
        val personJoint = PersonEntity(id = 3, name = "Joint", colorHex = "#888888", isShared = true)
        fun account(id: Long, name: String, type: com.rhys.financetracker.domain.model.AccountType, personId: Long) =
            com.rhys.financetracker.data.local.entity.AccountEntity(id = id, name = name, type = type, personId = personId, colorHex = "#000000")
        com.rhys.financetracker.ui.components.PersonAccountPicker(
            label = "Paid from",
            people = listOf(personRhys, personHannah, personJoint),
            accounts = listOf(
                account(1, "Lloyds Current Account", com.rhys.financetracker.domain.model.AccountType.CURRENT, 1),
                account(3, "Zopa", com.rhys.financetracker.domain.model.AccountType.CREDIT_CARD, 1),
                account(5, "car", com.rhys.financetracker.domain.model.AccountType.LOAN, 1),
                account(2, "Lloyds Current Account", com.rhys.financetracker.domain.model.AccountType.CURRENT, 2),
                account(6, "Nationwide Current Account", com.rhys.financetracker.domain.model.AccountType.CURRENT, 3),
            ),
            selectedId = 1,
            onSelect = {},
        )
        SectionCard(title = together.title, subtitle = "Made 2 Oct") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                com.rhys.financetracker.ui.progress.ReportSummary(together, showTips = true)
                androidx.compose.material3.HorizontalDivider(color = FinanceTheme.colors.cardEdge)
                com.rhys.financetracker.ui.progress.ReportSummary(hannah, showTips = true)
            }
        }
        Spacer(Modifier.height(4.dp))
    }

    /** A tip for something new, an everyday one, the New mark, and a balance with ±. */
    @Composable
    private fun Tips() {
        val book = com.rhys.financetracker.domain.tips.TipBook.ALL
        com.rhys.financetracker.ui.components.TipCardContent(book.first { it.id == "home-left-over" }, onGotIt = {}, onTipsOff = {})
        com.rhys.financetracker.ui.components.TipCardContent(book.first { it.id == "home-add" }, onGotIt = {}, onTipsOff = {})
        SectionCard(title = "Settings") {
            com.rhys.financetracker.ui.settings.SettingsItem(
                title = "Tips & reminders",
                subtitle = "Tips, New marks on what's new, and which pop-ups appear",
                trailing = { com.rhys.financetracker.ui.components.NewMark() },
            )
        }
        com.rhys.financetracker.ui.components.TipCardContent(book.first { it.id == "spending-groups" }, onGotIt = {}, onTipsOff = {})
        SectionCard(title = "Where it went", subtitle = "Tap one to see its payments") {
            com.rhys.financetracker.ui.components.GroupToggle(grouped = true, onChange = {})
            com.rhys.financetracker.ui.components.CategoryBreakdown(
                totals = listOf(
                    com.rhys.financetracker.data.local.projection.CategoryTotal(1, "Food", "#F57C00", 612_40, 41),
                    com.rhys.financetracker.data.local.projection.CategoryTotal(2, "Transport", "#C2185B", 284_10, 12),
                    com.rhys.financetracker.data.local.projection.CategoryTotal(3, "Shopping", "#00695C", 198_75, 9),
                    com.rhys.financetracker.data.local.projection.CategoryTotal(4, "Money", "#546E7A", 64_00, 3),
                ),
                view = com.rhys.financetracker.ui.components.BreakdownView.BARS,
                onOpen = {},
            )
        }
        com.rhys.financetracker.ui.components.AmountField(
            label = "Balance (owed is a minus)",
            value = "-250.00",
            onValueChange = {},
            allowNegative = true,
            supportingText = "£250 owed is −250.00: type 25000, then tap ±.",
        )
    }

    @Composable
    private fun More() {
        val colors = FinanceTheme.colors
        SectionCard(title = "Each month", subtitle = "What each subscription came to") {
            val audible = listOf(899L, 899L, 899L, 899L, 899L, 899L)
            val spotify = listOf(1_199L, 1_199L, 1_199L, 1_199L, 1_199L, 1_199L)
            val uber = listOf(499L, 499L, 499L, 0L, 0L, 0L)
            val claude = listOf(0L, 0L, 1_800L, 1_800L, 1_800L, 1_800L)
            GroupedBarChart(
                groups = months.indices.map { i ->
                    val parts = listOf(
                        ChartEntry("Spotify", spotify[i].toFloat(), colors.chartSeries[0], Money.format(spotify[i])),
                        ChartEntry("Audible", audible[i].toFloat(), colors.chartSeries[1], Money.format(audible[i])),
                        ChartEntry("Claude", claude[i].toFloat(), colors.chartSeries[2], Money.format(claude[i])),
                        ChartEntry("Uber One", uber[i].toFloat(), colors.chartSeries[3], Money.format(uber[i])),
                    )
                    val total = parts.sumOf { it.value.toDouble() }.toFloat()
                    BarGroup(
                        com.rhys.financetracker.core.time.DateUtils.monthNameShort(months[i].monthValue),
                        listOf(ChartEntry("Total", total, colors.chartSeries[0], Money.format(total.toLong()), segments = parts.filter { it.value > 0f })),
                    )
                },
                height = 170.dp,
            )
        }
        SectionCard(title = "Owed at each month end") {
            LineChart(
                points = months.mapIndexed { i, m -> m.toString() to listOf(0L, 130_89L, 180_00L, 96_40L, 241_10L, 130_89L)[i] },
                lineColor = colors.chartCard,
                height = 150.dp,
            )
        }
        SectionCard(title = "Budgets") {
            ProgressBarRow("Groceries", "£412 of £500", 0.82f, colors.chartSeries[0])
            ProgressBarRow("Eating out", "£142 of £120", 1f, colors.chartOut, secondary = "£22 over")
            ProgressBarRow("Fuel", "£195 of £250", 0.78f, colors.chartIn)
        }
        androidx.compose.foundation.layout.Row {
            StatTile(label = "Spent this month", value = "£1,642.18", caption = "£230 less than last month", modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            StatTile(label = "Saved", value = "£200.00", caption = "Put aside", modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
    }
}
