package fi.okko.training_calculator.history

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.MoveStats
import fi.okko.training_calculator.data.MoveTrendPoint
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HistoryUiState(
    val workouts: List<WorkoutSummary> = emptyList(),
    val details: Map<Long, List<WorkoutEntryItem>> = emptyMap(),
    val moveStats: List<MoveStats> = emptyList(),
    val trendPointsByMove: Map<Long, List<MoveTrendPoint>> = emptyMap(),
    val expandedWorkoutIds: Set<Long> = emptySet(),
    val deleteConfirmation: WorkoutSummary? = null,
    val copyRequestedWorkoutId: Long? = null,
    val saveTemplateWorkoutId: Long? = null,
    val saveTemplateNameInput: String = "",
    val saveTemplateStatus: String? = null,
    val templateSavedVersion: Int = 0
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
            val data = withContext(Dispatchers.IO) {
                val workouts = repository.getWorkoutHistory()
                val moveStats = repository.getMoveStats()
                val trendPointsByMove = repository.getMoveTrendPoints().groupBy { it.moveId }
                Triple(workouts, moveStats, trendPointsByMove)
            }
            uiState = uiState.copy(
                workouts = data.first,
                moveStats = data.second,
                trendPointsByMove = data.third
            )
        }
    }

    fun requestCopyWorkout(workoutId: Long) {
        uiState = uiState.copy(copyRequestedWorkoutId = workoutId)
    }

    fun requestSaveWorkoutAsTemplate(workoutId: Long) {
        val workout = uiState.workouts.firstOrNull { it.id == workoutId }
        if (workout == null) {
            uiState = uiState.copy(saveTemplateStatus = "Workout not found.")
            return
        }
        uiState = uiState.copy(
            saveTemplateWorkoutId = workoutId,
            saveTemplateNameInput = suggestedTemplateName(workout.startedAtMillis),
            saveTemplateStatus = null
        )
    }

    fun onSaveTemplateNameChanged(value: String) {
        uiState = uiState.copy(saveTemplateNameInput = value, saveTemplateStatus = null)
    }

    fun cancelSaveWorkoutAsTemplate() {
        uiState = uiState.copy(saveTemplateWorkoutId = null, saveTemplateNameInput = "")
    }

    fun confirmSaveWorkoutAsTemplate() {
        val workoutId = uiState.saveTemplateWorkoutId ?: return
        val name = uiState.saveTemplateNameInput.trim()
        if (name.isEmpty()) {
            uiState = uiState.copy(saveTemplateStatus = "Template name cannot be empty.")
            return
        }

        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                repository.saveWorkoutAsTemplate(workoutId, name)
            }
            if (saved) {
                uiState = uiState.copy(
                    saveTemplateWorkoutId = null,
                    saveTemplateNameInput = "",
                    saveTemplateStatus = "Template saved.",
                    templateSavedVersion = uiState.templateSavedVersion + 1
                )
            } else {
                uiState = uiState.copy(saveTemplateStatus = "Failed to save template. Name may already exist.")
            }
        }
    }

    fun consumeCopyWorkoutRequest() {
        uiState = uiState.copy(copyRequestedWorkoutId = null)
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

    private fun suggestedTemplateName(startedAtMillis: Long): String {
        val formatter = SimpleDateFormat("Workout yyyy-MM-dd HH:mm", Locale.getDefault())
        return formatter.format(Date(startedAtMillis))
    }
}
