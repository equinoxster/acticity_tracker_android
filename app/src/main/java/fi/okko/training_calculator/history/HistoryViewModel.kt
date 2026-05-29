package fi.okko.training_calculator.history

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HistoryUiState(
    val workouts: List<WorkoutSummary> = emptyList(),
    val details: Map<Long, List<WorkoutEntryItem>> = emptyMap(),
    val expandedWorkoutIds: Set<Long> = emptySet(),
    val deleteConfirmation: WorkoutSummary? = null
)

class HistoryViewModel(
    private val repository: WorkoutRepository
) : ViewModel() {

    var uiState by mutableStateOf(HistoryUiState())
        private set

    init {
        refreshHistory()
    }

    fun refreshHistory() {
        viewModelScope.launch {
            val workouts = withContext(Dispatchers.IO) {
                repository.getWorkoutHistory()
            }
            uiState = uiState.copy(workouts = workouts)
        }
    }

    fun toggleExpand(workoutId: Long) {
        val isExpanded = uiState.expandedWorkoutIds.contains(workoutId)
        if (isExpanded) {
            uiState = uiState.copy(
                expandedWorkoutIds = uiState.expandedWorkoutIds - workoutId
            )
            return
        }

        uiState = uiState.copy(
            expandedWorkoutIds = uiState.expandedWorkoutIds + workoutId
        )

        if (uiState.details.containsKey(workoutId)) {
            return
        }

        viewModelScope.launch {
            val details = withContext(Dispatchers.IO) {
                repository.getWorkoutEntries(workoutId)
            }
            uiState = uiState.copy(
                details = uiState.details + (workoutId to details)
            )
        }
    }

    fun requestDelete(workout: WorkoutSummary) {
        uiState = uiState.copy(deleteConfirmation = workout)
    }

    fun cancelDelete() {
        uiState = uiState.copy(deleteConfirmation = null)
    }

    fun confirmDelete() {
        val workout = uiState.deleteConfirmation ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.deleteWorkout(workout.id)
            }
            uiState = uiState.copy(deleteConfirmation = null)
            refreshHistory()
        }
    }
}
