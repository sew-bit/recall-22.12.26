package com.recall.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.recall.app.data.InvalidReason
import com.recall.app.scheduler.Kind
import com.recall.app.ui.components.DeleteBlockedDialog
import com.recall.app.ui.components.DeleteConfirmDialog
import com.recall.app.ui.theme.sheetBorder
import kotlinx.coroutines.Dispatchers

@Composable
fun AddEditScreen(viewModel: LibraryViewModel, onFinished: () -> Unit) {
    // Immediate dispatch keeps the text cursor stable while typing.
    val form by viewModel.form.collectAsState(Dispatchers.Main.immediate)
    val draft = form.draft
    var newSystemName by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(form.finished) {
        if (form.finished) onFinished()
    }

    if (confirmDelete) {
        DeleteConfirmDialog(
            name = draft.title,
            onConfirm = {
                confirmDelete = false
                viewModel.deleteTopic()
            },
            onDismiss = { confirmDelete = false }
        )
    }
    form.deleteBlocked?.let { blocked ->
        DeleteBlockedDialog(blocked, onDismiss = viewModel::clearDeleteBlocked)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = draft.title,
            onValueChange = { viewModel.updateDraft(draft.copy(title = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Title") },
            singleLine = true
        )

        Picker(
            label = "System",
            selected = form.systems.firstOrNull { it.id == draft.systemId }?.name,
            options = buildList {
                if (draft.kind == Kind.QUICK) add(null to "None")
                form.systems.forEach { add(it.id to it.name) }
            },
            onSelect = { viewModel.updateDraft(draft.copy(systemId = it)) }
        )

        val name = newSystemName
        if (name == null) {
            TextButton(onClick = { newSystemName = "" }) { Text("New system") }
        } else {
            OutlinedTextField(
                value = name,
                onValueChange = { newSystemName = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("New system name") },
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        viewModel.createSystemInline(name)
                        newSystemName = null
                    },
                    enabled = name.isNotBlank()
                ) { Text("Add system") }
                TextButton(onClick = { newSystemName = null }) { Text("Cancel") }
            }
        }

        Text("Kind", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Kind.values().forEach { kind ->
                val enabled = form.topicId == null
                Row(
                    modifier = Modifier.selectable(
                        selected = draft.kind == kind,
                        enabled = enabled,
                        onClick = { viewModel.updateDraft(draft.copy(kind = kind)) }
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = draft.kind == kind, onClick = null, enabled = enabled)
                    Text(
                        text = kind.name.lowercase().replaceFirstChar { it.uppercase() },
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 12.dp)
                    )
                }
            }
        }

        if (draft.kind != Kind.TOPIC) {
            Picker(
                label = "Parent",
                selected = form.parents.firstOrNull { it.id == draft.parentId }?.title,
                options = buildList {
                    if (draft.kind == Kind.QUICK) add(null to "None")
                    form.parents.forEach { add(it.id to it.title) }
                },
                onSelect = { viewModel.updateDraft(draft.copy(parentId = it)) }
            )
        }

        OutlinedTextField(
            value = draft.note.orEmpty(),
            onValueChange = { viewModel.updateDraft(draft.copy(note = it.ifEmpty { null })) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Note (optional)") },
            singleLine = true
        )

        form.error?.let {
            Text(errorText(it), color = MaterialTheme.colorScheme.error)
        }

        Button(onClick = viewModel::save, modifier = Modifier.fillMaxWidth()) {
            Text("Save")
        }
        if (form.topicId != null) {
            TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        }
    }
}

@Composable
private fun Picker(
    label: String,
    selected: String?,
    options: List<Pair<String?, String>>,
    onSelect: (String?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${selected ?: "None"}")
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.sheetBorder(MaterialTheme.shapes.extraSmall)
        ) {
            options.forEach { (id, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        open = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}

private fun errorText(reason: InvalidReason): String = when (reason) {
    InvalidReason.BLANK_TITLE -> "Enter a title."
    InvalidReason.BLANK_NAME -> "Enter a system name."
    InvalidReason.DUPLICATE_NAME -> "A system with this name already exists."
    InvalidReason.SYSTEM_REQUIRED -> "Choose a system."
    InvalidReason.PARENT_REQUIRED -> "Choose a parent topic."
    InvalidReason.BAD_PARENT -> "Choose a different parent topic."
    InvalidReason.KIND_CHANGED -> "Kind cannot be changed."
}
