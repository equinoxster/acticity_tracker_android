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
import fi.okko.training_calculator.data.WorkoutMode
import fi.okko.training_calculator.data.WorkoutTemplate

@Composable
fun TemplateManagementScreen(
    uiState: WorkoutUiState,
    modifier: Modifier = Modifier,
    onWorkoutModeChanged: (WorkoutMode) -> Unit = {},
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
    onHiitTemplateNameChanged: (String) -> Unit = {},
    onSelectHiitTemplate: (Long) -> Unit = {},
    onDeleteSelectedHiitTemplate: () -> Unit = {},
    onOpenHiitTemplateEditorCreate: () -> Unit = {},
    onOpenHiitTemplateEditorEdit: () -> Unit = {},
    onCloseHiitTemplateEditor: () -> Unit = {},
    onAddHiitTemplateDraftRound: () -> Unit = {},
    onCopyPreviousHiitTemplateRound: () -> Unit = {},
    onRemoveHiitTemplateDraftRound: (Long) -> Unit = {},
    onHiitTemplateDraftMoveChanged: (Long, Long) -> Unit = { _, _ -> },
    onHiitTemplateDraftActivityChanged: (Long, String) -> Unit = { _, _ -> },
    onHiitTemplateDraftRestChanged: (Long, String) -> Unit = { _, _ -> },
    onHiitWarmupSecondsChanged: (String) -> Unit = {},
    onHiitCooldownSecondsChanged: (String) -> Unit = {},
    onHiitEndRounds: () -> Unit = {},
    onSaveHiitTemplateFromEditor: () -> Unit = {},
    onConfirmHiitTemplateOverwrite: () -> Unit = {},
    onDismissHiitTemplateOverwrite: () -> Unit = {},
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

    if (uiState.isHiitTemplateEditorOpen) {
        HiitTemplateEditor(
            uiState = uiState,
            onHiitTemplateNameChanged = onHiitTemplateNameChanged,
            onCloseHiitTemplateEditor = onCloseHiitTemplateEditor,
            onAddHiitTemplateDraftRound = onAddHiitTemplateDraftRound,
            onCopyPreviousHiitTemplateRound = onCopyPreviousHiitTemplateRound,
            onRemoveHiitTemplateDraftRound = onRemoveHiitTemplateDraftRound,
            onHiitTemplateDraftMoveChanged = onHiitTemplateDraftMoveChanged,
            onHiitTemplateDraftActivityChanged = onHiitTemplateDraftActivityChanged,
            onHiitTemplateDraftRestChanged = onHiitTemplateDraftRestChanged,
            onHiitWarmupSecondsChanged = onHiitWarmupSecondsChanged,
            onHiitCooldownSecondsChanged = onHiitCooldownSecondsChanged,
            onHiitEndRounds = onHiitEndRounds,
            onSaveHiitTemplateFromEditor = onSaveHiitTemplateFromEditor,
            onConfirmHiitTemplateOverwrite = onConfirmHiitTemplateOverwrite,
            onDismissHiitTemplateOverwrite = onDismissHiitTemplateOverwrite,
            modifier = modifier
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        Text("Templates", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onWorkoutModeChanged(WorkoutMode.STANDARD) }) {
                Text("Workout templates")
            }
            Button(onClick = { onWorkoutModeChanged(WorkoutMode.HIIT) }) {
                Text("HIIT templates")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.selectedWorkoutMode == WorkoutMode.STANDARD) {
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
        } else {
            HiitTemplatePicker(
                templates = uiState.hiitTemplates,
                selectedTemplateId = uiState.selectedHiitTemplateId,
                onSelectTemplate = onSelectHiitTemplate
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenHiitTemplateEditorCreate, enabled = uiState.activeWorkoutId == null && uiState.activeHiitWorkoutId == null) {
                    Text("Create HIIT template")
                }
                Button(
                    onClick = onOpenHiitTemplateEditorEdit,
                    enabled = uiState.selectedHiitTemplateId != null && uiState.activeWorkoutId == null && uiState.activeHiitWorkoutId == null
                ) {
                    Text("Edit HIIT template")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onDeleteSelectedHiitTemplate,
                    enabled = uiState.selectedHiitTemplateId != null && uiState.activeWorkoutId == null && uiState.activeHiitWorkoutId == null
                ) {
                    Text("Delete HIIT template")
                }
            }
        }

        if (uiState.activeWorkoutId != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Finish the active workout before editing templates.",
                style = MaterialTheme.typography.bodySmall
            )
        } else if (uiState.activeHiitWorkoutId != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Finish the active HIIT workout before editing templates.",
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
private fun HiitTemplateEditor(
    uiState: WorkoutUiState,
    onHiitTemplateNameChanged: (String) -> Unit,
    onCloseHiitTemplateEditor: () -> Unit,
    onAddHiitTemplateDraftRound: () -> Unit,
    onCopyPreviousHiitTemplateRound: () -> Unit,
    onRemoveHiitTemplateDraftRound: (Long) -> Unit,
    onHiitTemplateDraftMoveChanged: (Long, Long) -> Unit,
    onHiitTemplateDraftActivityChanged: (Long, String) -> Unit,
    onHiitTemplateDraftRestChanged: (Long, String) -> Unit,
    onHiitWarmupSecondsChanged: (String) -> Unit,
    onHiitCooldownSecondsChanged: (String) -> Unit,
    onHiitEndRounds: () -> Unit,
    onSaveHiitTemplateFromEditor: () -> Unit,
    onConfirmHiitTemplateOverwrite: () -> Unit,
    onDismissHiitTemplateOverwrite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            if (uiState.editingHiitTemplateId == null) "Create HIIT template" else "Edit HIIT template",
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = uiState.hiitTemplateNameInput,
            onValueChange = onHiitTemplateNameChanged,
            label = { Text("Template name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = uiState.hiitWarmupSecondsInput,
                onValueChange = onHiitWarmupSecondsChanged,
                label = { Text("Warmup seconds") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            OutlinedTextField(
                value = uiState.hiitCooldownSecondsInput,
                onValueChange = onHiitCooldownSecondsChanged,
                label = { Text("Cooldown seconds") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAddHiitTemplateDraftRound) { Text("Add round") }
            Button(onClick = onCopyPreviousHiitTemplateRound) { Text("Copy previous round") }
            TextButton(onClick = onHiitEndRounds) { Text("End rounds") }
        }

        Spacer(modifier = Modifier.height(8.dp))
        uiState.hiitTemplateDraftRounds.forEachIndexed { index, round ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Round #${index + 1}", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    TemplateMovePicker(
                        moves = uiState.activeMoves,
                        selectedMoveId = round.moveId,
                        onSelectMove = { onHiitTemplateDraftMoveChanged(round.rowId, it) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = round.activitySecondsInput,
                            onValueChange = { onHiitTemplateDraftActivityChanged(round.rowId, it) },
                            label = { Text("Activity sec") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = round.restSecondsInput,
                            onValueChange = { onHiitTemplateDraftRestChanged(round.rowId, it) },
                            label = { Text("Rest sec") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = { onRemoveHiitTemplateDraftRound(round.rowId) }) {
                        Text("Remove round")
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (uiState.hiitSessionMessage != null) {
            Text(uiState.hiitSessionMessage, color = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(8.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSaveHiitTemplateFromEditor) { Text("Save HIIT template") }
            TextButton(onClick = onCloseHiitTemplateEditor) { Text("Cancel") }
        }
    }

    val pendingOverwrite = uiState.pendingHiitTemplateOverwrite
    if (pendingOverwrite != null) {
        AlertDialog(
            onDismissRequest = onDismissHiitTemplateOverwrite,
            title = { Text("Overwrite HIIT template?") },
            text = {
                Text("Template \"${pendingOverwrite.conflictingTemplateName}\" already exists. Overwrite it?")
            },
            confirmButton = {
                TextButton(onClick = onConfirmHiitTemplateOverwrite) { Text("Overwrite") }
            },
            dismissButton = {
                TextButton(onClick = onDismissHiitTemplateOverwrite) { Text("Cancel") }
            }
        )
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

        Spacer(modifier = Modifier.height(8.dp))
        Button(onClick = onAddTemplateDraftEntry) {
            Text("Add set")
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
private fun HiitTemplatePicker(
    templates: List<fi.okko.training_calculator.data.HiitTemplate>,
    selectedTemplateId: Long?,
    onSelectTemplate: (Long) -> Unit
) {
    val selectedName = templates.firstOrNull { it.id == selectedTemplateId }?.name ?: "Select HIIT template"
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


