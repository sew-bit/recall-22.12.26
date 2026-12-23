package com.recall.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.sheetBorder

/** Vertical connector lines: one per indent level. A null depth draws none. */
@Composable
fun Modifier.connectorGuides(depth: Int?): Modifier {
    if (depth == null) return this
    val color = MaterialTheme.colorScheme.outlineVariant
    return drawBehind {
        for (level in 0..depth) {
            val x = (20 + level * 16).dp.toPx()
            drawLine(color, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
        }
    }
}

/** depth: 0 topic, 1 subtopic, null for the flat Quick section. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DueRow(
    title: String,
    depth: Int?,
    isOverdue: Boolean,
    isDone: Boolean,
    onOpen: () -> Unit,
    onDone: () -> Unit,
    onSnoozeOneDay: () -> Unit,
    onSnoozeThreeDays: () -> Unit,
    onReset: () -> Unit,
    onArchive: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }
    val startPadding = if (depth == null) 16.dp else (32 + depth * 16).dp

    Box(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .connectorGuides(depth),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .combinedClickable(
                        onClick = onOpen,
                        onLongClick = { menuOpen = true },
                        onLongClickLabel = "Show actions"
                    )
                    .padding(start = startPadding, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isDone) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                if (isOverdue) {
                    Text(
                        text = "Overdue",
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = RecallColors.Overdue
                    )
                }
            }
            CircleCheckbox(
                checked = isDone,
                title = title,
                onCheck = onDone,
                modifier = Modifier.padding(end = 8.dp)
            )
        }

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            modifier = Modifier.sheetBorder(MaterialTheme.shapes.extraSmall)
        ) {
            fun select(action: () -> Unit): () -> Unit = {
                menuOpen = false
                action()
            }
            DropdownMenuItem(
                text = { Text("Snooze 1d") },
                onClick = select(onSnoozeOneDay),
                enabled = !isDone
            )
            DropdownMenuItem(
                text = { Text("Snooze 3d") },
                onClick = select(onSnoozeThreeDays),
                enabled = !isDone
            )
            DropdownMenuItem(text = { Text("Reset to Stage 1") }, onClick = select(onReset))
            DropdownMenuItem(text = { Text("Archive") }, onClick = select(onArchive))
        }
    }
}

@Composable
private fun CircleCheckbox(
    checked: Boolean,
    title: String,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier
) {
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val fill = MaterialTheme.colorScheme.onSurfaceVariant // only done rows are filled
    val tick = MaterialTheme.colorScheme.onPrimary

    Box(
        modifier = modifier
            .size(48.dp)
            .toggleable(
                value = checked,
                enabled = !checked,
                role = Role.Checkbox,
                onValueChange = { onCheck() }
            )
            .semantics { contentDescription = "Done: $title" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(24.dp)) {
            val radius = size.minDimension / 2
            if (checked) {
                drawCircle(fill, radius)
                val width = 2.dp.toPx()
                val bend = Offset(size.width * 0.43f, size.height * 0.68f)
                drawLine(
                    tick, Offset(size.width * 0.26f, size.height * 0.51f), bend,
                    width, StrokeCap.Round
                )
                drawLine(
                    tick, bend, Offset(size.width * 0.75f, size.height * 0.35f),
                    width, StrokeCap.Round
                )
            } else {
                val width = 2.dp.toPx()
                drawCircle(outline, radius - width / 2, style = Stroke(width))
            }
        }
    }
}
