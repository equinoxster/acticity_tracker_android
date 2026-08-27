package fi.okko.training_calculator.stats

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.DateRange
import fi.okko.training_calculator.data.ActivityStats
import fi.okko.training_calculator.data.MovePRs
import fi.okko.training_calculator.data.PrEvent
import fi.okko.training_calculator.data.RegimeRepository
import fi.okko.training_calculator.data.RepRanges
import fi.okko.training_calculator.data.RestStats
import fi.okko.training_calculator.data.StatsAggregator
import fi.okko.training_calculator.run.TrackPoint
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
    val errorMessage: String? = null,
    val runStats: RunStats? = null,
    val activityBreakdown: List<ActivityStats> = emptyList(),
    val weeklyRunDistance: List<Pair<Long, Double>> = emptyList(),
    val routeTags: List<String> = emptyList(),
    val selectedRouteTag: String? = null,
    val routeAttempts: List<RunSummary> = emptyList(),
    // Strength insights (trend/PR data is all-time; tonnage/ranges/rest follow the range)
    val weeklyTonnage: List<Pair<String, Double>> = emptyList(),
    val tonnageByGroup: Map<String, Double> = emptyMap(),
    val tonnageByHeight: Map<String, Double> = emptyMap(),
    val pushPullRatio: Double? = null,
    val repRanges: RepRanges? = null,
    val restStats: RestStats? = null,
    val recentPrEvents: List<PrEvent> = emptyList(),
    val selMoveE1rmTrend: List<Pair<Long, Double>> = emptyList(),
    val selMovePRs: MovePRs? = null,
    val selMoveAsymmetryTrend: List<Pair<Long, Double>> = emptyList(),
    val habits: HabitInsights? = null,
    val neglectedGroups: List<Pair<String, Long>> = emptyList(),
    val staleMoves: List<Pair<String, Long>> = emptyList(),
    val adherence: RegimeRepository.RegimeAdherence? = null,
    val yearNumbers: YearNumbers? = null,
    val activityWeeks: List<ActivityWeek> = emptyList(),
    val hiitWeeklyMinutes: List<Pair<String, Long>> = emptyList(),
    val longestHiitSeconds: Long? = null,
    val runInsights: RunInsights? = null,
    val runRecords: List<fi.okko.training_calculator.data.RunRecordEntry> = emptyList(),
    val routeHeatmap: List<List<TrackPoint>> = emptyList(),
    val showRouteHeatmap: Boolean = false
)

