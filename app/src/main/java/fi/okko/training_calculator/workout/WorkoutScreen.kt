package fi.okko.training_calculator.workout

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.floor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.WorkoutMode
import fi.okko.training_calculator.ui.common.formatDuration
import fi.okko.training_calculator.ui.common.formatSetDuration
import fi.okko.training_calculator.ui.common.formatWeightKg

@Composable
fun WorkoutScreen(
    uiState: WorkoutUiState,
    modifier: Modifier = Modifier,
    onWorkoutModeChanged: (WorkoutMode) -> Unit = {},
    onSelectMove: (Long) -> Unit = {},
    onSelectSide: (MoveSide) -> Unit = {},
    onRepsChanged: (String) -> Unit = {},
    onWeightChanged: (String) -> Unit = {},
    onDurationChanged: (String) -> Unit = {},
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
        // Only show the toggle if NO workout is active
        if (!isWorkoutActive) {
            WorkoutModeToggle(selectedMode = activeMode, onWorkoutModeChanged = onWorkoutModeChanged)
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (activeMode == WorkoutMode.STANDARD) {
            StandardWorkoutContent(
                uiState = uiState,
                onSelectMove = onSelectMove,
                onSelectSide = onSelectSide,
                onRepsChanged = onRepsChanged,
                onWeightChanged = onWeightChanged,
                onDurationChanged = onDurationChanged,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutModeToggle(
    selectedMode: WorkoutMode,
    onWorkoutModeChanged: (WorkoutMode) -> Unit
) {
    val modes = listOf(WorkoutMode.STANDARD to "Workout", WorkoutMode.HIIT to "HIIT")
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
private fun EmptyStateHeader(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Filled.FitnessCenter,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StandardWorkoutContent(
    uiState: WorkoutUiState,
    onSelectMove: (Long) -> Unit,
    onSelectSide: (MoveSide) -> Unit,
    onRepsChanged: (String) -> Unit,
    onWeightChanged: (String) -> Unit,
    onDurationChanged: (String) -> Unit,
    onStartWorkout: () -> Unit,
    onStartWorkoutFromTemplate: (Long) -> Unit,
    onAddSet: () -> Unit,
    onEndWorkout: () -> Unit,
    onDiscardWorkout: () -> Unit,
    onAddExtraSet: () -> Unit
) {
    var showSaveWorkoutDialog by remember { mutableStateOf(false) }

    if (uiState.activeWorkoutId == null) {
        EmptyStateHeader(
            title = "No active workout",
            subtitle = "Start an empty workout or begin from a saved template."
        )
        Button(
            onClick = onStartWorkout,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(modifier = Modifier.size(8.dp))
            Text("Start workout")
        }
        Spacer(modifier = Modifier.height(8.dp))

        var templateMenuExpanded by remember { mutableStateOf(false) }
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { templateMenuExpanded = true },
                enabled = uiState.templates.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("Start from template")
            }
            androidx.compose.material3.DropdownMenu(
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
            Spacer(modifier = Modifier.height(8.dp))
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
        }
        return
    }

    val elapsedSeconds = uiState.workoutStartMillis?.let {
        ((uiState.nowMillis - it) / 1000L).coerceAtLeast(0)
    } ?: 0L

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        if (uiState.isCopyModeActive) {
            // Compact timer in copy mode to leave more room for the planned-set flow.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ACTIVE · ${formatDuration(elapsedSeconds)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Icon(
                    imageVector = Icons.Filled.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "ACTIVE WORKOUT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        formatDuration(elapsedSeconds),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Icon(
                    imageVector = Icons.Filled.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }

    if (uiState.isCopyModeActive) {
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer
            )
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    "Copy mode",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                val planned = uiState.remainingTemplateEntries.firstOrNull()
                if (planned != null) {
                    Text(
                        "Move #${planned.moveIdx} / Set #${planned.setNo} — ${planned.moveName}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                val next = uiState.remainingTemplateEntries.getOrNull(1)
                if (next != null) {
                    Text(
                        "Next: Move #${next.moveIdx} / Set #${next.setNo} — ${next.moveName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }
    }

    if (!uiState.isCopyModeActive) {
        Spacer(modifier = Modifier.height(12.dp))

        MovePicker(
            moves = uiState.activeMoves,
            selectedMoveId = uiState.selectedMoveId,
            onSelectMove = onSelectMove,
            enabled = true
        )
    }

    // Progressive overload hint
    val hint = uiState.moveOverloadHint
    if (hint != null) {
        Spacer(modifier = Modifier.height(8.dp))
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
                    formatWeightKg(hint.avgWeight)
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

    Spacer(modifier = Modifier.height(12.dp))

    if (uiState.isSelectedMoveUnilateral) {
        val sides = listOf(MoveSide.LEFT to "Left", MoveSide.RIGHT to "Right")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            sides.forEachIndexed { index, (s, label) ->
                SegmentedButton(
                    selected = uiState.selectedSide == s,
                    onClick = { onSelectSide(s) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sides.size)
                ) { Text(label) }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    if (uiState.isSelectedMoveTimeTracked) {
        OutlinedTextField(
            value = uiState.durationInput,
            onValueChange = onDurationChanged,
            label = { Text("Seconds") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
        )
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = uiState.repsInput,
                onValueChange = onRepsChanged,
                label = { Text("Reps") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
            )
            OutlinedTextField(
                value = uiState.weightInput,
                onValueChange = onWeightChanged,
                label = { Text("Weight (kg)") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
            )
        }
    }

    if (uiState.inlineError != null) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
    }

    Spacer(modifier = Modifier.height(12.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(onClick = onAddSet, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(modifier = Modifier.size(4.dp))
            Text(
                when {
                    uiState.isCopyModeActive -> "Log set"
                    uiState.isSelectedMoveUnilateral -> "Log ${uiState.selectedSide.name}"
                    else -> "Add set"
                }
            )
        }
        OutlinedButton(onClick = { showSaveWorkoutDialog = true }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Flag, contentDescription = null)
            Spacer(modifier = Modifier.size(4.dp))
            Text("Finish")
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
        OutlinedButton(onClick = onAddExtraSet, modifier = Modifier.fillMaxWidth()) {
            Text("Add extra set for current move")
        }
    }

    Spacer(modifier = Modifier.height(16.dp))
    // Remembered on the entries list: the per-second timer recomposes this
    // composable, and these would otherwise be recomputed every tick.
    val loggedSetCount = remember(uiState.entries) {
        uiState.entries.map { it.moveIdx to it.setNo }.distinct().size
    }
    val reversedEntries = remember(uiState.entries) { uiState.entries.asReversed() }
    Text(
        "Logged sets ($loggedSetCount)",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(8.dp))

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(reversedEntries) { entry ->
            LoggedSetCard(
                moveIdx = entry.moveIdx,
                setNo = entry.setNo,
                moveName = entry.moveName,
                moveWeightNote = entry.moveWeightNote,
                reps = entry.reps,
                weight = entry.weight,
                side = entry.side,
                isTimeTracked = entry.trackingMode == TrackingMode.TIME,
                durationSeconds = entry.durationSeconds
            )
        }
    }
}

@Composable
private fun LoggedSetCard(
    moveIdx: Int,
    setNo: Int,
    moveName: String,
    moveWeightNote: String,
    reps: Int,
    weight: Double,
    side: MoveSide,
    isTimeTracked: Boolean,
    durationSeconds: Int
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$setNo",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(moveName, fontWeight = FontWeight.SemiBold)
                if (moveWeightNote.isNotBlank()) {
                    Text(
                        moveWeightNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "Move #$moveIdx",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                buildString {
                    if (side != MoveSide.BOTH) append("${side.name.first()} ")
                    append(if (isTimeTracked) formatSetDuration(durationSeconds) else "$reps × ${formatWeightKg(weight)}")
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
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
        EmptyStateHeader(
            title = "No active HIIT workout",
            subtitle = "Pick a HIIT template to get started."
        )
        HiitTemplatePicker(
            templates = uiState.hiitTemplates,
            selectedTemplateId = uiState.selectedHiitTemplateId,
            onSelectTemplate = onSelectHiitTemplate
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = { uiState.selectedHiitTemplateId?.let(onStartHiitWorkoutFromTemplate) },
            enabled = uiState.selectedHiitTemplateId != null,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(modifier = Modifier.size(8.dp))
            Text("Start HIIT workout")
        }
        if (uiState.hiitSessionMessage != null) {
            Spacer(modifier = Modifier.height(8.dp))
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

    val phase = uiState.hiitCurrentPhaseType
    val phaseLabel = when (phase) {
        HiitPhaseType.WARMUP -> "Warm-up"
        HiitPhaseType.WORK -> "Work"
        HiitPhaseType.REST -> "Rest"
        HiitPhaseType.COOLDOWN -> "Cool-down"
        null -> "HIIT"
    }
    val phaseContainer = when (phase) {
        HiitPhaseType.WORK -> MaterialTheme.colorScheme.primaryContainer
        HiitPhaseType.REST -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val phaseContent = when (phase) {
        HiitPhaseType.WORK -> MaterialTheme.colorScheme.onPrimaryContainer
        HiitPhaseType.REST -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = phaseContainer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                phaseLabel.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = phaseContent
            )
            Text(
                formatDuration(uiState.hiitPhaseRemainingSeconds.toLong()),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Bold,
                color = phaseContent
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                uiState.hiitCurrentMoveName ?: "—",
                style = MaterialTheme.typography.titleLarge,
                color = phaseContent,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Next: ${uiState.hiitNextMoveName ?: "Done"}",
                style = MaterialTheme.typography.bodyMedium,
                color = phaseContent.copy(alpha = 0.8f)
            )
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Template", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(uiState.activeHiitTemplateName, fontWeight = FontWeight.SemiBold)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Total remaining", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    formatDuration(uiState.hiitTotalRemainingSeconds.toLong()),
                    fontWeight = FontWeight.SemiBold
                )
            }
            uiState.hiitSessionMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    OutlinedButton(
        onClick = { showSaveWorkoutDialog = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Filled.Flag, contentDescription = null)
        Spacer(modifier = Modifier.size(4.dp))
        Text("End HIIT workout")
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HiitTemplatePicker(
    templates: List<fi.okko.training_calculator.data.HiitTemplate>,
    selectedTemplateId: Long?,
    onSelectTemplate: (Long) -> Unit
) {
    val selectedName = templates.firstOrNull { it.id == selectedTemplateId }?.name ?: ""
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (templates.isNotEmpty()) expanded = it }
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text("HIIT template") },
            placeholder = { Text("Select HIIT template") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            enabled = templates.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = templates.isNotEmpty())
        )
        ExposedDropdownMenu(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MovePicker(
    moves: List<MoveItem>,
    selectedMoveId: Long?,
    onSelectMove: (Long) -> Unit,
    enabled: Boolean
) {
    val selectedName = moves.firstOrNull { it.id == selectedMoveId }?.name ?: ""
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it }
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text("Move") },
            placeholder = { Text("Select move") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = enabled)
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
