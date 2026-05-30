package fi.okko.training_calculator.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.WorkoutTemplate

@Composable
fun TemplateManagementScreen(
    uiState: WorkoutUiState,
    onTemplateNameChanged: (String) -> Unit = {},
    onSelectTemplate: (Long) -> Unit = {},
    onDeleteSelectedTemplate: () -> Unit = {},
    onOpenTemplateEditorCreate: () -> Unit = {},
    onOpenTemplateEditorEdit: () -> Unit = {},
    onCloseTemplateEditor: () -> Unit = {},
    onAddTemplateDraftEntry: () -> Unit = {},
    onRemoveTemplateDraftEntry: (Long) -> Unit = {},
    onMoveTemplateDraftEntryUp: (Long) -> Unit = {},
    onMoveTemplateDraftEntryDown: (Long) -> Unit = {},
    onTemplateDraftMoveChanged: (Long, Long) -> Unit = { _, _ -> },
    onTemplateDraftRepsChanged: (Long, String) -> Unit = { _, _ -> },
    onTemplateDraftWeightChanged: (Long, String) -> Unit = { _, _ -> },
    onSaveTemplateFromEditor: () -> Unit = {},
    onConfirmTemplateOverwrite: () -> Unit = {},
    onDismissTemplateOverwrite: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (uiState.isTemplateEditorOpen) {
        TemplateEditor(
            uiState = uiState,
            onTemplateNameChanged = onTemplateNameChanged,
            onCloseTemplateEditor = onCloseTemplateEditor,
            onAddTemplateDraftEntry = onAddTemplateDraftEntry,
            onRemoveTemplateDraftEntry = onRemoveTemplateDraftEntry,
            onMoveTemplateDraftEntryUp = onMoveTemplateDraftEntryUp,
            onMoveTemplateDraftEntryDown = onMoveTemplateDraftEntryDown,
            onTemplateDraftMoveChanged = onTemplateDraftMoveChanged,
            onTemplateDraftRepsChanged = onTemplateDraftRepsChanged,
            onTemplateDraftWeightChanged = onTemplateDraftWeightChanged,
            onSaveTemplateFromEditor = onSaveTemplateFromEditor,
            onConfirmTemplateOverwrite = onConfirmTemplateOverwrite,
            onDismissTemplateOverwrite = onDismissTemplateOverwrite,
            modifier = modifier
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        Text("Templates", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))

        TemplatePicker(
            templates = uiState.templates,
            selectedTemplateId = uiState.selectedTemplateId,
            onSelectTemplate = onSelectTemplate
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onOpenTemplateEditorCreate, enabled = uiState.activeWorkoutId == null) {
                Text("Create template")
            }
            Button(
                onClick = onOpenTemplateEditorEdit,
                enabled = uiState.selectedTemplateId != null && uiState.activeWorkoutId == null
            ) {
                Text("Edit template")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onDeleteSelectedTemplate,
                enabled = uiState.selectedTemplateId != null && uiState.activeWorkoutId == null
            ) {
                Text("Delete template")
            }
        }

        if (uiState.activeWorkoutId != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Finish the active workout before editing templates.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (uiState.inlineError != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun TemplateEditor(
    uiState: WorkoutUiState,
    onTemplateNameChanged: (String) -> Unit,
    onCloseTemplateEditor: () -> Unit,
    onAddTemplateDraftEntry: () -> Unit,
    onRemoveTemplateDraftEntry: (Long) -> Unit,
    onMoveTemplateDraftEntryUp: (Long) -> Unit,
    onMoveTemplateDraftEntryDown: (Long) -> Unit,
    onTemplateDraftMoveChanged: (Long, Long) -> Unit,
    onTemplateDraftRepsChanged: (Long, String) -> Unit,
    onTemplateDraftWeightChanged: (Long, String) -> Unit,
    onSaveTemplateFromEditor: () -> Unit,
    onConfirmTemplateOverwrite: () -> Unit,
    onDismissTemplateOverwrite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = if (uiState.editingTemplateId == null) "Create template" else "Edit template"
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = uiState.templateNameInput,
            onValueChange = onTemplateNameChanged,
            label = { Text("Template name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(8.dp))
        Button(onClick = onAddTemplateDraftEntry) {
            Text("Add set")
        }

        Spacer(modifier = Modifier.height(8.dp))
        var moveIdx = 0
        var previousMoveId: Long? = null
        var setNo = 0
        uiState.templateDraftEntries.forEachIndexed { index, entry ->
            if (entry.moveId == null || previousMoveId != entry.moveId) {
                moveIdx += 1
                setNo = 1
            } else {
                setNo += 1
            }
            previousMoveId = entry.moveId
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Move #$moveIdx / Set #$setNo", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    TemplateMovePicker(
                        moves = uiState.activeMoves,
                        selectedMoveId = entry.moveId,
                        onSelectMove = { onTemplateDraftMoveChanged(entry.rowId, it) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = entry.repsInput,
                            onValueChange = { onTemplateDraftRepsChanged(entry.rowId, it) },
                            label = { Text("Reps") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = entry.weightInput,
                            onValueChange = { onTemplateDraftWeightChanged(entry.rowId, it) },
                            label = { Text("Weight") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onMoveTemplateDraftEntryUp(entry.rowId) }, enabled = index > 0) {
                            Text("Move up")
                        }
                        TextButton(
                            onClick = { onMoveTemplateDraftEntryDown(entry.rowId) },
                            enabled = index < uiState.templateDraftEntries.lastIndex
                        ) {
                            Text("Move down")
                        }
                        TextButton(onClick = { onRemoveTemplateDraftEntry(entry.rowId) }) {
                            Text("Remove")
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (uiState.inlineError != null) {
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.height(8.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSaveTemplateFromEditor) {
                Text("Save template")
            }
            TextButton(onClick = onCloseTemplateEditor) {
                Text("Cancel")
            }
        }
    }

    val pendingOverwrite = uiState.pendingTemplateOverwrite
    if (pendingOverwrite != null) {
        AlertDialog(
            onDismissRequest = onDismissTemplateOverwrite,
            title = { Text("Overwrite template?") },
            text = {
                Text("Template \"${pendingOverwrite.conflictingTemplateName}\" already exists. Overwrite it?")
            },
            confirmButton = {
                TextButton(onClick = onConfirmTemplateOverwrite) {
                    Text("Overwrite")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissTemplateOverwrite) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TemplatePicker(
    templates: List<WorkoutTemplate>,
    selectedTemplateId: Long?,
    onSelectTemplate: (Long) -> Unit
) {
    val selectedName = templates.firstOrNull { it.id == selectedTemplateId }?.name ?: "Select template"
    var expanded by remember { mutableStateOf(false) }

    Column {
        Button(onClick = { expanded = true }, enabled = templates.isNotEmpty()) {
            Text(selectedName)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            templates.forEach { template ->
                DropdownMenuItem(
                    text = { Text(template.name) },
                    onClick = {
                        expanded = false
                        onSelectTemplate(template.id)
                    }
                )
            }
        }
    }
}

@Composable
private fun TemplateMovePicker(
    moves: List<MoveItem>,
    selectedMoveId: Long?,
    onSelectMove: (Long) -> Unit
) {
    val selectedName = moves.firstOrNull { it.id == selectedMoveId }?.name ?: "Select move"
    var expanded by remember { mutableStateOf(false) }

    Column {
        Button(onClick = { expanded = true }) {
            Text(selectedName)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            moves.forEach { move ->
                DropdownMenuItem(
                    text = { Text(move.name) },
                    onClick = {
                        expanded = false
                        onSelectMove(move.id)
                    }
                )
            }
        }
    }
}


