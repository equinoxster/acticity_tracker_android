package fi.okko.training_calculator.stats

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.DateRange
import fi.okko.training_calculator.data.MoveStats
import fi.okko.training_calculator.data.MoveTrendPoint
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StatsUiState(
    val workoutStats: WorkoutStats? = null,
    val moveStats: List<MoveStats> = emptyList(),
    val trendPointsByMove: Map<Long, List<MoveTrendPoint>> = emptyMap(),
    val selectedDateRange: DateRange = DateRange.ALL_TIME,
    val isLoading: Boolean = false
)

class StatsViewModel(
    private val repository: WorkoutRepository
) : ViewModel() {

    var uiState by mutableStateOf(StatsUiState(isLoading = true))
        private set

    init {
        refreshStats()
    }

    fun refreshStats() {
        val selectedRange = uiState.selectedDateRange
        viewModelScope.launch {
            uiState = uiState.copy(isLoading = true)
            val data = withContext(Dispatchers.IO) {
                val workoutStats = repository.getWorkoutStats(selectedRange)
                val moveStats = repository.getMoveStats(selectedRange)
                val trendPointsByMove = repository.getMoveTrendPoints(selectedRange).groupBy { it.moveId }
                Triple(workoutStats, moveStats, trendPointsByMove)
            }
            uiState = uiState.copy(
                workoutStats = data.first,
                moveStats = data.second,
                trendPointsByMove = data.third,
                isLoading = false
            )
        }
    }

    fun onDateRangeChanged(dateRange: DateRange) {
        if (uiState.selectedDateRange == dateRange) return
        uiState = uiState.copy(selectedDateRange = dateRange)
        refreshStats()
    }
}

