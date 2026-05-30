package fi.okko.training_calculator.workout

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
import fi.okko.training_calculator.ui.common.formatDuration

@Composable
fun WorkoutScreen(
    uiState: WorkoutUiState,
    onSelectMove: (Long) -> Unit = {},
    onRepsChanged: (String) -> Unit = {},
    onWeightChanged: (String) -> Unit = {},
    onStartWorkout: () -> Unit = {},
    onStartWorkoutFromTemplate: (Long) -> Unit = {},
    onAddSet: () -> Unit = {},
    onEndWorkout: () -> Unit = {},
    modifier: Modifier = Modifier,
    onAddExtraSet: () -> Unit = {}
) {
    Column(modifier = modifier.fillMaxSize()) {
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
                "Copy mode active: complete planned move sets in order. Moves are locked until the copied workout is done.",
                style = MaterialTheme.typography.bodySmall
            )
            if (planned != null) {
                Text(
                    "Next planned: Move #${planned.moveIdx} / Set #${planned.setNo} - ${planned.moveName}",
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

        if (uiState.inlineError != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
        }

         Spacer(modifier = Modifier.height(8.dp))

         Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
             Button(onClick = onAddSet) {
                 Text(if (uiState.isCopyModeActive) "Log planned set (current move)" else "Add set")
             }
             Button(onClick = onEndWorkout) {
                 Text("End workout")
             }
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
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(uiState.entries) { entry ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Move #${entry.moveIdx} / Set #${entry.setNo}: ${entry.moveName}")
                        Text("${entry.reps} reps @ ${entry.weight} kg")
                    }
                }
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
