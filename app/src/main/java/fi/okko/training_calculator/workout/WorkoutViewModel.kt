package fi.okko.training_calculator.workout

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.LastEntryInfo
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutTemplateEntry
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WorkoutUiState(
    val activeWorkoutId: Long? = null,
    val workoutStartMillis: Long? = null,
    val selectedMoveId: Long? = null,
    val repsInput: String = "",
    val weightInput: String = "",
    val inlineError: String? = null,
    val nowMillis: Long = System.currentTimeMillis(),
    val moves: List<MoveItem> = emptyList(),
    val entries: List<WorkoutEntryItem> = emptyList(),
    val copiedFromWorkoutId: Long? = null,
    val remainingTemplateEntries: List<WorkoutTemplateEntry> = emptyList(),
    val completedWorkoutVersion: Int = 0
) {
    val activeMoves: List<MoveItem>
        get() = moves.filter { it.isEnabled }
    val isCopyModeActive: Boolean
        get() = copiedFromWorkoutId != null && remainingTemplateEntries.isNotEmpty()
}

class WorkoutViewModel(
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository
) : ViewModel() {

    var uiState by mutableStateOf(WorkoutUiState())
        private set

    private var timerJob: Job? = null

    init {
        refreshMoves()
    }

    fun refreshMoves() {
        viewModelScope.launch {
            val moves = withContext(Dispatchers.IO) {
                moveRepository.getMoves(includeDisabled = true)
            }
            val selectedMoveStillAvailable = moves.any { it.id == uiState.selectedMoveId && it.isEnabled }
            uiState = uiState.copy(
                moves = moves,
                selectedMoveId = if (selectedMoveStillAvailable) uiState.selectedMoveId else null
            )
        }
    }

    fun refreshEntries() {
        val workoutId = uiState.activeWorkoutId ?: return
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutEntries(workoutId)
            }
            uiState = uiState.copy(entries = entries)
        }
    }

    fun onRepsChanged(value: String) {
        uiState = uiState.copy(repsInput = value, inlineError = null)
    }

    fun onWeightChanged(value: String) {
        uiState = uiState.copy(weightInput = value, inlineError = null)
    }

    fun onSelectMove(moveId: Long) {
        if (uiState.isCopyModeActive) return
        uiState = uiState.copy(selectedMoveId = moveId, inlineError = null)
        val workoutId = uiState.activeWorkoutId ?: return
        viewModelScope.launch {
            val lastEntry: LastEntryInfo? = withContext(Dispatchers.IO) {
                workoutRepository.getLastEntryInfoForWorkout(workoutId)
            }
            if (WorkoutSetPlanner.shouldReusePreviousSet(lastEntry?.moveId, moveId) && lastEntry != null) {
                val rounded = (lastEntry.weight * 100.0).roundToInt() / 100.0
                uiState = uiState.copy(weightInput = rounded.toString())
            }
        }
    }

    fun startWorkout() {
        viewModelScope.launch {
            val workoutId = withContext(Dispatchers.IO) { workoutRepository.startWorkout() }
            val startMillis = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutStartMillis(workoutId)
            }
            uiState = uiState.copy(
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis,
                selectedMoveId = null,
                repsInput = "",
                weightInput = "",
                inlineError = null,
                entries = emptyList(),
                copiedFromWorkoutId = null,
                remainingTemplateEntries = emptyList(),
                nowMillis = System.currentTimeMillis()
            )
            startTimer()
        }
    }

    fun startWorkoutFromHistory(workoutIdToCopy: Long) {
        if (uiState.activeWorkoutId != null) {
            uiState = uiState.copy(inlineError = "Finish the current workout before starting a copied workout.")
            return
        }
        viewModelScope.launch {
            val templateEntries = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutTemplateEntries(workoutIdToCopy)
            }
            if (templateEntries.isEmpty()) {
                uiState = uiState.copy(inlineError = "Selected workout has no entries to copy.")
                return@launch
            }

            val workoutId = withContext(Dispatchers.IO) { workoutRepository.startWorkout() }
            val startMillis = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutStartMillis(workoutId)
            }
            val firstEntry = templateEntries.first()

            uiState = uiState.copy(
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis,
                selectedMoveId = firstEntry.moveId,
                repsInput = firstEntry.reps.toString(),
                weightInput = firstEntry.weight.toString(),
                inlineError = null,
                entries = emptyList(),
                copiedFromWorkoutId = workoutIdToCopy,
                remainingTemplateEntries = templateEntries,
                nowMillis = System.currentTimeMillis()
            )
            startTimer()
        }
    }

    fun addSetEntry() {
        val workoutId = uiState.activeWorkoutId
        val plannedEntry = uiState.remainingTemplateEntries.firstOrNull()
        val moveId = if (uiState.isCopyModeActive) plannedEntry?.moveId else uiState.selectedMoveId
        val reps = uiState.repsInput.toIntOrNull()
        val weight = uiState.weightInput.toDoubleOrNull()

        when {
            workoutId == null || moveId == null -> {
                uiState = uiState.copy(inlineError = "Select a move first.")
                return
            }
            reps == null || reps <= 0 -> {
                uiState = uiState.copy(inlineError = "Reps must be a positive number.")
                return
            }
            weight == null || weight < 0 -> {
                uiState = uiState.copy(inlineError = "Weight must be zero or a positive number.")
                return
            }
        }

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = moveId,
                    reps = reps,
                    weight = weight
                )
            }
            uiState = uiState.copy(
                repsInput = "",
                inlineError = null
            )
            if (uiState.isCopyModeActive) {
                val remaining = uiState.remainingTemplateEntries.drop(1)
                if (remaining.isEmpty()) {
                    uiState = uiState.copy(
                        copiedFromWorkoutId = null,
                        remainingTemplateEntries = emptyList(),
                        selectedMoveId = null,
                        repsInput = "",
                        weightInput = "",
                        inlineError = "Copied workout completed. You can now add more moves normally."
                    )
                } else {
                    val next = remaining.first()
                    uiState = uiState.copy(
                        remainingTemplateEntries = remaining,
                        selectedMoveId = next.moveId,
                        repsInput = next.reps.toString(),
                        weightInput = next.weight.toString(),
                        inlineError = null
                    )
                }
            }
            refreshEntries()
        }
    }

    fun endWorkout() {
        val workoutId = uiState.activeWorkoutId ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workoutRepository.endWorkout(workoutId)
            }
            stopTimer()
            uiState = uiState.copy(
                activeWorkoutId = null,
                workoutStartMillis = null,
                selectedMoveId = null,
                repsInput = "",
                weightInput = "",
                inlineError = null,
                entries = emptyList(),
                copiedFromWorkoutId = null,
                remainingTemplateEntries = emptyList(),
                completedWorkoutVersion = uiState.completedWorkoutVersion + 1
            )
            refreshMoves()
        }
     }

     fun addExtraSetInCopyMode() {
        val workoutId = uiState.activeWorkoutId
        if (!uiState.isCopyModeActive || workoutId == null) {
            return
        }

        viewModelScope.launch {
            val previousEntry = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutEntries(workoutId).lastOrNull()
            }

            if (previousEntry == null) {
                uiState = uiState.copy(inlineError = "Log at least one set before adding an extra copied set.")
                return@launch
            }

            withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = previousEntry.moveId,
                    reps = previousEntry.reps,
                    weight = previousEntry.weight,
                    forceNewSet = true
                )
            }

            val shiftedRemaining = uiState.remainingTemplateEntries.map { entry ->
                entry.copy(setIndex = entry.setIndex + 1)
            }
            val nextPlanned = shiftedRemaining.firstOrNull()

            uiState = uiState.copy(
                remainingTemplateEntries = shiftedRemaining,
                selectedMoveId = nextPlanned?.moveId,
                repsInput = nextPlanned?.reps?.toString() ?: "",
                weightInput = nextPlanned?.weight?.toString() ?: "",
                inlineError = "Extra set added from previous set."
            )
            refreshEntries()
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (uiState.activeWorkoutId != null) {
                uiState = uiState.copy(nowMillis = System.currentTimeMillis())
                delay(1000)
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    override fun onCleared() {
        stopTimer()
        super.onCleared()
    }
}
