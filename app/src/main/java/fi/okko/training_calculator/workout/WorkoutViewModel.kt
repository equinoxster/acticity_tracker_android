package fi.okko.training_calculator.workout

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.LastEntryInfo
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.TemplateUpsertResult
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutTemplate
import fi.okko.training_calculator.data.WorkoutTemplateEntry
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
    val completedWorkoutVersion: Int = 0
) {
    val activeMoves: List<MoveItem>
        get() = moves.filter { it.isEnabled }
    val isCopyModeActive: Boolean
        get() = (copiedFromWorkoutId != null || copiedFromTemplateId != null) && remainingTemplateEntries.isNotEmpty()
}

data class TemplateDraftEntry(
    val rowId: Long,
    val moveId: Long?,
    val repsInput: String,
    val weightInput: String
)

data class PendingTemplateOverwrite(
    val conflictingTemplateId: Long,
    val conflictingTemplateName: String
)

class WorkoutViewModel(
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository
) : ViewModel() {

    var uiState by mutableStateOf(WorkoutUiState())
        private set

    private var timerJob: Job? = null
    private var draftRowCounter: Long = 0L

    init {
        refreshMoves()
        refreshTemplates()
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
        if (uiState.isCopyModeActive) return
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

    fun onSelectTemplate(templateId: Long) {
        uiState = uiState.copy(selectedTemplateId = templateId, inlineError = null)
    }

    fun onTemplateNameChanged(value: String) {
        uiState = uiState.copy(
            templateNameInput = value,
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun openTemplateEditorForCreate() {
        if (uiState.activeWorkoutId != null) {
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
        if (uiState.activeWorkoutId != null) {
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
                        weightInput = it.weight.toString()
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

    fun addTemplateDraftEntry() {
        val defaultMoveId = uiState.activeMoves.firstOrNull()?.id
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries + newDraftEntry(defaultMoveId),
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun removeTemplateDraftEntry(rowId: Long) {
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
        val index = uiState.templateDraftEntries.indexOfFirst { it.rowId == rowId }
        if (index <= 0) return
        val entries = uiState.templateDraftEntries.toMutableList()
        val current = entries[index]
        entries[index] = entries[index - 1]
        entries[index - 1] = current
        uiState = uiState.copy(templateDraftEntries = entries, inlineError = null)
    }

    fun moveTemplateDraftEntryDown(rowId: Long) {
        val index = uiState.templateDraftEntries.indexOfFirst { it.rowId == rowId }
        if (index == -1 || index >= uiState.templateDraftEntries.lastIndex) return
        val entries = uiState.templateDraftEntries.toMutableList()
        val current = entries[index]
        entries[index] = entries[index + 1]
        entries[index + 1] = current
        uiState = uiState.copy(templateDraftEntries = entries, inlineError = null)
    }

    fun onTemplateDraftMoveChanged(rowId: Long, moveId: Long) {
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.map { entry ->
                if (entry.rowId == rowId) entry.copy(moveId = moveId) else entry
            },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun onTemplateDraftRepsChanged(rowId: Long, value: String) {
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.map { entry ->
                if (entry.rowId == rowId) entry.copy(repsInput = value) else entry
            },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun onTemplateDraftWeightChanged(rowId: Long, value: String) {
        uiState = uiState.copy(
            templateDraftEntries = uiState.templateDraftEntries.map { entry ->
                if (entry.rowId == rowId) entry.copy(weightInput = value) else entry
            },
            inlineError = null,
            pendingTemplateOverwrite = null
        )
    }

    fun saveTemplateFromEditor(overwriteOnConflict: Boolean = false) {
        if (!uiState.isTemplateEditorOpen) {
            return
        }
        val templateName = uiState.templateNameInput.trim()
        if (templateName.isEmpty()) {
            uiState = uiState.copy(inlineError = "Template name cannot be empty.")
            return
        }

        val parsedEntries = uiState.templateDraftEntries.mapIndexed { index, entry ->
            val moveId = entry.moveId
            val reps = entry.repsInput.toIntOrNull()
            val weight = entry.weightInput.toDoubleOrNull()
            if (moveId == null || reps == null || reps <= 0 || weight == null || weight < 0) {
                null
            } else {
                val moveName = uiState.moves.firstOrNull { it.id == moveId }?.name ?: ""
                WorkoutTemplateEntry(
                    setIndex = index + 1,
                    moveId = moveId,
                    moveName = moveName,
                    reps = reps,
                    weight = weight
                )
            }
        }

        if (parsedEntries.any { it == null }) {
            uiState = uiState.copy(inlineError = "Each entry needs move, reps (>0), and weight (>=0).")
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

    fun dismissTemplateOverwritePrompt() {
        uiState = uiState.copy(pendingTemplateOverwrite = null)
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
                templateNameInput = "",
                isTemplateEditorOpen = false,
                editingTemplateId = null,
                templateDraftEntries = emptyList(),
                pendingTemplateOverwrite = null,
                copiedFromWorkoutId = null,
                copiedFromTemplateId = null,
                remainingTemplateEntries = emptyList(),
                nowMillis = System.currentTimeMillis()
            )
            startTimer()
        }
    }

    fun startWorkoutFromHistory(workoutIdToCopy: Long) {
        if (uiState.activeWorkoutId != null) {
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
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis,
                selectedMoveId = firstEntry.moveId,
                repsInput = firstEntry.reps.toString(),
                weightInput = firstEntry.weight.toString(),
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
        if (uiState.activeWorkoutId != null) {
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
                activeWorkoutId = workoutId,
                workoutStartMillis = startMillis,
                selectedMoveId = first.moveId,
                repsInput = first.reps.toString(),
                weightInput = first.weight.toString(),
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

    fun saveCurrentWorkoutAsTemplate() {
        val workoutId = uiState.activeWorkoutId
        val templateName = uiState.templateNameInput.trim()
        if (workoutId == null) {
            uiState = uiState.copy(inlineError = "Start a workout before saving a template.")
            return
        }
        if (templateName.isEmpty()) {
            uiState = uiState.copy(inlineError = "Template name cannot be empty.")
            return
        }

        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                workoutRepository.saveWorkoutAsTemplate(workoutId, templateName)
            }
            if (saved) {
                uiState = uiState.copy(templateNameInput = "", inlineError = "Template saved.")
                refreshTemplates()
            } else {
                uiState = uiState.copy(inlineError = "Failed to save template. Name may already exist.")
            }
        }
    }

    fun deleteSelectedTemplate() {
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

    fun addSetEntry() {
        val workoutId = uiState.activeWorkoutId
        val plannedEntry = uiState.remainingTemplateEntries.firstOrNull()
        val moveId = if (uiState.isCopyModeActive) plannedEntry?.moveId else uiState.selectedMoveId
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
            weight == null || weight < 0 -> {
                uiState = uiState.copy(inlineError = "Weight must be zero or a positive number.")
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
            if (uiState.isCopyModeActive) {
                val remaining = uiState.remainingTemplateEntries.drop(1)
                if (remaining.isEmpty()) {
                    uiState = uiState.copy(
                        copiedFromWorkoutId = null,
                        copiedFromTemplateId = null,
                        remainingTemplateEntries = emptyList(),
                        selectedMoveId = null,
                        repsInput = "",
                        weightInput = "",
                        inlineError = "Planned sets completed. You can now add more moves normally."
                    )
                } else {
                    val next = remaining.first()
                    uiState = uiState.copy(
                        remainingTemplateEntries = remaining,
                        selectedMoveId = next.moveId,
                        repsInput = next.reps.toString(),
                        weightInput = next.weight.toString(),
                        inlineError = null
                    )
                }
            }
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
                templateNameInput = "",
                isTemplateEditorOpen = false,
                editingTemplateId = null,
                templateDraftEntries = emptyList(),
                pendingTemplateOverwrite = null,
                copiedFromWorkoutId = null,
                copiedFromTemplateId = null,
                remainingTemplateEntries = emptyList(),
                completedWorkoutVersion = uiState.completedWorkoutVersion + 1
            )
            refreshMoves()
            refreshTemplates()
        }
     }

     fun addExtraSetInCopyMode() {
        val workoutId = uiState.activeWorkoutId
        if (!uiState.isCopyModeActive || workoutId == null) {
            return
        }

        viewModelScope.launch {
            val previousEntry = withContext(Dispatchers.IO) {
                workoutRepository.getWorkoutEntries(workoutId).lastOrNull()
            }

            if (previousEntry == null) {
                uiState = uiState.copy(inlineError = "Log at least one set before adding an extra copied set.")
                return@launch
            }

            withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = previousEntry.moveId,
                    reps = previousEntry.reps,
                    weight = previousEntry.weight,
                    forceNewSet = true
                )
            }

            val shiftedRemaining = uiState.remainingTemplateEntries.map { entry ->
                entry.copy(setIndex = entry.setIndex + 1)
            }
            val nextPlanned = shiftedRemaining.firstOrNull()

            uiState = uiState.copy(
                remainingTemplateEntries = shiftedRemaining,
                selectedMoveId = nextPlanned?.moveId,
                repsInput = nextPlanned?.reps?.toString() ?: "",
                weightInput = nextPlanned?.weight?.toString() ?: "",
                inlineError = "Extra set added from previous set."
            )
            refreshEntries()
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

    private fun newDraftEntry(defaultMoveId: Long?): TemplateDraftEntry {
        return TemplateDraftEntry(
            rowId = nextDraftRowId(),
            moveId = defaultMoveId,
            repsInput = "",
            weightInput = ""
        )
    }

    private fun nextDraftRowId(): Long {
        draftRowCounter += 1
        return draftRowCounter
    }
}
