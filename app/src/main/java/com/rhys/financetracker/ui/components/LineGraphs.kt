package com.rhys.financetracker.ui.components

import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.sp
import android.graphics.Paint
import android.graphics.RectF
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rhys.financetracker.core.money.Money
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** How a series' points are marked, so two lines never differ by colour alone. */
enum class MarkerShape { CIRCLE, SQUARE }

/** One line on a [TrendLineChart]: a value, in pence, for each label. */
data class LineSeries(
    val name: String,
    val values: List<Long>,
    val color: Color,
    val dashed: Boolean = false,
    val marker: MarkerShape = MarkerShape.CIRCLE,
)

/**
 * A line graph over time: faint gridlines with the amounts up the side,
 * smooth glowing lines that never pass a month's real figure, a gradient
 * fading down from each, a dot where each ends, and the months along the
 * bottom.
 *
 * It draws itself in from left to right. Tap or slide along it to read every
 * line's figure for that month; [onPointClick] hears the tap too. A second
 * line is dashed with square dots, so the two can be told apart without
 * colour, and the last figure on each line is written beside it.
 */
@Composable
fun TrendLineChart(
    labels: List<String>,
    series: List<LineSeries>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    selectedIndex: Int? = null,
    onPointClick: ((Int) -> Unit)? = null,
    /** The key under the graph; a single line is named by its card instead. */
    showLegend: Boolean = series.size > 1,
    /** The card behind the graph, for the ring round each dot. */
    surface: Color = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    val points = labels.size
    if (points < 2 || series.isEmpty() || series.all { line -> line.values.all { it == 0L } }) {
        EmptyChartPlaceholder(modifier, "No figures for this period yet")
        return
    }

    val reduceMotion = rememberReduceMotion()
    val progress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(series) {
        if (reduceMotion) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = 900, easing = FastOutSlowInEasing))
    }
    var touched by remember(labels) { mutableStateOf<Int?>(null) }

    val all = series.flatMap { it.values }
    val ticks = remember(all) { niceTicks(minOf(0L, all.min()), maxOf(0L, all.max())) }
    val low = ticks.first()
    val high = ticks.last()

    val grid = com.rhys.financetracker.ui.theme.FinanceTheme.colors.chartGrid
    val wash = when (series.size) {
        1 -> 0.30f
        2 -> 0.12f
        else -> 0f
    }
    val zero = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val tooltipBack = MaterialTheme.colorScheme.inverseSurface
    val tooltipInk = MaterialTheme.colorScheme.inverseOnSurface
    val highlight = MaterialTheme.colorScheme.primary

    // A short summary — each line's latest figure — rather than every point;
    // the points can each be opened with the actions below. A line that
    // stops (this month so far) isn't read as £0 for the days to come.
    val description = "Line graph, ${labels.first()} to ${labels.last()}. " +
        series.joinToString(". ") { line ->
            val lastIndex = labels.indices.lastOrNull { line.values.getOrNull(it) != null }
            line.name + (lastIndex?.let { ": ${labels[it]} ${Money.format(line.values[it])}" } ?: "")
        } + if (onPointClick != null) ". Use the actions to open a point." else ""

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .semantics {
                    contentDescription = description
                    if (onPointClick != null) {
                        customActions = labels.mapIndexed { index, label ->
                            androidx.compose.ui.semantics.CustomAccessibilityAction("Open $label") { onPointClick(index); true }
                        }
                    }
                }
                .pointerInput(points) {
                    detectTapGestures { tap ->
                        val index = indexAt(tap.x, size.width.toFloat(), points, 44.dp.toPx(), 12.dp.toPx())
                        touched = if (touched == index) null else index
                        onPointClick?.invoke(index)
                    }
                }
                .pointerInput(points) {
                    detectHorizontalDragGestures(
                        onDragEnd = { },
                        onHorizontalDrag = { change, _ ->
                            touched = indexAt(change.position.x, size.width.toFloat(), points, 44.dp.toPx(), 12.dp.toPx())
                        },
                    )
                },
        ) {
            val left = 44.dp.toPx()
            val right = size.width - 12.dp.toPx()
            val top = 14.dp.toPx()
            val bottom = size.height - 24.dp.toPx()
            val plotWidth = right - left
            val stepX = plotWidth / (points - 1)
            fun xAt(i: Int) = left + i * stepX
            fun yAt(v: Long) = bottom - ((v - low).toFloat() / (high - low).coerceAtLeast(1L)) * (bottom - top)

            val labelPaint = Paint().apply {
                isAntiAlias = true
                textSize = 11.sp.toPx()
                color = muted.toArgb()
            }

            // Gridlines and the amounts up the side.
            ticks.forEach { tick ->
                val y = yAt(tick)
                drawLine(
                    color = if (tick == 0L && low < 0L) zero else grid,
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = if (tick == 0L && low < 0L) 1.5.dp.toPx() else 1.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
                labelPaint.textAlign = Paint.Align.RIGHT
                drawContext.canvas.nativeCanvas.drawText(
                    Money.formatCompact(tick),
                    left - 6.dp.toPx(),
                    y + 4.dp.toPx(),
                    labelPaint,
                )
            }
            // Months along the bottom, every one while they fit.
            val every = ceil(points / 12f).toInt().coerceAtLeast(1)
            labelPaint.textAlign = Paint.Align.CENTER
            labels.forEachIndexed { i, label ->
                if (i % every != 0 && i != points - 1) return@forEachIndexed
                val isPicked = i == (touched ?: selectedIndex)
                labelPaint.color = (if (isPicked) highlight else muted).toArgb()
                labelPaint.isFakeBoldText = isPicked
                drawContext.canvas.nativeCanvas.drawText(label, xAt(i), size.height - 6.dp.toPx(), labelPaint)
            }
            labelPaint.isFakeBoldText = false

            // The month picked from outside, as a soft rounded band kept
            // inside the plot.
            selectedIndex?.takeIf { it in 0 until points && touched == null }?.let { i ->
                val half = minOf(stepX / 2f, 22.dp.toPx())
                val from = maxOf(left, xAt(i) - half)
                val to = minOf(right, xAt(i) + half)
                drawRoundRect(
                    color = highlight.copy(alpha = 0.10f),
                    topLeft = Offset(from, top),
                    size = Size(to - from, bottom - top),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()),
                )
            }

            // The lines, drawn in from the left.
            clipRect(left = 0f, top = 0f, right = left + plotWidth * progress.value + 8.dp.toPx(), bottom = size.height) {
                val baseY = yAt(0L.coerceIn(low, high))
                series.forEach { line ->
                    val dots = line.values.take(points).mapIndexed { i, v -> Offset(xAt(i), yAt(v)) }
                    // A wash of the line's colour fading to nothing at the bottom —
                    // fainter with two lines, none with more, so washes never
                    // pile up into mud.
                    if (wash > 0f) {
                        drawPath(
                            path = ChartCurves.area(dots, baseY),
                            brush = Brush.verticalGradient(
                                colors = listOf(line.color.copy(alpha = wash), line.color.copy(alpha = 0f)),
                                startY = top,
                                endY = bottom,
                            ),
                        )
                    }
                    val curve = ChartCurves.path(dots)
                    val dash = if (line.dashed) {
                        PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
                    } else {
                        null
                    }
                    // A soft glow under the line, then the line itself.
                    drawPath(
                        path = curve,
                        color = line.color.copy(alpha = 0.18f),
                        style = Stroke(
                            width = 8.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                            join = androidx.compose.ui.graphics.StrokeJoin.Round,
                            pathEffect = dash,
                        ),
                    )
                    drawPath(
                        path = curve,
                        color = line.color,
                        style = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                            join = androidx.compose.ui.graphics.StrokeJoin.Round,
                            pathEffect = dash,
                        ),
                    )
                }
                // A dot where each line ends, and on the month being read.
                series.forEach { line ->
                    val shown = line.values.take(points)
                    shown.forEachIndexed { i, v ->
                        val picked = i == (touched ?: selectedIndex)
                        if (i == shown.lastIndex || picked || points <= FEW_POINTS) {
                            marker(line, Offset(xAt(i), yAt(v)), surface, big = picked || i == shown.lastIndex)
                        }
                    }
                }
            }

            // The last figure on each line, written beside it — with more
            // than two lines they crowd each other, and tapping reads them.
            if (progress.value >= 1f && touched == null && series.size <= 2) {
                // A line may stop early — this month's, so far — so each is
                // labelled where it ends.
                val ends = series.filter { it.values.isNotEmpty() }
                    .map { it to yAt(it.values.take(points).last()) }
                    .sortedBy { it.second }
                var lastY = -1000f
                labelPaint.color = ink.toArgb()
                labelPaint.textSize = 11.sp.toPx()
                ends.forEach { (line, y) ->
                    val last = line.values.take(points).size - 1
                    val placed = maxOf(y - 9.dp.toPx(), lastY + 13.dp.toPx())
                    lastY = placed
                    // At the right edge the label sits inside it; a line that
                    // stops early has its label just after its last point.
                    val atEdge = last >= points - 1
                    labelPaint.textAlign = if (atEdge) Paint.Align.RIGHT else Paint.Align.LEFT
                    drawContext.canvas.nativeCanvas.drawText(
                        Money.formatCompact(line.values[last]),
                        if (atEdge) right - 8.dp.toPx() else xAt(last) + 6.dp.toPx(),
                        placed.coerceAtLeast(top),
                        labelPaint,
                    )
                }
            }

            // Reading one month: a line down, and every figure in a box.
            touched?.let { i ->
                val x = xAt(i)
                drawLine(
                    color = muted.copy(alpha = 0.6f),
                    start = Offset(x, top),
                    end = Offset(x, bottom),
                    strokeWidth = 1.dp.toPx(),
                )
                tooltip(
                    x = x,
                    top = top,
                    left = left,
                    right = right,
                    title = labels[i],
                    rows = series.filter { i < it.values.size }.map { it to it.values[i] },
                    back = tooltipBack,
                    ink = tooltipInk,
                    surface = surface,
                )
            }
        }
        if (showLegend) {
            Spacer(Modifier.height(6.dp))
            LineLegend(series, surface = surface)
        }
    }
}

