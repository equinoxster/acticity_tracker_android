package fi.okko.training_calculator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.LastEntryInfo
import fi.okko.training_calculator.data.MoveDeleteResult
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveSaveResult
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.TrainingRepository
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutSummary
import fi.okko.training_calculator.ui.theme.Training_calculatorTheme
import fi.okko.training_calculator.workout.WorkoutSetPlanner
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Training_calculatorTheme {
                TrainingTrackerApp()
            }
        }
    }
}

private enum class AppView {
    Workout,
    Moves,
    History
}

@Composable
private fun TrainingTrackerApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repository = remember { TrainingRepository(TrainingDbHelper(context.applicationContext)) }
    val scope = rememberCoroutineScope()

    var currentView by rememberSaveable { mutableStateOf(AppView.Workout) }

    var moveNameInput by rememberSaveable { mutableStateOf("") }
    var editingMoveId by rememberSaveable { mutableStateOf<Long?>(null) }
    var moveInlineError by remember { mutableStateOf<String?>(null) }
    var showDisabled by remember { mutableStateOf(false) }
    var usedMoveDialog by remember { mutableStateOf<MoveItem?>(null) }

    var activeWorkoutId by rememberSaveable { mutableStateOf<Long?>(null) }
    var workoutStartMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedMoveId by rememberSaveable { mutableStateOf<Long?>(null) }
    var repsInput by rememberSaveable { mutableStateOf("") }
    var weightInput by rememberSaveable { mutableStateOf("") }
    var workoutInlineError by remember { mutableStateOf<String?>(null) }
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }

    var moves by remember { mutableStateOf<List<MoveItem>>(emptyList()) }
    var workoutEntries by remember { mutableStateOf<List<WorkoutEntryItem>>(emptyList()) }
    var history by remember { mutableStateOf<List<WorkoutSummary>>(emptyList()) }
    val historyDetails = remember { mutableStateMapOf<Long, List<WorkoutEntryItem>>() }
    val expandedHistoryIds = remember { mutableStateListOf<Long>() }

    fun refreshMoves() {
        scope.launch {
            val refreshed = withContext(Dispatchers.IO) { repository.getMoves(includeDisabled = true) }
            moves = refreshed
            if (selectedMoveId != null && refreshed.none { it.id == selectedMoveId && it.isEnabled }) {
                selectedMoveId = null
            }
        }
    }

    fun refreshHistory() {
        scope.launch {
            history = withContext(Dispatchers.IO) { repository.getWorkoutHistory() }
        }
    }

    fun refreshEntries(workoutId: Long) {
        scope.launch {
            workoutEntries = withContext(Dispatchers.IO) { repository.getWorkoutEntries(workoutId) }
        }
    }

    fun maybeApplySuggestedWeight(workoutId: Long, moveId: Long) {
        scope.launch {
            val lastEntry: LastEntryInfo? = withContext(Dispatchers.IO) {
                repository.getLastEntryInfoForWorkout(workoutId)
            }
            if (WorkoutSetPlanner.shouldReusePreviousSet(lastEntry?.moveId, moveId) && lastEntry != null) {
                val rounded = (lastEntry.weight * 100.0).roundToInt() / 100.0
                weightInput = rounded.toString()
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshMoves()
        refreshHistory()
    }

    LaunchedEffect(activeWorkoutId) {
        while (activeWorkoutId != null) {
            nowMillis = System.currentTimeMillis()
            delay(1000)
        }
    }

    LaunchedEffect(activeWorkoutId) {
        val workoutId = activeWorkoutId
        if (workoutId != null) {
            refreshEntries(workoutId)
        }
    }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = currentView == AppView.Workout,
                    onClick = { currentView = AppView.Workout },
                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(index = 0, count = 3)
                ) {
                    Text("Workout")
                }
                SegmentedButton(
                    selected = currentView == AppView.Moves,
                    onClick = { currentView = AppView.Moves },
                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(index = 1, count = 3)
                ) {
                    Text("Moves")
                }
                SegmentedButton(
                    selected = currentView == AppView.History,
                    onClick = { currentView = AppView.History },
                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(index = 2, count = 3)
                ) {
                    Text("History")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            when (currentView) {
                AppView.Workout -> {
                    WorkoutView(
                        activeWorkoutId = activeWorkoutId,
                        workoutStartMillis = workoutStartMillis,
                        nowMillis = nowMillis,
                        moves = moves.filter { it.isEnabled },
                        selectedMoveId = selectedMoveId,
                        onSelectMove = { moveId ->
                            selectedMoveId = moveId
                            val workoutId = activeWorkoutId
                            if (workoutId != null) {
                                maybeApplySuggestedWeight(workoutId, moveId)
                            }
                        },
                        repsInput = repsInput,
                        onRepsChanged = { repsInput = it },
                        weightInput = weightInput,
                        onWeightChanged = { weightInput = it },
                        inlineError = workoutInlineError,
                        entries = workoutEntries,
                        onStartWorkout = {
                            scope.launch {
                                val workoutId = withContext(Dispatchers.IO) { repository.startWorkout() }
                                activeWorkoutId = workoutId
                                workoutStartMillis = withContext(Dispatchers.IO) {
                                    repository.getWorkoutStartMillis(workoutId)
                                }
                                workoutEntries = emptyList()
                                selectedMoveId = null
                                repsInput = ""
                                weightInput = ""
                                workoutInlineError = null
                            }
                        },
                        onAddSet = {
                            val workoutId = activeWorkoutId
                            val moveId = selectedMoveId
                            val reps = repsInput.toIntOrNull()
                            val weight = weightInput.toDoubleOrNull()

                            if (workoutId == null || moveId == null) {
                                workoutInlineError = "Select a move first."
                                return@WorkoutView
                            }
                            if (reps == null || reps <= 0) {
                                workoutInlineError = "Reps must be a positive number."
                                return@WorkoutView
                            }
                            if (weight == null || weight <= 0) {
                                workoutInlineError = "Weight must be a positive number."
                                return@WorkoutView
                            }

                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    repository.addWorkoutEntry(
                                        workoutId = workoutId,
                                        moveId = moveId,
                                        reps = reps,
                                        weight = weight
                                    )
                                }
                                repsInput = ""
                                workoutInlineError = null
                                refreshEntries(workoutId)
                            }
                        },
                        onEndWorkout = {
                            val workoutId = activeWorkoutId ?: return@WorkoutView
                            scope.launch {
                                withContext(Dispatchers.IO) { repository.endWorkout(workoutId) }
                                activeWorkoutId = null
                                workoutStartMillis = null
                                selectedMoveId = null
                                repsInput = ""
                                weightInput = ""
                                workoutEntries = emptyList()
                                workoutInlineError = null
                                refreshHistory()
                                refreshMoves()
                            }
                        }
                    )
                }

                AppView.Moves -> {
                    MoveManagementView(
                        inputName = moveNameInput,
                        onInputNameChange = {
                            moveNameInput = it
                            moveInlineError = null
                        },
                        editingMoveName = editingMoveId?.let { editId ->
                            moves.firstOrNull { it.id == editId }?.name
                        },
                        inlineError = moveInlineError,
                        showDisabled = showDisabled,
                        onToggleShowDisabled = { showDisabled = !showDisabled },
                        moves = if (showDisabled) moves else moves.filter { it.isEnabled },
                        onEdit = { move ->
                            editingMoveId = move.id
                            moveNameInput = move.name
                            moveInlineError = null
                        },
                        onSave = {
                            val editingId = editingMoveId
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    if (editingId == null) {
                                        repository.addMove(moveNameInput)
                                    } else {
                                        repository.updateMove(editingId, moveNameInput)
                                    }
                                }
                                when (result) {
                                    MoveSaveResult.Saved -> {
                                        moveInlineError = null
                                        moveNameInput = ""
                                        editingMoveId = null
                                        refreshMoves()
                                    }

                                    MoveSaveResult.EmptyName -> {
                                        moveInlineError = "Move name cannot be empty."
                                    }

                                    MoveSaveResult.DuplicateName -> {
                                        moveInlineError = "Move name already exists (case-insensitive)."
                                    }
                                }
                            }
                        },
                        onCancelEdit = {
                            editingMoveId = null
                            moveNameInput = ""
                            moveInlineError = null
                        },
                        onDelete = { move ->
                            scope.launch {
                                when (withContext(Dispatchers.IO) {
                                    repository.deleteMoveIfUnused(move.id)
                                }) {
                                    MoveDeleteResult.Deleted -> {
                                        if (editingMoveId == move.id) {
                                            editingMoveId = null
                                            moveNameInput = ""
                                        }
                                        moveInlineError = null
                                        refreshMoves()
                                    }

                                    MoveDeleteResult.UsedCannotDelete -> {
                                        usedMoveDialog = move
                                    }

                                    MoveDeleteResult.NotFound -> {
                                        moveInlineError = "Move no longer exists."
                                        refreshMoves()
                                    }
                                }
                            }
                        },
                        onDisableEnable = { move ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    repository.setMoveEnabled(move.id, !move.isEnabled)
                                }
                                refreshMoves()
                            }
                        }
                    )
                }

                AppView.History -> {
                    HistoryView(
                        history = history,
                        expandedHistoryIds = expandedHistoryIds,
                        details = historyDetails,
                        onToggleExpand = { workoutId ->
                            if (expandedHistoryIds.contains(workoutId)) {
                                expandedHistoryIds.remove(workoutId)
                            } else {
                                expandedHistoryIds.add(workoutId)
                                scope.launch {
                                    val details = withContext(Dispatchers.IO) {
                                        repository.getWorkoutEntries(workoutId)
                                    }
                                    historyDetails[workoutId] = details
                                }
                            }
                        },
                        onRefresh = { refreshHistory() }
                    )
                }
            }
        }
    }

    val pendingDisable = usedMoveDialog
    if (pendingDisable != null) {
        AlertDialog(
            onDismissRequest = { usedMoveDialog = null },
            title = { Text("Cannot delete used move") },
            text = {
                Text("${pendingDisable.name} is used in existing workouts. Disable it so it is hidden from workout selection?")
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            repository.setMoveEnabled(pendingDisable.id, false)
                        }
                        usedMoveDialog = null
                        refreshMoves()
                    }
                }) {
                    Text("Disable now")
                }
            },
            dismissButton = {
                TextButton(onClick = { usedMoveDialog = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun WorkoutView(
    activeWorkoutId: Long?,
    workoutStartMillis: Long?,
    nowMillis: Long,
    moves: List<MoveItem>,
    selectedMoveId: Long?,
    onSelectMove: (Long) -> Unit,
    repsInput: String,
    onRepsChanged: (String) -> Unit,
    weightInput: String,
    onWeightChanged: (String) -> Unit,
    inlineError: String?,
    entries: List<WorkoutEntryItem>,
    onStartWorkout: () -> Unit,
    onAddSet: () -> Unit,
    onEndWorkout: () -> Unit
) {
    if (activeWorkoutId == null) {
        Text("No active workout", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        Button(onClick = onStartWorkout) {
            Text("Start workout")
        }
        return
    }

    val elapsedSeconds = workoutStartMillis?.let { ((nowMillis - it) / 1000L).coerceAtLeast(0) } ?: 0L

    Text("Active workout", style = MaterialTheme.typography.titleMedium)
    Text("Elapsed: ${formatDuration(elapsedSeconds)}")
    Spacer(modifier = Modifier.height(12.dp))

    SimpleMovePicker(
        moves = moves,
        selectedMoveId = selectedMoveId,
        onSelectMove = onSelectMove
    )

    Spacer(modifier = Modifier.height(8.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = repsInput,
            onValueChange = onRepsChanged,
            label = { Text("Reps") },
            modifier = Modifier.weight(1f),
            singleLine = true
        )
        OutlinedTextField(
            value = weightInput,
            onValueChange = onWeightChanged,
            label = { Text("Weight") },
            modifier = Modifier.weight(1f),
            singleLine = true
        )
    }

    if (inlineError != null) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(inlineError, color = MaterialTheme.colorScheme.error)
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onAddSet) {
            Text("Add set entry")
        }
        Button(onClick = onEndWorkout) {
            Text("End workout")
        }
    }

    Spacer(modifier = Modifier.height(16.dp))
    Text("Current workout entries", fontWeight = FontWeight.SemiBold)
    Spacer(modifier = Modifier.height(6.dp))

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(entries) { entry ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Set ${entry.setIndex}: ${entry.moveName}")
                    Text("${entry.reps} reps @ ${entry.weight} kg")
                }
            }
        }
    }
}

