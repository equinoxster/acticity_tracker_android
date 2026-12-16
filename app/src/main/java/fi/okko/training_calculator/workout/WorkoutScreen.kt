package fi.okko.training_calculator.workout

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.PendingMoveSubstitution
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.WorkoutMode
import fi.okko.training_calculator.run.RunSessionState
import fi.okko.training_calculator.run.RunSessionStatus
import fi.okko.training_calculator.run.RunMapView
import fi.okko.training_calculator.ui.common.HeartRateSummaryCard
import fi.okko.training_calculator.ui.common.ReadOnlyDropdownPicker
import fi.okko.training_calculator.ui.common.SearchableMovePicker
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import org.json.JSONArray
import java.util.Locale
import fi.okko.training_calculator.ui.common.formatDuration
import fi.okko.training_calculator.ui.common.formatSetDuration
import fi.okko.training_calculator.ui.common.formatWeightKg

@Composable
fun WorkoutScreen(
    uiState: WorkoutUiState,
    modifier: Modifier = Modifier,
    onWorkoutModeChanged: (WorkoutMode) -> Unit = {},
    onSelectMove: (Long) -> Unit = {},
    onCreateMove: () -> Unit = {},
    onSelectSide: (MoveSide) -> Unit = {},
    onRepsChanged: (String) -> Unit = {},
    onWeightChanged: (String) -> Unit = {},
    onDurationChanged: (String) -> Unit = {},
    onStartMoveTimer: () -> Unit = {},
    onStopMoveTimer: () -> Unit = {},
    onResetMoveTimer: () -> Unit = {},
    onStartWorkout: () -> Unit = {},
    onStartWorkoutFromTemplate: (Long) -> Unit = {},
    onSelectHiitTemplate: (Long) -> Unit = {},
    onStartHiitWorkoutFromTemplate: (Long) -> Unit = {},
    onAddSet: () -> Unit = {},
    onSkipSet: () -> Unit = {},
    onSkipMove: () -> Unit = {},
    onOpenSubstituteMovePicker: () -> Unit = {},
    onDismissSubstituteMovePicker: () -> Unit = {},
    onSubstituteMove: (Long) -> Unit = {},
    onConfirmRegimeSubstitutions: (List<PendingMoveSubstitution>) -> Unit = {},
    onDismissRegimeSubstitutionPrompt: () -> Unit = {},
    onEndWorkout: () -> Unit = {},
    onDiscardWorkout: () -> Unit = {},
    onAddExtraSet: () -> Unit = {},
    onRequestMoreWeight: () -> Unit = {},
    onPendingRegimeWeightInputChanged: (String) -> Unit = {},
    onConfirmPendingRegimeWeight: () -> Unit = {},
    onDismissPendingRegimeWeight: () -> Unit = {},
    onRunTypeChanged: (String) -> Unit = {},
    onRunTagChanged: (String) -> Unit = {},
    onStartRun: () -> Unit = {},
    onRunPermissionDenied: () -> Unit = {},
    onPauseRun: () -> Unit = {},
    onResumeRun: () -> Unit = {},
    onFinishRun: () -> Unit = {},
    onDiscardRun: () -> Unit = {},
    onDismissRunSummary: () -> Unit = {},
    onDismissRunLoadingError: () -> Unit = {},
    onUpdateRunTag: (String) -> Unit = {},
    onSaveTreadmillDistance: (String) -> Unit = {}
) {
    val isWorkoutActive = uiState.activeWorkoutId != null || uiState.activeHiitWorkoutId != null ||
        uiState.isRunActive

    val activeMode = when {
        uiState.isRunActive -> WorkoutMode.RUN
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
                onCreateMove = onCreateMove,
                onSelectSide = onSelectSide,
                onRepsChanged = onRepsChanged,
                onWeightChanged = onWeightChanged,
                onDurationChanged = onDurationChanged,
                onStartMoveTimer = onStartMoveTimer,
                onStopMoveTimer = onStopMoveTimer,
                onResetMoveTimer = onResetMoveTimer,
                onStartWorkout = onStartWorkout,
                onStartWorkoutFromTemplate = onStartWorkoutFromTemplate,
                onAddSet = onAddSet,
                onSkipSet = onSkipSet,
                onSkipMove = onSkipMove,
                onOpenSubstituteMovePicker = onOpenSubstituteMovePicker,
                onDismissSubstituteMovePicker = onDismissSubstituteMovePicker,
                onSubstituteMove = onSubstituteMove,
                onConfirmRegimeSubstitutions = onConfirmRegimeSubstitutions,
                onDismissRegimeSubstitutionPrompt = onDismissRegimeSubstitutionPrompt,
                onEndWorkout = onEndWorkout,
                onDiscardWorkout = onDiscardWorkout,
                onAddExtraSet = onAddExtraSet,
                onRequestMoreWeight = onRequestMoreWeight,
                onPendingRegimeWeightInputChanged = onPendingRegimeWeightInputChanged,
                onConfirmPendingRegimeWeight = onConfirmPendingRegimeWeight,
                onDismissPendingRegimeWeight = onDismissPendingRegimeWeight
            )
        } else if (activeMode == WorkoutMode.RUN) {
            RunContent(
                uiState = uiState,
                onRunTypeChanged = onRunTypeChanged,
                onRunTagChanged = onRunTagChanged,
                onStartRun = onStartRun,
                onRunPermissionDenied = onRunPermissionDenied,
                onPauseRun = onPauseRun,
                onResumeRun = onResumeRun,
                onFinishRun = onFinishRun,
                onDiscardRun = onDiscardRun,
                onDismissRunSummary = onDismissRunSummary,
                onDismissRunLoadingError = onDismissRunLoadingError,
                onUpdateRunTag = onUpdateRunTag,
                onSaveTreadmillDistance = onSaveTreadmillDistance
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
    val modes = listOf(
        WorkoutMode.STANDARD to "Workout",
        WorkoutMode.HIIT to "HIIT",
        WorkoutMode.RUN to "Run"
    )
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

/** Picks a replacement for the move whose planned sets are currently up in copy mode. */
@Composable
private fun SubstituteMoveDialog(
    uiState: WorkoutUiState,
    onSubstituteMove: (Long) -> Unit,
    onCreateMove: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!uiState.isSubstituteMovePickerOpen) return
    val planned = uiState.remainingTemplateEntries.firstOrNull() ?: return
    val candidates = uiState.activeMoves.filter { it.id != planned.moveId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Substitute ${planned.moveName}") },
        text = {
            Column {
                Text(
                    "The remaining planned sets for this move switch to the move you pick. " +
                        "Reps stay, weight starts empty.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (candidates.isEmpty()) {
                    Text("No other moves available.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(candidates) { move ->
                            Text(
                                text = move.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSubstituteMove(move.id) }
                                    .padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onCreateMove()
            }) { Text("Create new move") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Asks whether the swaps made during a regime workout should stay in the regime's template. */
@Composable
private fun RegimeSubstitutionDialog(
    prompt: RegimeSubstitutionPrompt?,
    onConfirm: (List<PendingMoveSubstitution>) -> Unit,
    onDismiss: () -> Unit
) {
    if (prompt == null) return
    // Keyed on the prompt so a later workout's swaps start out selected again.
    val selected = remember(prompt) {
        mutableStateListOf<Long>().apply { addAll(prompt.substitutions.map { it.fromMoveId }) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Keep these changes in the regime?") },
        text = {
            Column {
                Text(
                    "Checked swaps are saved into this regime's plan, so the new move comes up " +
                        "automatically next time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                prompt.substitutions.forEach { substitution ->
                    val isChecked = selected.contains(substitution.fromMoveId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isChecked) {
                                    selected.remove(substitution.fromMoveId)
                                } else {
                                    selected.add(substitution.fromMoveId)
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = isChecked, onCheckedChange = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("${substitution.fromMoveName} → ${substitution.toMoveName}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(prompt.substitutions.filter { selected.contains(it.fromMoveId) })
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Just this time") } }
    )
}

@Composable
private fun CreateMoveButton(onCreateMove: () -> Unit) {
    OutlinedButton(onClick = onCreateMove, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(modifier = Modifier.size(8.dp))
        Text("Create new move")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StandardWorkoutContent(
    uiState: WorkoutUiState,
    onSelectMove: (Long) -> Unit,
    onCreateMove: () -> Unit,
    onSelectSide: (MoveSide) -> Unit,
    onRepsChanged: (String) -> Unit,
    onWeightChanged: (String) -> Unit,
    onDurationChanged: (String) -> Unit,
    onStartMoveTimer: () -> Unit,
    onStopMoveTimer: () -> Unit,
    onResetMoveTimer: () -> Unit,
    onStartWorkout: () -> Unit,
    onStartWorkoutFromTemplate: (Long) -> Unit,
    onAddSet: () -> Unit,
    onSkipSet: () -> Unit,
    onSkipMove: () -> Unit,
    onOpenSubstituteMovePicker: () -> Unit,
    onDismissSubstituteMovePicker: () -> Unit,
    onSubstituteMove: (Long) -> Unit,
    onConfirmRegimeSubstitutions: (List<PendingMoveSubstitution>) -> Unit,
    onDismissRegimeSubstitutionPrompt: () -> Unit,
    onEndWorkout: () -> Unit,
    onDiscardWorkout: () -> Unit,
    onAddExtraSet: () -> Unit,
    onRequestMoreWeight: () -> Unit,
    onPendingRegimeWeightInputChanged: (String) -> Unit,
    onConfirmPendingRegimeWeight: () -> Unit,
    onDismissPendingRegimeWeight: () -> Unit
) {
    var showSaveWorkoutDialog by remember { mutableStateOf(false) }
    var showSkipSetDialog by remember { mutableStateOf(false) }
    var showSkipMoveDialog by remember { mutableStateOf(false) }

    // Declared ahead of the no-active-workout early return below: the regime question is asked
    // once the workout has been saved, when the screen is already back in its idle state.
    SubstituteMoveDialog(
        uiState = uiState,
        onSubstituteMove = onSubstituteMove,
        onCreateMove = onCreateMove,
        onDismiss = onDismissSubstituteMovePicker
    )
    RegimeSubstitutionDialog(
        prompt = uiState.regimeSubstitutionPrompt,
        onConfirm = onConfirmRegimeSubstitutions,
        onDismiss = onDismissRegimeSubstitutionPrompt
    )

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

        Spacer(modifier = Modifier.height(8.dp))
        CreateMoveButton(onCreateMove)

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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val bpm = uiState.heartRateState.currentHeartRateBpm
                    if (uiState.heartRateState.isConnected && bpm != null) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = "Heart rate",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "$bpm bpm",
                            style = MaterialTheme.typography.labelMedium,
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
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val bpm = uiState.heartRateState.currentHeartRateBpm
                    if (uiState.heartRateState.isConnected && bpm != null) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = "Heart rate",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            "$bpm",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            "bpm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(4.dp))
    CreateMoveButton(onCreateMove)

    if (uiState.isCopyModeActive) {
        var copyModeExpanded by remember { mutableStateOf(false) }
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer
            )
        ) {
            Column(
                modifier = Modifier
                    .clickable { copyModeExpanded = !copyModeExpanded }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Copy mode",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (copyModeExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (copyModeExpanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                if (!copyModeExpanded) {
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
                } else {
                    uiState.remainingTemplateEntries.forEachIndexed { index, entry ->
                        Text(
                            text = "Move #${entry.moveIdx} / Set #${entry.setNo} — ${entry.moveName}",
                            style = if (index == 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                            fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(
                                alpha = if (index == 0) 1f else maxOf(0.5f, 1f - index * 0.08f)
                            )
                        )
                    }
                    if (uiState.remainingTemplateEntries.isEmpty()) {
                        Text(
                            "No remaining moves",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }
    }

    if (!uiState.isCopyModeActive) {
        SearchableMovePicker(
            label = "Move",
            options = uiState.activeMoves,
            selected = uiState.activeMoves.firstOrNull { it.id == uiState.selectedMoveId },
            optionLabel = { it.name },
            onSelect = { onSelectMove(it.id) },
            placeholder = "Select move",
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
        MoveTimerCard(
            uiState = uiState,
            onStartMoveTimer = onStartMoveTimer,
            onStopMoveTimer = onStopMoveTimer,
            onResetMoveTimer = onResetMoveTimer
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = uiState.durationInput,
            onValueChange = onDurationChanged,
            label = { Text("Seconds") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            // The countdown owns the value while it runs, so the field is only editable when
            // the timer is stopped.
            readOnly = uiState.isMoveTimerRunning,
            supportingText = if (uiState.isMoveTimerRunning) {
                { Text("Stop the timer to change the time") }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
        )
    } else {
        val lastLoop = uiState.currentLastLoopSet
        if (lastLoop != null) {
            Text(
                "Last loop: ${lastLoop.reps} × ${formatWeightKg(lastLoop.weight)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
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

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        if (uiState.isCopyModeActive) {
            OutlinedButton(onClick = onRequestMoreWeight, modifier = Modifier.weight(1f)) {
                Text("More weight")
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    if (uiState.isCopyModeActive) {
        var actionsExpanded by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { actionsExpanded = !actionsExpanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (actionsExpanded) "Hide actions" else "Show actions")
        }
        if (actionsExpanded) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = { showSkipSetDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Skip set")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = { showSkipMoveDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Skip move")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenSubstituteMovePicker, modifier = Modifier.fillMaxWidth()) {
                Text("Substitute move")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = onAddExtraSet, modifier = Modifier.fillMaxWidth()) {
                Text("Add extra set for current move")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = { showSaveWorkoutDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Flag, contentDescription = null)
                Spacer(modifier = Modifier.size(4.dp))
                Text("Finish")
            }
        }
    } else {
        OutlinedButton(onClick = { showSaveWorkoutDialog = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Flag, contentDescription = null)
            Spacer(modifier = Modifier.size(4.dp))
            Text("Finish")
        }
    }

    if (showSkipSetDialog) {
        AlertDialog(
            onDismissRequest = { showSkipSetDialog = false },
            title = { Text("Skip planned set?") },
            text = { Text("This will mark the current planned set as skipped and move to the next one.") },
            confirmButton = {
                TextButton(onClick = {
                    showSkipSetDialog = false
                    onSkipSet()
                }) {
                    Text("Skip set")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSkipSetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showSkipMoveDialog) {
        AlertDialog(
            onDismissRequest = { showSkipMoveDialog = false },
            title = { Text("Skip move?") },
            text = { Text("This will mark all remaining planned sets for this move as skipped and move to the next move.") },
            confirmButton = {
                TextButton(onClick = {
                    showSkipMoveDialog = false
                    onSkipMove()
                }) {
                    Text("Skip move")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSkipMoveDialog = false }) {
                    Text("Cancel")
                }
            }
        )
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

    uiState.pendingRegimeWeightPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = onDismissPendingRegimeWeight,
            title = { Text("Update base weight") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Set a new base weight for ${prompt.moveName}.")
                    OutlinedTextField(
                        value = uiState.pendingRegimeWeightInput,
                        onValueChange = onPendingRegimeWeightInputChanged,
                        label = { Text("Weight (kg)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                }
            },
            confirmButton = { TextButton(onClick = onConfirmPendingRegimeWeight) { Text("Save") } },
            dismissButton = { TextButton(onClick = onDismissPendingRegimeWeight) { Text("Cancel") } }
        )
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
                durationSeconds = entry.durationSeconds,
                isSkipped = entry.isSkipped
            )
        }
    }
}

/**
 * Countdown for a time-tracked move, sitting above the seconds field it counts down.
 * The preset comes from that field, so a template or regime set arrives with its planned
 * duration already loaded.
 */
@Composable
private fun MoveTimerCard(
    uiState: WorkoutUiState,
    onStartMoveTimer: () -> Unit,
    onStopMoveTimer: () -> Unit,
    onResetMoveTimer: () -> Unit
) {
    val finished = uiState.moveTimerFinished
    val container = when {
        finished -> MaterialTheme.colorScheme.errorContainer
        uiState.isMoveTimerRunning -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when {
        finished -> MaterialTheme.colorScheme.onErrorContainer
        uiState.isMoveTimerRunning -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                when {
                    finished -> "TIME IS UP"
                    uiState.isMoveTimerRunning -> "COUNTING DOWN"
                    else -> "TIMER"
                },
                style = MaterialTheme.typography.labelMedium,
                color = content
            )
            Text(
                MoveTimer.formatCountdown(uiState.moveTimerDisplaySeconds),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = content
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.isMoveTimerRunning) {
                    Button(onClick = onStopMoveTimer, modifier = Modifier.weight(1f)) {
                        Text("Stop")
                    }
                } else {
                    Button(
                        onClick = onStartMoveTimer,
                        modifier = Modifier.weight(1f),
                        enabled = uiState.canStartMoveTimer
                    ) {
                        Text("Start")
                    }
                }
                OutlinedButton(
                    onClick = onResetMoveTimer,
                    modifier = Modifier.weight(1f),
                    enabled = uiState.canResetMoveTimer
                ) {
                    Text("Reset")
                }
            }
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
    durationSeconds: Int,
    isSkipped: Boolean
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
                    append(
                        when {
                            isSkipped -> "Skipped"
                            isTimeTracked -> formatSetDuration(durationSeconds)
                            else -> "$reps × ${formatWeightKg(weight)}"
                        }
                    )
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
        ReadOnlyDropdownPicker(
            label = "HIIT template",
            options = uiState.hiitTemplates,
            selected = uiState.hiitTemplates.firstOrNull { it.id == uiState.selectedHiitTemplateId },
            optionLabel = { it.name },
            onSelect = { onSelectHiitTemplate(it.id) },
            placeholder = "Select HIIT template"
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
                buildString {
                    append(phaseLabel.uppercase())
                    if (phase == HiitPhaseType.WORK || phase == HiitPhaseType.REST) {
                        uiState.hiitCurrentRoundIndex?.let { append(" · Loop $it") }
                    }
                },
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
            uiState.hiitCurrentHeartRateBpm?.let { bpm ->
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = "Heart rate",
                        tint = phaseContent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "$bpm bpm",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = phaseContent
                    )
                }
            }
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
private fun RunContent(
    uiState: WorkoutUiState,
    onRunTypeChanged: (String) -> Unit,
    onRunTagChanged: (String) -> Unit,
    onStartRun: () -> Unit,
    onRunPermissionDenied: () -> Unit,
    onPauseRun: () -> Unit,
    onResumeRun: () -> Unit,
    onFinishRun: () -> Unit,
    onDiscardRun: () -> Unit,
    onDismissRunSummary: () -> Unit,
    onDismissRunLoadingError: () -> Unit,
    onUpdateRunTag: (String) -> Unit,
    onSaveTreadmillDistance: (String) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            val runState = uiState.activeRunState
            val completed = uiState.lastCompletedRun
            when {
                uiState.isLoadingRunSummary -> LoadingRunSummaryCard(
                    step = uiState.runLoadingStep,
                    error = uiState.runLoadingError,
                    onDismissError = onDismissRunLoadingError
                )
                runState != null -> ActiveRunCard(runState, onPauseRun, onResumeRun, onFinishRun, onDiscardRun)
                completed != null -> RunSummaryCard(
                    completed, onDismissRunSummary, onUpdateRunTag, onSaveTreadmillDistance
                )
                else -> RunSetupCard(uiState, onRunTypeChanged, onRunTagChanged, onStartRun, onRunPermissionDenied)
            }
        }
        uiState.runSessionMessage?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun LoadingRunSummaryCard(
    step: String,
    error: String?,
    onDismissError: () -> Unit
) {
    val allSteps = listOf(
        "Saving run data…",
        "Loading run summary…",
        "Loading GPS points…",
        "Loading heart rate…",
        "Processing records…",
        "Preparing map…",
        "Finalizing run summary…"
    )
    val currentStepIndex = allSteps.indexOf(step)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (error != null) {
                Icon(
                    imageVector = Icons.Filled.Flag,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    "Error loading run",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
                Button(onClick = onDismissError, modifier = Modifier.fillMaxWidth()) {
                    Text("Dismiss")
                }
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(48.dp),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Processing run…",
                    style = MaterialTheme.typography.titleMedium
                )
                if (step.isNotBlank()) {
                    Text(
                        step,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allSteps.forEachIndexed { index, label ->
                            val prefix = when {
                                currentStepIndex > index -> "✓"
                                currentStepIndex == index -> "•"
                                else -> "○"
                            }
                            Text(
                                "$prefix $label",
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    currentStepIndex == index -> MaterialTheme.colorScheme.primary
                                    currentStepIndex > index -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RunSetupCard(
    uiState: WorkoutUiState,
    onRunTypeChanged: (String) -> Unit,
    onRunTagChanged: (String) -> Unit,
    onStartRun: () -> Unit,
    onRunPermissionDenied: () -> Unit
) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) onStartRun() else onRunPermissionDenied()
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Run / Walk", style = MaterialTheme.typography.titleSmall)
            val runTypes = listOf("running" to "Running", "walking" to "Walking", "treadmill" to "Treadmill")
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                runTypes.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = uiState.runSetupType == value,
                        onClick = { onRunTypeChanged(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = runTypes.size)
                    ) { Text(label) }
                }
            }
            val isTreadmill = uiState.runSetupType == "treadmill"
            if (!isTreadmill && uiState.runTagOptions.isNotEmpty()) {
                ReadOnlyDropdownPicker(
                    label = "Known routes",
                    options = uiState.runTagOptions,
                    selected = uiState.runTagOptions.firstOrNull {
                        it.equals(uiState.runSetupTag.trim(), ignoreCase = true)
                    },
                    optionLabel = { it },
                    onSelect = { onRunTagChanged(it) },
                    placeholder = "Pick a route (optional)"
                )
            }
            if (!isTreadmill) {
                OutlinedTextField(
                    value = uiState.runSetupTag,
                    onValueChange = onRunTagChanged,
                    label = { Text("Route tag (optional — same tag = same route)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(
                onClick = {
                    // Treadmill records no position, so it never asks for location.
                    val granted = isTreadmill || ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        onStartRun()
                    } else {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    when (uiState.runSetupType) {
                        "walking" -> "Start walk"
                        "treadmill" -> "Start treadmill"
                        else -> "Start run"
                    }
                )
            }
        }
    }
}

@Composable
private fun ActiveRunCard(
    state: RunSessionState,
    onPauseRun: () -> Unit,
    onResumeRun: () -> Unit,
    onFinishRun: () -> Unit,
    onDiscardRun: () -> Unit
) {
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val isTreadmill = state.activityType == "treadmill"
    val isCountdown = state.status == RunSessionStatus.COUNTDOWN
    val title = buildString {
        append(
            when (state.activityType) {
                "walking" -> "Walking"
                "treadmill" -> "Treadmill"
                else -> "Running"
            }
        )
        if (state.routeTag.isNotBlank()) append(" · ${state.routeTag}")
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (isCountdown) {
                val remaining = state.countdownSecondsRemaining ?: 0
                Text(
                    "Starting in $remaining…",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Text(
                    formatRunElapsed(state.activeSeconds),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (!isTreadmill) {
                Text(
                    String.format(Locale.US, "%.2f km", state.distanceM / 1000.0),
                    style = MaterialTheme.typography.headlineMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(formatRunPace(state.currentPaceSecPerKm), fontWeight = FontWeight.SemiBold)
                        Text("Current pace", style = MaterialTheme.typography.labelSmall)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(formatRunPace(state.avgPaceSecPerKm), fontWeight = FontWeight.SemiBold)
                        Text("Avg pace", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            state.currentHeartRateBpm?.let { bpm ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = "Heart rate",
                                modifier = Modifier.size(16.dp)
                            )
                            Text("$bpm", fontWeight = FontWeight.SemiBold)
                        }
                        Text("Heart rate (bpm)", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (state.status == RunSessionStatus.PAUSED) {
                Text("Paused", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
            } else if (isCountdown) {
                Text("Get ready", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isCountdown) {
                    TextButton(onClick = { showDiscardConfirm = true }) {
                        Text("Cancel", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    if (state.status == RunSessionStatus.PAUSED) {
                        OutlinedButton(onClick = onResumeRun) { Text("Resume") }
                    } else {
                        OutlinedButton(onClick = onPauseRun) { Text("Pause") }
                    }
                    Button(onClick = onFinishRun) { Text("Finish") }
                    TextButton(onClick = { showDiscardConfirm = true }) {
                        Text("Discard", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Discard run?") },
            text = { Text("The tracked route and stats will be lost.") },
            confirmButton = {
                TextButton(onClick = { onDiscardRun(); showDiscardConfirm = false }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) { Text("Keep tracking") }
            }
        )
    }
}

@Composable
private fun RunSummaryCard(
    completed: CompletedRunUi,
    onDismissRunSummary: () -> Unit,
    onUpdateRunTag: (String) -> Unit,
    onSaveTreadmillDistance: (String) -> Unit
) {
    val summary = completed.summary
    val isTreadmill = summary.activityType == "treadmill"
    var tagInput by remember(summary.id, summary.routeTag) { mutableStateOf(summary.routeTag) }
    var distanceInput by remember(summary.id) { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when (summary.activityType) {
                    "walking" -> "Walk finished"
                    "treadmill" -> "Treadmill finished"
                    else -> "Run finished"
                },
                style = MaterialTheme.typography.titleMedium
            )
            if (completed.points.size >= 2) {
                RunMapView(
                    points = completed.points,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            }
            completed.newRecords.forEach { record ->
                Text(
                    "New record — ${record.distanceKm} km in ${formatRunElapsed(record.seconds.toLong())}!",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (isTreadmill) {
                Text(
                    "Distance: " + if (summary.distanceM > 0) {
                        String.format(Locale.US, "%.2f km", summary.distanceM / 1000.0)
                    } else {
                        "—"
                    }
                )
                Text("Time: ${formatRunElapsed(summary.durationS)}")
                if (summary.distanceM > 0) {
                    Text("Avg pace: ${formatRunPace(summary.avgPaceSPerKm)}")
                }
            } else {
                Text("Distance: " + String.format(Locale.US, "%.2f km", summary.distanceM / 1000.0))
                Text("Time: ${formatRunElapsed(summary.durationS)}")
                Text("Avg pace: ${formatRunPace(summary.avgPaceSPerKm)}")
                Text("Max speed: " + String.format(Locale.US, "%.1f km/h", summary.maxSpeedMps * 3.6))
            }
            val hasHeartRate =
                summary.avgHeartRateBpm != null || summary.maxHeartRateBpm != null || completed.heartRateSamples.isNotEmpty()
            var showHeartRate by remember(summary.id, summary.avgHeartRateBpm, summary.maxHeartRateBpm) { mutableStateOf(false) }
            if (hasHeartRate) {
                TextButton(onClick = { showHeartRate = !showHeartRate }) {
                    Text(if (showHeartRate) "Hide heart rate" else "Show heart rate")
                }
                if (showHeartRate) {
                    HeartRateSummaryCard(
                        avgHeartRateBpm = summary.avgHeartRateBpm,
                        maxHeartRateBpm = summary.maxHeartRateBpm,
                        samples = completed.heartRateSamples,
                    )
                }
            }
            val splits = remember(summary.splitsJson) { parseRunSplits(summary.splitsJson) }
            if (splits.isNotEmpty()) {
                Text("Splits", fontWeight = FontWeight.SemiBold)
                splits.forEach { (km, seconds) ->
                    Text("km $km   ${formatRunElapsed(seconds.toLong())}")
                }
            }
            if (isTreadmill) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = distanceInput,
                        onValueChange = { distanceInput = it },
                        label = { Text("Distance (km, optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onSaveTreadmillDistance(distanceInput) }) { Text("Save distance") }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = tagInput,
                        onValueChange = { tagInput = it },
                        label = { Text("Route tag") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onUpdateRunTag(tagInput) }) { Text("Save tag") }
                }
            }
            Button(onClick = onDismissRunSummary, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

private fun formatRunElapsed(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

private fun formatRunPace(secPerKm: Double?): String {
    if (secPerKm == null || secPerKm.isNaN() || secPerKm.isInfinite()) return "–:–– /km"
    val total = Math.round(secPerKm)
    return String.format(Locale.US, "%d:%02d /km", total / 60, total % 60)
}

private fun parseRunSplits(json: String): List<Pair<Int, Int>> {
    return try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            o.optInt("km") to o.optInt("seconds")
        }
    } catch (_: Exception) {
        emptyList()
    }
}
