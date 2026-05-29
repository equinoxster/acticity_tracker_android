package fi.okko.training_calculator.history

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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.ui.common.formatDateTime
import fi.okko.training_calculator.ui.common.formatDuration

@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    onToggleExpand: (Long) -> Unit,
    onRefresh: () -> Unit,
    onRequestDelete: (Long) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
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

        if (uiState.workouts.isEmpty()) {
            Text("No completed workouts yet.")
            return@Column
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(uiState.workouts, key = { it.id }) { workout ->
                val expanded = uiState.expandedWorkoutIds.contains(workout.id)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            formatDateTime(workout.startedAtMillis),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text("Duration: ${formatDuration(workout.durationSeconds)}")
                        Text("Sets: ${workout.setCount}, entries: ${workout.entryCount}")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(onClick = { onToggleExpand(workout.id) }) {
                                Text(if (expanded) "Hide details" else "Show details")
                            }
                            TextButton(onClick = { onRequestDelete(workout.id) }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }

                        if (expanded) {
                            val workoutDetails = uiState.details[workout.id].orEmpty()
                            if (workoutDetails.isEmpty()) {
                                Text("Loading details...")
                            } else {
                                workoutDetails.forEach { detail ->
                                    Text("Set ${detail.setIndex}: ${detail.moveName} - ${detail.reps} reps @ ${detail.weight} kg")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val deleteTarget = uiState.deleteConfirmation
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text("Delete workout?") },
            text = {
                Text("Are you sure you want to delete this workout from ${formatDateTime(deleteTarget.startedAtMillis)}? This cannot be undone.")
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
}


