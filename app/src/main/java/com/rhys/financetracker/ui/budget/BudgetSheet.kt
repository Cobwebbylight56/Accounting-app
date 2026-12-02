package com.rhys.financetracker.ui.budget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rhys.financetracker.core.money.Money
import com.rhys.financetracker.data.repository.BudgetColumn
import com.rhys.financetracker.data.repository.BudgetLineView
import com.rhys.financetracker.data.repository.BudgetOverview
import com.rhys.financetracker.domain.budget.BudgetSource
import com.rhys.financetracker.domain.budget.Grade
import com.rhys.financetracker.domain.budget.LineGoal
import com.rhys.financetracker.domain.budget.LineStatus
import com.rhys.financetracker.domain.budget.MonthScore
import com.rhys.financetracker.ui.components.BarGroup
import com.rhys.financetracker.ui.components.ChartEntry
import com.rhys.financetracker.ui.components.GroupedBarChart
import com.rhys.financetracker.ui.components.SectionCard
import com.rhys.financetracker.ui.theme.FinanceTheme
import java.time.format.TextStyle
import java.util.Locale

/**
 * The budget laid out like the household spreadsheet: a row for each line,
 * a column for each person and one for the total. Each cell is what was
 * spent, with the budget under it, coloured by how it's going and marked
 * with a symbol, so the colour isn't the only way to tell. A line's name
 * opens it; a figure shows the payments behind it.
 */
@Composable
internal fun BudgetSheet(
    overview: BudgetOverview,
    onLine: (BudgetLineView) -> Unit,
    onFigure: (BudgetLineView, BudgetColumn?) -> Unit,
) {
    val columns = overview.columns
    val groups = listOf(
        "Limits" to overview.lines.filter { !it.line.isAim && !it.line.isPutAside },
        "Aims" to overview.lines.filter { it.line.isAim && !it.line.isPutAside },
        "Putting aside" to overview.lines.filter { it.line.isPutAside },
    ).filter { it.second.isNotEmpty() }
    // Wider columns as the phone's text gets bigger, so figures aren't cut off.
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    val nameWidth = NAME_WIDTH * scale
    val personWidth = PERSON_WIDTH * scale
    val totalWidth = TOTAL_WIDTH * scale
    val month = overview.month.month.getDisplayName(TextStyle.FULL, Locale.UK)

    SectionCard(
        title = "The sheet",
        subtitle = buildString {
            append("Spent, with the budget under it.")
            if (columns.isNotEmpty() && overview.splitJoint) append(" Joint spending is shared between you.")
            append(" Tap a line to change it, or a figure to see what's in it.")
        },
    ) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            // Headings: the people, then everyone together.
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeaderCell("", nameWidth, TextAlign.Start)
                columns.forEach { HeaderCell(it.name, personWidth) }
                HeaderCell(if (columns.isEmpty()) "Amount" else "Total", totalWidth)
            }
            HorizontalDivider(color = FinanceTheme.colors.cardEdge)
            groups.forEach { (title, lines) ->
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp).semantics { heading() },
                )
                lines.forEach { view ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Column(
                            Modifier
                                .width(nameWidth)
                                .heightIn(min = 48.dp)
                                .clickable(onClickLabel = "change ${view.line.name}") { onLine(view) }
                                .padding(end = 6.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                view.line.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            when {
                                view.countsLabel == null ->
                                    Text("Choose what counts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                view.result.source == BudgetSource.THIS_MONTH_ONLY ->
                                    Text("Set for $month", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                view.result.source == BudgetSource.AVERAGE ->
                                    Text("Follows the average", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        view.cells.forEachIndexed { index, cell ->
                            val column = columns.getOrNull(index)
                            FigureCell(
                                spent = cell.actualMinor,
                                budget = cell.budgetMinor,
                                status = cell.status,
                                width = personWidth,
                                description = "${column?.name.orEmpty()}, ${view.line.name}: ${spokenFigures(cell.actualMinor, cell.budgetMinor, cell.status)}",
                                clickLabel = "see ${column?.name.orEmpty()}'s payments",
                                onClick = { onFigure(view, column) },
                            )
                        }
                        FigureCell(
                            spent = view.result.actualMinor,
                            budget = view.result.budgetMinor,
                            status = view.result.status,
                            width = totalWidth,
                            bold = true,
                            description = "${view.line.name}, ${if (columns.isEmpty()) "" else "total, "}${spokenFigures(view.result.actualMinor, view.result.budgetMinor, view.result.status)}",
                            clickLabel = "see the payments",
                            onClick = { onFigure(view, null) },
                        )
                    }
                }
            }
            HorizontalDivider(color = FinanceTheme.colors.cardEdge, modifier = Modifier.padding(top = 6.dp))
            // Spending added up, as the sheet's "spent" row.
            val spending = overview.lines.filter { it.result.plan.goal == LineGoal.SPEND_AT_MOST }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                Text("Spent", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(nameWidth))
                // Each of you judged as the whole is: over in total but within
                // what the aims allow still counts.
                columns.forEachIndexed { c, column ->
                    val theirs = overview.columnScores.getOrNull(c)
                    val spent = theirs?.spentMinor ?: spending.sumOf { it.cells.getOrNull(c)?.actualMinor ?: 0L }
                    val budget = theirs?.budgetMinor ?: spending.sumOf { it.cells.getOrNull(c)?.budgetMinor ?: 0L }
                    val status = theirs?.let(::spentStatus) ?: if (spent <= budget) LineStatus.UNDER else LineStatus.OVER
                    FigureCell(
                        spent, budget, status, personWidth, bold = true,
                        description = "${column.name}, all spending: ${spokenFigures(spent, budget, status)}",
                    )
                }
                val totalStatus = spentStatus(overview.score)
                FigureCell(
                    overview.score.spentMinor, overview.score.budgetMinor, totalStatus, totalWidth, bold = true,
                    description = "All spending: ${spokenFigures(overview.score.spentMinor, overview.score.budgetMinor, totalStatus)}",
                )
            }
            // How well each of you kept to it.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                Text("Score", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(nameWidth))
                overview.columnScores.forEachIndexed { c, score -> ScoreCell(score, personWidth, columns.getOrNull(c)?.name) }
                ScoreCell(overview.score, totalWidth, if (columns.isEmpty()) null else "Everyone")
            }
        }
        // What the marks mean, for anyone who can't tell the colours apart.
        val shown = overview.lines.flatMap { view -> view.cells.map { it.status } + view.result.status }.toSet()
        val key = listOfNotNull(
            "✓ reached".takeIf { LineStatus.MET in shown },
            "≈ a little over an aim, still counts".takeIf { LineStatus.ABOUT_RIGHT in shown },
            "△ over an aim".takeIf { LineStatus.OVER_AIM in shown },
            "▲ over a limit".takeIf { LineStatus.OVER in shown },
            "▼ short of what to put aside".takeIf { LineStatus.SHORT in shown },
        )
        if (key.isNotEmpty()) {
            Text(
                key.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun HeaderCell(text: String, width: Dp, align: TextAlign = TextAlign.End) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width).padding(vertical = 6.dp).semantics { heading() },
    )
}

