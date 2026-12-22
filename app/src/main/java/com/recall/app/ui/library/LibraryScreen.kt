package com.recall.app.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.recall.app.data.SystemCounts
import com.recall.app.data.TopicEntity
import com.recall.app.scheduler.Kind
import com.recall.app.ui.components.DeleteBlockedDialog
import com.recall.app.ui.components.DeleteConfirmDialog

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenView: (view: LibraryView, id: String?) -> Unit,
    onOpenDetail: (topicId: String) -> Unit,
    onAdd: (kind: Kind?, systemId: String?, parentId: String?) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    // Held locally so typing never waits on the database flow.
    var query by rememberSaveable { mutableStateOf("") }
    val form by viewModel.form.collectAsState()
    var systemToDelete by remember { mutableStateOf<SystemCounts?>(null) }

    systemToDelete?.let { system ->
        DeleteConfirmDialog(
            name = system.name,
            onConfirm = {
                viewModel.deleteSystem(system.id)
                systemToDelete = null
            },
            onDismiss = { systemToDelete = null }
        )
    }
    form.deleteBlocked?.let { blocked ->
        DeleteBlockedDialog(blocked, onDismiss = viewModel::clearDeleteBlocked)
    }

    val onAddClick: (() -> Unit)? = when (state.view) {
        LibraryView.ROOT -> {
            { onAdd(null, null, null) }
        }
        LibraryView.SYSTEM -> state.contextSystemId?.let { systemId ->
            { onAdd(Kind.TOPIC, systemId, null) }
        }
        LibraryView.TOPIC -> state.contextSystemId?.let { systemId ->
            { onAdd(Kind.SUBTOPIC, systemId, viewModel.contextId) }
        }
        LibraryView.QUICK -> {
            { onAdd(Kind.QUICK, null, null) }
        }
        LibraryView.ARCHIVED -> null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (state.view == LibraryView.ROOT) {
                SearchBar(
                    query = query,
                    onQueryChange = {
                        query = it
                        viewModel.setQuery(it)
                    }
                )
            } else {
                Heading(
                    title = state.title.orEmpty(),
                    onDetails = viewModel.contextId
                        ?.takeIf { state.view == LibraryView.TOPIC }
                        ?.let { id -> { onOpenDetail(id) } }
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 88.dp) // keeps rows clear of the add button
            ) {
                when {
                    state.view == LibraryView.ROOT && query.isNotBlank() -> {
                        items(state.results, key = { it.id }) { topic ->
                            TopicRow(topic, onClick = { onOpenDetail(topic.id) })
                        }
                    }
                    state.view == LibraryView.ROOT -> {
                        items(state.systems, key = { it.id }) { system ->
                            EntryRow(
                                text = systemLabel(system),
                                onClick = { onOpenView(LibraryView.SYSTEM, system.id) },
                                onLongClick = { systemToDelete = system }
                            )
                        }
                        item(key = "entry-quick") {
                            EntryRow("Quick items", onClick = { onOpenView(LibraryView.QUICK, null) })
                        }
                        item(key = "entry-archived") {
                            EntryRow("Archived", onClick = { onOpenView(LibraryView.ARCHIVED, null) })
                        }
                    }
                    else -> {
                        items(state.topics, key = { it.id }) { topic ->
                            TopicRow(
                                topic = topic,
                                onClick = {
                                    if (topic.id in state.parentIds) {
                                        onOpenView(LibraryView.TOPIC, topic.id)
                                    } else {
                                        onOpenDetail(topic.id)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        if (onAddClick != null) {
            FloatingActionButton(
                onClick = onAddClick,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add")
            }
        }
    }
}

@Composable
private fun SearchBar(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        singleLine = true,
        placeholder = { Text("Search") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                }
            }
        }
    )
}

@Composable
private fun Heading(title: String, onDetails: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge
        )
        if (onDetails != null) {
            TextButton(onClick = onDetails) { Text("Details") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(text: String, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(16.dp),
        style = MaterialTheme.typography.bodyLarge
    )
}

@Composable
private fun TopicRow(topic: TopicEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = topic.title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge
        )
        if (topic.archivedAt != null) {
            Text(
                text = "Archived",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun systemLabel(system: SystemCounts): String = listOfNotNull(
    system.name,
    countTerm(system.topics, "topic", "topics"),
    countTerm(system.subtopics, "subtopic", "subtopics"),
    countTerm(system.quick, "quick", "quick")
).joinToString(" · ")

private fun countTerm(count: Int, one: String, many: String): String? =
    if (count == 0) null else "$count ${if (count == 1) one else many}"
