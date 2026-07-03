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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import fi.okko.training_calculator.ui.common.formatDate
import java.util.Calendar
import java.util.TimeZone

@Composable
fun RegimeScreen(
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
        when {
            timeline == null -> EmptyRegimeState(uiState, onOpenStartPicker, onOpenEditorCreate, onEditRegime, onDeleteRegime)
            timeline.activeRegime.status == RegimeStatus.COMPLETED ->
                CompletedRegimeState(timeline, onOpenStartPicker, onRequestEndRegime)
            else -> ActiveRegimeState(timeline, onStartScheduled, onOpenSubstitutePicker, onStartUnguided, onRequestEndRegime)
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
    uiState: RegimeUiState,
    onOpenStartPicker: () -> Unit,
    onOpenEditorCreate: () -> Unit,
    onEditRegime: (Long) -> Unit,
    onDeleteRegime: (Long) -> Unit
) {
    Text("No active regime", style = MaterialTheme.typography.titleLarge)
    Text(
        "Start a saved regime to follow a planned schedule, or create one.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = onOpenStartPicker,
            enabled = uiState.regimeTemplates.isNotEmpty(),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Start a regime")
        }
        OutlinedButton(onClick = onOpenEditorCreate, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Create regime")
        }
    }
    if (uiState.regimeTemplates.isEmpty()) {
        Text(
            "You have no saved regimes yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        Text("Saved regimes", fontWeight = FontWeight.SemiBold)
        uiState.regimeTemplates.forEach { regime ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(regime.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${regime.totalLoops} loop(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onEditRegime(regime.id) }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit")
                    }
                    IconButton(onClick = { onDeleteRegime(regime.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete")
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveRegimeState(
    timeline: RegimeTimeline,
    onStartScheduled: () -> Unit,
    onOpenSubstitutePicker: () -> Unit,
    onStartUnguided: () -> Unit,
    onRequestEndRegime: () -> Unit
) {
    val regime = timeline.activeRegime
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(regime.name, style = MaterialTheme.typography.titleLarge)
            Text(
                "Loop ${regime.currentLoop} of ${regime.totalLoops}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onRequestEndRegime) { Text("End") }
    }

    if (timeline.completed.isNotEmpty()) {
        Text("Done", fontWeight = FontWeight.SemiBold)
        timeline.completed.forEach { entry -> CompletedRow(entry) }
    }

    timeline.current?.let { current ->
        TodayCard(current, onStartScheduled, onOpenSubstitutePicker, onStartUnguided)
    }

    if (timeline.upcoming.isNotEmpty()) {
        Text("Upcoming (projected)", fontWeight = FontWeight.SemiBold)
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
}

@Composable
private fun TodayCard(
    current: ProjectedSlot,
    onStartScheduled: () -> Unit,
    onOpenSubstitutePicker: () -> Unit,
    onStartUnguided: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Today", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current.templateName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                AssistChip(onClick = {}, label = { Text(kindLabel(current.kind)) })
            }
            Text(
                "Due ${formatDate(current.projectedDueAtMillis)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onStartScheduled,
                enabled = current.templateId != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (current.templateId != null) "Start" else "Template deleted — substitute")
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
            "${kindLabel(slot.kind)} · ${slot.templateName}",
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
                var expanded by remember { mutableStateOf(false) }
                val selectedName = uiState.regimeTemplates.firstOrNull { it.id == uiState.startPickerTemplateId }?.name ?: ""
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = selectedName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Regime") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        uiState.regimeTemplates.forEach { regime ->
                            DropdownMenuItem(
                                text = { Text(regime.name) },
                                onClick = { expanded = false; onTemplateChanged(regime.id) }
                            )
                        }
                    }
                }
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
            initialSelectedDateMillis = pickerUtcMidnightFromLocal(startMillis)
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

/**
 * Inverse of [RegimeSchedule.localStartOfDayFromPicker]: the Material3 DatePicker interprets
 * initialSelectedDateMillis as UTC midnight of the day to highlight, so a local millis must be
 * re-expressed as UTC midnight of the same local calendar date. Feeding local millis directly
 * shows the previous day in UTC+ timezones, shifting the start date on every reopen+confirm.
 */
private fun pickerUtcMidnightFromLocal(localMillis: Long): Long {
    val local = Calendar.getInstance()
    local.timeInMillis = localMillis
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    utc.clear()
    utc.set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    return utc.timeInMillis
}