/** Names each line with a sample of how it is drawn: solid or dashed, round or square dots. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LineLegend(
    series: List<LineSeries>,
    modifier: Modifier = Modifier,
    surface: Color = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    FlowRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        series.forEach { line ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(modifier = Modifier.size(width = 28.dp, height = 14.dp)) {
                    val y = size.height / 2f
                    drawLine(
                        color = line.color,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 2.5.dp.toPx(),
                        pathEffect = if (line.dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null,
                    )
                    marker(line, Offset(size.width / 2f, y), surface, big = false)
                }
                Spacer(Modifier.width(6.dp))
                Text(line.name, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** A dot with a ring of the card's colour round it, so overlapping lines stay readable. */
private fun DrawScope.marker(line: LineSeries, at: Offset, surface: Color, big: Boolean) {
    val r = (if (big) 5.5.dp else 4.dp).toPx()
    val ring = 2.dp.toPx()
    when (line.marker) {
        MarkerShape.CIRCLE -> {
            // A halo in the line's colour round the big ones.
            if (big) drawCircle(color = line.color.copy(alpha = 0.22f), radius = r + ring + 5.dp.toPx(), center = at)
            drawCircle(color = surface, radius = r + ring, center = at)
            drawCircle(color = line.color, radius = r, center = at)
        }
        MarkerShape.SQUARE -> {
            drawRect(color = surface, topLeft = Offset(at.x - r - ring, at.y - r - ring), size = Size((r + ring) * 2, (r + ring) * 2))
            drawRect(color = line.color, topLeft = Offset(at.x - r, at.y - r), size = Size(r * 2, r * 2))
        }
    }
}

