package com.recall.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.components.DeleteConfirmDialog
import com.recall.app.ui.components.UndoSnackbar
import com.recall.app.ui.components.shortDate
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.sheetBorder

@Composable
fun TopicDetailScreen(
    viewModel: TopicDetailViewModel,
    onEdit: (topicId: String) -> Unit,
    onGone: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val pendingUndo by viewModel.pendingUndo.collectAsState()
    val busy by viewModel.busy.collectAsState()

    val accessibility = LocalAccessibilityManager.current
    val undoWindow = accessibility?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = 5000L,
        containsText = true,
        containsControls = true
    ) ?: 5000L
    SideEffect { viewModel.undoWindowMs = undoWindow }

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

    // As on Today, the snackbar sits below the content so it never covers it.
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val current = state
            if (current is DetailUiState.Content) {
                DetailContent(current, busy, viewModel, onEdit)
            }
        }
        UndoSnackbar(
            token = pendingUndo?.token,
            title = pendingUndo?.title,
            onUndo = viewModel::undo,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DetailContent(
    content: DetailUiState.Content,
    busy: Boolean,
    viewModel: TopicDetailViewModel,
    onEdit: (String) -> Unit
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = content.title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall
                )
                OverflowMenu(
                    content = content,
                    busy = busy,
                    viewModel = viewModel,
                    onEdit = { onEdit(content.id) },
                    onDelete = { confirmDelete = true }
                )
            }
        }

        item(key = "facts") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = content.systemName ?: LibraryIndex.UNTAGGED,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (content.draft) {
                    Text("Draft · not scheduled")
                } else {
                    Text("R${content.rung} · Lapses ${content.lapses}")
                    content.nextDue?.let { due ->
                        Text("Next due ${shortDate(due)}")
                    }
                    if (!content.archived && content.daysOverdue > 0) {
                        Text("Overdue ${content.daysOverdue}d", color = RecallColors.Overdue)
                    } else if (!content.archived && content.daysOverdue == 0L) {
                        Text("Due today")
                    }
                }
                if (content.archived) Text("Archived")
            }
        }

        if (content.archived) {
            item(key = "unarchive") {
                OutlinedButton(onClick = viewModel::unarchive) { Text("Unarchive") }
            }
        } else if (content.draft) {
            item(key = "start") {
                Button(
                    onClick = viewModel::startDay0,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("Start Day 0") }
            }
        } else if (content.canReview) {
            item(key = "review") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.lapse(content.title) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Lapse") }
                    OutlinedButton(
                        onClick = { viewModel.pass(content.title) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Pass") }
                }
            }
        }

        item(key = "history-title") {
            Column {
                HorizontalDivider()
                Text(
                    text = "History (${content.history.size})",
                    modifier = Modifier.padding(top = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
        items(content.history) { row ->
            val action = when (row.action) {
                ReviewAction.DONE -> "Pass"
                ReviewAction.RESET -> "Lapse"
            }
            Text(
                listOfNotNull(shortDate(row.date), row.rung?.let { "R$it" }, action)
                    .joinToString(" · ")
            )
        }
    }
}

@Composable
private fun OverflowMenu(
    content: DetailUiState.Content,
    busy: Boolean,
    viewModel: TopicDetailViewModel,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var open by remember { mutableStateOf(false) }

    val entries = buildList<Triple<String, Boolean, () -> Unit>> {
        add(Triple("Edit", true, onEdit))
        if (!content.draft && !content.archived) {
            val due = content.canReview && !busy
            add(Triple("Snooze 1d", due) { viewModel.snooze(content.title, Snooze.ONE_DAY) })
            add(Triple("Snooze 3d", due) { viewModel.snooze(content.title, Snooze.THREE_DAYS) })
        }
        if (content.archived) {
            add(Triple("Unarchive", true) { viewModel.unarchive() })
        } else {
            add(Triple("Archive", !busy) { viewModel.archive(content.title) })
        }
        add(Triple("Delete", true, onDelete))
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
            entries.forEach { (label, enabled, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    enabled = enabled,
                    onClick = {
                        open = false
                        action()
                    }
                )
            }
        }
    }
}
