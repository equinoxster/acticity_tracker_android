package fi.okko.training_calculator.regime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.runtime.saveable.rememberSaveable
import fi.okko.training_calculator.ui.common.TrainingBanner
import fi.okko.training_calculator.ui.common.WorkoutModes
import fi.okko.training_calculator.data.WorkoutMode
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.ProjectedSlot
import fi.okko.training_calculator.data.RegimeLogEntry
import fi.okko.training_calculator.data.RegimeSchedule
import fi.okko.training_calculator.data.RegimeSlotKind
import fi.okko.training_calculator.data.RegimeStatus
import fi.okko.training_calculator.data.RegimeTimeline
import fi.okko.training_calculator.ui.common.ReadOnlyDropdownPicker
import fi.okko.training_calculator.ui.common.formatDate

@Composable
fun RegimeScreen(
    onOpenTemplates: () -> Unit,
    workoutActive: Boolean,
    onOpenWorkout: (WorkoutMode) -> Unit,
    uiState: RegimeUiState,
    onOpenStartPicker: () -> Unit,
    onStartPickerTemplateChanged: (Long) -> Unit,
    onStartPickerDateChanged: (Long) -> Unit,
    onConfirmStartRegime: () -> Unit,
    onDismissStartPicker: () -> Unit,
    onOpenEditorCreate: () -> Unit,
    onEditRegime: (Long) -> Unit,
    onDeleteRegime: (Long) -> Unit,
    onStartScheduled: () -> Unit,
    onOpenSubstitutePicker: () -> Unit,
    onDismissSubstitutePicker: () -> Unit,
    onStartSubstitute: (RegimeSlotKind, Long, String) -> Unit,
    onStartUnguided: () -> Unit,
    onRequestEndRegime: () -> Unit,
    onConfirmEndRegime: () -> Unit,
    onDismissEndRegime: () -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        uiState.message?.let { message ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(message, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearMessage) { Text("Dismiss") }
                }
            }
        }

        val timeline = uiState.timeline
        if (workoutActive) {
            Button(onClick = { onOpenWorkout(WorkoutMode.STANDARD) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, null)
                Text("Resume workout", Modifier.padding(8.dp))
            }
        }
        when {
            timeline == null -> {
                if (!workoutActive) {
                    TrainingBanner("TRAINING", "Train today", "Choose a workout or follow a saved schedule.")
                    WorkoutModes(onChoose = onOpenWorkout)
                }
                EmptyRegimeState(onOpenTemplates, uiState, onOpenStartPicker, onStartPickerTemplateChanged,
                    onOpenEditorCreate, onEditRegime, onDeleteRegime)
            }
            timeline.activeRegime.status == RegimeStatus.COMPLETED ->
                CompletedRegimeState(timeline, onOpenStartPicker, onRequestEndRegime)
            else -> ActiveRegimeState(timeline, workoutActive, onStartScheduled, onOpenSubstitutePicker,
                onStartUnguided, onRequestEndRegime)
        }

        Spacer(Modifier.height(24.dp))
    }

    if (uiState.isStartPickerOpen) {
        StartRegimeDialog(uiState, onStartPickerTemplateChanged, onStartPickerDateChanged, onConfirmStartRegime, onDismissStartPicker)
    }
    if (uiState.isSubstitutePickerOpen) {
        SubstituteDialog(uiState, onStartSubstitute, onDismissSubstitutePicker)
    }
    if (uiState.isEndRegimeConfirmOpen) {
        AlertDialog(
            onDismissRequest = onDismissEndRegime,
            title = { Text("End regime?") },
            text = { Text("This stops the current regime. Completed workouts stay in your history.") },
            confirmButton = { TextButton(onClick = onConfirmEndRegime) { Text("End regime") } },
            dismissButton = { TextButton(onClick = onDismissEndRegime) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EmptyRegimeState(
    onOpenTemplates: () -> Unit,
    uiState: RegimeUiState,
    onOpenStartPicker: () -> Unit,
    onSelectTemplate: (Long) -> Unit,
    onOpenEditorCreate: () -> Unit,
    onEditRegime: (Long) -> Unit,
    onDeleteRegime: (Long) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Saved regimes", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (uiState.regimeTemplates.isNotEmpty()) {
            TextButton(onClick = onOpenEditorCreate) {
                Icon(Icons.Filled.Add, null)
                Text("New")
            }
        }
    }
    if (uiState.regimeTemplates.isEmpty()) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Plan your week", style = MaterialTheme.typography.titleMedium)
                Text("Combine strength and HIIT templates into a repeating schedule with rest days.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val needsTemplate = uiState.strengthTemplates.isEmpty() && uiState.hiitTemplates.isEmpty()
                Button(onClick = if (needsTemplate) onOpenTemplates else onOpenEditorCreate) {
                    Icon(Icons.Filled.Add, null)
                    Text(if (needsTemplate) "Set up a template" else "Create regime", Modifier.padding(start = 6.dp))
                }
            }
        }
    }
    var pendingDelete by rememberSaveable { mutableStateOf<Long?>(null) }
    uiState.regimeTemplates.forEach { regime ->
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(regime.name, style = MaterialTheme.typography.titleMedium)
                    Text(if (regime.totalLoops == 1) "1 loop" else "${regime.totalLoops} loops",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onEditRegime(regime.id) }) {
                    Icon(Icons.Filled.Edit, "Edit ${regime.name}")
                }
                IconButton(onClick = { pendingDelete = regime.id }) {
                    Icon(Icons.Filled.Delete, "Delete ${regime.name}", tint = MaterialTheme.colorScheme.error)
                }
            }
            TextButton(onClick = {
                onOpenStartPicker()
                onSelectTemplate(regime.id)
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, null)
                Text("Start regime")
            }
        }
        if (pendingDelete == regime.id) {
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("Delete ${regime.name}?") },
                text = { Text("This removes the saved schedule. You can’t undo this.") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingDelete = null
                        onDeleteRegime(regime.id)
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
            )
        }
    }
}

