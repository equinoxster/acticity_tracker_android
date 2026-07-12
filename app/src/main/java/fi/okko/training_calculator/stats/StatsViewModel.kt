package fi.okko.training_calculator.stats

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.BodyWeightEntry
import fi.okko.training_calculator.data.BodyWeightRepository
import fi.okko.training_calculator.data.DateKeys
import fi.okko.training_calculator.data.DateRange
import fi.okko.training_calculator.data.RunRepository
import fi.okko.training_calculator.data.RunStats
import fi.okko.training_calculator.data.RunSummary
import fi.okko.training_calculator.data.HiitMoveStats
import fi.okko.training_calculator.data.HiitWorkoutStats
import fi.okko.training_calculator.data.MoveAsymmetry
import fi.okko.training_calculator.data.MoveStats
import fi.okko.training_calculator.data.MoveTrendPoint
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutStats
import fi.okko.training_calculator.settings.DisplayPrefs
import fi.okko.training_calculator.ui.common.WeightUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class StatsTab {
    WORKOUTS,
    MOVES,
    HIIT,
    RUN
}

data class StatsUiState(
    val workoutStats: WorkoutStats? = null,
    val moveStats: List<MoveStats> = emptyList(),
    val asymmetries: List<MoveAsymmetry> = emptyList(),
    val trendPointsByMove: Map<Long, List<MoveTrendPoint>> = emptyMap(),
    val hiitStats: HiitWorkoutStats? = null,
    val hiitMoveStats: List<HiitMoveStats> = emptyList(),
    val selectedDateRange: DateRange = DateRange.ALL_TIME,
    val selectedTab: StatsTab = StatsTab.WORKOUTS,
    val selectedMoveId: Long? = null,
    val moveSelectionMessage: String? = null,
    val selectedHiitMoveId: Long? = null,
    val hiitSelectionMessage: String? = null,
    val isLoading: Boolean = false,
    val bodyWeights: List<BodyWeightEntry> = emptyList(),
    val useKg: Boolean = true,
    val weightInput: String = "",
    val weightInputError: String? = null,
    val weightDateKey: String = DateKeys.today(),
    val runStats: RunStats? = null,
    val weeklyRunDistance: List<Pair<Long, Double>> = emptyList(),
    val routeTags: List<String> = emptyList(),
    val selectedRouteTag: String? = null,
    val routeAttempts: List<RunSummary> = emptyList()
)

