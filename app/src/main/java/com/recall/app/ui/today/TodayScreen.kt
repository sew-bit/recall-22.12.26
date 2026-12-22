package com.recall.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.components.DueRow
import com.recall.app.ui.components.UndoSnackbar
import com.recall.app.ui.components.connectorGuides

@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    onOpenTopic: (String) -> Unit,
    onAddTopic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val pending by viewModel.pendingUndo.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDay()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier.fillMaxSize()) {
        if (!state.loading) {
            Column(Modifier.fillMaxSize()) {
                Text(
                    text = "${state.dueToday} due today · ${state.overdue} overdue · " +
                        "${state.done} done",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (state.treeTotal + state.quickTotal == 0) {
                    EmptyToday(state.overdue, onAddTopic)
                } else {
                    TodayList(state, viewModel, onOpenTopic)
                }
            }
        }
        UndoSnackbar(
            token = pending?.token,
            onUndo = viewModel::undo,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun TodayList(
    state: TodayUiState,
    viewModel: TodayViewModel,
    onOpenTopic: (String) -> Unit
) {
    @Composable
    fun TodayItem(row: TodayRow, depth: Int?) {
        DueRow(
            title = row.title,
            depth = depth,
            isOverdue = row.isOverdue,
            isDone = row.isDone,
            onOpen = { onOpenTopic(row.id) },
            onDone = { viewModel.markDone(row.id) },
            onSnoozeOneDay = { viewModel.snooze(row.id, Snooze.ONE_DAY) },
            onSnoozeThreeDays = { viewModel.snooze(row.id, Snooze.THREE_DAYS) },
            onReset = { viewModel.resetToStage1(row.id) },
            onArchive = { viewModel.archive(row.id) }
        )
    }

    LazyColumn(Modifier.fillMaxSize()) {
        state.tree.forEach { group ->
            item(key = "system:${group.systemId}") { SectionHeader(group.name) }
            itemsIndexed(
                items = group.nodes,
                key = { index, node ->
                    when (node) {
                        is TodayNode.Item -> "row:${node.row.id}"
                        is TodayNode.ParentLabel -> "label:${group.systemId}:$index"
                    }
                }
            ) { _, node ->
                when (node) {
                    is TodayNode.Item -> TodayItem(node.row, node.depth)
                    is TodayNode.ParentLabel -> ParentLabelRow(node.title)
                }
            }
        }
        if (state.treeTotal > Scheduler.DAILY_CAP) {
            item(key = "expand:tree") {
                Expander(state.treeExpanded, state.treeTotal) {
                    viewModel.toggleExpanded(Section.TREE)
                }
            }
        }
        if (state.quick.isNotEmpty()) {
            item(key = "quick-header") { SectionHeader("Quick") }
            items(state.quick, key = { "row:${it.id}" }) { TodayItem(it, null) }
        }
        if (state.quickTotal > Scheduler.DAILY_CAP) {
            item(key = "expand:quick") {
                Expander(state.quickExpanded, state.quickTotal) {
                    viewModel.toggleExpanded(Section.QUICK)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(name: String) {
    Text(
        text = name.uppercase(),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun ParentLabelRow(title: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .connectorGuides(0),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(start = 32.dp, end = 16.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Expander(expanded: Boolean, total: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(start = 8.dp)) {
        Text(if (expanded) "Show less" else "Show all ($total)")
    }
}

@Composable
private fun EmptyToday(overdue: Int, onAddTopic: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Button(onClick = onAddTopic) { Text("Add a topic") }
        if (overdue > 0) {
            Text(
                text = "$overdue overdue",
                modifier = Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
