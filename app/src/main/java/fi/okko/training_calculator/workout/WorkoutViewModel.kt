package fi.okko.training_calculator.workout

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.LastEntryInfo
import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.PendingMoveSubstitution
import fi.okko.training_calculator.data.RegimeTemplateWeightUpdatePrompt
import fi.okko.training_calculator.data.HiitTemplate
import fi.okko.training_calculator.data.HiitTemplateRound
import fi.okko.training_calculator.data.HiitTemplateUpsertResult
import fi.okko.training_calculator.data.TemplateUpsertResult
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutTemplate
import fi.okko.training_calculator.data.WorkoutTemplateEntry
import fi.okko.training_calculator.data.WorkoutMode
import fi.okko.training_calculator.data.RunRepository
import fi.okko.training_calculator.data.RunSummary
import fi.okko.training_calculator.hiit.HiitCueEvent
import fi.okko.training_calculator.hiit.HiitCuePlayer
import fi.okko.training_calculator.hiit.HiitSessionHolder
import fi.okko.training_calculator.hiit.HiitSessionService
import fi.okko.training_calculator.hiit.HiitSessionState
import fi.okko.training_calculator.hiit.HiitSessionStatus
import fi.okko.training_calculator.heartrate.HeartRateMonitor
import fi.okko.training_calculator.heartrate.HeartRateMonitorState
import fi.okko.training_calculator.heartrate.HeartRateSample
import fi.okko.training_calculator.heartrate.computeHeartRateStatsFromSamples
import fi.okko.training_calculator.run.RunSessionHolder
import fi.okko.training_calculator.run.RunSessionService
import fi.okko.training_calculator.run.RunSessionState
import fi.okko.training_calculator.run.RunSessionStatus
import fi.okko.training_calculator.run.TrackPoint
import fi.okko.training_calculator.sync.RestApiSyncService
import fi.okko.training_calculator.ui.common.parseDecimalInput
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shown after a regime workout is saved: the moves swapped out during it, offered for keeping
 * in the regime's template so the substitute comes up automatically next cycle.
 */
data class RegimeSubstitutionPrompt(
    val templateId: Long,
    val substitutions: List<PendingMoveSubstitution>
)

data class WorkoutUiState(
    val selectedWorkoutMode: WorkoutMode = WorkoutMode.STANDARD,
    val activeWorkoutId: Long? = null,
    val workoutStartMillis: Long? = null,
    val selectedMoveId: Long? = null,
    val selectedSide: MoveSide = MoveSide.LEFT,
    val repsInput: String = "",
    val weightInput: String = "",
    val durationInput: String = "",
    // Countdown timer for time-tracked moves. Running iff moveTimerStartMillis != null; the
    // anchor is a monotonic clock reading, so the remaining time is recomputed rather than
    // accumulated. moveTimerWrittenInput is the duration the timer itself last wrote into
    // durationInput, which is how reset tells its own value from a newly prefilled preset.
    val moveTimerStartMillis: Long? = null,
    val moveTimerTargetSeconds: Int = 0,
    val moveTimerRemainingSeconds: Int = 0,
    val moveTimerFinished: Boolean = false,
    val moveTimerWrittenInput: String? = null,
    val inlineError: String? = null,
    val nowMillis: Long = System.currentTimeMillis(),
    val moves: List<MoveItem> = emptyList(),
    val entries: List<WorkoutEntryItem> = emptyList(),
    val templates: List<WorkoutTemplate> = emptyList(),
    val selectedTemplateId: Long? = null,
    val templateNameInput: String = "",
    val isTemplateEditorOpen: Boolean = false,
    val editingTemplateId: Long? = null,
    val templateDraftEntries: List<TemplateDraftEntry> = emptyList(),
    val pendingTemplateOverwrite: PendingTemplateOverwrite? = null,
    val copiedFromWorkoutId: Long? = null,
    val copiedFromTemplateId: Long? = null,
    val remainingTemplateEntries: List<WorkoutTemplateEntry> = emptyList(),
    val completedWorkoutVersion: Int = 0,
    val lastCompletedWorkoutId: Long? = null,
    // Discard signal for MainActivity: version triggers the effect, the flag is consumed
    // before acting so re-runs after activity recreation are no-ops.
    val discardedWorkoutVersion: Int = 0,
    val hasPendingDiscardNotice: Boolean = false,
    val hiitTemplates: List<HiitTemplate> = emptyList(),
    val selectedHiitTemplateId: Long? = null,
    val isHiitTemplateEditorOpen: Boolean = false,
    val editingHiitTemplateId: Long? = null,
    val hiitTemplateNameInput: String = "",
    val hiitWarmupSecondsInput: String = "",
    val hiitCooldownSecondsInput: String = "",
    val hiitTemplateDraftRounds: List<HiitTemplateDraftRound> = emptyList(),
    val pendingHiitTemplateOverwrite: PendingHiitTemplateOverwrite? = null,
    val activeHiitWorkoutId: Long? = null,
    val activeHiitTemplateId: Long? = null,
    val activeHiitWorkoutStartMillis: Long? = null,
    val activeHiitTemplateName: String = "",
    val hiitCurrentPhaseType: HiitPhaseType? = null,
    val hiitCurrentMoveName: String? = null,
    val hiitNextMoveName: String? = null,
    val hiitCurrentRoundIndex: Int? = null,
    val hiitPhaseRemainingSeconds: Int = 0,
    val hiitTotalRemainingSeconds: Int = 0,
    val hiitCurrentHeartRateBpm: Int? = null,
    val hiitSessionMessage: String? = null,
    val completedHiitWorkoutVersion: Int = 0,
    val lastCompletedHiitWorkoutId: Long? = null,
    val activeRunState: RunSessionState? = null,
    val runSetupType: String = "running",
    val runSetupTag: String = "",
    val runTagOptions: List<String> = emptyList(),
    val lastCompletedRun: CompletedRunUi? = null,
    val completedRunWorkoutVersion: Int = 0,
    val runSessionMessage: String? = null,
    val isLoadingRunSummary: Boolean = false,
    val runLoadingStep: String = "",
    val runLoadingError: String? = null,
    val moveOverloadHint: fi.okko.training_calculator.data.MoveOverloadHint? = null,
    val lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null,
    val heartRateState: HeartRateMonitorState = HeartRateMonitorState(),
    val pendingRegimeWeightPrompt: RegimeTemplateWeightUpdatePrompt? = null,
    val pendingRegimeWeightInput: String = "",
    val isSubstituteMovePickerOpen: Boolean = false,
    // Substitutions made during the active copy-mode workout, asked about when it is saved.
    val moveSubstitutions: List<PendingMoveSubstitution> = emptyList(),
    val regimeSubstitutionPrompt: RegimeSubstitutionPrompt? = null
) {
    val activeMoves: List<MoveItem>
        get() = moves.filter { it.isEnabled }
    val isSelectedMoveUnilateral: Boolean
        get() = activeLoggingMove?.laterality == Laterality.UNILATERAL
    val isSelectedMoveTimeTracked: Boolean
        get() = activeLoggingMove?.trackingMode == TrackingMode.TIME

    val isMoveTimerRunning: Boolean
        get() = moveTimerStartMillis != null

    /** What the countdown shows: the live remainder, a held 00:00 after it rang, else the field. */
    val moveTimerDisplaySeconds: Int
        get() = when {
            isMoveTimerRunning -> moveTimerRemainingSeconds
            moveTimerFinished -> 0
            else -> durationInput.toIntOrNull()?.coerceAtLeast(0) ?: 0
        }

    /** Startable whenever the field holds a duration, including while 00:00 is held after it rang. */
    val canStartMoveTimer: Boolean
        get() = !isMoveTimerRunning && (durationInput.toIntOrNull() ?: 0) > 0

    /**
     * Reset restores the target the current run started from. It stays off once something
     * else has taken over the seconds field — a new planned preset or a manual edit — so it
     * can never overwrite that with a stale target.
     */
    val canResetMoveTimer: Boolean
        get() = moveTimerTargetSeconds > 0 &&
            (isMoveTimerRunning || moveTimerFinished || durationInput == moveTimerWrittenInput)

    /** The move currently being logged: the planned move in copy mode, else the manually selected one. */
    private val activeLoggingMove: MoveItem?
        get() {
            val id = if (isCopyModeActive) remainingTemplateEntries.firstOrNull()?.moveId else selectedMoveId
            return moves.firstOrNull { it.id == id }
        }
    val isCopyModeActive: Boolean
        get() = (copiedFromWorkoutId != null || copiedFromTemplateId != null) && remainingTemplateEntries.isNotEmpty()

    /** Previous-loop performance for the set currently being logged in copy mode, if any. */
    val currentLastLoopSet: LastLoopSet?
        get() {
            val planned = remainingTemplateEntries.firstOrNull() ?: return null
            return WorkoutSetPlanner.lastLoopSetFor(lastLoopReference, planned.moveId, planned.setNo, selectedSide)
        }
    val isHiitActive: Boolean
        get() = activeHiitWorkoutId != null
    val isRunActive: Boolean
        get() = activeRunState?.status == RunSessionStatus.COUNTDOWN ||
            activeRunState?.status == RunSessionStatus.RUNNING ||
            activeRunState?.status == RunSessionStatus.PAUSED
    val isAnyWorkoutActive: Boolean
        get() = activeWorkoutId != null || activeHiitWorkoutId != null || isRunActive
}

data class CompletedRunUi(
    val summary: RunSummary,
    val points: List<TrackPoint>,
    val heartRateSamples: List<HeartRateSample>,
    val newRecords: List<fi.okko.training_calculator.data.RunRecordEntry> = emptyList()
)

data class TemplateDraftEntry(
    val rowId: Long,
    val moveId: Long?,
    val repsInput: String,
    val weightInput: String,
    val durationInput: String = ""
)

data class PendingTemplateOverwrite(
    val conflictingTemplateId: Long,
    val conflictingTemplateName: String
)

