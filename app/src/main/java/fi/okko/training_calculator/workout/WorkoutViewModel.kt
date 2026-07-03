package fi.okko.training_calculator.workout

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.LastEntryInfo
import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.MoveRepository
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
import fi.okko.training_calculator.sync.RestApiSyncService
import fi.okko.training_calculator.ui.common.parseDecimalInput
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WorkoutUiState(
    val selectedWorkoutMode: WorkoutMode = WorkoutMode.STANDARD,
    val activeWorkoutId: Long? = null,
    val workoutStartMillis: Long? = null,
    val selectedMoveId: Long? = null,
    val selectedSide: MoveSide = MoveSide.LEFT,
    val repsInput: String = "",
    val weightInput: String = "",
    val durationInput: String = "",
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
    val hiitCueTickVersion: Int = 0,
    val hiitSessionMessage: String? = null,
    val completedHiitWorkoutVersion: Int = 0,
    val lastCompletedHiitWorkoutId: Long? = null,
    val moveOverloadHint: fi.okko.training_calculator.data.MoveOverloadHint? = null
) {
    val activeMoves: List<MoveItem>
        get() = moves.filter { it.isEnabled }
    val isSelectedMoveUnilateral: Boolean
        get() = activeLoggingMove?.laterality == Laterality.UNILATERAL
    val isSelectedMoveTimeTracked: Boolean
        get() = activeLoggingMove?.trackingMode == TrackingMode.TIME

    /** The move currently being logged: the planned move in copy mode, else the manually selected one. */
    private val activeLoggingMove: MoveItem?
        get() {
            val id = if (isCopyModeActive) remainingTemplateEntries.firstOrNull()?.moveId else selectedMoveId
            return moves.firstOrNull { it.id == id }
        }
    val isCopyModeActive: Boolean
        get() = (copiedFromWorkoutId != null || copiedFromTemplateId != null) && remainingTemplateEntries.isNotEmpty()
    val isHiitActive: Boolean
        get() = activeHiitWorkoutId != null
    val isAnyWorkoutActive: Boolean
        get() = activeWorkoutId != null || activeHiitWorkoutId != null
}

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
    private val restApiSyncService: RestApiSyncService? = null
) : ViewModel() {

    var uiState by mutableStateOf(WorkoutUiState())
        private set

    private var timerJob: Job? = null
    private var draftRowCounter: Long = 0L
    private var hiitPhasePlans: List<HiitPhasePlan> = emptyList()
    private var hiitPhaseIndex: Int = 0

    init {
        recoverOpenWorkout()
        refreshMoves()
        refreshTemplates()
        refreshHiitTemplates()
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

    data class HiitPhasePlan(
        val phaseType: HiitPhaseType,
        val roundIndex: Int?,
        val moveId: Long?,
        val moveName: String?,
        val durationSeconds: Int
    )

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

    fun onRepsChanged(value: String) {
        uiState = uiState.copy(repsInput = value, inlineError = null)
    }

    fun onWeightChanged(value: String) {
        uiState = uiState.copy(weightInput = value, inlineError = null)
    }

    fun onDurationChanged(value: String) {
        uiState = uiState.copy(durationInput = value, inlineError = null)
    }

    fun onSelectSide(side: MoveSide) {
        uiState = uiState.copy(selectedSide = side)
    }

    fun onSelectMove(moveId: Long) {
        if (uiState.isCopyModeActive) return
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

    fun startWorkout() {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the active workout before starting a new one.")
            return
        }
        viewModelScope.launch {
            val workoutId = withContext(Dispatchers.IO) { workoutRepository.startWorkout() }
            val startMillis = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutStartMillis(workoutId)
            }
            uiState = uiState.copy(
                selectedWorkoutMode = WorkoutMode.STANDARD,
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis,
                selectedMoveId = null,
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
                nowMillis = System.currentTimeMillis(),
                moveOverloadHint = null
            )
            startTimer()
        }
    }

    fun startWorkoutFromHistory(workoutIdToCopy: Long) {
        if (uiState.isAnyWorkoutActive) {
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
                selectedWorkoutMode = WorkoutMode.STANDARD,
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis,
                selectedMoveId = firstEntry.moveId,
                repsInput = firstEntry.reps.toString(),
                weightInput = firstEntry.weight.toString(),
                durationInput = if (firstEntry.durationSeconds > 0) firstEntry.durationSeconds.toString() else "",
                inlineError = null,
                entries = emptyList(),
                copiedFromWorkoutId = workoutIdToCopy,
                copiedFromTemplateId = null,
                remainingTemplateEntries = templateEntries,
                nowMillis = System.currentTimeMillis()
            )
            startTimer()
        }
    }

    fun startWorkoutFromTemplate(templateId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the current workout before starting from template.")
            return
        }

        viewModelScope.launch {
            val templateEntries = withContext(Dispatchers.IO) {
                workoutRepository.getTemplateEntries(templateId)
            }
            if (templateEntries.isEmpty()) {
                uiState = uiState.copy(inlineError = "Selected template has no entries.")
                return@launch
            }

            val workoutId = withContext(Dispatchers.IO) { workoutRepository.startWorkout() }
            val startMillis = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutStartMillis(workoutId)
            }
            val first = templateEntries.first()

            uiState = uiState.copy(
                selectedWorkoutMode = WorkoutMode.STANDARD,
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis,
                selectedMoveId = first.moveId,
                repsInput = first.reps.toString(),
                weightInput = first.weight.toString(),
                durationInput = if (first.durationSeconds > 0) first.durationSeconds.toString() else "",
                inlineError = null,
                entries = emptyList(),
                copiedFromWorkoutId = null,
                copiedFromTemplateId = templateId,
                remainingTemplateEntries = templateEntries,
                templateNameInput = "",
                nowMillis = System.currentTimeMillis()
            )
            startTimer()
        }
    }

    fun startHiitWorkoutFromTemplate(templateId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(hiitSessionMessage = "Finish the current workout before starting a HIIT workout.")
            return
        }

        viewModelScope.launch {
            val templateItem = withContext(Dispatchers.IO) {
                val template = workoutRepository.getHiitTemplates().firstOrNull { it.id == templateId }
                val rounds = workoutRepository.getHiitTemplateRounds(templateId)
                template?.let { it to rounds }
            }
            val (template, rounds) = templateItem ?: run {
                uiState = uiState.copy(hiitSessionMessage = "Selected HIIT template has no rounds.")
                return@launch
            }
            if (rounds.isEmpty()) {
                uiState = uiState.copy(hiitSessionMessage = "Selected HIIT template has no rounds.")
                return@launch
            }

            val workoutId = withContext(Dispatchers.IO) { workoutRepository.startHiitWorkout(templateId) }
            val startMillis = withContext(Dispatchers.IO) {
                workoutRepository.getHiitWorkoutStartMillis(workoutId)
            }

            val plannedPhases = buildHiitPhasePlans(template.warmupSeconds, rounds, template.cooldownSeconds)
            hiitPhasePlans = plannedPhases
            hiitPhaseIndex = 0

            uiState = uiState.copy(
                selectedWorkoutMode = WorkoutMode.HIIT,
                activeHiitWorkoutId = workoutId,
                activeHiitTemplateId = templateId,
                activeHiitWorkoutStartMillis = startMillis,
                activeHiitTemplateName = template.name,
                hiitCurrentPhaseType = plannedPhases.firstOrNull()?.phaseType,
                hiitCurrentMoveName = plannedPhases.firstOrNull()?.moveName,
                hiitNextMoveName = nextHiitMovePreview(plannedPhases, 0),
                hiitCurrentRoundIndex = plannedPhases.firstOrNull()?.roundIndex,
                hiitPhaseRemainingSeconds = plannedPhases.firstOrNull()?.durationSeconds ?: 0,
                hiitTotalRemainingSeconds = plannedPhases.sumOf { it.durationSeconds },
                hiitCueTickVersion = 0,
                hiitSessionMessage = null,
                activeWorkoutId = null,
                workoutStartMillis = null,
                selectedMoveId = null,
                repsInput = "",
                weightInput = "",
                durationInput = "",
                entries = emptyList(),
                copiedFromWorkoutId = null,
                copiedFromTemplateId = null,
                remainingTemplateEntries = emptyList(),
                nowMillis = startMillis ?: System.currentTimeMillis()
            )
            startTimer()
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

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = moveId,
                    reps = reps,
                    weight = weight,
                    side = side,
                    durationSeconds = durationSeconds
                )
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
                selectedSide = nextSide
            )
            if (uiState.isCopyModeActive) {
                // A unilateral planned set is consumed only after its RIGHT side is logged.
                val advance = !unilateral || side == MoveSide.RIGHT
                if (!advance) {
                    val planned = uiState.remainingTemplateEntries.first()
                    uiState = uiState.copy(
                        repsInput = planned.reps.toString(),
                        weightInput = planned.weight.toString(),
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
                        uiState = uiState.copy(
                            remainingTemplateEntries = remaining,
                            selectedMoveId = next.moveId,
                            repsInput = next.reps.toString(),
                            weightInput = next.weight.toString(),
                            durationInput = if (next.durationSeconds > 0) next.durationSeconds.toString() else "",
                            selectedSide = MoveSide.LEFT,
                            inlineError = null
                        )
                    }
                }
            }
            refreshEntries()
        }
    }

    fun endWorkout() {
        if (uiState.activeHiitWorkoutId != null) {
            endHiitWorkout()
            return
        }
        val workoutId = uiState.activeWorkoutId ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workoutRepository.endWorkout(workoutId)
            }
            // Upload to REST API in the background (fire-and-forget)
            launch(Dispatchers.IO) {
                restApiSyncService?.uploadWorkout(workoutId)
            }
            stopTimer()
            uiState = uiState.copy(
                activeWorkoutId = null,
                workoutStartMillis = null,
                selectedMoveId = null,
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
                completedWorkoutVersion = uiState.completedWorkoutVersion + 1,
                lastCompletedWorkoutId = workoutId,
                moveOverloadHint = null
            )
            refreshMoves()
            refreshTemplates()
        }
     }

    fun discardWorkout() {
        if (uiState.activeHiitWorkoutId != null) {
            discardHiitWorkout()
            return
        }
        val workoutId = uiState.activeWorkoutId ?: return
        viewModelScope.launch {
            stopTimer()
            withContext(Dispatchers.IO) {
                workoutRepository.deleteWorkout(workoutId)
            }
            uiState = uiState.copy(
                activeWorkoutId = null,
                workoutStartMillis = null,
                selectedMoveId = null,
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
                moveOverloadHint = null,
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
            hiitPhasePlans = emptyList()
            hiitPhaseIndex = 0
            uiState = uiState.copy(
                activeWorkoutId = null,
                workoutStartMillis = null,
                selectedMoveId = null,
                repsInput = "",
                weightInput = "",
                durationInput = "",
                entries = emptyList(),
                copiedFromWorkoutId = null,
                copiedFromTemplateId = null,
                remainingTemplateEntries = emptyList(),
                moveOverloadHint = null,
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
                // The idle HIIT view renders hiitSessionMessage, not inlineError.
                inlineError = if (workoutId != null) "The active workout was removed by the data reset/import." else uiState.inlineError,
                hiitSessionMessage = if (hiitWorkoutId != null) "The active HIIT workout was removed by the data reset/import." else uiState.hiitSessionMessage
            )
        }
    }

    private fun endHiitWorkout() {
        val workoutId = uiState.activeHiitWorkoutId ?: return
        val templateId = uiState.activeHiitTemplateId ?: return
        val startedAt = uiState.activeHiitWorkoutStartMillis ?: System.currentTimeMillis()
        val endedAt = System.currentTimeMillis()
        val phases = buildHiitPhaseRecords(hiitPhasePlans)
        viewModelScope.launch {
            stopTimer()
            withContext(Dispatchers.IO) {
                workoutRepository.completeHiitWorkout(
                    workoutId = workoutId,
                    templateId = templateId,
                    startedAtMillis = startedAt,
                    endedAtMillis = endedAt,
                    phases = phases
                )
            }
            // Upload to REST API in the background
            launch(Dispatchers.IO) {
                restApiSyncService?.uploadHiitWorkout(workoutId)
            }
            hiitPhasePlans = emptyList()
            hiitPhaseIndex = 0
            uiState = uiState.copy(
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
                hiitSessionMessage = "HIIT workout completed.",
                completedHiitWorkoutVersion = uiState.completedHiitWorkoutVersion + 1,
                lastCompletedHiitWorkoutId = workoutId,
                selectedWorkoutMode = WorkoutMode.HIIT
            )
            refreshHiitTemplates()
        }
    }

    private fun discardHiitWorkout() {
        val workoutId = uiState.activeHiitWorkoutId ?: return
        viewModelScope.launch {
            stopTimer()
            withContext(Dispatchers.IO) {
                workoutRepository.deleteHiitWorkout(workoutId)
            }
            hiitPhasePlans = emptyList()
            hiitPhaseIndex = 0
            uiState = uiState.copy(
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
                hiitSessionMessage = "HIIT workout discarded.",
                selectedWorkoutMode = WorkoutMode.HIIT,
                discardedWorkoutVersion = uiState.discardedWorkoutVersion + 1,
                hasPendingDiscardNotice = true
            )
            refreshHiitTemplates()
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

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            // Anchor HIIT ticking to the monotonic clock: every delay(1000) takes a little
            // over a second (and stops entirely while the process is cached or Doze-throttled),
            // so counting one second per iteration drifts. Ticking by the whole seconds that
            // actually elapsed keeps phase timing and recorded durations honest, and catches
            // up after the process is unfrozen.
            var hiitTickAnchor = SystemClock.elapsedRealtime()
            while (uiState.activeWorkoutId != null || uiState.activeHiitWorkoutId != null) {
                uiState = uiState.copy(nowMillis = System.currentTimeMillis())
                delay(1000)
                if (uiState.activeHiitWorkoutId != null) {
                    val ticks = HiitTimer.elapsedWholeSeconds(hiitTickAnchor, SystemClock.elapsedRealtime())
                    hiitTickAnchor += ticks * 1000L
                    var remainingTicks = ticks
                    // The synchronous index/plans guard stops a catch-up burst at the end of
                    // the session; the finalize path clears its state in a coroutine, so
                    // relying on uiState alone could complete the workout twice.
                    while (remainingTicks-- > 0 && hiitPhasePlans.isNotEmpty() && hiitPhaseIndex < hiitPhasePlans.size) {
                        tickHiitSession()
                    }
                } else {
                    hiitTickAnchor = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    private fun tickHiitSession() {
        if (uiState.activeHiitWorkoutId == null || hiitPhasePlans.isEmpty()) return
        if (uiState.hiitPhaseRemainingSeconds <= 0) {
            hiitPhaseIndex += 1
            loadCurrentHiitPhaseOrFinish()
            return
        }

        val nextRemaining = uiState.hiitPhaseRemainingSeconds - 1
        val nextTotal = (uiState.hiitTotalRemainingSeconds - 1).coerceAtLeast(0)
        if (nextRemaining > 0) {
            uiState = uiState.copy(
                hiitPhaseRemainingSeconds = nextRemaining,
                hiitTotalRemainingSeconds = nextTotal,
                hiitCueTickVersion = if (nextRemaining in 1..3) uiState.hiitCueTickVersion + 1 else uiState.hiitCueTickVersion
            )
            return
        }

        hiitPhaseIndex += 1
        loadCurrentHiitPhaseOrFinish(nextTotal)
    }

    private fun loadCurrentHiitPhaseOrFinish(totalRemainingSeconds: Int = hiitPhasePlans.drop(hiitPhaseIndex).sumOf { it.durationSeconds }) {
        val nextPhase = hiitPhasePlans.getOrNull(hiitPhaseIndex)
        if (nextPhase == null) {
            finalizeHiitWorkoutFromTimer()
            return
        }
        uiState = uiState.copy(
            hiitCurrentPhaseType = nextPhase.phaseType,
            hiitCurrentMoveName = nextPhase.moveName,
            hiitNextMoveName = nextHiitMovePreview(hiitPhasePlans, hiitPhaseIndex),
            hiitCurrentRoundIndex = nextPhase.roundIndex,
            hiitPhaseRemainingSeconds = nextPhase.durationSeconds,
            hiitTotalRemainingSeconds = totalRemainingSeconds,
            hiitCueTickVersion = if (nextPhase.durationSeconds in 1..3) uiState.hiitCueTickVersion + 1 else 0
        )
    }

    private fun finalizeHiitWorkoutFromTimer() {
        val workoutId = uiState.activeHiitWorkoutId ?: return
        val templateId = uiState.activeHiitTemplateId ?: return
        val startedAt = uiState.activeHiitWorkoutStartMillis ?: System.currentTimeMillis()
        val endedAt = System.currentTimeMillis()
        val phases = buildHiitPhaseRecords(hiitPhasePlans)
        viewModelScope.launch {
            stopTimer()
            withContext(Dispatchers.IO) {
                workoutRepository.completeHiitWorkout(
                    workoutId = workoutId,
                    templateId = templateId,
                    startedAtMillis = startedAt,
                    endedAtMillis = endedAt,
                    phases = phases
                )
            }
            // Upload to REST API in the background
            launch(Dispatchers.IO) {
                restApiSyncService?.uploadHiitWorkout(workoutId)
            }
            hiitPhasePlans = emptyList()
            hiitPhaseIndex = 0
            uiState = uiState.copy(
                activeHiitWorkoutId = null,
                activeHiitTemplateId = null,
                activeHiitTemplateName = "",
                activeHiitWorkoutStartMillis = null,
                hiitCurrentPhaseType = null,
                hiitCurrentMoveName = null,
                hiitNextMoveName = null,
                hiitCurrentRoundIndex = null,
                hiitPhaseRemainingSeconds = 0,
                hiitTotalRemainingSeconds = 0,
                hiitSessionMessage = "HIIT workout completed.",
                completedHiitWorkoutVersion = uiState.completedHiitWorkoutVersion + 1,
                lastCompletedHiitWorkoutId = workoutId,
                selectedWorkoutMode = WorkoutMode.HIIT
            )
            refreshHiitTemplates()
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

    private fun buildHiitPhasePlans(
        warmupSeconds: Int,
        rounds: List<HiitTemplateRound>,
        cooldownSeconds: Int
    ): List<HiitPhasePlan> {
        val phases = mutableListOf<HiitPhasePlan>()
        if (warmupSeconds > 0) {
            phases += HiitPhasePlan(
                phaseType = HiitPhaseType.WARMUP,
                roundIndex = null,
                moveId = null,
                moveName = "Warmup",
                durationSeconds = warmupSeconds
            )
        }
        rounds.forEach { round ->
            phases += HiitPhasePlan(
                phaseType = HiitPhaseType.WORK,
                roundIndex = round.roundIndex,
                moveId = round.moveId,
                moveName = round.moveName,
                durationSeconds = round.activitySeconds
            )
            if (round.restSeconds > 0) {
                phases += HiitPhasePlan(
                    phaseType = HiitPhaseType.REST,
                    roundIndex = round.roundIndex,
                    moveId = round.moveId,
                    moveName = round.moveName,
                    durationSeconds = round.restSeconds
                )
            }
        }
        if (cooldownSeconds > 0) {
            phases += HiitPhasePlan(
                phaseType = HiitPhaseType.COOLDOWN,
                roundIndex = null,
                moveId = null,
                moveName = "Cooldown",
                durationSeconds = cooldownSeconds
            )
        }
        return phases
    }

    private fun buildHiitPhaseRecords(phases: List<HiitPhasePlan>): List<WorkoutRepository.HiitWorkoutPhaseRecord> {
        return phases.mapIndexed { index, phase ->
            WorkoutRepository.HiitWorkoutPhaseRecord(
                phaseIndex = index + 1,
                phaseType = phase.phaseType,
                roundIndex = phase.roundIndex,
                moveId = phase.moveId,
                durationSeconds = phase.durationSeconds
            )
        }
    }

    private fun nextHiitMovePreview(phases: List<HiitPhasePlan>, fromIndex: Int): String? {
        val futureWork = phases.drop(fromIndex + 1).firstOrNull { it.phaseType == HiitPhaseType.WORK }
        if (futureWork != null) return futureWork.moveName
        val futureCooldown = phases.drop(fromIndex + 1).firstOrNull { it.phaseType == HiitPhaseType.COOLDOWN }
        return futureCooldown?.moveName
    }

    private fun nextDraftRowId(): Long {
        draftRowCounter += 1
        return draftRowCounter
    }
}
