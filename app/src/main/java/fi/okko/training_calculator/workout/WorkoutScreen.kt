package fi.okko.training_calculator.workout

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.floor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.WorkoutMode
import fi.okko.training_calculator.ui.common.formatDuration

@Composable
fun WorkoutScreen(
    uiState: WorkoutUiState,
    modifier: Modifier = Modifier,
    onWorkoutModeChanged: (WorkoutMode) -> Unit = {},
    onSelectMove: (Long) -> Unit = {},
    onRepsChanged: (String) -> Unit = {},
    onWeightChanged: (String) -> Unit = {},
    onStartWorkout: () -> Unit = {},
    onStartWorkoutFromTemplate: (Long) -> Unit = {},
    onSelectHiitTemplate: (Long) -> Unit = {},
    onStartHiitWorkoutFromTemplate: (Long) -> Unit = {},
    onAddSet: () -> Unit = {},
    onEndWorkout: () -> Unit = {},
    onDiscardWorkout: () -> Unit = {},
    onAddExtraSet: () -> Unit = {}
) {
    val context = LocalContext.current
    val toneGenerator = remember { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) }
    DisposableEffect(Unit) {
        onDispose { toneGenerator.release() }
    }
    LaunchedEffect(uiState.hiitCueTickVersion, uiState.activeHiitWorkoutId) {
        if (uiState.activeHiitWorkoutId != null && uiState.hiitPhaseRemainingSeconds in 1..3) {
            toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            val vibrator = context.getSystemService(Vibrator::class.java)
            if (vibrator != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(80)
                }
            }
        }
    }

    val isWorkoutActive = uiState.activeWorkoutId != null || uiState.activeHiitWorkoutId != null

    val activeMode = when {
        uiState.activeHiitWorkoutId != null -> WorkoutMode.HIIT
        uiState.activeWorkoutId != null -> WorkoutMode.STANDARD
        else -> uiState.selectedWorkoutMode
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Only show the toggle buttons if NO workout is active
        if (!isWorkoutActive) {
            WorkoutModeToggle(selectedMode = activeMode, onWorkoutModeChanged = onWorkoutModeChanged)
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (activeMode == WorkoutMode.STANDARD) {
            StandardWorkoutContent(
                uiState = uiState,
                onSelectMove = onSelectMove,
                onRepsChanged = onRepsChanged,
                onWeightChanged = onWeightChanged,
                onStartWorkout = onStartWorkout,
                onStartWorkoutFromTemplate = onStartWorkoutFromTemplate,
                onAddSet = onAddSet,
                onEndWorkout = onEndWorkout,
                onDiscardWorkout = onDiscardWorkout,
                onAddExtraSet = onAddExtraSet
            )
        } else {
            HiitWorkoutContent(
                uiState = uiState,
                onSelectHiitTemplate = onSelectHiitTemplate,
                onStartHiitWorkoutFromTemplate = onStartHiitWorkoutFromTemplate,
                onEndWorkout = onEndWorkout,
                onDiscardWorkout = onDiscardWorkout
            )
        }
    }
}