data class HiitTemplateDraftRound(
    val rowId: Long,
    val moveId: Long?,
    val activitySecondsInput: String,
    val restSecondsInput: String
)

data class PendingHiitTemplateOverwrite(
    val conflictingTemplateId: Long,
    val conflictingTemplateName: String
)

class WorkoutViewModel(
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository,
    private val restApiSyncService: RestApiSyncService? = null,
    private val appContext: Context? = null,
    private val runRepository: RunRepository? = null,
    private val heartRateMonitor: HeartRateMonitor? = null
) : ViewModel() {

    var uiState by mutableStateOf(WorkoutUiState())
        private set

    private var timerJob: Job? = null
    private var moveTimerJob: Job? = null
    private val moveCuePlayer: HiitCuePlayer? by lazy { appContext?.let { HiitCuePlayer(it) } }
    private var draftRowCounter: Long = 0L
    private val standardWorkoutHeartRateSamples = mutableListOf<HeartRateSample>()

    init {
        recoverOpenWorkout()
        refreshMoves()
        refreshTemplates()
        refreshHiitTemplates()
        observeHeartRateMonitor()
    }

    private fun observeHeartRateMonitor() {
        val monitor = heartRateMonitor ?: return
        viewModelScope.launch {
            monitor.state.collectLatest { state ->
                uiState = uiState.copy(heartRateState = state)
            }
        }
    }

    /**
     * The active workout id lives only in this ViewModel, so process death mid-workout
     * used to orphan the row (ended_at NULL) and its logged sets forever — history and
     * stats filter on ended_at IS NOT NULL. Re-adopt a recently interrupted workout on
     * startup; the repository finalizes or discards anything older.
     */
    private fun recoverOpenWorkout() {
        viewModelScope.launch {
            val open = withContext(Dispatchers.IO) { workoutRepository.recoverOpenWorkouts() }
            if (open != null && !uiState.isAnyWorkoutActive) {
                uiState = uiState.copy(
                    selectedWorkoutMode = WorkoutMode.STANDARD,
                    activeWorkoutId = open.workoutId,
                    workoutStartMillis = open.startedAtMillis,
                    inlineError = "Resumed a workout interrupted by an app restart.",
                    nowMillis = System.currentTimeMillis()
                )
                refreshEntries()
                startTimer()
            }
        }
    }

    fun refreshMoves(createdMoveName: String? = null) {
        val workoutId = uiState.activeWorkoutId
        viewModelScope.launch {
            val moves = withContext(Dispatchers.IO) {
                moveRepository.getMoves(includeDisabled = true)
            }
            val selectedMoveStillAvailable = moves.any { it.id == uiState.selectedMoveId && it.isEnabled }
            uiState = uiState.copy(
                moves = moves,
                selectedMoveId = if (selectedMoveStillAvailable) uiState.selectedMoveId else null
            )
            if (createdMoveName != null && workoutId != null && workoutId == uiState.activeWorkoutId) {
                val created = moves.firstOrNull { it.isEnabled && it.name == createdMoveName } ?: return@launch
                if (uiState.isCopyModeActive) substituteCurrentMove(created.id) else onSelectMove(created.id)
            }
        }
    }

    fun refreshTemplates() {
        viewModelScope.launch {
            val templates = withContext(Dispatchers.IO) {
                workoutRepository.getTemplates()
            }
            val selected = uiState.selectedTemplateId
            val stillExists = templates.any { it.id == selected }
            uiState = uiState.copy(
                templates = templates,
                selectedTemplateId = if (stillExists) selected else templates.firstOrNull()?.id
            )
        }
    }

    fun refreshHiitTemplates() {
        viewModelScope.launch {
            val templates = withContext(Dispatchers.IO) {
                workoutRepository.getHiitTemplates()
            }
            val selected = uiState.selectedHiitTemplateId
            val stillExists = templates.any { it.id == selected }
            uiState = uiState.copy(
                hiitTemplates = templates,
                selectedHiitTemplateId = if (stillExists) selected else templates.firstOrNull()?.id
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

    /**
     * Mirror of HiitSessionHolder into uiState, driven by a LaunchedEffect in
     * MainActivity (always composed, unlike WorkoutScreen — a session finishing while
     * another tab is open must still bump the version counters).
     */
    fun onHiitSessionStateChanged(state: HiitSessionState?) {
        when (state?.status) {
            null -> {
                // Stop-silent or acknowledged terminal: drop mirrored session state,
                // preserving whatever message the initiator set.
                if (uiState.activeHiitWorkoutId != null) {
                    uiState = uiState.clearedHiitSession()
                }
            }
            HiitSessionStatus.RUNNING -> {
                uiState = uiState.copy(
                    selectedWorkoutMode = WorkoutMode.HIIT,
                    activeHiitWorkoutId = state.workoutId,
                    activeHiitTemplateId = state.templateId,
                    activeHiitWorkoutStartMillis = state.startedAtMillis,
                    activeHiitTemplateName = state.templateName,
                    hiitCurrentPhaseType = state.phaseType,
                    hiitCurrentMoveName = state.moveName,
                    hiitNextMoveName = state.nextMoveName,
                    hiitCurrentRoundIndex = state.roundIndex,
                    hiitPhaseRemainingSeconds = state.phaseRemainingSeconds,
                    hiitTotalRemainingSeconds = state.totalRemainingSeconds,
                    hiitCurrentHeartRateBpm = state.currentHeartRateBpm
                )
            }
            HiitSessionStatus.FINISHED -> {
                HiitSessionHolder.acknowledgeTerminal()
                uiState = uiState.clearedHiitSession().copy(
                    hiitSessionMessage = "HIIT workout completed.",
                    completedHiitWorkoutVersion = uiState.completedHiitWorkoutVersion + 1,
                    lastCompletedHiitWorkoutId = state.workoutId,
                    selectedWorkoutMode = WorkoutMode.HIIT
                )
                refreshHiitTemplates()
            }
            HiitSessionStatus.CANCELLED -> {
                HiitSessionHolder.acknowledgeTerminal()
                uiState = uiState.clearedHiitSession().copy(
                    hiitSessionMessage = "HIIT workout discarded.",
                    selectedWorkoutMode = WorkoutMode.HIIT,
                    discardedWorkoutVersion = uiState.discardedWorkoutVersion + 1,
                    hasPendingDiscardNotice = true
                )
                refreshHiitTemplates()
            }
        }
    }

    fun onRepsChanged(value: String) {
        uiState = uiState.copy(repsInput = value, inlineError = null)
    }

    fun onWeightChanged(value: String) {
        uiState = uiState.copy(weightInput = value, inlineError = null)
    }

    fun onDurationChanged(value: String) {
        if (uiState.isMoveTimerRunning) return
        uiState = uiState.copy(durationInput = value, moveTimerFinished = false, inlineError = null)
    }

    /**
     * Counts the seconds field down for a time-tracked move. The countdown is anchored to a
     * monotonic clock reading instead of being accumulated, so a throttled tick or a screen
     * that slept while the set ran still lands on zero at the right moment.
     */
    fun startMoveTimer() {
        if (uiState.isMoveTimerRunning) return
        val target = uiState.durationInput.toIntOrNull()
        if (target == null || target <= 0) {
            uiState = uiState.copy(inlineError = "Seconds must be a positive number.")
            return
        }
        moveTimerJob?.cancel()
        uiState = uiState.copy(
            moveTimerStartMillis = SystemClock.elapsedRealtime(),
            moveTimerTargetSeconds = target,
            moveTimerRemainingSeconds = target,
            moveTimerFinished = false,
            moveTimerWrittenInput = null,
            inlineError = null
        )
        moveTimerJob = viewModelScope.launch {
            while (isActive) {
                val start = uiState.moveTimerStartMillis ?: break
                val remaining = MoveTimer.remainingSeconds(
                    targetSeconds = uiState.moveTimerTargetSeconds,
                    startMillis = start,
                    nowMillis = SystemClock.elapsedRealtime()
                )
                uiState = uiState.copy(moveTimerRemainingSeconds = remaining)
                if (remaining == 0) {
                    finishMoveTimer()
                    break
                }
                delay(MOVE_TIMER_TICK_MILLIS)
            }
        }
    }

    /** Stopping early logs what was actually done: the elapsed seconds replace the preset. */
    fun stopMoveTimer() {
        val start = uiState.moveTimerStartMillis ?: return
        val elapsed = MoveTimer.elapsedSeconds(
            targetSeconds = uiState.moveTimerTargetSeconds,
            startMillis = start,
            nowMillis = SystemClock.elapsedRealtime()
        )
        moveTimerJob?.cancel()
        moveTimerJob = null
        val written = if (elapsed > 0) elapsed.toString() else null
        uiState = uiState.copy(
            moveTimerStartMillis = null,
            moveTimerRemainingSeconds = 0,
            moveTimerFinished = false,
            durationInput = written ?: uiState.durationInput,
            moveTimerWrittenInput = written
        )
    }

    /** Puts the countdown and the seconds field back to the target the run started from. */
    fun resetMoveTimer() {
        val restoreTarget = uiState.canResetMoveTimer
        val target = uiState.moveTimerTargetSeconds
        moveTimerJob?.cancel()
        moveTimerJob = null
        uiState = uiState.copy(
            moveTimerStartMillis = null,
            moveTimerRemainingSeconds = 0,
            moveTimerFinished = false,
            moveTimerWrittenInput = null,
            durationInput = if (restoreTarget) target.toString() else uiState.durationInput,
            inlineError = null
        )
    }

    private fun finishMoveTimer() {
        moveTimerJob = null
        uiState = uiState.copy(
            moveTimerStartMillis = null,
            moveTimerRemainingSeconds = 0,
            moveTimerFinished = true
        )
        moveCuePlayer?.play(HiitCueEvent.Finished, viewModelScope)
    }

    /**
     * Drops the timer when the set being logged changes, so a countdown never carries over
     * to the next move and reset can never restore a target that belonged to the last one.
     */
    private fun cancelMoveTimer() {
        moveTimerJob?.cancel()
        moveTimerJob = null
        uiState = uiState.copy(
            moveTimerStartMillis = null,
            moveTimerTargetSeconds = 0,
            moveTimerRemainingSeconds = 0,
            moveTimerFinished = false,
            moveTimerWrittenInput = null
        )
    }

    fun onSelectSide(side: MoveSide) {
        uiState = uiState.copy(selectedSide = side)
    }

    fun onSelectMove(moveId: Long) {
        if (uiState.isCopyModeActive) return
        cancelMoveTimer()
        uiState = uiState.copy(selectedMoveId = moveId, selectedSide = MoveSide.LEFT, inlineError = null)
        val workoutId = uiState.activeWorkoutId ?: return
        viewModelScope.launch {
            val lastEntry: LastEntryInfo? = withContext(Dispatchers.IO) {
                workoutRepository.getLastEntryInfoForWorkout(workoutId)
            }
            if (WorkoutSetPlanner.shouldReusePreviousSet(lastEntry?.moveId, moveId) && lastEntry != null) {
                val isTime = uiState.moves.firstOrNull { it.id == moveId }?.trackingMode == TrackingMode.TIME
                uiState = if (isTime) {
                    uiState.copy(durationInput = lastEntry.durationSeconds.toString())
                } else {
                    val rounded = (lastEntry.weight * 100.0).roundToInt() / 100.0
                    uiState.copy(weightInput = rounded.toString())
                }
            }
            val hint = withContext(Dispatchers.IO) {
                workoutRepository.getMoveOverloadHint(moveId)
            }
            uiState = uiState.copy(moveOverloadHint = hint)
        }
    }

    fun onSelectTemplate(templateId: Long) {
        uiState = uiState.copy(selectedTemplateId = templateId, inlineError = null)
    }

    fun onWorkoutModeChanged(mode: WorkoutMode) {
        uiState = uiState.copy(selectedWorkoutMode = mode, inlineError = null)
    }

    // --- run sessions ---

    fun onRunTypeChanged(type: String) {
        uiState = uiState.copy(runSetupType = type, runSessionMessage = null)
    }

    fun onRunTagChanged(tag: String) {
        uiState = uiState.copy(runSetupTag = tag)
    }

    fun onRunPermissionDenied() {
        uiState = uiState.copy(runSessionMessage = "Location permission is required to track a run.")
    }

    fun refreshRunTags() {
        val repo = runRepository ?: return
        viewModelScope.launch {
            val tags = withContext(Dispatchers.IO) { repo.distinctRouteTags() }
            uiState = uiState.copy(runTagOptions = tags)
        }
    }

    fun startRun() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(runSessionMessage = "Finish the current workout before starting a run.")
            return
        }
        val context = appContext ?: return
        tryConnectPairedHeartRate()
        uiState = uiState.copy(
            selectedWorkoutMode = WorkoutMode.RUN,
            runSessionMessage = null,
            lastCompletedRun = null,
            isLoadingRunSummary = false,
            runLoadingStep = "",
            runLoadingError = null
        )
        // The service owns the session from here (DB row, GPS, recovery, notification).
        RunSessionService.start(context, uiState.runSetupType, uiState.runSetupTag)
    }

    fun pauseRun() {
        appContext?.let { RunSessionService.pause(it) }
    }

    fun resumeRun() {
        appContext?.let { RunSessionService.resume(it) }
    }

    fun finishRun() {
        val context = appContext ?: return
        uiState = uiState.copy(
            selectedWorkoutMode = WorkoutMode.RUN,
            runSessionMessage = null,
            lastCompletedRun = null,
            isLoadingRunSummary = true,
            runLoadingStep = "Saving run data…",
            runLoadingError = null
        )
        RunSessionService.finish(context)
    }

    fun discardRun() {
        appContext?.let { RunSessionService.discard(it) }
    }

    fun dismissRunSummary() {
        uiState = uiState.copy(
            lastCompletedRun = null,
            isLoadingRunSummary = false,
            runLoadingStep = "",
            runLoadingError = null
        )
    }

    fun dismissRunLoadingError() {
        uiState = uiState.copy(
            isLoadingRunSummary = false,
            runLoadingStep = "",
            runLoadingError = null,
            runSessionMessage = "Run was saved, but the summary could not be loaded. Check History to review it."
        )
    }

    fun updateCompletedRunTag(tagInput: String) {
        val repo = runRepository ?: return
        val current = uiState.lastCompletedRun ?: return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                repo.updateRouteTag(current.summary.id, tagInput)
                repo.getRunSummary(current.summary.id)
            }
            if (updated != null) {
                uiState = uiState.copy(lastCompletedRun = current.copy(summary = updated))
            }
            refreshRunTags()
        }
    }

    /** Optional distance for a finished treadmill session; recomputes pace, re-stamps updated_at. */
    fun saveTreadmillDistance(kmInput: String) {
        val repo = runRepository ?: return
        val current = uiState.lastCompletedRun ?: return
        val km = parseDecimalInput(kmInput)
        if (km == null || km <= 0) {
            uiState = uiState.copy(runSessionMessage = "Enter a distance like 5.0")
            return
        }
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                repo.updateRunDistance(current.summary.id, km * 1000.0)
                repo.getRunSummary(current.summary.id)
            }
            if (updated != null) {
                uiState = uiState.copy(
                    lastCompletedRun = current.copy(summary = updated),
                    completedRunWorkoutVersion = uiState.completedRunWorkoutVersion + 1,
                    runSessionMessage = null
                )
            }
        }
    }

    fun onRunSessionStateChanged(state: RunSessionState?) {
        when (state?.status) {
            null -> {
                if (uiState.activeRunState != null) {
                    uiState = uiState.copy(activeRunState = null)
                }
            }
            RunSessionStatus.COUNTDOWN, RunSessionStatus.RUNNING, RunSessionStatus.PAUSED -> {
                uiState = uiState.copy(
                    selectedWorkoutMode = WorkoutMode.RUN,
                    activeRunState = state,
                    runSessionMessage = null,
                    isLoadingRunSummary = false,
                    runLoadingStep = "",
                    runLoadingError = null
                )
            }
            RunSessionStatus.FINISHED -> {
                RunSessionHolder.acknowledgeTerminal()
                val runId = state.runId
                uiState = uiState.copy(
                    activeRunState = null,
                    selectedWorkoutMode = WorkoutMode.RUN,
                    completedRunWorkoutVersion = uiState.completedRunWorkoutVersion + 1,
                    runSessionMessage = null,
                    isLoadingRunSummary = true,
                    runLoadingStep = "Loading run summary…",
                    runLoadingError = null
                )
                val repo = runRepository
                if (repo == null) {
                    uiState = uiState.copy(
                        isLoadingRunSummary = false,
                        runLoadingStep = "",
                        runLoadingError = "Run summary is unavailable right now."
                    )
                    return
                }
                viewModelScope.launch {
                    try {
                        uiState = uiState.copy(runLoadingStep = "Loading run summary…")
                        val summary = withContext(Dispatchers.IO) { repo.getRunSummary(runId) }
                        if (summary == null) {
                            uiState = uiState.copy(
                                isLoadingRunSummary = false,
                                runLoadingStep = "",
                                runLoadingError = "The run was saved, but its summary could not be loaded."
                            )
                            return@launch
                        }
                        uiState = uiState.copy(runLoadingStep = "Loading GPS points…")
                        val points = withContext(Dispatchers.IO) { repo.loadPoints(runId) }
                        uiState = uiState.copy(runLoadingStep = "Loading heart rate…")
                        val heartRateSamples = withContext(Dispatchers.IO) { repo.loadHeartRateSamples(runId) }
                        uiState = uiState.copy(runLoadingStep = "Processing records…")
                        val owned = withContext(Dispatchers.IO) {
                            repo.getRunRecords().filter { it.runStartedAtMillis == summary.startedAtMillis }
                        }
                        uiState = uiState.copy(
                            runLoadingStep = if (points.size >= 2) "Preparing map…" else "Finalizing run summary…"
                        )
                        val loaded = CompletedRunUi(summary, points, heartRateSamples, owned)
                        uiState = uiState.copy(
                            lastCompletedRun = loaded,
                            isLoadingRunSummary = false,
                            runLoadingStep = "",
                            runLoadingError = null
                        )
                        refreshRunTags()
                    } catch (e: Exception) {
                        uiState = uiState.copy(
                            isLoadingRunSummary = false,
                            runLoadingStep = "",
                            runLoadingError = e.message ?: "Unknown error while loading the run summary."
                        )
                    }
                }
            }
            RunSessionStatus.DISCARDED -> {
                RunSessionHolder.acknowledgeTerminal()
                uiState = uiState.copy(
                    activeRunState = null,
                    selectedWorkoutMode = WorkoutMode.RUN,
                    runSessionMessage = "Run discarded."
                )
            }
        }
    }

    fun onSelectHiitTemplate(templateId: Long) {
        uiState = uiState.copy(selectedHiitTemplateId = templateId, hiitSessionMessage = null)
    }

    fun onTemplateNameChanged(value: String) {
        uiState = uiState.copy(
            templateNameInput = value,
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun onHiitTemplateNameChanged(value: String) {
        uiState = uiState.copy(
            hiitTemplateNameInput = value,
            hiitSessionMessage = null,
            pendingHiitTemplateOverwrite = null
        )
    }

    fun onHiitWarmupSecondsChanged(value: String) {
        uiState = uiState.copy(hiitWarmupSecondsInput = value, hiitSessionMessage = null)
    }

    fun onHiitCooldownSecondsChanged(value: String) {
        uiState = uiState.copy(hiitCooldownSecondsInput = value, hiitSessionMessage = null)
    }

    fun onHiitEndRounds() {
        uiState = uiState.copy(hiitSessionMessage = "Rounds are complete. Set the cooldown seconds below.")
    }

    private fun buildCopiedTemplateName(originalName: String): String {
        val trimmed = originalName.trim()
        return if (trimmed.isEmpty()) {
            "Template (copy)"
        } else {
            "$trimmed (copy)"
        }
    }

    fun copySelectedTemplate() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before copying templates.")
            return
        }
        val templateId = uiState.selectedTemplateId ?: run {
            uiState = uiState.copy(inlineError = "Select a template first.")
            return
        }
        val template = uiState.templates.firstOrNull { it.id == templateId }
        if (template == null) {
            uiState = uiState.copy(inlineError = "Template not found.")
            return
        }
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                workoutRepository.getTemplateEntries(templateId)
            }
            val draftEntries = if (entries.isEmpty()) {
                listOf(newDraftEntry(uiState.activeMoves.firstOrNull()?.id))
            } else {
                entries.map {
                    TemplateDraftEntry(
                        rowId = nextDraftRowId(),
                        moveId = it.moveId,
                        repsInput = it.reps.toString(),
                        weightInput = it.weight.toString(),
                        durationInput = if (it.durationSeconds > 0) it.durationSeconds.toString() else ""
                    )
                }
            }
            uiState = uiState.copy(
                isTemplateEditorOpen = true,
                editingTemplateId = null,
                templateNameInput = buildCopiedTemplateName(template.name),
                templateDraftEntries = draftEntries,
                pendingTemplateOverwrite = null,
                inlineError = null
            )
        }
    }

    fun copySelectedHiitTemplate() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(hiitSessionMessage = "Finish the active workout before copying HIIT templates.")
            return
        }
        val templateId = uiState.selectedHiitTemplateId ?: run {
            uiState = uiState.copy(hiitSessionMessage = "Select a HIIT template first.")
            return
        }
        val template = uiState.hiitTemplates.firstOrNull { it.id == templateId }
        if (template == null) {
            uiState = uiState.copy(hiitSessionMessage = "HIIT template not found.")
            return
        }
        viewModelScope.launch {
            val rounds = withContext(Dispatchers.IO) {
                workoutRepository.getHiitTemplateRounds(templateId)
            }
            val draftRounds = if (rounds.isEmpty()) {
                listOf(newHiitDraftRound(uiState.activeMoves.firstOrNull()?.id))
            } else {
                rounds.map {
                    HiitTemplateDraftRound(
                        rowId = nextDraftRowId(),
                        moveId = it.moveId,
                        activitySecondsInput = it.activitySeconds.toString(),
                        restSecondsInput = it.restSeconds.toString()
                    )
                }
            }
            uiState = uiState.copy(
                isHiitTemplateEditorOpen = true,
                editingHiitTemplateId = null,
                hiitTemplateNameInput = buildCopiedTemplateName(template.name),
                hiitWarmupSecondsInput = template.warmupSeconds.toString(),
                hiitCooldownSecondsInput = template.cooldownSeconds.toString(),
                hiitTemplateDraftRounds = draftRounds,
                pendingHiitTemplateOverwrite = null,
                hiitSessionMessage = null
            )
        }
    }

    fun openTemplateEditorForCreate() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before opening template editor.")
            return
        }
        val defaultMoveId = uiState.activeMoves.firstOrNull()?.id
        uiState = uiState.copy(
            isTemplateEditorOpen = true,
            editingTemplateId = null,
            templateNameInput = "",
            templateDraftEntries = listOf(newDraftEntry(defaultMoveId)),
            pendingTemplateOverwrite = null,
            inlineError = null
        )
    }

    fun openTemplateEditorForEdit(templateId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before editing templates.")
            return
        }
        val template = uiState.templates.firstOrNull { it.id == templateId }
        if (template == null) {
            uiState = uiState.copy(inlineError = "Template not found.")
            return
        }
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                workoutRepository.getTemplateEntries(templateId)
            }
            val draftEntries = if (entries.isEmpty()) {
                listOf(newDraftEntry(uiState.activeMoves.firstOrNull()?.id))
            } else {
                entries.map {
                    TemplateDraftEntry(
                        rowId = nextDraftRowId(),
                        moveId = it.moveId,
                        repsInput = it.reps.toString(),
                        weightInput = it.weight.toString(),
                        durationInput = if (it.durationSeconds > 0) it.durationSeconds.toString() else ""
                    )
                }
            }
            uiState = uiState.copy(
                isTemplateEditorOpen = true,
                editingTemplateId = templateId,
                templateNameInput = template.name,
                templateDraftEntries = draftEntries,
                pendingTemplateOverwrite = null,
                inlineError = null
            )
        }
    }

    fun closeTemplateEditor() {
        uiState = uiState.copy(
            isTemplateEditorOpen = false,
            editingTemplateId = null,
            templateDraftEntries = emptyList(),
            templateNameInput = "",
            pendingTemplateOverwrite = null,
            inlineError = null
        )
    }

    fun openHiitTemplateEditorForCreate() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before opening the HIIT template editor.")
            return
        }
        val defaultMoveId = uiState.activeMoves.firstOrNull()?.id
        uiState = uiState.copy(
            isHiitTemplateEditorOpen = true,
            editingHiitTemplateId = null,
            hiitTemplateNameInput = "",
            hiitWarmupSecondsInput = "30",
            hiitCooldownSecondsInput = "60",
            hiitTemplateDraftRounds = listOf(newHiitDraftRound(defaultMoveId)),
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun openHiitTemplateEditorForEdit(templateId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before editing HIIT templates.")
            return
        }
        val template = uiState.hiitTemplates.firstOrNull { it.id == templateId }
        if (template == null) {
            uiState = uiState.copy(hiitSessionMessage = "HIIT template not found.")
            return
        }
        viewModelScope.launch {
            val rounds = withContext(Dispatchers.IO) {
                workoutRepository.getHiitTemplateRounds(templateId)
            }
            val draftRounds = if (rounds.isEmpty()) {
                listOf(newHiitDraftRound(uiState.activeMoves.firstOrNull()?.id))
            } else {
                rounds.map {
                    HiitTemplateDraftRound(
                        rowId = nextDraftRowId(),
                        moveId = it.moveId,
                        activitySecondsInput = it.activitySeconds.toString(),
                        restSecondsInput = it.restSeconds.toString()
                    )
                }
            }
            uiState = uiState.copy(
                isHiitTemplateEditorOpen = true,
                editingHiitTemplateId = templateId,
                hiitTemplateNameInput = template.name,
                hiitWarmupSecondsInput = template.warmupSeconds.toString(),
                hiitCooldownSecondsInput = template.cooldownSeconds.toString(),
                hiitTemplateDraftRounds = draftRounds,
                pendingHiitTemplateOverwrite = null,
                hiitSessionMessage = null
            )
        }
    }

    fun closeHiitTemplateEditor() {
        uiState = uiState.copy(
            isHiitTemplateEditorOpen = false,
            editingHiitTemplateId = null,
            hiitTemplateNameInput = "",
            hiitWarmupSecondsInput = "",
            hiitCooldownSecondsInput = "",
            hiitTemplateDraftRounds = emptyList(),
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun addHiitTemplateDraftRound() {
        val defaultMoveId = uiState.activeMoves.firstOrNull()?.id
        uiState = uiState.copy(
            hiitTemplateDraftRounds = uiState.hiitTemplateDraftRounds + newHiitDraftRound(defaultMoveId),
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun copyPreviousHiitTemplateRound() {
        val previous = uiState.hiitTemplateDraftRounds.lastOrNull()
        uiState = uiState.copy(
            hiitTemplateDraftRounds = uiState.hiitTemplateDraftRounds + if (previous == null) {
                newHiitDraftRound(uiState.activeMoves.firstOrNull()?.id)
            } else {
                previous.copy(rowId = nextDraftRowId())
            },
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun removeHiitTemplateDraftRound(rowId: Long) {
        if (uiState.hiitTemplateDraftRounds.size <= 1) {
            uiState = uiState.copy(hiitSessionMessage = "HIIT template needs at least one round.")
            return
        }
        uiState = uiState.copy(
            hiitTemplateDraftRounds = uiState.hiitTemplateDraftRounds.filterNot { it.rowId == rowId },
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun onHiitTemplateDraftMoveChanged(rowId: Long, moveId: Long) {
        uiState = uiState.copy(
            hiitTemplateDraftRounds = uiState.hiitTemplateDraftRounds.map { round ->
                if (round.rowId == rowId) round.copy(moveId = moveId) else round
            },
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun onHiitTemplateDraftActivityChanged(rowId: Long, value: String) {
        uiState = uiState.copy(
            hiitTemplateDraftRounds = uiState.hiitTemplateDraftRounds.map { round ->
                if (round.rowId == rowId) round.copy(activitySecondsInput = value) else round
            },
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun onHiitTemplateDraftRestChanged(rowId: Long, value: String) {
        uiState = uiState.copy(
            hiitTemplateDraftRounds = uiState.hiitTemplateDraftRounds.map { round ->
                if (round.rowId == rowId) round.copy(restSecondsInput = value) else round
            },
            pendingHiitTemplateOverwrite = null,
            hiitSessionMessage = null
        )
    }

    fun addTemplateDraftEntry() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before editing templates.")
            return
        }
        // Continue with the move of the latest entry so consecutive sets default to the same move
        val defaultMoveId = uiState.templateDraftEntries.lastOrNull()?.moveId
            ?: uiState.activeMoves.firstOrNull()?.id
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries + newDraftEntry(defaultMoveId),
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun duplicateTemplateDraftEntry(rowId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before editing templates.")
            return
        }
        val index = uiState.templateDraftEntries.indexOfFirst { it.rowId == rowId }
        if (index == -1) return
        val entries = uiState.templateDraftEntries.toMutableList()
        entries.add(index + 1, entries[index].copy(rowId = nextDraftRowId()))
        uiState = uiState.copy(
            templateDraftEntries = entries,
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun removeTemplateDraftEntry(rowId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before editing templates.")
            return
        }
        if (uiState.templateDraftEntries.size <= 1) {
            uiState = uiState.copy(inlineError = "Template needs at least one entry.")
            return
        }
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.filterNot { it.rowId == rowId },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun moveTemplateDraftEntryUp(rowId: Long) {
        if (uiState.isAnyWorkoutActive) return
        val index = uiState.templateDraftEntries.indexOfFirst { it.rowId == rowId }
        if (index <= 0) return
        val entries = uiState.templateDraftEntries.toMutableList()
        val current = entries[index]
        entries[index] = entries[index - 1]
        entries[index - 1] = current
        uiState = uiState.copy(templateDraftEntries = entries, inlineError = null)
    }

    fun moveTemplateDraftEntryDown(rowId: Long) {
        if (uiState.isAnyWorkoutActive) return
        val index = uiState.templateDraftEntries.indexOfFirst { it.rowId == rowId }
        if (index == -1 || index >= uiState.templateDraftEntries.lastIndex) return
        val entries = uiState.templateDraftEntries.toMutableList()
        val current = entries[index]
        entries[index] = entries[index + 1]
        entries[index + 1] = current
        uiState = uiState.copy(templateDraftEntries = entries, inlineError = null)
    }

    fun onTemplateDraftMoveChanged(rowId: Long, moveId: Long) {
        if (uiState.isAnyWorkoutActive) return
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.map { entry ->
                if (entry.rowId == rowId) entry.copy(moveId = moveId) else entry
            },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun onTemplateDraftRepsChanged(rowId: Long, value: String) {
        if (uiState.isAnyWorkoutActive) return
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.map { entry ->
                if (entry.rowId == rowId) entry.copy(repsInput = value) else entry
            },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun onTemplateDraftWeightChanged(rowId: Long, value: String) {
        if (uiState.isAnyWorkoutActive) return
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.map { entry ->
                if (entry.rowId == rowId) entry.copy(weightInput = value) else entry
            },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun onTemplateDraftDurationChanged(rowId: Long, value: String) {
        if (uiState.isAnyWorkoutActive) return
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.map { entry ->
                if (entry.rowId == rowId) entry.copy(durationInput = value) else entry
            },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun saveTemplateFromEditor(overwriteOnConflict: Boolean = false) {
        if (!uiState.isTemplateEditorOpen || uiState.isAnyWorkoutActive) {
            return
        }
        val templateName = uiState.templateNameInput.trim()
        if (templateName.isEmpty()) {
            uiState = uiState.copy(inlineError = "Template name cannot be empty.")
            return
        }

        val parsedEntries = uiState.templateDraftEntries.mapIndexed { index, entry ->
            val moveId = entry.moveId ?: return@mapIndexed null
            val move = uiState.moves.firstOrNull { it.id == moveId }
            val moveName = move?.name ?: ""
            if (move?.trackingMode == TrackingMode.TIME) {
                val secs = entry.durationInput.toIntOrNull()
                if (secs == null || secs <= 0) {
                    null
                } else {
                    WorkoutTemplateEntry(
                        moveIdx = index + 1,
                        setNo = 1,
                        moveId = moveId,
                        moveName = moveName,
                        reps = 0,
                        weight = 0.0,
                        durationSeconds = secs
                    )
                }
            } else {
                val reps = entry.repsInput.toIntOrNull()
                val weight = parseDecimalInput(entry.weightInput)
                if (reps == null || reps <= 0 || weight == null || weight < 0) {
                    null
                } else {
                    WorkoutTemplateEntry(
                        moveIdx = index + 1,
                        setNo = 1,
                        moveId = moveId,
                        moveName = moveName,
                        reps = reps,
                        weight = weight,
                        durationSeconds = 0
                    )
                }
            }
        }

        if (parsedEntries.any { it == null }) {
            uiState = uiState.copy(inlineError = "Each entry needs a move, plus reps (>0) and weight (>=0), or seconds (>0) for time moves.")
            return
        }

        val entries = parsedEntries.filterNotNull()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                workoutRepository.upsertTemplate(
                    templateId = uiState.editingTemplateId,
                    templateName = templateName,
                    entries = entries,
                    overwriteOnNameConflict = overwriteOnConflict
                )
            }

            when (result) {
                is TemplateUpsertResult.Saved -> {
                    refreshTemplates()
                    uiState = uiState.copy(
                        selectedTemplateId = result.templateId,
                        inlineError = "Template saved.",
                        pendingTemplateOverwrite = null,
                        isTemplateEditorOpen = false,
                        editingTemplateId = null,
                        templateDraftEntries = emptyList(),
                        templateNameInput = ""
                    )
                }
                is TemplateUpsertResult.NameConflict -> {
                    uiState = uiState.copy(
                        inlineError = "Template name already exists.",
                        pendingTemplateOverwrite = PendingTemplateOverwrite(
                            conflictingTemplateId = result.conflictingTemplateId,
                            conflictingTemplateName = result.conflictingTemplateName
                        )
                    )
                }
                TemplateUpsertResult.EmptyEntries -> {
                    uiState = uiState.copy(inlineError = "Template needs at least one entry.")
                }
                TemplateUpsertResult.EmptyName -> {
                    uiState = uiState.copy(inlineError = "Template name cannot be empty.")
                }
                TemplateUpsertResult.NotFound -> {
                    uiState = uiState.copy(inlineError = "Template was removed. Reload and try again.")
                }
                TemplateUpsertResult.Failed -> {
                    uiState = uiState.copy(inlineError = "Failed to save template.")
                }
            }
        }
    }

    fun saveHiitTemplateFromEditor(overwriteOnConflict: Boolean = false) {
        if (!uiState.isHiitTemplateEditorOpen || uiState.isAnyWorkoutActive) {
            return
        }

        val templateName = uiState.hiitTemplateNameInput.trim()
        val warmupSeconds = uiState.hiitWarmupSecondsInput.toIntOrNull()
        val cooldownSeconds = uiState.hiitCooldownSecondsInput.toIntOrNull()
        if (templateName.isEmpty()) {
            uiState = uiState.copy(hiitSessionMessage = "HIIT template name cannot be empty.")
            return
        }
        if (warmupSeconds == null || warmupSeconds < 0 || cooldownSeconds == null || cooldownSeconds < 0) {
            uiState = uiState.copy(hiitSessionMessage = "Warmup and cooldown must be zero or positive numbers.")
            return
        }

        val parsedRounds = uiState.hiitTemplateDraftRounds.mapIndexed { index, round ->
            val moveId = round.moveId
            val activitySeconds = round.activitySecondsInput.toIntOrNull()
            val restSeconds = round.restSecondsInput.toIntOrNull()
            if (moveId == null || activitySeconds == null || activitySeconds <= 0 || restSeconds == null || restSeconds < 0) {
                null
            } else {
                val moveName = uiState.moves.firstOrNull { it.id == moveId }?.name ?: ""
                HiitTemplateRound(
                    roundIndex = index + 1,
                    moveId = moveId,
                    moveName = moveName,
                    activitySeconds = activitySeconds,
                    restSeconds = restSeconds
                )
            }
        }

        if (parsedRounds.any { it == null }) {
            uiState = uiState.copy(hiitSessionMessage = "Each HIIT round needs a move, activity time (>0), and rest time (>=0).")
            return
        }

        val rounds = parsedRounds.filterNotNull()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                workoutRepository.upsertHiitTemplate(
                    templateId = uiState.editingHiitTemplateId,
                    templateName = templateName,
                    warmupSeconds = warmupSeconds,
                    cooldownSeconds = cooldownSeconds,
                    rounds = rounds,
                    overwriteOnNameConflict = overwriteOnConflict
                )
            }

            when (result) {
                is HiitTemplateUpsertResult.Saved -> {
                    refreshHiitTemplates()
                    uiState = uiState.copy(
                        selectedHiitTemplateId = result.templateId,
                        hiitSessionMessage = "HIIT template saved.",
                        pendingHiitTemplateOverwrite = null,
                        isHiitTemplateEditorOpen = false,
                        editingHiitTemplateId = null,
                        hiitTemplateDraftRounds = emptyList(),
                        hiitTemplateNameInput = "",
                        hiitWarmupSecondsInput = "",
                        hiitCooldownSecondsInput = ""
                    )
                }

                is HiitTemplateUpsertResult.NameConflict -> {
                    uiState = uiState.copy(
                        hiitSessionMessage = "HIIT template name already exists.",
                        pendingHiitTemplateOverwrite = PendingHiitTemplateOverwrite(
                            conflictingTemplateId = result.conflictingTemplateId,
                            conflictingTemplateName = result.conflictingTemplateName
                        )
                    )
                }

                HiitTemplateUpsertResult.EmptyRounds -> {
                    uiState = uiState.copy(hiitSessionMessage = "HIIT template needs at least one round.")
                }

                HiitTemplateUpsertResult.EmptyName -> {
                    uiState = uiState.copy(hiitSessionMessage = "HIIT template name cannot be empty.")
                }

                HiitTemplateUpsertResult.NotFound -> {
                    uiState = uiState.copy(hiitSessionMessage = "HIIT template was removed. Reload and try again.")
                }

                HiitTemplateUpsertResult.Failed -> {
                    uiState = uiState.copy(hiitSessionMessage = "Failed to save HIIT template.")
                }
            }
        }
    }

    fun dismissTemplateOverwritePrompt() {
        uiState = uiState.copy(pendingTemplateOverwrite = null)
    }

    fun dismissHiitTemplateOverwritePrompt() {
        uiState = uiState.copy(pendingHiitTemplateOverwrite = null)
    }

    /**
     * Baseline for every standard-workout session transition (start/end/discard/copy-start):
     * no active session, logging inputs and copy-mode state cleared, template editor closed,
     * side back to LEFT so a unilateral move never inherits the previous session's side.
     */
    private fun WorkoutUiState.clearedStandardSession(): WorkoutUiState = copy(
        activeWorkoutId = null,
        workoutStartMillis = null,
        selectedMoveId = null,
        selectedSide = MoveSide.LEFT,
        repsInput = "",
        weightInput = "",
        durationInput = "",
        inlineError = null,
        entries = emptyList(),
        templateNameInput = "",
        isTemplateEditorOpen = false,
        editingTemplateId = null,
        templateDraftEntries = emptyList(),
        pendingTemplateOverwrite = null,
        copiedFromWorkoutId = null,
        copiedFromTemplateId = null,
        remainingTemplateEntries = emptyList(),
        isSubstituteMovePickerOpen = false,
        moveSubstitutions = emptyList(),
        moveOverloadHint = null,
        lastLoopReference = null,
        nowMillis = System.currentTimeMillis()
    )

    /**
     * Fills the blank planned weight of the move being logged from the set just logged for it,
     * so a substituted move does not fall back to 0.0 on each of its remaining sets. Only the
     * planned sets still ahead for that same move are touched.
     */
    private fun List<WorkoutTemplateEntry>.carryLoggedWeightToPlannedSets(
        moveId: Long,
        weight: Double
    ): List<WorkoutTemplateEntry> {
        if (weight <= 0.0) return this
        val leading = takeWhile { it.moveId == moveId }
        if (leading.none { it.weight == 0.0 }) return this
        return leading.map { if (it.weight == 0.0) it.copy(weight = weight) else it } + drop(leading.size)
    }

    /** Reps/weight strings for [entry], seeded from [reference] when a like-for-like set exists. */
    private fun seededPrefill(
        entry: WorkoutTemplateEntry,
        side: MoveSide,
        reference: Map<LastLoopSetKey, LastLoopSet>?
    ): Pair<String, String> {
        val ref = WorkoutSetPlanner.lastLoopSetFor(reference, entry.moveId, entry.setNo, side)
//        return (ref?.reps ?: entry.reps).toString() to (ref?.weight ?: entry.weight).toString()
        return entry.reps.toString() to entry.weight.toString()
    }

    /** Baseline for every HIIT session transition: session tracking and phase progress cleared. */
    private fun WorkoutUiState.clearedHiitSession(): WorkoutUiState = copy(
        activeHiitWorkoutId = null,
        activeHiitTemplateId = null,
        activeHiitWorkoutStartMillis = null,
        activeHiitTemplateName = "",
        hiitCurrentPhaseType = null,
        hiitCurrentMoveName = null,
        hiitNextMoveName = null,
        hiitCurrentRoundIndex = null,
        hiitPhaseRemainingSeconds = 0,
        hiitTotalRemainingSeconds = 0,
        hiitCurrentHeartRateBpm = null
    )

    fun startWorkout() {
        cancelMoveTimer()
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before starting a new one.")
            return
        }
        tryConnectPairedHeartRate()
        viewModelScope.launch {
            standardWorkoutHeartRateSamples.clear()
            val workoutId = withContext(Dispatchers.IO) { workoutRepository.startWorkout() }
            val startMillis = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutStartMillis(workoutId)
            }
            uiState = uiState.clearedStandardSession().copy(
                selectedWorkoutMode = WorkoutMode.STANDARD,
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis
            )
            startTimer()
        }
    }

    fun startWorkoutFromHistory(workoutIdToCopy: Long) {
        cancelMoveTimer()
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the current workout before starting a copied workout.")
            return
        }
        tryConnectPairedHeartRate()
        viewModelScope.launch {
            val templateEntries = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutTemplateEntries(workoutIdToCopy)
            }
            if (templateEntries.isEmpty()) {
                uiState = uiState.copy(inlineError = "Selected workout has no entries to copy.")
                return@launch
            }
            startCopyModeWorkout(templateEntries, copiedFromWorkoutId = workoutIdToCopy)
        }
    }

    fun startWorkoutFromTemplate(templateId: Long, lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null) {
        cancelMoveTimer()
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the current workout before starting from template.")
            return
        }
        tryConnectPairedHeartRate()
        viewModelScope.launch {
            val templateEntries = withContext(Dispatchers.IO) {
                workoutRepository.getTemplateEntries(templateId)
            }
            if (templateEntries.isEmpty()) {
                uiState = uiState.copy(inlineError = "Selected template has no entries.")
                return@launch
            }
            startCopyModeWorkout(
                templateEntries,
                copiedFromTemplateId = templateId,
                lastLoopReference = lastLoopReference
            )
        }
    }

    private suspend fun startCopyModeWorkout(
        entries: List<WorkoutTemplateEntry>,
        copiedFromWorkoutId: Long? = null,
        copiedFromTemplateId: Long? = null,
        lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null
    ) {
        val startMillis = System.currentTimeMillis()
        standardWorkoutHeartRateSamples.clear()
        val workoutId = withContext(Dispatchers.IO) { workoutRepository.startWorkout(startMillis) }
        val first = entries.first()
        val (firstReps, firstWeight) = seededPrefill(first, MoveSide.LEFT, lastLoopReference)
        uiState = uiState.clearedStandardSession().copy(
            selectedWorkoutMode = WorkoutMode.STANDARD,
            activeWorkoutId = workoutId,
            workoutStartMillis = startMillis,
            selectedMoveId = first.moveId,
            repsInput = firstReps,
            weightInput = firstWeight,
            durationInput = if (first.durationSeconds > 0) first.durationSeconds.toString() else "",
            copiedFromWorkoutId = copiedFromWorkoutId,
            copiedFromTemplateId = copiedFromTemplateId,
            remainingTemplateEntries = entries,
            lastLoopReference = lastLoopReference,
            pendingRegimeWeightPrompt = null,
            pendingRegimeWeightInput = "",
            regimeSubstitutionPrompt = null
        )
        maybeOpenPendingRegimeWeightPrompt()
        startTimer()
    }

    fun startHiitWorkoutFromTemplate(templateId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(hiitSessionMessage = "Finish the current workout before starting a HIIT workout.")
            return
        }
        val context = appContext ?: return
        tryConnectPairedHeartRate()
        viewModelScope.launch {
            val rounds = withContext(Dispatchers.IO) {
                workoutRepository.getHiitTemplateRounds(templateId)
            }
            if (rounds.isEmpty()) {
                uiState = uiState.copy(hiitSessionMessage = "Selected HIIT template has no rounds.")
                return@launch
            }
            uiState = uiState.copy(selectedWorkoutMode = WorkoutMode.HIIT, hiitSessionMessage = null)
            // The service owns the session from here: it creates the DB row, ticks the
            // engine, and publishes state through HiitSessionHolder.
            HiitSessionService.start(context, templateId)
        }
    }


    fun deleteSelectedTemplate() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before deleting templates.")
            return
        }
        val templateId = uiState.selectedTemplateId ?: run {
            uiState = uiState.copy(inlineError = "Select a template first.")
            return
        }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                workoutRepository.deleteTemplate(templateId)
            }
            if (deleted) {
                uiState = uiState.copy(inlineError = "Template deleted.")
                refreshTemplates()
            } else {
                uiState = uiState.copy(inlineError = "Template could not be deleted.")
            }
        }
    }

    fun deleteSelectedHiitTemplate() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(hiitSessionMessage = "Finish the active workout before deleting HIIT templates.")
            return
        }
        val templateId = uiState.selectedHiitTemplateId ?: run {
            uiState = uiState.copy(hiitSessionMessage = "Select a HIIT template first.")
            return
        }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                workoutRepository.deleteHiitTemplate(templateId)
            }
            if (deleted) {
                uiState = uiState.copy(hiitSessionMessage = "HIIT template deleted.")
                refreshHiitTemplates()
            } else {
                uiState = uiState.copy(hiitSessionMessage = "HIIT template could not be deleted.")
            }
        }
    }

    fun addSetEntry() {
        val workoutId = uiState.activeWorkoutId
        val plannedEntry = uiState.remainingTemplateEntries.firstOrNull()
        val moveId = if (uiState.isCopyModeActive) plannedEntry?.moveId else uiState.selectedMoveId
        val isTime = uiState.moves.firstOrNull { it.id == moveId }?.trackingMode == TrackingMode.TIME
        val reps: Int
        val weight: Double
        val durationSeconds: Int

        when {
            workoutId == null || moveId == null -> {
                uiState = uiState.copy(inlineError = "Select a move first.")
                return
            }
            isTime -> {
                val secs = uiState.durationInput.toIntOrNull()
                if (secs == null || secs <= 0) {
                    uiState = uiState.copy(inlineError = "Seconds must be a positive number.")
                    return
                }
                reps = 0; weight = 0.0; durationSeconds = secs
            }
            else -> {
                val r = uiState.repsInput.toIntOrNull()
                val w = parseDecimalInput(uiState.weightInput)
                if (r == null || r <= 0) {
                    uiState = uiState.copy(inlineError = "Reps must be a positive number.")
                    return
                }
                if (w == null || w < 0) {
                    uiState = uiState.copy(inlineError = "Weight must be zero or a positive number.")
                    return
                }
                reps = r; weight = w; durationSeconds = 0
            }
        }

        val unilateral = uiState.moves.firstOrNull { it.id == moveId }?.laterality == Laterality.UNILATERAL
        val side = if (unilateral) uiState.selectedSide else MoveSide.BOTH
        cancelMoveTimer()

        viewModelScope.launch {
            val loggedEntries = withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = moveId,
                    reps = reps,
                    weight = weight,
                    side = side,
                    durationSeconds = durationSeconds
                )
                workoutRepository.getWorkoutEntries(workoutId)
            }
            val nextSide = when {
                !unilateral -> MoveSide.LEFT
                side == MoveSide.LEFT -> MoveSide.RIGHT
                else -> MoveSide.LEFT
            }
            uiState = uiState.copy(
                repsInput = "",
                durationInput = "",
                inlineError = null,
                selectedSide = nextSide,
                remainingTemplateEntries = uiState.remainingTemplateEntries
                    .carryLoggedWeightToPlannedSets(moveId, weight)
            )
            if (uiState.isCopyModeActive) {
                val advance = !unilateral || WorkoutSetPlanner.isLatestSetComplete(loggedEntries)
                if (!advance) {
                    val planned = uiState.remainingTemplateEntries.first()
                    val (reps, weight) = seededPrefill(planned, uiState.selectedSide, uiState.lastLoopReference)
                    uiState = uiState.copy(
                        repsInput = reps,
                        weightInput = weight,
                        durationInput = if (planned.durationSeconds > 0) planned.durationSeconds.toString() else "",
                        inlineError = null
                    )
                } else {
                    val remaining = uiState.remainingTemplateEntries.drop(1)
                    if (remaining.isEmpty()) {
                        uiState = uiState.copy(
                            copiedFromWorkoutId = null,
                            copiedFromTemplateId = null,
                            remainingTemplateEntries = emptyList(),
                            selectedMoveId = null,
                            repsInput = "",
                            weightInput = "",
                            durationInput = "",
                            selectedSide = MoveSide.LEFT,
                            inlineError = "Planned move sets completed. You can now add more moves normally."
                        )
                    } else {
                        val next = remaining.first()
                        val (reps, weight) = seededPrefill(next, MoveSide.LEFT, uiState.lastLoopReference)
                        uiState = uiState.copy(
                            remainingTemplateEntries = remaining,
                            selectedMoveId = next.moveId,
                            repsInput = reps,
                            weightInput = weight,
                            durationInput = if (next.durationSeconds > 0) next.durationSeconds.toString() else "",
                            selectedSide = MoveSide.LEFT,
                            inlineError = null
                        )
                        maybeOpenPendingRegimeWeightPrompt()
                    }
                }
            }
            uiState = uiState.copy(entries = loggedEntries)
        }
    }

    fun skipCurrentSetInCopyMode() {
        val workoutId = uiState.activeWorkoutId
        val planned = uiState.remainingTemplateEntries.firstOrNull()
        if (!uiState.isCopyModeActive || workoutId == null || planned == null) {
            return
        }
        cancelMoveTimer()

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = planned.moveId,
                    reps = 0,
                    weight = 0.0,
                    side = MoveSide.BOTH,
                    durationSeconds = 0,
                    isSkipped = true
                )
            }

            val remaining = uiState.remainingTemplateEntries.drop(1)
            if (remaining.isEmpty()) {
                uiState = uiState.copy(
                    copiedFromWorkoutId = null,
                    copiedFromTemplateId = null,
                    remainingTemplateEntries = emptyList(),
                    selectedMoveId = null,
                    repsInput = "",
                    weightInput = "",
                    durationInput = "",
                    selectedSide = MoveSide.LEFT,
                    inlineError = "Planned set skipped. Copy mode is complete; you can now add more moves normally."
                )
            } else {
                val next = remaining.first()
                val (reps, weight) = seededPrefill(next, MoveSide.LEFT, uiState.lastLoopReference)
                uiState = uiState.copy(
                    remainingTemplateEntries = remaining,
                    selectedMoveId = next.moveId,
                    repsInput = reps,
                    weightInput = weight,
                    durationInput = if (next.durationSeconds > 0) next.durationSeconds.toString() else "",
                    selectedSide = MoveSide.LEFT,
                    inlineError = "Skipped ${planned.moveName} set ${planned.setNo}."
                )
                maybeOpenPendingRegimeWeightPrompt()
            }
            refreshEntries()
        }
    }

    fun skipCurrentMoveInCopyMode() {
        val workoutId = uiState.activeWorkoutId
        val planned = uiState.remainingTemplateEntries.firstOrNull()
        if (!uiState.isCopyModeActive || workoutId == null || planned == null) {
            return
        }
        cancelMoveTimer()

        val currentMoveId = planned.moveId
        val currentMoveName = planned.moveName
        val toSkip = uiState.remainingTemplateEntries.takeWhile { it.moveId == currentMoveId }
        val remaining = uiState.remainingTemplateEntries.drop(toSkip.size)

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                toSkip.forEach { entry ->
                    workoutRepository.addWorkoutEntry(
                        workoutId = workoutId,
                        moveId = entry.moveId,
                        reps = 0,
                        weight = 0.0,
                        side = MoveSide.BOTH,
                        durationSeconds = 0,
                        isSkipped = true
                    )
                }
            }

            if (remaining.isEmpty()) {
                uiState = uiState.copy(
                    copiedFromWorkoutId = null,
                    copiedFromTemplateId = null,
                    remainingTemplateEntries = emptyList(),
                    selectedMoveId = null,
                    repsInput = "",
                    weightInput = "",
                    durationInput = "",
                    selectedSide = MoveSide.LEFT,
                    inlineError = "Move skipped. Copy mode is complete; you can now add more moves normally."
                )
            } else {
                val next = remaining.first()
                val (reps, weight) = seededPrefill(next, MoveSide.LEFT, uiState.lastLoopReference)
                uiState = uiState.copy(
                    remainingTemplateEntries = remaining,
                    selectedMoveId = next.moveId,
                    repsInput = reps,
                    weightInput = weight,
                    durationInput = if (next.durationSeconds > 0) next.durationSeconds.toString() else "",
                    selectedSide = MoveSide.LEFT,
                    inlineError = "Skipped all sets for $currentMoveName."
                )
                maybeOpenPendingRegimeWeightPrompt()
            }
            refreshEntries()
        }
    }

    fun endWorkout() {
        cancelMoveTimer()
        if (uiState.activeHiitWorkoutId != null) {
            appContext?.let { HiitSessionService.finishEarly(it) }
            return
        }
        val workoutId = uiState.activeWorkoutId ?: return
        val heartRateStats = computeHeartRateStatsFromSamples(standardWorkoutHeartRateSamples)
        // Captured before the session state is cleared below, so the regime question can be
        // asked once the workout is safely saved.
        val substitutedTemplateId = uiState.copiedFromTemplateId
        val substitutions = uiState.moveSubstitutions
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workoutRepository.endWorkout(
                    workoutId = workoutId,
                    avgHeartRateBpm = heartRateStats.avgBpm,
                    maxHeartRateBpm = heartRateStats.maxBpm,
                    heartRateSamples = standardWorkoutHeartRateSamples
                )
            }
            // Upload to REST API in the background (fire-and-forget)
            launch(Dispatchers.IO) {
                restApiSyncService?.uploadWorkout(workoutId)
            }
            stopTimer()
            standardWorkoutHeartRateSamples.clear()
            val regimePrompt = buildRegimeSubstitutionPrompt(substitutedTemplateId, substitutions)
            uiState = uiState.clearedStandardSession().copy(
                completedWorkoutVersion = uiState.completedWorkoutVersion + 1,
                lastCompletedWorkoutId = workoutId,
                regimeSubstitutionPrompt = regimePrompt
            )
            refreshMoves()
            refreshTemplates()
        }
     }

    fun discardWorkout() {
        cancelMoveTimer()
        if (uiState.activeHiitWorkoutId != null) {
            appContext?.let { HiitSessionService.cancel(it) }
            return
        }
        val workoutId = uiState.activeWorkoutId ?: return
        viewModelScope.launch {
            stopTimer()
            standardWorkoutHeartRateSamples.clear()
            withContext(Dispatchers.IO) {
                workoutRepository.deleteWorkout(workoutId)
            }
            uiState = uiState.clearedStandardSession().copy(
                discardedWorkoutVersion = uiState.discardedWorkoutVersion + 1,
                hasPendingDiscardNotice = true
            )
            refreshMoves()
            refreshTemplates()
        }
    }

    fun consumeDiscardNotice() {
        uiState = uiState.copy(hasPendingDiscardNotice = false)
    }

    /**
     * After an external data change (local reset, XML/SMB import) the active session's row
     * may be gone — or replaced by imported history under the same id. Logging into it would
     * crash on the workouts FK or append sets to a restored historical workout, so drop the
     * in-memory session when its open row no longer exists. Safe to call anytime: it only
     * acts when the database disagrees with the in-memory state.
     */
    fun validateActiveWorkout() {
        val workoutId = uiState.activeWorkoutId
        val hiitWorkoutId = uiState.activeHiitWorkoutId
        if (workoutId == null && hiitWorkoutId == null) return
        viewModelScope.launch {
            val stillOpen = withContext(Dispatchers.IO) {
                if (workoutId != null) workoutRepository.isWorkoutOpen(workoutId)
                else workoutRepository.isHiitWorkoutOpen(hiitWorkoutId!!)
            }
            if (stillOpen) return@launch
            stopTimer()
            if (hiitWorkoutId != null) {
                appContext?.let { HiitSessionService.stopSilent(it) }
            }
            // uiState in the copy arguments still reads the pre-reset state, preserving
            // whichever message the reset should not clobber.
            uiState = uiState.clearedStandardSession().clearedHiitSession().copy(
                // The idle HIIT view renders hiitSessionMessage, not inlineError.
                inlineError = if (workoutId != null) "The active workout was removed by the data reset/import." else uiState.inlineError,
                hiitSessionMessage = if (hiitWorkoutId != null) "The active HIIT workout was removed by the data reset/import." else uiState.hiitSessionMessage
            )
        }
    }

     fun addExtraSetInCopyMode() {
        val workoutId = uiState.activeWorkoutId
        if (!uiState.isCopyModeActive || workoutId == null) {
            return
        }

        viewModelScope.launch {
            val currentMoveId = uiState.selectedMoveId ?: uiState.remainingTemplateEntries.firstOrNull()?.moveId
            if (currentMoveId == null) {
                uiState = uiState.copy(inlineError = "Select a current move before adding an extra set.")
                return@launch
            }

            val previousEntry = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutEntries(workoutId).lastOrNull { it.moveId == currentMoveId }
            }

            if (previousEntry == null) {
                uiState = uiState.copy(inlineError = "Log at least one set for the current move before adding an extra copied set.")
                return@launch
            }

            withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = currentMoveId,
                    reps = previousEntry.reps,
                    weight = previousEntry.weight,
                    side = previousEntry.side,
                    durationSeconds = previousEntry.durationSeconds
                )
            }

            val nextPlanned = uiState.remainingTemplateEntries.firstOrNull()

            uiState = uiState.copy(
                remainingTemplateEntries = uiState.remainingTemplateEntries,
                selectedMoveId = nextPlanned?.moveId,
                repsInput = nextPlanned?.reps?.toString() ?: "",
                weightInput = nextPlanned?.weight?.toString() ?: "",
                durationInput = nextPlanned?.durationSeconds?.takeIf { it > 0 }?.toString() ?: "",
                inlineError = "Extra set added for current move from previous values."
            )
            refreshEntries()
        }
    }

    fun openSubstituteMovePicker() {
        if (!uiState.isCopyModeActive) return
        uiState = uiState.copy(isSubstituteMovePickerOpen = true)
    }

    fun dismissSubstituteMovePicker() {
        uiState = uiState.copy(isSubstituteMovePickerOpen = false)
    }

    /**
     * Swaps the current move's remaining planned sets for [newMoveId], keeping the planned set
     * count and reps but clearing the weight — a different move rarely takes the same load.
     * Sets already logged stay under the original move.
     */
    fun substituteCurrentMove(newMoveId: Long) {
        val planned = uiState.remainingTemplateEntries.firstOrNull()
        if (!uiState.isCopyModeActive || planned == null) {
            uiState = uiState.copy(isSubstituteMovePickerOpen = false)
            return
        }
        cancelMoveTimer()
        val currentMoveId = planned.moveId
        if (newMoveId == currentMoveId) {
            uiState = uiState.copy(isSubstituteMovePickerOpen = false)
            return
        }
        val newMove = uiState.moves.firstOrNull { it.id == newMoveId }
        if (newMove == null) {
            uiState = uiState.copy(isSubstituteMovePickerOpen = false, inlineError = "Unknown move selected.")
            return
        }

        val toReplace = uiState.remainingTemplateEntries.takeWhile { it.moveId == currentMoveId }
        val rest = uiState.remainingTemplateEntries.drop(toReplace.size)
        val replaced = toReplace.map { it.copy(moveId = newMoveId, moveName = newMove.name, weight = 0.0) }
        val remaining = replaced + rest
        val next = remaining.first()

        viewModelScope.launch {
            uiState = uiState.copy(
                remainingTemplateEntries = remaining,
                moveSubstitutions = uiState.moveSubstitutions.recordSubstitution(
                    fromMoveId = currentMoveId,
                    fromMoveName = planned.moveName,
                    toMoveId = newMoveId,
                    toMoveName = newMove.name
                ),
                isSubstituteMovePickerOpen = false,
                selectedMoveId = next.moveId,
                repsInput = next.reps.toString(),
                weightInput = "",
                durationInput = if (next.durationSeconds > 0) next.durationSeconds.toString() else "",
                selectedSide = MoveSide.LEFT,
                pendingRegimeWeightPrompt = null,
                pendingRegimeWeightInput = "",
                inlineError = "Substituted ${planned.moveName} with ${newMove.name}."
            )
            maybeOpenPendingRegimeWeightPrompt()
        }
    }

    /**
     * Adds a swap to the list, collapsing chains so that substituting A→B and then B→C is
     * remembered as the single swap A→C, and dropping a swap that lands back on the original.
     */
    private fun List<PendingMoveSubstitution>.recordSubstitution(
        fromMoveId: Long,
        fromMoveName: String,
        toMoveId: Long,
        toMoveName: String
    ): List<PendingMoveSubstitution> {
        val existing = firstOrNull { it.toMoveId == fromMoveId }
        if (existing == null) {
            return this + PendingMoveSubstitution(fromMoveId, fromMoveName, toMoveId, toMoveName)
        }
        val chained = existing.copy(toMoveId = toMoveId, toMoveName = toMoveName)
        return if (chained.fromMoveId == chained.toMoveId) {
            this - existing
        } else {
            map { if (it === existing) chained else it }
        }
    }

    fun dismissRegimeSubstitutionPrompt() {
        uiState = uiState.copy(regimeSubstitutionPrompt = null)
    }

    /** Writes the accepted swaps into the regime clone template so they recur next cycle. */
    fun confirmRegimeSubstitutions(accepted: List<PendingMoveSubstitution>) {
        val prompt = uiState.regimeSubstitutionPrompt
        if (prompt == null || accepted.isEmpty()) {
            uiState = uiState.copy(regimeSubstitutionPrompt = null)
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                accepted.forEach {
                    workoutRepository.applyRegimeTemplateMoveSubstitution(
                        templateId = prompt.templateId,
                        fromMoveId = it.fromMoveId,
                        toMoveId = it.toMoveId
                    )
                }
            }
            uiState = uiState.copy(regimeSubstitutionPrompt = null)
            refreshTemplates()
        }
    }

    fun requestMoreWeightForCurrentMove() {
        val templateId = uiState.copiedFromTemplateId ?: return
        val moveId = uiState.remainingTemplateEntries.firstOrNull()?.moveId ?: return
        viewModelScope.launch {
            val flagged = withContext(Dispatchers.IO) {
                workoutRepository.flagRegimeTemplateMoveForWeightUpdate(templateId, moveId)
            }
            uiState = uiState.copy(
                inlineError = if (flagged) {
                    "More weight will be requested next time this move starts."
                } else {
                    "More weight is only available for regime workouts."
                }
            )
        }
    }

    fun onPendingRegimeWeightInputChanged(value: String) {
        uiState = uiState.copy(pendingRegimeWeightInput = value)
    }

    fun dismissPendingRegimeWeightPrompt() {
        uiState = uiState.copy(pendingRegimeWeightPrompt = null, pendingRegimeWeightInput = "")
    }

    fun confirmPendingRegimeWeightPrompt() {
        val prompt = uiState.pendingRegimeWeightPrompt ?: return
        val newWeight = parseDecimalInput(uiState.pendingRegimeWeightInput)
        if (newWeight == null || newWeight < 0) {
            uiState = uiState.copy(inlineError = "Weight must be zero or a positive number.")
            return
        }
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                workoutRepository.applyRegimeTemplateWeightUpdate(prompt.templateId, prompt.moveId, newWeight)
            }
            if (!updated) {
                uiState = uiState.copy(
                    inlineError = "Could not update regime template weight.",
                    pendingRegimeWeightPrompt = null,
                    pendingRegimeWeightInput = ""
                )
                return@launch
            }
            val refreshedEntries = withContext(Dispatchers.IO) {
                workoutRepository.getTemplateEntries(prompt.templateId)
            }
            val current = refreshedEntries.firstOrNull()
            uiState = uiState.copy(
                remainingTemplateEntries = refreshedEntries,
                weightInput = if (current?.moveId == prompt.moveId) newWeight.toString() else uiState.weightInput,
                durationInput = if ((current?.durationSeconds ?: 0) > 0) current?.durationSeconds?.toString() ?: "" else uiState.durationInput,
                pendingRegimeWeightPrompt = null,
                pendingRegimeWeightInput = "",
                inlineError = null
            )
        }
    }

    /** The saved workout's swaps, if it ran off a regime clone template and anything was swapped. */
    private suspend fun buildRegimeSubstitutionPrompt(
        templateId: Long?,
        substitutions: List<PendingMoveSubstitution>
    ): RegimeSubstitutionPrompt? {
        if (templateId == null || substitutions.isEmpty()) return null
        val isRegimeClone = withContext(Dispatchers.IO) {
            workoutRepository.getTemplate(templateId)?.isRegimeClone == true
        }
        return if (isRegimeClone) RegimeSubstitutionPrompt(templateId, substitutions) else null
    }

    private suspend fun maybeOpenPendingRegimeWeightPrompt() {
        val planned = uiState.remainingTemplateEntries.firstOrNull() ?: return
        if (planned.setNo != 1) return
        val templateId = uiState.copiedFromTemplateId ?: return
        val prompt = withContext(Dispatchers.IO) {
            workoutRepository.getPendingRegimeTemplateWeightPrompt(templateId, planned.moveId)
        } ?: return
        uiState = uiState.copy(
            pendingRegimeWeightPrompt = prompt,
            pendingRegimeWeightInput = prompt.suggestedWeight.toString(),
            inlineError = null
        )
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (uiState.activeWorkoutId != null) {
                val bpm = uiState.heartRateState.currentHeartRateBpm
                if (uiState.heartRateState.isConnected && bpm != null && bpm > 0) {
                    standardWorkoutHeartRateSamples += HeartRateSample(
                        recordedAtMillis = System.currentTimeMillis(),
                        bpm = bpm
                    )
                }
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
        moveTimerJob?.cancel()
        moveCuePlayer?.release()
        super.onCleared()
    }

    fun connectHeartRateMonitor() {
        heartRateMonitor?.connect()
    }

    fun scanHeartRateDevices() {
        heartRateMonitor?.startDeviceDiscovery()
    }

    fun connectHeartRateDevice(address: String) {
        heartRateMonitor?.connectToDevice(address)
    }

    fun pairHeartRateDevice(address: String) {
        heartRateMonitor?.pairDevice(address)
    }

    fun disconnectHeartRateMonitor() {
        heartRateMonitor?.disconnect()
    }

    private fun tryConnectPairedHeartRate() {
        heartRateMonitor?.connectPairedIfAvailable()
    }

    private fun newDraftEntry(defaultMoveId: Long?): TemplateDraftEntry {
        return TemplateDraftEntry(
            rowId = nextDraftRowId(),
            moveId = defaultMoveId,
            repsInput = "",
            weightInput = "",
            durationInput = ""
        )
    }

    private fun newHiitDraftRound(defaultMoveId: Long?): HiitTemplateDraftRound {
        return HiitTemplateDraftRound(
            rowId = nextDraftRowId(),
            moveId = defaultMoveId,
            activitySecondsInput = "30",
            restSecondsInput = "15"
        )
    }

    private fun nextDraftRowId(): Long {
        draftRowCounter += 1
        return draftRowCounter
    }

    private companion object {
        /** Sub-second so the countdown never looks stuck between whole seconds. */
        const val MOVE_TIMER_TICK_MILLIS = 200L
    }
}