/** The box of figures shown while a month is being read. */
private fun DrawScope.tooltip(
    x: Float,
    top: Float,
    left: Float,
    right: Float,
    title: String,
    rows: List<Pair<LineSeries, Long>>,
    back: Color,
    ink: Color,
    surface: Color,
) {
    val paint = Paint().apply {
        isAntiAlias = true
        textSize = 12.sp.toPx()
        color = ink.toArgb()
    }
    val lines = rows.map { (line, value) -> line to "${line.name}  ${Money.format(value)}" }
    val pad = 8.dp.toPx()
    val swatch = 10.dp.toPx()
    val lineHeight = 17.dp.toPx()
    val width = (listOf(paint.measureText(title)) + lines.map { paint.measureText(it.second) + swatch + 6.dp.toPx() })
        .max() + pad * 2
    val height = lineHeight * (lines.size + 1) + pad
    val boxLeft = if (x + 10.dp.toPx() + width <= right) x + 10.dp.toPx() else x - 10.dp.toPx() - width
    val box = Rect(boxLeft.coerceAtLeast(left), top, boxLeft.coerceAtLeast(left) + width, top + height)
    drawContext.canvas.nativeCanvas.drawRoundRect(
        RectF(box.left, box.top, box.right, box.bottom),
        12.dp.toPx(),
        12.dp.toPx(),
        Paint().apply { isAntiAlias = true; color = back.toArgb() },
    )
    paint.isFakeBoldText = true
    drawContext.canvas.nativeCanvas.drawText(title, box.left + pad, box.top + lineHeight, paint)
    paint.isFakeBoldText = false
    lines.forEachIndexed { i, (line, text) ->
        val baseline = box.top + lineHeight * (i + 2)
        marker(line, Offset(box.left + pad + swatch / 2f, baseline - 4.dp.toPx()), back, big = false)
        drawContext.canvas.nativeCanvas.drawText(text, box.left + pad + swatch + 6.dp.toPx(), baseline, paint)
    }
}

/** Which point a tap at [x] is nearest, for a plot [left] in from one side and [rightPad] from the other. */
private fun indexAt(x: Float, width: Float, points: Int, left: Float, rightPad: Float): Int {
    val plot = (width - left - rightPad).coerceAtLeast(1f)
    return (((x - left) / plot) * (points - 1)).roundToInt().coerceIn(0, points - 1)
}

/** With this few months every one has its dot; with more, only the ends and the month being read. */
private const val FEW_POINTS = 3

/**
 * Round gridline values, in pence, covering [min] to [max]: steps of 1, 2,
 * 2.5 or 5 times a power of ten, about four of them.
 */
internal fun niceTicks(min: Long, max: Long, count: Int = 4): List<Long> {
    if (max <= min) return listOf(min, min + 100L)
    val rough = (max - min).toDouble() / count
    val magnitude = 10.0.pow(floor(log10(rough)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * magnitude }.first { it >= rough }
    val lo = floor(min / step) * step
    val hi = ceil(max / step) * step
    val ticks = mutableListOf<Long>()
    var t = lo
    while (t <= hi + step / 2) {
        ticks += t.roundToLong()
        t += step
    }
    return ticks
}

private fun Double.roundToLong(): Long = kotlin.math.round(this).toLong()

/**
 * True when the phone's animations are switched off (Settings → Accessibility
 * → Remove animations), so charts and the intro appear at once.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}
