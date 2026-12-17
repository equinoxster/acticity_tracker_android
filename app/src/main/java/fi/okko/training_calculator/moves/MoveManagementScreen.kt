package fi.okko.training_calculator.moves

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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MovementHeight
import fi.okko.training_calculator.data.MovementGroup
import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.TrackingMode

@Composable
fun MoveManagementScreen(
    uiState: MovesUiState,
    onInputNameChange: (String) -> Unit,
    onInputVideoChange: (String) -> Unit,
    onInputWeightNoteChange: (String) -> Unit,
    onFilterTextChange: (String) -> Unit,
    onHeightChange: (MovementHeight) -> Unit,
    onGroupChange: (MovementGroup) -> Unit,
    onLateralityChange: (Laterality) -> Unit,
    onTrackingModeChange: (TrackingMode) -> Unit,
    onShowCreateEditor: () -> Unit,
    onToggleShowDisabled: () -> Unit,
    onEdit: (MoveItem) -> Unit,
    onSave: () -> Unit,
    onCancelEdit: () -> Unit,
    onDelete: (MoveItem) -> Unit,
    onDisableEnable: (MoveItem) -> Unit,
    onDismissUsedMoveDialog: () -> Unit,
    onConfirmDisableUsedMove: () -> Unit,
    onConfirmLateralitySwitch: () -> Unit,
    onDismissLateralitySwitch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Text("Manage moves", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = uiState.filterText,
            onValueChange = onFilterTextChange,
            label = { Text("Filter moves") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search by name") }
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = uiState.showDisabled,
                onClick = onToggleShowDisabled,
                label = { Text("Show disabled") }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (!uiState.isEditorVisible) {
            Button(onClick = onShowCreateEditor) {
                Text("Create new move")
            }
            Spacer(modifier = Modifier.height(6.dp))
        } else {
            MoveEditor(
                uiState, onInputNameChange, onInputVideoChange, onInputWeightNoteChange, onHeightChange,
                onGroupChange, onLateralityChange, onTrackingModeChange, onSave, onCancelEdit
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        HorizontalDivider()
        Spacer(modifier = Modifier.height(if (uiState.isEditorVisible) 12.dp else 6.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            uiState.visibleMoves.forEach { move ->
                MoveRow(
                    move = move,
                    onEdit = { onEdit(move) },
                    onDelete = { onDelete(move) },
                    onDisableEnable = { onDisableEnable(move) }
                )
            }
        }
    }

    val pendingDisable = uiState.usedMoveDialog
    if (pendingDisable != null) {
        AlertDialog(
            onDismissRequest = onDismissUsedMoveDialog,
            title = { Text("Cannot delete used move") },
            text = {
                Text("${pendingDisable.name} is used in existing workouts or templates (including HIIT). Disable it so it is hidden from workout selection?")
            },
            confirmButton = {
                TextButton(onClick = onConfirmDisableUsedMove) {
                    Text("Disable now")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissUsedMoveDialog) {
                    Text("Cancel")
                }
            }
        )
    }

    if (uiState.confirmLateralitySwitch) {
        AlertDialog(
            onDismissRequest = onDismissLateralitySwitch,
            title = { Text("Switch to one side at a time?") },
            text = {
                Text("Past sets for this move will be updated so both the left and right side recorded the same reps and weight. This cannot be automatically undone.")
            },
            confirmButton = {
                TextButton(onClick = onConfirmLateralitySwitch) {
                    Text("Update history")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissLateralitySwitch) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MoveRow(
    move: MoveItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDisableEnable: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (move.isEnabled) 1f else 0.6f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(move.name, fontWeight = FontWeight.SemiBold)
            MoveVideoButton(move)
            if (move.weightNote.isNotBlank()) {
                Text(move.weightNote, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${move.movementHeight.name}", style = MaterialTheme.typography.bodySmall)
                if (move.movementHeight != MovementHeight.CORE) {
                    Text("${move.movementGroup.name}", style = MaterialTheme.typography.bodySmall)
                }
                if (move.laterality == Laterality.UNILATERAL) {
                    Text("One side at a time", style = MaterialTheme.typography.bodySmall)
                }
                if (move.trackingMode == TrackingMode.TIME) {
                    Text("Time", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!move.isEnabled) {
                Text("Disabled", style = MaterialTheme.typography.bodySmall)
            }
            Row(modifier = Modifier.padding(top = 8.dp)) {
                TextButton(onClick = onEdit) {
                    Text("Edit")
                }
                TextButton(onClick = onDelete) {
                    Text("Delete")
                }
                TextButton(onClick = onDisableEnable) {
                    Text(if (move.isEnabled) "Disable" else "Re-enable")
                }
            }
        }
    }
}




@Composable
internal fun MoveEditor(
    uiState: MovesUiState,
    onInputNameChange: (String) -> Unit,
    onInputVideoChange: (String) -> Unit,
    onInputWeightNoteChange: (String) -> Unit,
    onHeightChange: (MovementHeight) -> Unit,
    onGroupChange: (MovementGroup) -> Unit,
    onLateralityChange: (Laterality) -> Unit,
    onTrackingModeChange: (TrackingMode) -> Unit,
    onSave: () -> Unit,
    onCancelEdit: () -> Unit,
) {
    OutlinedTextField(
        value = uiState.inputName,
        onValueChange = onInputNameChange,
        label = {
            Text(if (uiState.isEditing) "Edit move name" else "New move name")
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        isError = uiState.inlineError != null
    )

    Spacer(modifier = Modifier.height(8.dp))
    OutlinedTextField(
        value = uiState.inputVideo,
        onValueChange = onInputVideoChange,
        label = { Text("YouTube link (optional)") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )

    if (uiState.selectedTrackingMode == TrackingMode.WEIGHT) {
        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = uiState.inputWeightNote,
            onValueChange = onInputWeightNoteChange,
            label = { Text("Weight note (optional)") },
            supportingText = {
                Text("${uiState.inputWeightNote.length}/${MovesViewModel.MAX_WEIGHT_NOTE_LENGTH}")
            },
            modifier = Modifier.fillMaxWidth(),
            isError = uiState.inlineError == "Weight note must be 200 characters or fewer.",
            minLines = 2,
            maxLines = 3
        )
    }

    if (uiState.inlineError != null) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(uiState.inlineError, color = MaterialTheme.colorScheme.error)
    }

    Spacer(modifier = Modifier.height(8.dp))

    Text("Upper, Lower, or Core?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = uiState.selectedHeight == MovementHeight.UPPER,
                onClick = { onHeightChange(MovementHeight.UPPER) }
            )
            Text("Upper")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = uiState.selectedHeight == MovementHeight.LOWER,
                onClick = { onHeightChange(MovementHeight.LOWER) }
            )
            Text("Lower")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = uiState.selectedHeight == MovementHeight.CORE,
                onClick = { onHeightChange(MovementHeight.CORE) }
            )
            Text("Core")
        }
    }

    if (uiState.selectedHeight != MovementHeight.CORE) {
        Spacer(modifier = Modifier.height(8.dp))

        Text("Legs, Push, or Pull?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = uiState.selectedGroup == MovementGroup.LEGS,
                    onClick = { onGroupChange(MovementGroup.LEGS) }
                )
                Text("Legs")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = uiState.selectedGroup == MovementGroup.PUSH,
                    onClick = { onGroupChange(MovementGroup.PUSH) }
                )
                Text("Push")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = uiState.selectedGroup == MovementGroup.PULL,
                    onClick = { onGroupChange(MovementGroup.PULL) }
                )
                Text("Pull")
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Text("Sides?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = uiState.selectedLaterality == Laterality.BILATERAL,
                onClick = { onLateralityChange(Laterality.BILATERAL) }
            )
            Text("Both at once")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = uiState.selectedLaterality == Laterality.UNILATERAL,
                onClick = { onLateralityChange(Laterality.UNILATERAL) }
            )
            Text("One side at a time")
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Text("Track by:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = uiState.selectedTrackingMode == TrackingMode.WEIGHT,
                enabled = !uiState.isTrackingModeLocked,
                onClick = { onTrackingModeChange(TrackingMode.WEIGHT) }
            )
            Text("Weight")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = uiState.selectedTrackingMode == TrackingMode.TIME,
                enabled = !uiState.isTrackingModeLocked,
                onClick = { onTrackingModeChange(TrackingMode.TIME) }
            )
            Text("Time (seconds)")
        }
    }
    if (uiState.isTrackingModeLocked) {
        Text(
            "Locked — move already used in a workout",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSave, enabled = !uiState.isSaving) {
            Text(if (uiState.isEditing) "Save" else "Create")
        }
        TextButton(onClick = onCancelEdit, enabled = !uiState.isSaving) {
            Text("Cancel")
        }
    }
}
