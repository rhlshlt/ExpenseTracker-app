package io.github.rhlshlt.expensetracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.chartCeiling
import io.github.rhlshlt.expensetracker.domain.compactRupees

/** Checked to stay distinct for colour-blind readers and against the background, in both themes. */
object ChartColors {
    val income: Color
        @Composable @ReadOnlyComposable get() = if (isDark()) Color(0xFF2FA698) else Color(0xFF00897B)
    val spending: Color
        @Composable @ReadOnlyComposable get() = if (isDark()) Color(0xFFD9772F) else Color(0xFFD2691E)

    @Composable
    @ReadOnlyComposable
    private fun isDark() = MaterialTheme.colorScheme.surface.luminance() < 0.5f
}

/** One position on the horizontal axis. A null [label] leaves the axis empty there. */
class ChartColumn(val label: String?, val paise: List<Long>)

/**
 * Upright bars on one scale.
 *
 * The caller shows the selected values as text, and [description] summarises the chart for screen
 * readers.
 */
@Composable
fun ColumnChart(
    columns: List<ChartColumn>,
    colors: List<Color>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 180.dp,
) {
    ChartFrame(
        highest = columns.maxOfOrNull { it.paise.max() } ?: 0,
        labels = columns.map { it.label },
        selected = selected,
        onSelect = onSelect,
        description = description,
        modifier = modifier.height(height),
    ) { area ->
        columns.forEachIndexed { index, column ->
            val gap = 2.dp.toPx()
            val count = column.paise.size
            val barWidth = ((area.slot * 0.7f - gap * (count - 1)) / count).coerceAtMost(20.dp.toPx())
            val start = area.middle(index) - (barWidth * count + gap * (count - 1)) / 2
            column.paise.forEachIndexed { series, paise ->
                // A refund can make a day negative. There is nothing to draw below the line for that.
                if (paise > 0) drawBar(colors[series], start + (barWidth + gap) * series, area.y(paise), barWidth, area.bottom)
            }
        }
    }
}

/** Where a chart draws its values: right of the scale and above the labels. */
internal class ChartArea(
    private val left: Float,
    private val top: Float,
    val bottom: Float,
    val slot: Float,
    private val ceiling: Long,
) {
    fun middle(index: Int): Float = left + slot * (index + 0.5f)

    fun y(paise: Long): Float = bottom - (bottom - top) * (paise.coerceAtLeast(0).toFloat() / ceiling)
}

/**
 * The scale, lines and labels around a chart. Tapping anywhere above or below a value selects its
 * position, so narrow ones are still easy to hit. A null label leaves the axis empty there.
 */
@Composable
internal fun ChartFrame(
    highest: Long,
    labels: List<String?>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    drawValues: DrawScope.(ChartArea) -> Unit,
) {
    val ceiling = chartCeiling(highest)
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val scale = listOf(ceiling, ceiling / 2, 0L).map { measurer.measure(compactRupees(it), labelStyle) }
    val gutter = scale.maxOf { it.size.width }
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    val currentOnSelect by rememberUpdatedState(onSelect)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                role = Role.Image
                contentDescription = description
            }
            .pointerInput(labels.size, gutter) {
                detectTapGestures { position ->
                    val left = gutter + 8.dp.toPx()
                    val index = ((position.x - left) / (size.width - left) * labels.size).toInt()
                    if (position.x >= left && index in labels.indices) currentOnSelect(index)
                }
            },
    ) {
        val textHeight = scale.first().size.height.toFloat()
        val left = gutter + 8.dp.toPx()
        val top = textHeight / 2
        val bottom = size.height - textHeight - 6.dp.toPx()
        val slot = (size.width - left) / labels.size
        val area = ChartArea(left, top, bottom, slot, ceiling)

        if (selected != null && selected in labels.indices) {
            drawRect(highlight, Offset(left + slot * selected, 0f), Size(slot, size.height))
        }
        scale.forEachIndexed { index, text ->
            val y = top + (bottom - top) * index / scale.lastIndex
            drawLine(lineColor, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
            drawText(text, topLeft = Offset(gutter - text.size.width.toFloat(), y - textHeight / 2))
        }
        drawValues(area)
        labels.forEachIndexed { index, label ->
            if (label != null) {
                val text = measurer.measure(label, labelStyle)
                val x = area.middle(index) - text.size.width / 2
                drawText(text, topLeft = Offset(x.coerceIn(left, size.width - text.size.width), size.height - textHeight))
            }
        }
    }
}

/** Rounded at the top and square on the base line. */
private fun DrawScope.drawBar(color: Color, x: Float, top: Float, width: Float, bottom: Float) {
    val visibleTop = top.coerceAtMost(bottom - 2.dp.toPx()) // a small amount must not look like nothing
    val corner = CornerRadius(minOf(4.dp.toPx(), width / 2, bottom - visibleTop))
    val bar = RoundRect(Rect(x, visibleTop, x + width, bottom), topLeft = corner, topRight = corner)
    drawPath(Path().apply { addRoundRect(bar) }, color)
}