class StatsViewModel(
    private val repository: WorkoutRepository,
    private val runRepository: RunRepository,
    private val regimeRepository: RegimeRepository? = null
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
            uiState = uiState.copy(isLoading = true, errorMessage = null)
            try {
                val data = withContext(Dispatchers.IO) {
                    val workoutStats = repository.getWorkoutStats(selectedRange)
                    val moveStats = repository.getMoveStats(selectedRange)
                    val asymmetries = repository.getMoveAsymmetry(selectedRange)
                    val trendPointsByMove = repository.getMoveTrendPoints(selectedRange).groupBy { it.moveId }
                    val hiitStats = repository.getHiitWorkoutStats(selectedRange)
                    val hiitMoveStats = repository.getHiitMoveStats(selectedRange)
                    StatsBundle(workoutStats, moveStats, asymmetries, trendPointsByMove, hiitStats, hiitMoveStats)
                }
                val runBundle = withContext(Dispatchers.IO) {
                    Triple(
                        runRepository.getRunStats(selectedRange),
                        runRepository.getWeeklyDistance(selectedRange),
                        runRepository.distinctRouteTags()
                    )
                }
                val activityBreakdown = withContext(Dispatchers.IO) {
                    runRepository.getActivityBreakdown(selectedRange)
                }
                val now = System.currentTimeMillis()
                val insights = withContext(Dispatchers.IO) {
                    val rowsAll = repository.getSetRows(DateRange.ALL_TIME)
                    val rowsRange = if (selectedRange == DateRange.ALL_TIME) {
                        rowsAll
                    } else {
                        repository.getSetRows(selectedRange)
                    }
                    val startDurations = repository.getWorkoutStartDurations(DateRange.ALL_TIME)
                    val hiitAll = repository.getHiitWorkoutHistory()
                    runRepository.ensureRecordsBackfilled()
                    val runsAll = runRepository.getRunHistory(0, Long.MAX_VALUE)
                    val prEventsAll = StatsAggregator.recentPRs(rowsAll, limit = 1000)
                    val yearStart = java.util.Calendar.getInstance().apply {
                        timeInMillis = now
                        set(java.util.Calendar.MONTH, java.util.Calendar.JANUARY)
                        set(java.util.Calendar.DAY_OF_MONTH, 1)
                        set(java.util.Calendar.HOUR_OF_DAY, 0)
                        set(java.util.Calendar.MINUTE, 0)
                        set(java.util.Calendar.SECOND, 0)
                        set(java.util.Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    val lastByGroup = rowsAll.groupBy { it.movementGroup }
                        .mapValues { (_, r) -> r.maxOf { it.workoutStartedAtMillis } }
                    val dayMs = 86_400_000L
                    val lastByMove = rowsAll.groupBy { it.moveName }
                        .mapValues { (_, r) -> r.maxOf { it.workoutStartedAtMillis } }
                    StatsInsightsBundle(
                        weeklyTonnage = StatsAggregator.weeklyTonnage(rowsRange),
                        tonnageByGroup = StatsAggregator.tonnageByGroup(rowsRange),
                        tonnageByHeight = StatsAggregator.tonnageByHeight(rowsRange),
                        pushPullRatio = StatsAggregator.pushPullRatio(rowsRange),
                        repRanges = StatsAggregator.repRanges(rowsRange),
                        restStats = StatsAggregator.restStats(rowsRange),
                        recentPrEvents = prEventsAll.take(10),
                        rowsAll = rowsAll,
                        habits = StatsInsights.habits(startDurations.map { it.first }, hiitAll, runsAll, now),
                        neglectedGroups = lastByGroup.map { (g, t) -> g to (now - t) / dayMs }
                            .sortedByDescending { it.second },
                        staleMoves = lastByMove.map { (m, t) -> m to (now - t) / dayMs }
                            .filter { it.second >= 30 }
                            .sortedByDescending { it.second }
                            .take(10),
                        adherence = regimeRepository?.getAdherence(),
                        yearNumbers = StatsInsights.yearNumbers(
                            rowsAll, startDurations, hiitAll, runsAll,
                            prCountThisYear = prEventsAll.count { it.atMillis >= yearStart },
                            nowMillis = now
                        ),
                        activityWeeks = StatsInsights.weeklyActivityMinutes(startDurations, hiitAll, runsAll),
                        hiitWeeklyMinutes = hiitAll
                            .groupBy { fi.okko.training_calculator.ui.common.StatsMath.isoWeekKey(it.startedAtMillis) }
                            .map { (w, list) -> w to list.sumOf { it.durationSeconds } / 60 }
                            .sortedBy { it.first },
                        longestHiitSeconds = hiitAll.maxOfOrNull { it.durationSeconds },
                        runInsights = StatsInsights.runInsights(runsAll, activity = null, nowMillis = now),
                        runRecords = runRepository.getRunRecords()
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
                    runStats = runBundle.first,
                    activityBreakdown = activityBreakdown,
                    weeklyRunDistance = runBundle.second,
                    routeTags = runBundle.third,
                    selectedRouteTag = routeTag,
                    routeAttempts = attempts,
                    weeklyTonnage = insights.weeklyTonnage,
                    tonnageByGroup = insights.tonnageByGroup,
                    tonnageByHeight = insights.tonnageByHeight,
                    pushPullRatio = insights.pushPullRatio,
                    repRanges = insights.repRanges,
                    restStats = insights.restStats,
                    recentPrEvents = insights.recentPrEvents,
                    selMoveE1rmTrend = resolvedMove.id?.let {
                        StatsAggregator.e1rmTrend(insights.rowsAll, it)
                    } ?: emptyList(),
                    selMovePRs = resolvedMove.id?.let { StatsAggregator.movePRs(insights.rowsAll, it) },
                    selMoveAsymmetryTrend = resolvedMove.id?.let {
                        StatsAggregator.asymmetryTrend(insights.rowsAll, it)
                    } ?: emptyList(),
                    habits = insights.habits,
                    neglectedGroups = insights.neglectedGroups,
                    staleMoves = insights.staleMoves,
                    adherence = insights.adherence,
                    yearNumbers = insights.yearNumbers,
                    activityWeeks = insights.activityWeeks,
                    hiitWeeklyMinutes = insights.hiitWeeklyMinutes,
                    longestHiitSeconds = insights.longestHiitSeconds,
                    runInsights = insights.runInsights,
                    runRecords = insights.runRecords,
                    errorMessage = null,
                    isLoading = false
                )
            } catch (t: Throwable) {
                Log.e("StatsViewModel", "Stats refresh failed", t)
                uiState = uiState.copy(
                    workoutStats = null,
                    moveStats = emptyList(),
                    asymmetries = emptyList(),
                    trendPointsByMove = emptyMap(),
                    hiitStats = null,
                    hiitMoveStats = emptyList(),
                    runStats = null,
                    activityBreakdown = emptyList(),
                    weeklyRunDistance = emptyList(),
                    routeTags = emptyList(),
                    selectedRouteTag = null,
                    routeAttempts = emptyList(),
                    weeklyTonnage = emptyList(),
                    tonnageByGroup = emptyMap(),
                    tonnageByHeight = emptyMap(),
                    pushPullRatio = null,
                    repRanges = null,
                    restStats = null,
                    recentPrEvents = emptyList(),
                    selMoveE1rmTrend = emptyList(),
                    selMovePRs = null,
                    selMoveAsymmetryTrend = emptyList(),
                    habits = null,
                    neglectedGroups = emptyList(),
                    staleMoves = emptyList(),
                    adherence = null,
                    yearNumbers = null,
                    activityWeeks = emptyList(),
                    hiitWeeklyMinutes = emptyList(),
                    longestHiitSeconds = null,
                    runInsights = null,
                    runRecords = emptyList(),
                    errorMessage = "Stats unavailable: ${t.message ?: "Database error"}",
                    isLoading = false
                )
            }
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

    fun toggleRouteHeatmap() {
        val show = !uiState.showRouteHeatmap
        if (!show) {
            uiState = uiState.copy(showRouteHeatmap = false)
            return
        }
        viewModelScope.launch {
            val routes = withContext(Dispatchers.IO) { runRepository.loadAllRoutePoints() }
            uiState = uiState.copy(showRouteHeatmap = true, routeHeatmap = routes)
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



/** Off-main-thread computation results carried into the ui state in one hop. */
private class StatsInsightsBundle(
    val weeklyTonnage: List<Pair<String, Double>>,
    val tonnageByGroup: Map<String, Double>,
    val tonnageByHeight: Map<String, Double>,
    val pushPullRatio: Double?,
    val repRanges: RepRanges,
    val restStats: RestStats,
    val recentPrEvents: List<PrEvent>,
    val rowsAll: List<fi.okko.training_calculator.data.SetRow>,
    val habits: HabitInsights,
    val neglectedGroups: List<Pair<String, Long>>,
    val staleMoves: List<Pair<String, Long>>,
    val adherence: RegimeRepository.RegimeAdherence?,
    val yearNumbers: YearNumbers,
    val activityWeeks: List<ActivityWeek>,
    val hiitWeeklyMinutes: List<Pair<String, Long>>,
    val longestHiitSeconds: Long?,
    val runInsights: RunInsights,
    val runRecords: List<fi.okko.training_calculator.data.RunRecordEntry>
)
