package fi.okko.training_calculator.history

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.HiitWorkoutSummary
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.RunRepository
import fi.okko.training_calculator.data.RunSummary
import fi.okko.training_calculator.run.TrackPoint
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutSummary
import fi.okko.training_calculator.heartrate.HeartRateSample
import fi.okko.training_calculator.ui.common.parseDecimalInput
import fi.okko.training_calculator.ui.common.suggestedWorkoutTemplateName
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun historyStartOfMonthMillis(timeMillis: Long): Long {
    return Calendar.getInstance().apply {
        timeInMillis = timeMillis
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun historyMonthLabel(monthStartMillis: Long): String {
    return SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(monthStartMillis))
}

sealed interface HistoryItem {
    val id: Long
    val startedAtMillis: Long

    data class Standard(val workout: WorkoutSummary) : HistoryItem {
        override val id: Long = workout.id
        override val startedAtMillis: Long = workout.startedAtMillis
    }

    data class Hiit(val workout: HiitWorkoutSummary) : HistoryItem {
        override val id: Long = workout.id
        override val startedAtMillis: Long = workout.startedAtMillis
    }

    data class Run(val run: RunSummary) : HistoryItem {
        override val id: Long = run.id
        override val startedAtMillis: Long = run.startedAtMillis
    }
}

data class EditableWorkoutEntry(
    val entryId: Long,
    val moveIdx: Int,
    val setNo: Int,
    val moveName: String,
    val repsInput: String,
    val weightInput: String,
    val durationInput: String = "",
    val trackingMode: TrackingMode = TrackingMode.WEIGHT,
    val side: MoveSide = MoveSide.BOTH,
    val markedForDeletion: Boolean = false
)

data class HistoryUiState(
    val historyItems: List<HistoryItem> = emptyList(),
    val details: Map<Long, List<WorkoutEntryItem>> = emptyMap(),
    val expandedWorkoutIds: Set<Long> = emptySet(),
    val selectedMonthStartMillis: Long = historyStartOfMonthMillis(System.currentTimeMillis()),
    val selectedMonthLabel: String = historyMonthLabel(historyStartOfMonthMillis(System.currentTimeMillis())),
    val canGoToNextMonth: Boolean = false,
    val deleteConfirmation: HistoryItem? = null,
    val saveTemplateWorkoutId: Long? = null,
    val saveTemplateNameInput: String = "",
    val saveTemplateStatus: String? = null,
    val templateSavedVersion: Int = 0,
    val editWorkoutId: Long? = null,
    val editEntries: List<EditableWorkoutEntry> = emptyList(),
    val editStatus: String? = null,
    val expandedHiitIds: Set<Long> = emptySet(),
    val expandedRunIds: Set<Long> = emptySet(),
    val runPoints: Map<Long, List<TrackPoint>> = emptyMap(),
    val workoutHeartRateSamples: Map<Long, List<HeartRateSample>> = emptyMap(),
    val hiitHeartRateSamples: Map<Long, List<HeartRateSample>> = emptyMap(),
    val runHeartRateSamples: Map<Long, List<HeartRateSample>> = emptyMap(),
    val runTagEditTarget: RunSummary? = null,
    val runTagInput: String = ""
)

class HistoryViewModel(
    private val repository: WorkoutRepository,
    private val runRepository: RunRepository? = null
) : ViewModel() {

    var uiState by mutableStateOf(HistoryUiState())
        private set

    // No init-time refresh: the History tab's composable refreshes on entry
    // (MainActivity LaunchedEffect), so loading here would run the queries at
    // app startup even when the tab is never opened.

    fun refreshHistory() {
        val selectedMonthStart = uiState.selectedMonthStartMillis
        val selectedMonthEnd = shiftMonthMillis(selectedMonthStart, months = 1)
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                val workouts = repository.getWorkoutHistory(selectedMonthStart, selectedMonthEnd)
                val hiitWorkouts = repository.getHiitWorkoutHistory(selectedMonthStart, selectedMonthEnd)
                val runs = runRepository?.getRunHistory(selectedMonthStart, selectedMonthEnd).orEmpty()
                HistoryBundle(workouts, hiitWorkouts, runs)
            }
            val mergedHistory = (data.standardWorkouts.map { HistoryItem.Standard(it) } +
                data.hiitWorkouts.map { HistoryItem.Hiit(it) } +
                data.runs.map { HistoryItem.Run(it) })
                .sortedByDescending { it.startedAtMillis }
            val currentMonthStart = historyStartOfMonthMillis(System.currentTimeMillis())
            uiState = uiState.copy(
                historyItems = mergedHistory,
                selectedMonthLabel = historyMonthLabel(selectedMonthStart),
                canGoToNextMonth = selectedMonthStart < currentMonthStart
            )
        }
    }

    fun showPreviousMonth() {
        uiState = uiState.copy(
            selectedMonthStartMillis = shiftMonthMillis(uiState.selectedMonthStartMillis, months = -1)
        )
        refreshHistory()
    }

    fun showNextMonth() {
        if (!uiState.canGoToNextMonth) return
        uiState = uiState.copy(
            selectedMonthStartMillis = shiftMonthMillis(uiState.selectedMonthStartMillis, months = 1)
        )
        refreshHistory()
    }

    fun requestSaveWorkoutAsTemplate(workoutId: Long) {
        val workout = uiState.historyItems
            .mapNotNull { (it as? HistoryItem.Standard)?.workout }
            .firstOrNull { it.id == workoutId }
        if (workout == null) {
            uiState = uiState.copy(saveTemplateStatus = "Workout not found.")
            return
        }
        uiState = uiState.copy(
            saveTemplateWorkoutId = workoutId,
            saveTemplateNameInput = suggestedWorkoutTemplateName(workout.startedAtMillis),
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
            if (uiState.workoutHeartRateSamples.containsKey(workoutId)) return
        }

        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                Pair(
                    repository.getWorkoutEntries(workoutId),
                    repository.getWorkoutHeartRateSamples(workoutId)
                )
            }
            val details = loaded.first
            val heartRateSamples = loaded.second
            uiState = uiState.copy(
                details = uiState.details + (workoutId to details),
                workoutHeartRateSamples = uiState.workoutHeartRateSamples + (workoutId to heartRateSamples)
            )
        }
    }

    fun toggleHiitExpand(workoutId: Long) {
        val expanded = uiState.expandedHiitIds
        if (expanded.contains(workoutId)) {
            uiState = uiState.copy(expandedHiitIds = expanded - workoutId)
            return
        }
        uiState = uiState.copy(expandedHiitIds = expanded + workoutId)
        if (!uiState.hiitHeartRateSamples.containsKey(workoutId)) {
            viewModelScope.launch {
                val heartRateSamples = withContext(Dispatchers.IO) {
                    repository.getHiitWorkoutHeartRateSamples(workoutId)
                }
                uiState = uiState.copy(
                    hiitHeartRateSamples = uiState.hiitHeartRateSamples + (workoutId to heartRateSamples)
                )
            }
        }
    }

    fun requestEdit(workoutId: Long) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                repository.getWorkoutEntries(workoutId)
            }
            uiState = uiState.copy(
                editWorkoutId = workoutId,
                editEntries = entries.map { entry ->
                    EditableWorkoutEntry(
                        entryId = entry.entryId,
                        moveIdx = entry.moveIdx,
                        setNo = entry.setNo,
                        moveName = entry.moveName,
                        repsInput = entry.reps.toString(),
                        weightInput = entry.weight.toString(),
                        durationInput = entry.durationSeconds.toString(),
                        trackingMode = entry.trackingMode,
                        side = entry.side
                    )
                },
                editStatus = null
            )
        }
    }

    fun onEditEntryRepsChanged(entryId: Long, value: String) {
        uiState = uiState.copy(
            editEntries = uiState.editEntries.map {
                if (it.entryId == entryId) it.copy(repsInput = value) else it
            },
            editStatus = null
        )
    }

    fun onEditEntryWeightChanged(entryId: Long, value: String) {
        uiState = uiState.copy(
            editEntries = uiState.editEntries.map {
                if (it.entryId == entryId) it.copy(weightInput = value) else it
            },
            editStatus = null
        )
    }

    fun onEditEntryDurationChanged(entryId: Long, value: String) {
        uiState = uiState.copy(
            editEntries = uiState.editEntries.map {
                if (it.entryId == entryId) it.copy(durationInput = value) else it
            },
            editStatus = null
        )
    }

    fun onEditEntryToggleDelete(entryId: Long) {
        uiState = uiState.copy(
            editEntries = uiState.editEntries.map {
                if (it.entryId == entryId) it.copy(markedForDeletion = !it.markedForDeletion) else it
            },
            editStatus = null
        )
    }

    fun cancelEdit() {
        uiState = uiState.copy(editWorkoutId = null, editEntries = emptyList(), editStatus = null)
    }

    fun confirmEdit() {
        val workoutId = uiState.editWorkoutId ?: return
        val drafts = uiState.editEntries

        if (drafts.all { it.markedForDeletion }) {
            uiState = uiState.copy(
                editStatus = "Cannot remove every set. Delete the whole workout instead."
            )
            return
        }

        val kept = drafts.filterNot { it.markedForDeletion }
        for (draft in kept) {
            if (draft.trackingMode == TrackingMode.TIME) {
                val secs = draft.durationInput.toIntOrNull()
                if (secs == null || secs <= 0) {
                    uiState = uiState.copy(
                        editStatus = "${draft.moveName} set #${draft.setNo}: seconds must be a positive number."
                    )
                    return
                }
            } else {
                val reps = draft.repsInput.toIntOrNull()
                val weight = parseDecimalInput(draft.weightInput)
                if (reps == null || reps <= 0) {
                    uiState = uiState.copy(
                        editStatus = "${draft.moveName} set #${draft.setNo}: reps must be a positive number."
                    )
                    return
                }
                if (weight == null || weight < 0) {
                    uiState = uiState.copy(
                        editStatus = "${draft.moveName} set #${draft.setNo}: weight must be zero or a positive number."
                    )
                    return
                }
            }
        }

        viewModelScope.launch {
            val refreshedDetails = withContext(Dispatchers.IO) {
                drafts.forEach { draft ->
                    if (draft.markedForDeletion) {
                        repository.deleteWorkoutEntry(draft.entryId)
                    } else if (draft.trackingMode == TrackingMode.TIME) {
                        repository.updateWorkoutEntry(
                            entryId = draft.entryId,
                            reps = 0,
                            weight = 0.0,
                            durationSeconds = draft.durationInput.toIntOrNull() ?: return@forEach
                        )
                    } else {
                        repository.updateWorkoutEntry(
                            entryId = draft.entryId,
                            reps = draft.repsInput.toIntOrNull() ?: return@forEach,
                            weight = parseDecimalInput(draft.weightInput) ?: return@forEach
                        )
                    }
                }
                repository.getWorkoutEntries(workoutId)
            }
            uiState = uiState.copy(
                editWorkoutId = null,
                editEntries = emptyList(),
                editStatus = null,
                details = uiState.details + (workoutId to refreshedDetails)
            )
            refreshHistory()
        }
    }

    fun requestDelete(item: HistoryItem) {
        uiState = uiState.copy(deleteConfirmation = item)
    }

    fun toggleRunMap(runId: Long) {
        val expanded = uiState.expandedRunIds
        if (expanded.contains(runId)) {
            uiState = uiState.copy(expandedRunIds = expanded - runId)
            return
        }
        uiState = uiState.copy(expandedRunIds = expanded + runId)
        if (!uiState.runPoints.containsKey(runId) || !uiState.runHeartRateSamples.containsKey(runId)) {
            val repo = runRepository ?: return
            viewModelScope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    Pair(repo.loadPoints(runId), repo.loadHeartRateSamples(runId))
                }
                uiState = uiState.copy(
                    runPoints = uiState.runPoints + (runId to loaded.first),
                    runHeartRateSamples = uiState.runHeartRateSamples + (runId to loaded.second)
                )
            }
        }
    }

    fun requestRunTagEdit(run: RunSummary) {
        uiState = uiState.copy(runTagEditTarget = run, runTagInput = run.routeTag)
    }

    fun onRunTagInput(value: String) {
        uiState = uiState.copy(runTagInput = value)
    }

    fun cancelRunTagEdit() {
        uiState = uiState.copy(runTagEditTarget = null, runTagInput = "")
    }

    fun saveRunTagEdit() {
        val target = uiState.runTagEditTarget ?: return
        val repo = runRepository ?: return
        val tag = uiState.runTagInput
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.updateRouteTag(target.id, tag) }
            uiState = uiState.copy(runTagEditTarget = null, runTagInput = "")
            refreshHistory()
        }
    }

    fun cancelDelete() {
        uiState = uiState.copy(deleteConfirmation = null)
    }

    fun confirmDelete() {
        val target = uiState.deleteConfirmation ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                when (target) {
                    is HistoryItem.Standard -> repository.deleteWorkout(target.id)
                    is HistoryItem.Hiit -> repository.deleteHiitWorkout(target.id)
                    is HistoryItem.Run -> runRepository?.deleteRun(target.id)
                }
            }
            uiState = uiState.copy(deleteConfirmation = null)
            refreshHistory()
        }
    }

    private data class HistoryBundle(
    val standardWorkouts: List<WorkoutSummary>,
    val hiitWorkouts: List<HiitWorkoutSummary>,
    val runs: List<RunSummary>
)

    private companion object {
        fun shiftMonthMillis(monthStartMillis: Long, months: Int): Long {
            return Calendar.getInstance().apply {
                timeInMillis = monthStartMillis
                add(Calendar.MONTH, months)
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
    }
}