@Composable
private fun SimpleMovePicker(
    moves: List<MoveItem>,
    selectedMoveId: Long?,
    onSelectMove: (Long) -> Unit
) {
    val selectedName = moves.firstOrNull { it.id == selectedMoveId }?.name ?: "Select move"
    var expanded by remember { mutableStateOf(false) }

    Column {
        Button(onClick = { expanded = true }) {
            Text(selectedName)
        }
        androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            moves.forEach { move ->
                androidx.compose.material3.DropdownMenuItem(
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

@Composable
private fun MoveManagementView(
    inputName: String,
    onInputNameChange: (String) -> Unit,
    editingMoveName: String?,
    inlineError: String?,
    showDisabled: Boolean,
    onToggleShowDisabled: () -> Unit,
    moves: List<MoveItem>,
    onEdit: (MoveItem) -> Unit,
    onSave: () -> Unit,
    onCancelEdit: () -> Unit,
    onDelete: (MoveItem) -> Unit,
    onDisableEnable: (MoveItem) -> Unit
) {
    Text("Manage moves", style = MaterialTheme.typography.titleMedium)
    Spacer(modifier = Modifier.height(8.dp))

    Row(verticalAlignment = Alignment.CenterVertically) {
        FilterChip(
            selected = showDisabled,
            onClick = onToggleShowDisabled,
            label = { Text("Show disabled") }
        )
    }

    Spacer(modifier = Modifier.height(8.dp))

    OutlinedTextField(
        value = inputName,
        onValueChange = onInputNameChange,
        label = {
            Text(if (editingMoveName == null) "New move name" else "Edit move name")
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        isError = inlineError != null
    )
    if (inlineError != null) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(inlineError, color = MaterialTheme.colorScheme.error)
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSave) {
            Text(if (editingMoveName == null) "Create" else "Save")
        }
        if (editingMoveName != null) {
            TextButton(onClick = onCancelEdit) {
                Text("Cancel")
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))
    HorizontalDivider()
    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(moves) { move ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (move.isEnabled) 1f else 0.6f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(move.name, fontWeight = FontWeight.SemiBold)
                    if (!move.isEnabled) {
                        Text("Disabled", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(modifier = Modifier.padding(top = 8.dp)) {
                        TextButton(onClick = { onEdit(move) }) {
                            Text("Edit")
                        }
                        TextButton(onClick = { onDelete(move) }) {
                            Text("Delete")
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        TextButton(onClick = { onDisableEnable(move) }) {
                            Text(if (move.isEnabled) "Disable" else "Re-enable")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryView(
    history: List<WorkoutSummary>,
    expandedHistoryIds: List<Long>,
    details: Map<Long, List<WorkoutEntryItem>>,
    onToggleExpand: (Long) -> Unit,
    onRefresh: () -> Unit
) {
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

    if (history.isEmpty()) {
        Text("No completed workouts yet.")
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(history) { workout ->
            val expanded = expandedHistoryIds.contains(workout.id)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        formatDateTime(workout.startedAtMillis),
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("Duration: ${formatDuration(workout.durationSeconds)}")
                    Text("Sets: ${workout.setCount}, entries: ${workout.entryCount}")
                    TextButton(onClick = { onToggleExpand(workout.id) }) {
                        Text(if (expanded) "Hide details" else "Show details")
                    }

                    if (expanded) {
                        val workoutDetails = details[workout.id].orEmpty()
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

private fun formatDateTime(millis: Long): String {
    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    return Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(formatter)
}

private fun formatDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