@Composable
private fun ActiveRegimeState(
    timeline: RegimeTimeline,
    workoutActive: Boolean,
    onStartScheduled: () -> Unit,
    onOpenSubstitutePicker: () -> Unit,
    onStartUnguided: () -> Unit,
    onRequestEndRegime: () -> Unit
) {
    val regime = timeline.activeRegime
    TrainingBanner("LOOP ${regime.currentLoop} OF ${regime.totalLoops}", regime.name,
        "${timeline.completed.size} completed")
    timeline.current?.let { current ->
        if (!workoutActive) {
            TodayCard(current, onStartScheduled, onOpenSubstitutePicker, onStartUnguided)
        }
    }

    if (timeline.completed.isNotEmpty()) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { expanded = !expanded }) {
            Text("Completed (${timeline.completed.size})")
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        }
        if (expanded) timeline.completed.forEach { entry -> CompletedRow(entry) }
    }

    if (timeline.upcoming.isNotEmpty()) {
        Text("Projected schedule", style = MaterialTheme.typography.titleMedium)
        var lastLoop = timeline.current?.loopNo ?: regime.currentLoop
        timeline.upcoming.forEach { slot ->
            if (slot.loopNo != lastLoop) {
                HorizontalDivider()
                Text(
                    "Loop ${slot.loopNo}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                lastLoop = slot.loopNo
            }
            UpcomingRow(slot)
        }
    }
    TextButton(onClick = onRequestEndRegime) {
        Text("End regime", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun TodayCard(
    current: ProjectedSlot,
    onStartScheduled: () -> Unit,
    onOpenSubstitutePicker: () -> Unit,
    onStartUnguided: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Next up  ·  ${kindLabel(current.kind)}", color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text(current.templateName, style = MaterialTheme.typography.titleLarge)
            Text("Due ${formatDate(current.projectedDueAtMillis)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (current.templateId != null) {
                Button(onClick = onStartScheduled, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Text("Start workout", Modifier.padding(6.dp))
                }
            } else {
                Text("Template deleted. Choose a substitute or train unguided.")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onOpenSubstitutePicker, modifier = Modifier.weight(1f)) { Text("Substitute") }
                OutlinedButton(onClick = onStartUnguided, modifier = Modifier.weight(1f)) { Text("Unguided") }
            }
        }
    }
}

@Composable
private fun CompletedRegimeState(
    timeline: RegimeTimeline,
    onOpenStartPicker: () -> Unit,
    onRequestEndRegime: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text("Regime complete", style = MaterialTheme.typography.titleLarge)
    }
    Text(
        "${timeline.activeRegime.name} — all ${timeline.activeRegime.totalLoops} loop(s) done.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (timeline.completed.isNotEmpty()) {
        timeline.completed.forEach { entry -> CompletedRow(entry) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Button(onClick = onRequestEndRegime, modifier = Modifier.weight(1f)) { Text("Clear") }
        OutlinedButton(onClick = onOpenStartPicker, modifier = Modifier.weight(1f)) { Text("Start new") }
    }
}

@Composable
private fun CompletedRow(entry: RegimeLogEntry) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(entry.label, modifier = Modifier.weight(1f))
        Text(
            formatDate(entry.completedAtMillis),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UpcomingRow(slot: ProjectedSlot) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            slot.templateName,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            formatDate(slot.projectedDueAtMillis),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartRegimeDialog(
    uiState: RegimeUiState,
    onTemplateChanged: (Long) -> Unit,
    onDateChanged: (Long) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val startMillis = uiState.startPickerDateMillis ?: System.currentTimeMillis()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start a regime") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ReadOnlyDropdownPicker(
                    label = "Regime",
                    options = uiState.regimeTemplates,
                    selected = uiState.regimeTemplates.firstOrNull { it.id == uiState.startPickerTemplateId },
                    optionLabel = { it.name },
                    onSelect = { onTemplateChanged(it.id) },
                    enabled = true
                )
                OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Start day: ${formatDate(startMillis)}")
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = RegimeSchedule.pickerUtcMidnightFromLocal(startMillis)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { onDateChanged(RegimeSchedule.localStartOfDayFromPicker(it)) }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun SubstituteDialog(
    uiState: RegimeUiState,
    onStartSubstitute: (RegimeSlotKind, Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Substitute today's workout") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (uiState.strengthTemplates.isNotEmpty()) {
                    Text("Strength", fontWeight = FontWeight.SemiBold)
                    uiState.strengthTemplates.forEach { template ->
                        TextButton(
                            onClick = { onStartSubstitute(RegimeSlotKind.STRENGTH, template.id, template.name) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(template.name, modifier = Modifier.fillMaxWidth()) }
                    }
                }
                if (uiState.hiitTemplates.isNotEmpty()) {
                    Text("HIIT", fontWeight = FontWeight.SemiBold)
                    uiState.hiitTemplates.forEach { template ->
                        TextButton(
                            onClick = { onStartSubstitute(RegimeSlotKind.HIIT, template.id, template.name) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(template.name, modifier = Modifier.fillMaxWidth()) }
                    }
                }
                if (uiState.strengthTemplates.isEmpty() && uiState.hiitTemplates.isEmpty()) {
                    Text("No templates available.")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun kindLabel(kind: RegimeSlotKind): String =
    if (kind == RegimeSlotKind.HIIT) "HIIT" else "Strength"