@Composable
private fun FigureCell(
    spent: Long,
    budget: Long,
    status: LineStatus,
    width: Dp,
    bold: Boolean = false,
    /** Read out in place of the figures: who, what, and how it's going in words. */
    description: String,
    clickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val tappable = if (onClick == null) Modifier else Modifier.clickable(onClickLabel = clickLabel, onClick = onClick)
    Column(
        tappable
            .clearAndSetSemantics { contentDescription = description }
            .width(width)
            .heightIn(min = 48.dp)
            .padding(start = 4.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            whole(spent) + symbolOf(status),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            color = sheetColour(status),
            maxLines = 1,
        )
        Text(
            if (budget > 0) "of ${whole(budget)}" else "—",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun ScoreCell(score: MonthScore, width: Dp, who: String?) {
    val said = score.percent?.let { "$it% — ${score.grade?.label.orEmpty()}" } ?: "nothing to score"
    Text(
        score.percent?.let { "$it%" } ?: "—",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Bold,
        color = gradeColourOf(score.grade),
        textAlign = TextAlign.End,
        modifier = Modifier.width(width).clearAndSetSemantics {
            contentDescription = (who?.let { "$it's score: " } ?: "Score: ") + said
        },
    )
}

/**
 * Month by month: what was budgeted and what was spent, the months that
 * went over marked. Tapping a month shows it.
 */
@Composable
internal fun BudgetGraph(history: List<MonthScore>, selected: java.time.YearMonth, onMonth: (java.time.YearMonth) -> Unit) {
    val months = history.reversed()
    val colors = FinanceTheme.colors
    val budgetColour = MaterialTheme.colorScheme.outline
    SectionCard(title = "Month by month", subtitle = "Budget beside what was spent; red went over. Tap a month to see it.") {
        GroupedBarChart(
            groups = months.map { score ->
                BarGroup(
                    score.month.month.getDisplayName(TextStyle.SHORT, Locale.UK),
                    listOf(
                        ChartEntry("Budget", score.budgetMinor.toFloat(), budgetColour, Money.format(score.budgetMinor)),
                        ChartEntry(
                            if (score.inProgress) "Spent so far" else "Spent",
                            score.spentMinor.toFloat(),
                            if (score.wentOver) colors.chartOut else colors.chartIn,
                            Money.format(score.spentMinor) + if (score.wentOver) ", went over" else "",
                        ),
                    ),
                )
            },
            height = 170.dp,
            selectedIndex = months.indexOfFirst { it.month == selected }.takeIf { it >= 0 },
            onGroupClick = { index -> months.getOrNull(index)?.let { onMonth(it.month) } },
        )
        months.firstOrNull { it.month == selected }?.let { score ->
            Text(
                "${score.month.month.getDisplayName(TextStyle.FULL, Locale.UK)}${if (score.inProgress) " so far" else ""}: " +
                    "${Money.format(score.spentMinor)} spent of ${Money.format(score.budgetMinor)}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
        val over = months.filter { !it.inProgress && it.wentOver }
        Text(
            if (over.isEmpty()) {
                "Within budget every month shown."
            } else {
                "Went over in " + over.joinToString(", ") { it.month.month.getDisplayName(TextStyle.FULL, Locale.UK) } + "."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (over.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else colors.negative,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}

/** How a month's spending as a whole went: over only by more than the aims allow. */
private fun spentStatus(score: MonthScore): LineStatus = when {
    score.wentOver -> LineStatus.OVER
    score.leftMinor < 0 -> LineStatus.ABOUT_RIGHT
    else -> LineStatus.UNDER
}

/** "£120 spent of £150 — under budget", as a screen reader says a cell. */
internal fun spokenFigures(spent: Long, budget: Long, status: LineStatus): String =
    "${Money.format(spent)} " + (if (budget > 0) "spent of ${Money.format(budget)}" else "spent, no budget") + " — " + statusWords(status)

/** How a line is going, in words. */
internal fun statusWords(status: LineStatus): String = when (status) {
    LineStatus.UNDER -> "within budget"
    LineStatus.ABOUT_RIGHT -> "a little over the aim, still counts"
    LineStatus.OVER_AIM -> "over the aim"
    LineStatus.OVER -> "over the limit"
    LineStatus.MET -> "reached"
    LineStatus.NOT_YET -> "not reached yet"
    LineStatus.SHORT -> "short"
    LineStatus.NO_BUDGET -> "not scored"
}

/** A mark beside the figure, so how it's going doesn't rest on colour alone. */
private fun symbolOf(status: LineStatus): String = when (status) {
    LineStatus.MET -> " ✓"
    LineStatus.ABOUT_RIGHT -> " ≈"
    LineStatus.OVER_AIM -> " △"
    LineStatus.OVER -> " ▲"
    LineStatus.SHORT -> " ▼"
    LineStatus.UNDER, LineStatus.NOT_YET, LineStatus.NO_BUDGET -> ""
}

/** "£1,234": whole pounds, as a sheet shows them. */
private fun whole(minor: Long): String =
    (if (minor < 0) "−£" else "£") + String.format(Locale.UK, "%,d", Math.round(kotlin.math.abs(minor) / 100.0))

/** Green kept to, amber going over an aim or not there yet, red broken — from the theme, for contrast in light and dark. */
@Composable
internal fun sheetColour(status: LineStatus): Color = when (status) {
    LineStatus.UNDER, LineStatus.MET, LineStatus.ABOUT_RIGHT -> FinanceTheme.colors.positive
    LineStatus.OVER_AIM, LineStatus.NOT_YET -> FinanceTheme.colors.warning
    LineStatus.OVER, LineStatus.SHORT -> FinanceTheme.colors.negative
    LineStatus.NO_BUDGET -> MaterialTheme.colorScheme.onSurface
}

@Composable
internal fun gradeColourOf(grade: Grade?): Color = when (grade) {
    Grade.EXCELLENT, Grade.GOOD -> FinanceTheme.colors.positive
    Grade.GETTING_THERE -> FinanceTheme.colors.warning
    Grade.NEEDS_WORK -> FinanceTheme.colors.negative
    null -> MaterialTheme.colorScheme.onSurfaceVariant
}

// Fit a 360dp phone at the usual text size; wider as the text grows.
private val NAME_WIDTH = 96.dp
private val PERSON_WIDTH = 74.dp
private val TOTAL_WIDTH = 80.dp