class StatsViewModel(
    private val repository: WorkoutRepository,
    private val bodyWeightRepository: BodyWeightRepository,
    private val displayPrefs: DisplayPrefs,
    private val runRepository: RunRepository
) : ViewModel() {

    // isLoading starts true so the screen shows a spinner until the first
    // refresh (triggered on tab entry by MainActivity) completes; there is no
    // init-time refresh, so app startup skips these queries entirely.
    var uiState by mutableStateOf(StatsUiState(isLoading = true))
        private set

    fun refreshStats() {
        val selectedRange = uiState.selectedDateRange
        val selectedMoveId = uiState.selectedMoveId
        viewModelScope.launch {
            uiState = uiState.copy(isLoading = true)
            val data = withContext(Dispatchers.IO) {
                val workoutStats = repository.getWorkoutStats(selectedRange)
                val moveStats = repository.getMoveStats(selectedRange)
                val asymmetries = repository.getMoveAsymmetry(selectedRange)
                val trendPointsByMove = repository.getMoveTrendPoints(selectedRange).groupBy { it.moveId }
                val hiitStats = repository.getHiitWorkoutStats(selectedRange)
                val hiitMoveStats = repository.getHiitMoveStats(selectedRange)
                StatsBundle(workoutStats, moveStats, asymmetries, trendPointsByMove, hiitStats, hiitMoveStats)
            }
            val bodyWeights = withContext(Dispatchers.IO) { bodyWeightRepository.list() }
            val runBundle = withContext(Dispatchers.IO) {
                Triple(
                    runRepository.getRunStats(selectedRange),
                    runRepository.getWeeklyDistance(selectedRange),
                    runRepository.distinctRouteTags()
                )
            }
            val routeTag = uiState.selectedRouteTag
                ?.takeIf { sel -> runBundle.third.any { it.equals(sel, ignoreCase = true) } }
                ?: runBundle.third.firstOrNull()
            val attempts = if (routeTag != null) {
                withContext(Dispatchers.IO) { runRepository.getRunsByTag(routeTag) }
            } else {
                emptyList()
            }

            val resolvedMove = resolveSelectedMove(
                availableMoves = data.moveStats,
                selectedMoveId = selectedMoveId
            )
            val resolvedHiitMove = resolveSelectedHiitMove(
                availableMoves = data.hiitMoveStats,
                selectedMoveId = uiState.selectedHiitMoveId
            )
            uiState = uiState.copy(
                workoutStats = data.workoutStats,
                moveStats = data.moveStats,
                asymmetries = data.asymmetries,
                trendPointsByMove = data.trendPointsByMove,
                hiitStats = data.hiitStats,
                hiitMoveStats = data.hiitMoveStats,
                selectedMoveId = resolvedMove.id,
                moveSelectionMessage = resolvedMove.message,
                selectedHiitMoveId = resolvedHiitMove.id,
                hiitSelectionMessage = resolvedHiitMove.message,
                bodyWeights = bodyWeights,
                useKg = displayPrefs.useKg(),
                runStats = runBundle.first,
                weeklyRunDistance = runBundle.second,
                routeTags = runBundle.third,
                selectedRouteTag = routeTag,
                routeAttempts = attempts,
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

    fun onHiitMoveSelected(moveId: Long) {
        if (uiState.selectedHiitMoveId == moveId) return
        if (uiState.hiitMoveStats.none { it.moveId == moveId }) return
        uiState = uiState.copy(
            selectedHiitMoveId = moveId,
            hiitSelectionMessage = null
        )
    }

    fun onRouteTagSelected(tag: String) {
        if (uiState.selectedRouteTag == tag) return
        uiState = uiState.copy(selectedRouteTag = tag)
        viewModelScope.launch {
            val attempts = withContext(Dispatchers.IO) { runRepository.getRunsByTag(tag) }
            uiState = uiState.copy(routeAttempts = attempts)
        }
    }

    fun onWeightInputChanged(value: String) {
        uiState = uiState.copy(weightInput = value, weightInputError = null)
    }

    fun onWeightDateSelected(utcMillis: Long) {
        uiState = uiState.copy(weightDateKey = DateKeys.fromUtcMillis(utcMillis))
    }

    fun saveBodyWeight() {
        val grams = WeightUnits.parseToGrams(uiState.weightInput, uiState.useKg)
        if (grams == null) {
            uiState = uiState.copy(weightInputError = "Enter a weight like 84.6")
            return
        }
        val dateKey = uiState.weightDateKey
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                bodyWeightRepository.upsert(dateKey, grams)
                bodyWeightRepository.list()
            }
            uiState = uiState.copy(
                bodyWeights = entries,
                weightInput = "",
                weightDateKey = DateKeys.today()
            )
        }
    }

    fun deleteBodyWeight(dateKey: String) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                bodyWeightRepository.delete(dateKey)
                bodyWeightRepository.list()
            }
            uiState = uiState.copy(bodyWeights = entries)
        }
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

    private data class StatsBundle(
        val workoutStats: WorkoutStats?,
        val moveStats: List<MoveStats>,
        val asymmetries: List<MoveAsymmetry>,
        val trendPointsByMove: Map<Long, List<MoveTrendPoint>>,
        val hiitStats: HiitWorkoutStats?,
        val hiitMoveStats: List<HiitMoveStats>
    )

    private data class ResolvedHiitMoveSelection(
        val id: Long?,
        val message: String?
    )

    private fun resolveSelectedHiitMove(
        availableMoves: List<HiitMoveStats>,
        selectedMoveId: Long?
    ): ResolvedHiitMoveSelection {
        if (availableMoves.isEmpty()) {
            return ResolvedHiitMoveSelection(id = null, message = null)
        }

        val stillAvailable = selectedMoveId?.takeIf { id ->
            availableMoves.any { it.moveId == id }
        }
        if (stillAvailable != null) {
            return ResolvedHiitMoveSelection(id = stillAvailable, message = null)
        }

        val fallbackMove = availableMoves.first()
        val message = if (selectedMoveId != null) {
            "Selected HIIT move not in this date range. Showing ${fallbackMove.moveName}."
        } else {
            null
        }
        return ResolvedHiitMoveSelection(id = fallbackMove.moveId, message = message)
    }
}

