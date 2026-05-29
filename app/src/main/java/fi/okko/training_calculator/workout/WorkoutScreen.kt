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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.WorkoutTemplate
import fi.okko.training_calculator.ui.common.formatDuration

@Composable
fun WorkoutScreen(
    uiState: WorkoutUiState,
    onSelectMove: (Long) -> Unit = {},
    onRepsChanged: (String) -> Unit = {},
    onWeightChanged: (String) -> Unit = {},
    onTemplateNameChanged: (String) -> Unit = {},
    onSelectTemplate: (Long) -> Unit = {},
    onStartWorkout: () -> Unit = {},
    onStartWorkoutFromTemplate: () -> Unit = {},
    onDeleteSelectedTemplate: () -> Unit = {},
    onSaveAsTemplate: () -> Unit = {},
    onAddSet: () -> Unit = {},
    onEndWorkout: () -> Unit = {},
    modifier: Modifier = Modifier,
    onAddExtraSet: () -> Unit = {},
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
    onDismissTemplateOverwrite: () -> Unit = {}
) {
    Column(modifier = modifier.fillMaxSize()) {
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
                onDismissTemplateOverwrite = onDismissTemplateOverwrite
            )
            return@Column
        }

        if (uiState.activeWorkoutId == null) {
            Text("No active workout", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = onStartWorkout) {
                Text("Start workout")
            }
            Spacer(modifier = Modifier.height(12.dp))
            TemplatePicker(
                templates = uiState.templates,
                selectedTemplateId = uiState.selectedTemplateId,
                onSelectTemplate = onSelectTemplate
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onStartWorkoutFromTemplate,
                    enabled = uiState.selectedTemplateId != null
                ) {
                    Text("Start template")
                }
                Button(
                    onClick = onDeleteSelectedTemplate,
                    enabled = uiState.selectedTemplateId != null
                ) {
                    Text("Delete template")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenTemplateEditorCreate) {
                    Text("Create template")
                }
                Button(
                    onClick = onOpenTemplateEditorEdit,
                    enabled = uiState.selectedTemplateId != null
                ) {
                    Text("Edit template")
                }
            }

            if (uiState.inlineError != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
            }
            return@Column
        }

        val elapsedSeconds = uiState.workoutStartMillis?.let {
            ((uiState.nowMillis - it) / 1000L).coerceAtLeast(0)
        } ?: 0L

        Text("Active workout", style = MaterialTheme.typography.titleMedium)
        Text("Elapsed: ${formatDuration(elapsedSeconds)}")
        if (uiState.isCopyModeActive) {
            val planned = uiState.remainingTemplateEntries.firstOrNull()
            Text(
                "Copy mode active: complete planned sets in order. Moves are locked until the copied workout is done.",
                style = MaterialTheme.typography.bodySmall
            )
            if (planned != null) {
                Text(
                    "Next planned set ${planned.setIndex}: ${planned.moveName}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))

        MovePicker(
            moves = uiState.activeMoves,
            selectedMoveId = uiState.selectedMoveId,
            onSelectMove = onSelectMove,
            enabled = !uiState.isCopyModeActive
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = uiState.repsInput,
                onValueChange = onRepsChanged,
                label = { Text("Reps") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            OutlinedTextField(
                value = uiState.weightInput,
                onValueChange = onWeightChanged,
                label = { Text("Weight") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = uiState.templateNameInput,
                onValueChange = onTemplateNameChanged,
                label = { Text("Template name") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            Button(onClick = onSaveAsTemplate, modifier = Modifier.padding(top = 8.dp)) {
                Text("Save template")
            }
        }

        if (uiState.inlineError != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
        }

         Spacer(modifier = Modifier.height(8.dp))

         Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
             Button(onClick = onAddSet) {
                 Text(if (uiState.isCopyModeActive) "Log planned set" else "Add set entry")
             }
             Button(onClick = onEndWorkout) {
                 Text("End workout")
             }
         }

        if (uiState.isCopyModeActive) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onAddExtraSet) {
                    Text("Add extra set (copy previous)")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("Current workout entries", fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(uiState.entries) { entry ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Set ${entry.setIndex}: ${entry.moveName}")
                        Text("${entry.reps} reps @ ${entry.weight} kg")
                    }
                }
            }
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
    onDismissTemplateOverwrite: () -> Unit
) {
    val title = if (uiState.editingTemplateId == null) "Create template" else "Edit template"
    Column(
        modifier = Modifier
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
            Text("Add entry")
        }

        Spacer(modifier = Modifier.height(8.dp))
        uiState.templateDraftEntries.forEachIndexed { index, entry ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Entry ${index + 1}", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    MovePicker(
                        moves = uiState.activeMoves,
                        selectedMoveId = entry.moveId,
                        onSelectMove = { onTemplateDraftMoveChanged(entry.rowId, it) },
                        enabled = true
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
private fun MovePicker(
    moves: List<MoveItem>,
    selectedMoveId: Long?,
    onSelectMove: (Long) -> Unit,
    enabled: Boolean
) {
    val selectedName = moves.firstOrNull { it.id == selectedMoveId }?.name ?: "Select move"
    var expanded by remember { mutableStateOf(false) }

    Column {
        Button(onClick = { if (enabled) expanded = true }, enabled = enabled) {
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