@Composable
private fun WorkoutModeToggle(
    selectedMode: WorkoutMode,
    onWorkoutModeChanged: (WorkoutMode) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onWorkoutModeChanged(WorkoutMode.STANDARD) }) {
            Text(
                "Workout",
                fontWeight = if (selectedMode == WorkoutMode.STANDARD) FontWeight.SemiBold else FontWeight.Normal
            )
        }
        Button(onClick = { onWorkoutModeChanged(WorkoutMode.HIIT) }) {
            Text(
                "HIIT",
                fontWeight = if (selectedMode == WorkoutMode.HIIT) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}

@Composable
private fun StandardWorkoutContent(
    uiState: WorkoutUiState,
    onSelectMove: (Long) -> Unit,
    onRepsChanged: (String) -> Unit,
    onWeightChanged: (String) -> Unit,
    onStartWorkout: () -> Unit,
    onStartWorkoutFromTemplate: (Long) -> Unit,
    onAddSet: () -> Unit,
    onEndWorkout: () -> Unit,
    onDiscardWorkout: () -> Unit,
    onAddExtraSet: () -> Unit
) {
    var showSaveWorkoutDialog by remember { mutableStateOf(false) }

    if (uiState.activeWorkoutId == null) {
        Text("No active workout", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onStartWorkout) {
                Text("Start workout")
            }
            var templateMenuExpanded by remember { mutableStateOf(false) }
            Button(
                onClick = { templateMenuExpanded = true },
                enabled = uiState.templates.isNotEmpty()
            ) {
                Text("Start from template")
            }
            DropdownMenu(
                expanded = templateMenuExpanded,
                onDismissRequest = { templateMenuExpanded = false }
            ) {
                uiState.templates.forEach { template ->
                    DropdownMenuItem(
                        text = { Text(template.name) },
                        onClick = {
                            templateMenuExpanded = false
                            onStartWorkoutFromTemplate(template.id)
                        }
                    )
                }
            }
        }

        if (uiState.inlineError != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
        }
        return
    }

    val elapsedSeconds = uiState.workoutStartMillis?.let {
        ((uiState.nowMillis - it) / 1000L).coerceAtLeast(0)
    } ?: 0L

    Text("Active workout", style = MaterialTheme.typography.titleMedium)
    Text("Elapsed: ${formatDuration(elapsedSeconds)}")
    if (uiState.isCopyModeActive) {
        val planned = uiState.remainingTemplateEntries.firstOrNull()
        Text(
            "Copy mode active.",
            style = MaterialTheme.typography.bodySmall
        )
        if (planned != null) {
            Text(
                "Current: Move #${planned.moveIdx} / Set #${planned.setNo} - ${planned.moveName}",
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

    // Progressive overload hint
    val hint = uiState.moveOverloadHint
    if (hint != null) {
        Spacer(modifier = Modifier.height(6.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(
                    "Avg (last 10 sessions)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                val weightText = if (hint.avgWeight != null) {
                    "%.1f kg".format(hint.avgWeight)
                } else {
                    "bodyweight"
                }
                val avgSetsText = floor(hint.avgSets).toInt()
                val avgRepsText = floor(hint.avgRepsPerSet).toInt()
                Text(
                    "%d sets · %d reps/set · %s".format(
                        avgSetsText, avgRepsText, weightText
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }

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

    if (uiState.inlineError != null) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onAddSet) {
            Text(if (uiState.isCopyModeActive) "Log current set" else "Add set")
        }
        Button(onClick = { showSaveWorkoutDialog = true }) {
            Text("End workout")
        }
    }

    if (showSaveWorkoutDialog) {
        SaveDiscardWorkoutDialog(
            title = "Save workout?",
            message = "Would you like to save this workout?",
            saveButtonLabel = "Save",
            discardButtonLabel = "Discard",
            onSave = {
                showSaveWorkoutDialog = false
                onEndWorkout()
            },
            onDiscard = {
                showSaveWorkoutDialog = false
                onDiscardWorkout()
            },
            onDismiss = { showSaveWorkoutDialog = false }
        )
    }

    if (uiState.isCopyModeActive) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onAddExtraSet) {
                Text("Add extra set for current move")
            }
        }
    }

    Spacer(modifier = Modifier.height(16.dp))
    Text("Current workout move sets", fontWeight = FontWeight.SemiBold)
    Spacer(modifier = Modifier.height(6.dp))

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(uiState.entries.reversed()) { entry ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Move #${entry.moveIdx} / Set #${entry.setNo}: ${entry.moveName}")
                    if (entry.moveWeightNote.isNotBlank()) {
                        Text(entry.moveWeightNote, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("${entry.reps} reps @ ${entry.weight} kg")
                }
            }
        }
    }
}

@Composable
private fun HiitWorkoutContent(
    uiState: WorkoutUiState,
    onSelectHiitTemplate: (Long) -> Unit,
    onStartHiitWorkoutFromTemplate: (Long) -> Unit,
    onEndWorkout: () -> Unit,
    onDiscardWorkout: () -> Unit
) {
    if (uiState.activeHiitWorkoutId == null) {
        Text("No active HIIT workout", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        HiitTemplatePicker(
            templates = uiState.hiitTemplates,
            selectedTemplateId = uiState.selectedHiitTemplateId,
            onSelectTemplate = onSelectHiitTemplate
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { uiState.selectedHiitTemplateId?.let(onStartHiitWorkoutFromTemplate) },
                enabled = uiState.selectedHiitTemplateId != null
            ) {
                Text("Start HIIT workout")
            }
        }
        if (uiState.hiitSessionMessage != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(uiState.hiitSessionMessage, color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    HiitSessionCard(uiState = uiState, onEndWorkout = onEndWorkout, onDiscardWorkout = onDiscardWorkout)
}

@Composable
private fun HiitSessionCard(
    uiState: WorkoutUiState,
    onEndWorkout: () -> Unit,
    onDiscardWorkout: () -> Unit
) {
    var showSaveWorkoutDialog by remember { mutableStateOf(false) }

    val currentPhase = uiState.hiitCurrentPhaseType?.name ?: "HIIT"
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Active HIIT workout", fontWeight = FontWeight.SemiBold)
            Text("Template: ${uiState.activeHiitTemplateName}")
            Text("Total remaining: ${formatDuration(uiState.hiitTotalRemainingSeconds.toLong())}")
            Text("Phase: $currentPhase")
            Text("Current move: ${uiState.hiitCurrentMoveName ?: "—"}")
            Text("Time left in phase: ${formatDuration(uiState.hiitPhaseRemainingSeconds.toLong())}")
            Text("Next move: ${uiState.hiitNextMoveName ?: "Done"}")
            uiState.hiitSessionMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showSaveWorkoutDialog = true }) {
                    Text("End HIIT workout")
                }
            }
        }
    }

    if (showSaveWorkoutDialog) {
        SaveDiscardWorkoutDialog(
            title = "Save HIIT workout?",
            message = "Would you like to save this HIIT workout?",
            saveButtonLabel = "Save",
            discardButtonLabel = "Discard",
            onSave = {
                showSaveWorkoutDialog = false
                onEndWorkout()
            },
            onDiscard = {
                showSaveWorkoutDialog = false
                onDiscardWorkout()
            },
            onDismiss = { showSaveWorkoutDialog = false }
        )
    }
}

@Composable
private fun SaveDiscardWorkoutDialog(
    title: String,
    message: String,
    saveButtonLabel: String,
    discardButtonLabel: String,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onSave) {
                Text(saveButtonLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard) {
                Text(discardButtonLabel)
            }
        }
    )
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
