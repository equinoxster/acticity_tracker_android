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

enum class StatsTab {
    WORKOUTS,
    MOVES
}

data class StatsUiState(
    val workoutStats: WorkoutStats? = null,
    val moveStats: List<MoveStats> = emptyList(),
    val trendPointsByMove: Map<Long, List<MoveTrendPoint>> = emptyMap(),
    val selectedDateRange: DateRange = DateRange.ALL_TIME,
    val selectedTab: StatsTab = StatsTab.WORKOUTS,
    val selectedMoveId: Long? = null,
    val moveSelectionMessage: String? = null,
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
        val selectedMoveId = uiState.selectedMoveId
        viewModelScope.launch {
            uiState = uiState.copy(isLoading = true)
            val data = withContext(Dispatchers.IO) {
                val workoutStats = repository.getWorkoutStats(selectedRange)
                val moveStats = repository.getMoveStats(selectedRange)
                val trendPointsByMove = repository.getMoveTrendPoints(selectedRange).groupBy { it.moveId }
                Triple(workoutStats, moveStats, trendPointsByMove)
            }

            val resolvedMove = resolveSelectedMove(
                availableMoves = data.second,
                selectedMoveId = selectedMoveId
            )
            uiState = uiState.copy(
                workoutStats = data.first,
                moveStats = data.second,
                trendPointsByMove = data.third,
                selectedMoveId = resolvedMove.id,
                moveSelectionMessage = resolvedMove.message,
                isLoading = false
            )
        }
    }

    fun onDateRangeChanged(dateRange: DateRange) {
        if (uiState.selectedDateRange == dateRange) return
        uiState = uiState.copy(selectedDateRange = dateRange)
        refreshStats()
    }

    fun onTabSelected(tab: StatsTab) {
        if (uiState.selectedTab == tab) return
        uiState = uiState.copy(selectedTab = tab)
    }

    fun onMoveSelected(moveId: Long) {
        if (uiState.selectedMoveId == moveId) return
        if (uiState.moveStats.none { it.moveId == moveId }) return
        uiState = uiState.copy(
            selectedMoveId = moveId,
            moveSelectionMessage = null
        )
    }

    private fun resolveSelectedMove(
        availableMoves: List<MoveStats>,
        selectedMoveId: Long?
    ): ResolvedMoveSelection {
        if (availableMoves.isEmpty()) {
            return ResolvedMoveSelection(id = null, message = null)
        }

        val stillAvailable = selectedMoveId?.takeIf { id ->
            availableMoves.any { it.moveId == id }
        }
        if (stillAvailable != null) {
            return ResolvedMoveSelection(id = stillAvailable, message = null)
        }

        val fallbackMove = availableMoves.first()
        val message = if (selectedMoveId != null) {
            "Selected move not in this date range. Showing ${fallbackMove.moveName}."
        } else {
            null
        }
        return ResolvedMoveSelection(id = fallbackMove.moveId, message = message)
    }

    private data class ResolvedMoveSelection(
        val id: Long?,
        val message: String?
    )
}

