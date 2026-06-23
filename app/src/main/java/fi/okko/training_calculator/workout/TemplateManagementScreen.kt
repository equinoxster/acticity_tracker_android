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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.TrackingMode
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
    onDuplicateTemplateDraftEntry: (Long) -> Unit = {},
    onRemoveTemplateDraftEntry: (Long) -> Unit = {},
    onMoveTemplateDraftEntryUp: (Long) -> Unit = {},
    onMoveTemplateDraftEntryDown: (Long) -> Unit = {},
    onTemplateDraftMoveChanged: (Long, Long) -> Unit = { _, _ -> },
    onTemplateDraftRepsChanged: (Long, String) -> Unit = { _, _ -> },
    onTemplateDraftWeightChanged: (Long, String) -> Unit = { _, _ -> },
    onTemplateDraftDurationChanged: (Long, String) -> Unit = { _, _ -> },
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
            onDuplicateTemplateDraftEntry = onDuplicateTemplateDraftEntry,
            onRemoveTemplateDraftEntry = onRemoveTemplateDraftEntry,
            onMoveTemplateDraftEntryUp = onMoveTemplateDraftEntryUp,
            onMoveTemplateDraftEntryDown = onMoveTemplateDraftEntryDown,
            onTemplateDraftMoveChanged = onTemplateDraftMoveChanged,
            onTemplateDraftRepsChanged = onTemplateDraftRepsChanged,
            onTemplateDraftWeightChanged = onTemplateDraftWeightChanged,
            onTemplateDraftDurationChanged = onTemplateDraftDurationChanged,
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

    val editingBlocked = uiState.activeWorkoutId != null || uiState.activeHiitWorkoutId != null

    Column(modifier = modifier.fillMaxSize()) {
        TemplateModeToggle(
            selectedMode = uiState.selectedWorkoutMode,
            onWorkoutModeChanged = onWorkoutModeChanged
        )

        Spacer(modifier = Modifier.height(16.dp))

        if (uiState.selectedWorkoutMode == WorkoutMode.STANDARD) {
            TemplateDropdown(
                label = "Template",
                placeholder = "Select template",
                names = uiState.templates.map { it.id to it.name },
                selectedId = uiState.selectedTemplateId,
                onSelect = onSelectTemplate
            )

            Spacer(modifier = Modifier.height(12.dp))
            TemplateActions(
                createLabel = "Create template",
                canEdit = uiState.selectedTemplateId != null && !editingBlocked,
                canCreate = !editingBlocked,
                onCreate = onOpenTemplateEditorCreate,
                onEdit = onOpenTemplateEditorEdit,
                onDelete = onDeleteSelectedTemplate
            )
        } else {
            TemplateDropdown(
                label = "HIIT template",
                placeholder = "Select HIIT template",
                names = uiState.hiitTemplates.map { it.id to it.name },
                selectedId = uiState.selectedHiitTemplateId,
                onSelect = onSelectHiitTemplate
            )

            Spacer(modifier = Modifier.height(12.dp))
            TemplateActions(
                createLabel = "Create HIIT template",
                canEdit = uiState.selectedHiitTemplateId != null && !editingBlocked,
                canCreate = !editingBlocked,
                onCreate = onOpenHiitTemplateEditorCreate,
                onEdit = onOpenHiitTemplateEditorEdit,
                onDelete = onDeleteSelectedHiitTemplate
            )
        }

        if (uiState.activeWorkoutId != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Finish the active workout before editing templates.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (uiState.activeHiitWorkoutId != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Finish the active HIIT workout before editing templates.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (uiState.inlineError != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplateModeToggle(
    selectedMode: WorkoutMode,
    onWorkoutModeChanged: (WorkoutMode) -> Unit
) {
    val modes = listOf(WorkoutMode.STANDARD to "Workout templates", WorkoutMode.HIIT to "HIIT templates")
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        modes.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = selectedMode == mode,
                onClick = { onWorkoutModeChanged(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
            ) {
                Text(label)
            }
        }
    }
}

@Composable
private fun TemplateActions(
    createLabel: String,
    canCreate: Boolean,
    canEdit: Boolean,
    onCreate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Button(
        onClick = onCreate,
        enabled = canCreate,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(modifier = Modifier.padding(start = 4.dp))
        Text(createLabel)
    }
    Spacer(modifier = Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(onClick = onEdit, enabled = canEdit, modifier = Modifier.weight(1f)) {
            Text("Edit")
        }
        OutlinedButton(onClick = onDelete, enabled = canEdit, modifier = Modifier.weight(1f)) {
            Text("Delete", color = if (canEdit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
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
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.height(12.dp))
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
                label = { Text("Warmup sec") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedTextField(
                value = uiState.hiitCooldownSecondsInput,
                onValueChange = onHiitCooldownSecondsChanged,
                label = { Text("Cooldown sec") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = onAddHiitTemplateDraftRound, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(modifier = Modifier.padding(start = 4.dp))
                Text("Add round")
            }
            OutlinedButton(onClick = onCopyPreviousHiitTemplateRound, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null)
                Spacer(modifier = Modifier.padding(start = 4.dp))
                Text("Copy last")
            }
        }
        TextButton(onClick = onHiitEndRounds) { Text("End rounds") }

        Spacer(modifier = Modifier.height(4.dp))
        // Newest round first so the round just added is visible without scrolling
        val totalRounds = uiState.hiitTemplateDraftRounds.size
        uiState.hiitTemplateDraftRounds.asReversed().forEachIndexed { reversedIndex, round ->
            val roundNumber = totalRounds - reversedIndex
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Round #$roundNumber",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconButton(onClick = { onRemoveHiitTemplateDraftRound(round.rowId) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Remove round",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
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
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        OutlinedTextField(
                            value = round.restSecondsInput,
                            onValueChange = { onHiitTemplateDraftRestChanged(round.rowId, it) },
                            label = { Text("Rest sec") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (uiState.hiitSessionMessage != null) {
            Text(uiState.hiitSessionMessage, color = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = onSaveHiitTemplateFromEditor, modifier = Modifier.weight(1f)) {
                Text("Save template")
            }
            OutlinedButton(onClick = onCloseHiitTemplateEditor, modifier = Modifier.weight(1f)) {
                Text("Cancel")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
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
    onDuplicateTemplateDraftEntry: (Long) -> Unit,
    onRemoveTemplateDraftEntry: (Long) -> Unit,
    onMoveTemplateDraftEntryUp: (Long) -> Unit,
    onMoveTemplateDraftEntryDown: (Long) -> Unit,
    onTemplateDraftMoveChanged: (Long, Long) -> Unit,
    onTemplateDraftRepsChanged: (Long, String) -> Unit,
    onTemplateDraftWeightChanged: (Long, String) -> Unit,
    onTemplateDraftDurationChanged: (Long, String) -> Unit,
    onSaveTemplateFromEditor: () -> Unit,
    onConfirmTemplateOverwrite: () -> Unit,
    onDismissTemplateOverwrite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = if (uiState.editingTemplateId == null) "Create template" else "Edit template"

    // Move/set numbering follows the actual template order
    val numbering = mutableMapOf<Long, Pair<Int, Int>>()
    var moveIdx = 0
    var previousMoveId: Long? = null
    var setNo = 0
    uiState.templateDraftEntries.forEach { entry ->
        if (entry.moveId == null || previousMoveId != entry.moveId) {
            moveIdx += 1
            setNo = 1
        } else {
            setNo += 1
        }
        previousMoveId = entry.moveId
        numbering[entry.rowId] = moveIdx to setNo
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = onSaveTemplateFromEditor, modifier = Modifier.weight(1f)) {
                Text("Save template")
            }
            OutlinedButton(onClick = onCloseTemplateEditor, modifier = Modifier.weight(1f)) {
                Text("Cancel")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = uiState.templateNameInput,
            onValueChange = onTemplateNameChanged,
            label = { Text("Template name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onAddTemplateDraftEntry, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(modifier = Modifier.padding(start = 4.dp))
            Text("Add set")
        }

        Spacer(modifier = Modifier.height(12.dp))
        // Newest entry first so the set just added is visible without scrolling.
        // On-screen "up" therefore moves an entry later in the template order.
        val lastDisplayIndex = uiState.templateDraftEntries.lastIndex
        uiState.templateDraftEntries.asReversed().forEachIndexed { displayIndex, entry ->
            val (entryMoveIdx, entrySetNo) = numbering[entry.rowId] ?: (0 to 0)
            TemplateDraftEntryCard(
                entry = entry,
                moveIdx = entryMoveIdx,
                setNo = entrySetNo,
                moves = uiState.activeMoves,
                canMoveUpOnScreen = displayIndex > 0,
                canMoveDownOnScreen = displayIndex < lastDisplayIndex,
                onMoveUpOnScreen = { onMoveTemplateDraftEntryDown(entry.rowId) },
                onMoveDownOnScreen = { onMoveTemplateDraftEntryUp(entry.rowId) },
                onDuplicate = { onDuplicateTemplateDraftEntry(entry.rowId) },
                onRemove = { onRemoveTemplateDraftEntry(entry.rowId) },
                onMoveChanged = { onTemplateDraftMoveChanged(entry.rowId, it) },
                onRepsChanged = { onTemplateDraftRepsChanged(entry.rowId, it) },
                onWeightChanged = { onTemplateDraftWeightChanged(entry.rowId, it) },
                onDurationChanged = { onTemplateDraftDurationChanged(entry.rowId, it) }
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (uiState.inlineError != null) {
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.height(8.dp))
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
private fun TemplateDraftEntryCard(
    entry: TemplateDraftEntry,
    moveIdx: Int,
    setNo: Int,
    moves: List<MoveItem>,
    canMoveUpOnScreen: Boolean,
    canMoveDownOnScreen: Boolean,
    onMoveUpOnScreen: () -> Unit,
    onMoveDownOnScreen: () -> Unit,
    onDuplicate: () -> Unit,
    onRemove: () -> Unit,
    onMoveChanged: (Long) -> Unit,
    onRepsChanged: (String) -> Unit,
    onWeightChanged: (String) -> Unit,
    onDurationChanged: (String) -> Unit
) {
    val isTimeTracked = moves.firstOrNull { it.id == entry.moveId }?.trackingMode == TrackingMode.TIME
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Move #$moveIdx · Set #$setNo",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row {
                    IconButton(onClick = onMoveUpOnScreen, enabled = canMoveUpOnScreen) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                    }
                    IconButton(onClick = onMoveDownOnScreen, enabled = canMoveDownOnScreen) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
                    }
                    IconButton(onClick = onDuplicate) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate set")
                    }
                    IconButton(onClick = onRemove) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Remove set",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            TemplateMovePicker(
                moves = moves,
                selectedMoveId = entry.moveId,
                onSelectMove = onMoveChanged
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (isTimeTracked) {
                OutlinedTextField(
                    value = entry.durationInput,
                    onValueChange = onDurationChanged,
                    label = { Text("Seconds") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = entry.repsInput,
                        onValueChange = onRepsChanged,
                        label = { Text("Reps") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = entry.weightInput,
                        onValueChange = onWeightChanged,
                        label = { Text("Weight (kg)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplateDropdown(
    label: String,
    placeholder: String,
    names: List<Pair<Long, String>>,
    selectedId: Long?,
    onSelect: (Long) -> Unit
) {
    val selectedName = names.firstOrNull { it.first == selectedId }?.second ?: ""
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (names.isNotEmpty()) expanded = it }
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            enabled = names.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = names.isNotEmpty())
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            names.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplateMovePicker(
    moves: List<MoveItem>,
    selectedMoveId: Long?,
    onSelectMove: (Long) -> Unit
) {
    val selectedName = moves.firstOrNull { it.id == selectedMoveId }?.name ?: ""
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text("Move") },
            placeholder = { Text("Select move") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(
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
