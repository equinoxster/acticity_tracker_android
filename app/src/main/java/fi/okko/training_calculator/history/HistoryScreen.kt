package fi.okko.training_calculator.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.MoveStats
import fi.okko.training_calculator.data.MoveTrendPoint
import fi.okko.training_calculator.data.MoveComposition
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.ui.common.formatDateTime
import fi.okko.training_calculator.ui.common.formatDuration
import fi.okko.training_calculator.ui.common.formatSetDuration
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.chart.line.lineSpec
import com.patrykandpatrick.vico.core.entry.FloatEntry
import com.patrykandpatrick.vico.core.entry.entryModelOf
import java.util.Locale

private val REPS_SERIES_COLOR = Color(0xFF1E88E5)
private val SET_SERIES_COLOR = Color(0xFF43A047)
private val WEIGHT_SERIES_COLOR = Color(0xFFE53935)

@Composable
private fun CompositionDisplay(composition: MoveComposition?) {
    if (composition == null) return

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Move composition:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Upper: ${String.format(Locale.US, "%.0f%%", composition.upperPercentage)}", style = MaterialTheme.typography.labelSmall)
            Text("Lower: ${String.format(Locale.US, "%.0f%%", composition.lowerPercentage)}", style = MaterialTheme.typography.labelSmall)
            Text("Core: ${String.format(Locale.US, "%.0f%%", composition.corePercentage)}", style = MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Legs: ${String.format(Locale.US, "%.0f%%", composition.legsPercentage)}", style = MaterialTheme.typography.labelSmall)
            Text("Push: ${String.format(Locale.US, "%.0f%%", composition.pushPercentage)}", style = MaterialTheme.typography.labelSmall)
            Text("Pull: ${String.format(Locale.US, "%.0f%%", composition.pullPercentage)}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToggleExpand: (Long) -> Unit,
    onRefresh: () -> Unit,
    onRequestDelete: (HistoryItem) -> Unit,
    onCopyWorkout: (Long) -> Unit,
    onRequestSaveTemplate: (Long) -> Unit,
    onTemplateNameChanged: (String) -> Unit,
    onCancelSaveTemplate: () -> Unit,
    onConfirmSaveTemplate: () -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onRequestEdit: (Long) -> Unit = {},
    onEditEntryRepsChanged: (Long, String) -> Unit = { _, _ -> },
    onEditEntryWeightChanged: (Long, String) -> Unit = { _, _ -> },
    onEditEntryDurationChanged: (Long, String) -> Unit = { _, _ -> },
    onEditEntryToggleDelete: (Long) -> Unit = {},
    onCancelEdit: () -> Unit = {},
    onConfirmEdit: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Previous workouts", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onRefresh) {
                Text("Refresh")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPreviousMonth) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month")
            }
            Text(uiState.selectedMonthLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onNextMonth, enabled = uiState.canGoToNextMonth) {
                Icon(Icons.Filled.ChevronRight, contentDescription = "Next month")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.saveTemplateStatus != null) {
            Text(
                text = uiState.saveTemplateStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (uiState.historyItems.isEmpty()) {
            Text("No workouts in this month yet.")
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.historyItems, key = { item -> "${item::class.simpleName}-${item.id}" }) { item ->
                    when (item) {
                        is HistoryItem.Standard -> {
                            val workout = item.workout
                            val expanded = uiState.expandedWorkoutIds.contains(workout.id)
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("Standard workout", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        formatDateTime(workout.startedAtMillis),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text("Duration: ${formatDuration(workout.durationSeconds)}")
                                    Text("Workout moves: ${workout.moveCount}, move sets: ${workout.setCount}")

                                    Spacer(modifier = Modifier.height(4.dp))
                                    CompositionDisplay(workout.composition)

                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        TextButton(onClick = { onToggleExpand(workout.id) }) {
                                            Text(if (expanded) "Hide details" else "Show details")
                                        }
                                        TextButton(onClick = { onCopyWorkout(workout.id) }) {
                                            Text("Copy workout")
                                        }
                                        TextButton(onClick = { onRequestEdit(workout.id) }) {
                                            Text("Edit")
                                        }
                                        TextButton(onClick = { onRequestSaveTemplate(workout.id) }) {
                                            Text("Save as template")
                                        }
                                        TextButton(onClick = { onRequestDelete(item) }) {
                                            Text("Delete", color = MaterialTheme.colorScheme.error)
                                        }
                                    }

                                    if (expanded) {
                                        WorkoutDetailsSection(entries = uiState.details[workout.id])
                                    }
                                }
                            }
                        }

                        is HistoryItem.Hiit -> {
                            val workout = item.workout
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("HIIT workout", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        formatDateTime(workout.startedAtMillis),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text("Template: ${workout.templateName}")
                                    Text("Duration: ${formatDuration(workout.durationSeconds)}")
                                    Text("Rounds: ${workout.roundCount}")
                                    Text("Activity/rest: ${formatDuration(workout.totalActivitySeconds.toLong())} / ${formatDuration(workout.totalRestSeconds.toLong())}")
                                    Text("Warmup/cooldown: ${formatDuration(workout.warmupSeconds.toLong())} / ${formatDuration(workout.cooldownSeconds.toLong())}")

                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        TextButton(onClick = { onRequestDelete(item) }) {
                                            Text("Delete", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.editWorkoutId != null) {
        EditWorkoutDialog(
            entries = uiState.editEntries,
            editStatus = uiState.editStatus,
            onRepsChanged = onEditEntryRepsChanged,
            onWeightChanged = onEditEntryWeightChanged,
            onDurationChanged = onEditEntryDurationChanged,
            onToggleDelete = onEditEntryToggleDelete,
            onCancel = onCancelEdit,
            onConfirm = onConfirmEdit
        )
    }

    val deleteTarget = uiState.deleteConfirmation
    if (deleteTarget != null) {
        val deleteTargetTime = when (deleteTarget) {
            is HistoryItem.Standard -> deleteTarget.workout.startedAtMillis
            is HistoryItem.Hiit -> deleteTarget.workout.startedAtMillis
        }
        val deleteTargetLabel = when (deleteTarget) {
            is HistoryItem.Standard -> "workout"
            is HistoryItem.Hiit -> "HIIT workout"
        }
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text("Delete $deleteTargetLabel?") },
            text = {
                Text("Are you sure you want to delete this $deleteTargetLabel from ${formatDateTime(deleteTargetTime)}? This cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = onConfirmDelete) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete) {
                    Text("Cancel")
                }
            }
        )
    }

    val saveTemplateWorkout = uiState.historyItems
        .mapNotNull { (it as? HistoryItem.Standard)?.workout }
        .firstOrNull { it.id == uiState.saveTemplateWorkoutId }
    if (saveTemplateWorkout != null) {
        AlertDialog(
            onDismissRequest = onCancelSaveTemplate,
            title = { Text("Save as template") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Create a template from workout ${formatDateTime(saveTemplateWorkout.startedAtMillis)}")
                    OutlinedTextField(
                        value = uiState.saveTemplateNameInput,
                        onValueChange = onTemplateNameChanged,
                        label = { Text("Template name") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirmSaveTemplate) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelSaveTemplate) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun formatSetWeight(weight: Double): String {
    if (weight == 0.0) return "bodyweight"
    val text = if (weight % 1.0 == 0.0) {
        String.format(Locale.US, "%.0f", weight)
    } else {
        String.format(Locale.US, "%.1f", weight)
    }
    return "$text kg"
}

@Composable
private fun WorkoutDetailsSection(entries: List<WorkoutEntryItem>?) {
    Spacer(modifier = Modifier.height(8.dp))

    if (entries.isNullOrEmpty()) {
        Text(
            "Loading details...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        entries
            .groupBy { it.moveIdx }
            .toSortedMap()
            .forEach { (moveIdx, sets) ->
                val first = sets.first()
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "$moveIdx",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Column {
                            Text(
                                first.moveName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (first.moveWeightNote.isNotBlank()) {
                                Text(
                                    first.moveWeightNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    sets.forEach { set ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 32.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Set ${set.setNo}" + if (set.side != MoveSide.BOTH) " ${set.side.name.first()}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                if (set.trackingMode == TrackingMode.TIME) {
                                    formatSetDuration(set.durationSeconds)
                                } else {
                                    "${set.reps} × ${formatSetWeight(set.weight)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
    }
}

@Composable
private fun EditWorkoutDialog(
    entries: List<EditableWorkoutEntry>,
    editStatus: String?,
    onRepsChanged: (Long, String) -> Unit,
    onWeightChanged: (Long, String) -> Unit,
    onDurationChanged: (Long, String) -> Unit,
    onToggleDelete: (Long) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Edit workout") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (entries.isEmpty()) {
                    Text("Loading sets...")
                }
                entries.forEach { entry ->
                    EditWorkoutEntryRow(
                        entry = entry,
                        onRepsChanged = onRepsChanged,
                        onWeightChanged = onWeightChanged,
                        onDurationChanged = onDurationChanged,
                        onToggleDelete = onToggleDelete
                    )
                }
                if (editStatus != null) {
                    Text(editStatus, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun EditWorkoutEntryRow(
    entry: EditableWorkoutEntry,
    onRepsChanged: (Long, String) -> Unit,
    onWeightChanged: (Long, String) -> Unit,
    onDurationChanged: (Long, String) -> Unit,
    onToggleDelete: (Long) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            "${entry.moveName} — set #${entry.setNo}" + if (entry.side != MoveSide.BOTH) " (${entry.side.name.first()})" else "",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textDecoration = if (entry.markedForDeletion) TextDecoration.LineThrough else null,
            color = if (entry.markedForDeletion) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (entry.trackingMode == TrackingMode.TIME) {
                OutlinedTextField(
                    value = entry.durationInput,
                    onValueChange = { onDurationChanged(entry.entryId, it) },
                    label = { Text("Seconds") },
                    modifier = Modifier.weight(2f),
                    singleLine = true,
                    enabled = !entry.markedForDeletion,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            } else {
                OutlinedTextField(
                    value = entry.repsInput,
                    onValueChange = { onRepsChanged(entry.entryId, it) },
                    label = { Text("Reps") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !entry.markedForDeletion,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = entry.weightInput,
                    onValueChange = { onWeightChanged(entry.entryId, it) },
                    label = { Text("Weight (kg)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !entry.markedForDeletion,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
            IconButton(onClick = { onToggleDelete(entry.entryId) }) {
                if (entry.markedForDeletion) {
                    Icon(
                        Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Restore set"
                    )
                } else {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Remove set",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun MoveStatCard(
    stat: MoveStats,
    trendPoints: List<MoveTrendPoint>
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stat.moveName, fontWeight = FontWeight.SemiBold)
            Text("Used in workouts: ${stat.usedInWorkoutsCount}")
            Text("Total sets: ${stat.totalSets}")
            Text("Total reps: ${stat.totalReps}")
            Text(
                "Heaviest weight: ${stat.heaviestWeight?.let { "$it kg" } ?: "No weighted entries"}"
            )
            Text(
                "Max load per set (reps x weight): ${stat.maxLoadPerSet?.let { "$it" } ?: "No weighted entries"}"
            )
            if (stat.bodyweightEntryCount > 0) {
                Text(
                    "Includes ${stat.bodyweightEntryCount} bodyweight entries (weight 0), excluded from max-load metrics.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (trendPoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Rep / set # / weight history", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reps", color = REPS_SERIES_COLOR, style = MaterialTheme.typography.labelSmall)
                    Text("Set #", color = SET_SERIES_COLOR, style = MaterialTheme.typography.labelSmall)
                    Text("Weight", color = WEIGHT_SERIES_COLOR, style = MaterialTheme.typography.labelSmall)
                }
                MoveTrendChart(points = trendPoints)
            }
        }
    }
}

@Composable
private fun MoveTrendChart(points: List<MoveTrendPoint>) {
    val repsSeries = remember(points) {
        points.mapIndexed { index, point -> FloatEntry(index.toFloat(), point.reps.toFloat()) }
    }
    val setSeries = remember(points) {
        points.mapIndexed { index, point -> FloatEntry(index.toFloat(), point.setNo.toFloat()) }
    }
    val weightSeries = remember(points) {
        points.mapIndexed { index, point -> FloatEntry(index.toFloat(), point.weight.toFloat()) }
    }
    val chartModel = remember(repsSeries, setSeries, weightSeries) {
        entryModelOf(repsSeries, setSeries, weightSeries)
    }

    Chart(
        chart = lineChart(
            lines = listOf(
                lineSpec(lineColor = REPS_SERIES_COLOR),
                lineSpec(lineColor = SET_SERIES_COLOR),
                lineSpec(lineColor = WEIGHT_SERIES_COLOR)
            )
        ),
        model = chartModel,
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}


