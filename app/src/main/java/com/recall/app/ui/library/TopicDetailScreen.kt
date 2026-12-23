package com.recall.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.components.DeleteBlockedDialog
import com.recall.app.ui.components.DeleteConfirmDialog
import com.recall.app.ui.components.UndoSnackbar
import com.recall.app.ui.theme.sheetBorder
import java.time.format.DateTimeFormatter
import java.util.Locale

private val historyDate: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

@Composable
fun TopicDetailScreen(
    viewModel: TopicDetailViewModel,
    onOpenTopic: (topicId: String) -> Unit,
    onAddSubtopic: (parentId: String) -> Unit,
    onGone: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val pendingUndo by viewModel.pendingUndo.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDay()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state is DetailUiState.Gone) {
        if (state is DetailUiState.Gone) onGone()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val current = state
        if (current is DetailUiState.Content) {
            DetailContent(current, viewModel, onOpenTopic, onAddSubtopic)
        }
        UndoSnackbar(
            token = pendingUndo?.token,
            onUndo = viewModel::undo,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun DetailContent(
    content: DetailUiState.Content,
    viewModel: TopicDetailViewModel,
    onOpenTopic: (String) -> Unit,
    onAddSubtopic: (String) -> Unit
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    if (confirmDelete) {
        DeleteConfirmDialog(
            name = content.title,
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false }
        )
    }
    content.deleteBlocked?.let { blocked ->
        DeleteBlockedDialog(blocked, onDismiss = viewModel::clearDeleteBlocked)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = content.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall
            )
            if (!content.archived) {
                Checkbox(
                    checked = false,
                    onCheckedChange = { viewModel.markDone() },
                    enabled = content.canReview,
                    modifier = Modifier.semantics { contentDescription = "Done" }
                )
                OverflowMenu(
                    canReview = content.canReview,
                    viewModel = viewModel,
                    onDelete = { confirmDelete = true }
                )
            }
        }

        if (content.path.isNotEmpty()) {
            Text(
                text = content.path.joinToString(" › "),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val status = when {
            content.archived -> "Archived"
            content.nextInDays <= 0 -> "due now"
            else -> "next in ${content.nextInDays}d"
        }
        Text("Stage ${content.stage}/5 · $status")
        Text("Repetitions: ${content.repetitions}")
        content.note?.let { Text(it) }

        if (content.archived) {
            OutlinedButton(onClick = viewModel::unarchive) { Text("Unarchive") }
        }
        if (content.canAddSubtopic) {
            OutlinedButton(onClick = { onAddSubtopic(content.id) }) { Text("+ Add subtopic") }
        }

        if (content.linkedQuick.isNotEmpty()) {
            Text("Linked quick items", style = MaterialTheme.typography.titleMedium)
            content.linkedQuick.forEach { quick ->
                Text(
                    text = quick.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenTopic(quick.id) }
                        .padding(vertical = 12.dp)
                )
            }
        }

        Text("History (${content.historyTotal} total)", style = MaterialTheme.typography.titleMedium)
        content.history.forEach { row ->
            val action = when (row.action) {
                ReviewAction.DONE -> "Done"
                ReviewAction.RESET -> "Reset"
            }
            Text(
                listOfNotNull(
                    historyDate.format(row.date),
                    row.stage?.let { "Stage $it" },
                    action
                ).joinToString(" · ")
            )
        }
    }
}

@Composable
private fun OverflowMenu(
    canReview: Boolean,
    viewModel: TopicDetailViewModel,
    onDelete: () -> Unit
) {
    var open by remember { mutableStateOf(false) }

    fun choose(action: () -> Unit) {
        open = false
        action()
    }

    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.sheetBorder(MaterialTheme.shapes.extraSmall)
        ) {
            DropdownMenuItem(
                text = { Text("Snooze 1d") },
                enabled = canReview,
                onClick = { choose { viewModel.snooze(Snooze.ONE_DAY) } }
            )
            DropdownMenuItem(
                text = { Text("Snooze 3d") },
                enabled = canReview,
                onClick = { choose { viewModel.snooze(Snooze.THREE_DAYS) } }
            )
            DropdownMenuItem(
                text = { Text("Reset to Stage 1") },
                onClick = { choose { viewModel.resetToStage1() } }
            )
            DropdownMenuItem(
                text = { Text("Archive") },
                onClick = { choose { viewModel.archive() } }
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                onClick = { choose(onDelete) }
            )
        }
    }
}
