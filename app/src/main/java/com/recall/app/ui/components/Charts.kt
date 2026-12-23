package com.recall.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.recall.app.ui.theme.RecallColors

data class Bar(val label: String, val value: Int)

/** Vertical bars, each with its number above and its label below. */
@Composable
fun BarChart(bars: List<Bar>, modifier: Modifier = Modifier) {
    val fill = MaterialTheme.colorScheme.primary
    val max = bars.maxOfOrNull { it.value }?.coerceAtLeast(1) ?: 1
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bars.forEach { bar ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${bar.value}", style = MaterialTheme.typography.labelMedium)
                Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                    val barHeight = size.height * bar.value / max
                    drawRect(
                        color = fill,
                        topLeft = Offset(size.width * 0.15f, size.height - barHeight),
                        size = Size(size.width * 0.7f, barHeight)
                    )
                }
                Text(
                    text = bar.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** A thin horizontal track filled to [fraction]. */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val fill = RecallColors.Progress
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        drawRect(track)
        drawRect(fill, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height))
    }
}

/** Seven rows by as many columns as needed; values fill top to bottom, then left to right. */
@Composable
fun Heatmap(values: List<Int>, description: String, modifier: Modifier = Modifier) {
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val full = MaterialTheme.colorScheme.primary
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    Canvas(
        modifier
            .fillMaxWidth()
            .height(140.dp)
            .semantics { contentDescription = description }
    ) {
        val columns = (values.size + 6) / 7
        if (columns == 0) return@Canvas
        val gap = 2.dp.toPx()
        val cell = Size(size.width / columns - gap, size.height / 7 - gap)
        values.forEachIndexed { index, value ->
            // Any non-zero day stays clearly distinct from an empty one.
            val color = if (value == 0) empty else lerp(empty, full, 0.35f + 0.65f * value / max)
            drawRect(
                color = color,
                topLeft = Offset((index / 7) * (cell.width + gap), (index % 7) * (cell.height + gap)),
                size = cell
            )
        }
    }
}
