package io.github.rhlshlt.expensetracker.ui

import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** One amount for each position, from the left. It may end before the chart does. */
class ChartLine(val paise: List<Long>, val color: Color, val isDotted: Boolean = false)

/**
 * Lines on one scale, the most important one last so that it is on top. As with [ColumnChart], the
 * caller shows the selected values as text.
 */
@Composable
fun LineChart(
    lines: List<ChartLine>,
    labels: List<String?>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
) {
    val background = MaterialTheme.colorScheme.surface
    ChartFrame(
        highest = lines.maxOfOrNull { it.paise.maxOrNull() ?: 0 } ?: 0,
        labels = labels,
        selected = selected,
        onSelect = onSelect,
        description = description,
        modifier = modifier.height(180.dp),
    ) { area ->
        for (line in lines) {
            val points = line.paise.take(labels.size).mapIndexed { index, paise -> Offset(area.middle(index), area.y(paise)) }
            val path = Path()
            points.forEachIndexed { index, point -> if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y) }
            drawPath(
                path = path,
                color = line.color,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = if (line.isDotted) PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 5.dp.toPx())) else null,
                ),
            )
            points.getOrNull(selected ?: points.lastIndex)?.let { point ->
                drawCircle(background, 6.dp.toPx(), point)
                drawCircle(line.color, 4.dp.toPx(), point)
            }
        }
    }
}
