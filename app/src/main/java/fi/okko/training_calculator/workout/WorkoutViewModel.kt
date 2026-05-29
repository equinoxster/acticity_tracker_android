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
    val completedWorkoutVersion: Int = 0
) {
    val activeMoves: List<MoveItem>
        get() = moves.filter { it.isEnabled }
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
                nowMillis = System.currentTimeMillis()
            )
            startTimer()
        }
    }

    fun addSetEntry() {
        val workoutId = uiState.activeWorkoutId
        val moveId = uiState.selectedMoveId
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
            weight == null || weight <= 0 -> {
                uiState = uiState.copy(inlineError = "Weight must be a positive number.")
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
                completedWorkoutVersion = uiState.completedWorkoutVersion + 1
            )
            refreshMoves()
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

