package fi.okko.training_calculator.regime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.HiitTemplate
import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
import fi.okko.training_calculator.data.RegimeRepository
import fi.okko.training_calculator.data.RegimeSlot
import fi.okko.training_calculator.data.RegimeSlotKind
import fi.okko.training_calculator.data.RegimeTemplate
import fi.okko.training_calculator.data.RegimeTemplateUpsertResult
import fi.okko.training_calculator.data.RegimeTimeline
import fi.okko.training_calculator.data.StartRegimeResult
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutTemplate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RegimeSlotDraft(
    val kind: RegimeSlotKind,
    val templateId: Long?,
    val gapDays: String
)

/** One-shot request to start today's workout; consumed by MainActivity when handled. */
data class RegimeLaunchRequest(
    val kind: RegimeSlotKind,
    val templateId: Long?,
    val lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null
)

data class RegimeUiState(
    val timeline: RegimeTimeline? = null,
    val regimeTemplates: List<RegimeTemplate> = emptyList(),
    val strengthTemplates: List<WorkoutTemplate> = emptyList(),
    val hiitTemplates: List<HiitTemplate> = emptyList(),
    // start-regime dialog
    val isStartPickerOpen: Boolean = false,
    val startPickerTemplateId: Long? = null,
    val startPickerDateMillis: Long? = null,
    // create/edit regime template editor
    val isEditorOpen: Boolean = false,
    val editingRegimeTemplateId: Long? = null,
    val editorName: String = "",
    val editorTotalLoops: String = "1",
    val editorLoopGapDays: String = "1",
    val editorSlots: List<RegimeSlotDraft> = emptyList(),
    val pendingOverwriteName: String? = null,
    // substitution dialog
    val isSubstitutePickerOpen: Boolean = false,
    // misc
    val isEndRegimeConfirmOpen: Boolean = false,
    val message: String? = null,
    val launchWorkoutVersion: Int = 0,
    val pendingLaunch: RegimeLaunchRequest? = null
)

class RegimeViewModel(
    private val regimeRepository: RegimeRepository,
    private val workoutRepository: WorkoutRepository
) : ViewModel() {

    var uiState by mutableStateOf(RegimeUiState())
        private set

    init {
        // Once per process, before any launch can arm this session: drop an armed
        // fulfillment orphaned by process death so it cannot capture the next workout.
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                regimeRepository.migrateActiveRegimeTemplateCopiesIfNeeded()
                regimeRepository.reconcileInProgressFulfillment()
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                val timeline = regimeRepository.getTimeline()
                val regimes = regimeRepository.getRegimeTemplates()
                val strength = workoutRepository.getTemplates(includeHidden = false)
                val hiit = workoutRepository.getHiitTemplates(includeHidden = false)
                RegimeBundle(timeline, regimes, strength, hiit)
            }
            uiState = uiState.copy(
                timeline = data.timeline,
                regimeTemplates = data.regimeTemplates,
                strengthTemplates = data.strengthTemplates,
                hiitTemplates = data.hiitTemplates
            )
        }
    }

    fun clearMessage() {
        uiState = uiState.copy(message = null)
    }

    // ---- Start regime ----

    fun openStartPicker() {
        uiState = uiState.copy(
            isStartPickerOpen = true,
            startPickerTemplateId = uiState.regimeTemplates.firstOrNull()?.id,
            startPickerDateMillis = null
        )
    }

    fun dismissStartPicker() {
        uiState = uiState.copy(isStartPickerOpen = false)
    }

    fun onStartPickerTemplateChanged(templateId: Long) {
        uiState = uiState.copy(startPickerTemplateId = templateId)
    }

    fun onStartPickerDateChanged(millis: Long) {
        uiState = uiState.copy(startPickerDateMillis = millis)
    }

    fun confirmStartRegime() {
        val templateId = uiState.startPickerTemplateId ?: run {
            uiState = uiState.copy(message = "Pick a regime to start.")
            return
        }
        val startDay = uiState.startPickerDateMillis ?: System.currentTimeMillis()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { regimeRepository.startRegime(templateId, startDay) }
            when (result) {
                is StartRegimeResult.Started -> {
                    uiState = uiState.copy(isStartPickerOpen = false)
                    refresh()
                }
                StartRegimeResult.AlreadyActive ->
                    uiState = uiState.copy(message = "A regime is already active.")
                StartRegimeResult.TemplateNotFound ->
                    uiState = uiState.copy(message = "That regime no longer exists.")
                StartRegimeResult.Failed ->
                    uiState = uiState.copy(message = "Could not start the regime.")
            }
        }
    }

    // ---- End regime ----

    fun requestEndRegime() {
        uiState = uiState.copy(isEndRegimeConfirmOpen = true)
    }

    fun dismissEndRegime() {
        uiState = uiState.copy(isEndRegimeConfirmOpen = false)
    }

    fun confirmEndRegime() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { regimeRepository.endRegime() }
            uiState = uiState.copy(isEndRegimeConfirmOpen = false)
            refresh()
        }
    }

    // ---- Today's slot launch paths ----

    fun startScheduled() {
        val current = uiState.timeline?.current ?: return
        val templateId = current.templateId ?: return
        launchFulfillment(current.kind, templateId, current.launchLabel ?: current.templateName)
    }

    fun openSubstitutePicker() {
        uiState = uiState.copy(isSubstitutePickerOpen = true)
    }

    fun dismissSubstitutePicker() {
        uiState = uiState.copy(isSubstitutePickerOpen = false)
    }

    fun startSubstitute(kind: RegimeSlotKind, templateId: Long, label: String) {
        launchFulfillment(kind, templateId, label)
    }

    fun startUnguided() {
        launchFulfillment(RegimeSlotKind.STRENGTH, null, "Unguided workout")
    }

    private fun launchFulfillment(kind: RegimeSlotKind, templateId: Long?, label: String) {
        viewModelScope.launch {
            val (armed, reference) = withContext(Dispatchers.IO) {
                val didArm = regimeRepository.beginFulfillment(kind, templateId, label)
                val ref = if (didArm && kind == RegimeSlotKind.STRENGTH && templateId != null) {
                    regimeRepository.findPreviousLoopStrengthWorkoutId(templateId)
                        ?.let { workoutRepository.getLastLoopSetReference(it) }
                } else {
                    null
                }
                didArm to ref
            }
            uiState = if (armed) {
                uiState.copy(
                    pendingLaunch = RegimeLaunchRequest(kind, templateId, reference),
                    launchWorkoutVersion = uiState.launchWorkoutVersion + 1,
                    isSubstitutePickerOpen = false
                )
            } else {
                // The slot workout is already running; re-arming would sever its binding.
                uiState.copy(
                    message = "Finish or discard the active workout first.",
                    isSubstitutePickerOpen = false
                )
            }
        }
    }

    /**
     * Clears the pending launch once MainActivity has acted on it. The version counter
     * survives activity recreation in the ViewModel, so without this the launch effect
     * would re-run after rotation and start a duplicate workout.
     */
    fun consumeLaunchRequest() {
        uiState = uiState.copy(pendingLaunch = null)
    }

    // ---- Workout completion linkage (called from MainActivity) ----

    fun recordInProgressWorkoutId(workoutId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { regimeRepository.recordInProgressWorkoutId(workoutId) }
        }
    }

    fun recordInProgressHiitWorkoutId(workoutId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { regimeRepository.recordInProgressHiitWorkoutId(workoutId) }
        }
    }

    /**
     * Called when a launch request could not start a workout (one is already active, e.g.
     * a recovered interrupted session). The fulfillment armed by launchFulfillment must be
     * cancelled, or a later unrelated workout would silently fulfill and advance the slot.
     */
    fun onLaunchBlocked() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { regimeRepository.cancelInProgressFulfillment() }
            uiState = uiState.copy(message = "Finish or discard the active workout first.")
            refresh()
        }
    }

    fun onWorkoutDiscarded() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { regimeRepository.cancelInProgressFulfillment() }
            refresh()
        }
    }

    fun onWorkoutCompleted(workoutId: Long, completedAtMillis: Long) {
        viewModelScope.launch {
            val advanced = withContext(Dispatchers.IO) {
                regimeRepository.onWorkoutCompleted(workoutId, completedAtMillis)
            }
            if (advanced) refresh()
        }
    }

    fun onHiitWorkoutCompleted(workoutId: Long, completedAtMillis: Long) {
        viewModelScope.launch {
            val advanced = withContext(Dispatchers.IO) {
                regimeRepository.onHiitWorkoutCompleted(workoutId, completedAtMillis)
            }
            if (advanced) refresh()
        }
    }

    // ---- Regime template editor ----

    fun openEditorForCreate() {
        uiState = uiState.copy(
            isEditorOpen = true,
            editingRegimeTemplateId = null,
            editorName = "",
            editorTotalLoops = "1",
            editorLoopGapDays = "1",
            editorSlots = emptyList(),
            pendingOverwriteName = null
        )
    }

    fun openEditorForEdit(id: Long) {
        viewModelScope.launch {
            val item = withContext(Dispatchers.IO) { regimeRepository.getRegimeTemplateItem(id) }
            if (item == null) {
                uiState = uiState.copy(message = "That regime no longer exists.")
                return@launch
            }
            uiState = uiState.copy(
                isEditorOpen = true,
                editingRegimeTemplateId = item.template.id,
                editorName = item.template.name,
                editorTotalLoops = item.template.totalLoops.toString(),
                editorLoopGapDays = item.template.loopGapDays.toString(),
                editorSlots = item.slots.sortedBy { it.slotIndex }.map {
                    RegimeSlotDraft(it.kind, it.templateId, it.gapDays.toString())
                },
                pendingOverwriteName = null
            )
        }
    }

    fun closeEditor() {
        uiState = uiState.copy(isEditorOpen = false, pendingOverwriteName = null)
    }

    fun onEditorNameChanged(value: String) {
        uiState = uiState.copy(editorName = value)
    }

    fun onEditorTotalLoopsChanged(value: String) {
        uiState = uiState.copy(editorTotalLoops = value.filter { it.isDigit() })
    }

    fun onEditorLoopGapChanged(value: String) {
        uiState = uiState.copy(editorLoopGapDays = value.filter { it.isDigit() })
    }

    fun addEditorSlot() {
        uiState = uiState.copy(
            editorSlots = uiState.editorSlots + RegimeSlotDraft(RegimeSlotKind.STRENGTH, null, "1")
        )
    }

    fun removeEditorSlot(index: Int) {
        uiState = uiState.copy(
            editorSlots = uiState.editorSlots.filterIndexed { i, _ -> i != index }
        )
    }

    fun moveEditorSlotUp(index: Int) {
        if (index <= 0 || index >= uiState.editorSlots.size) return
        val list = uiState.editorSlots.toMutableList()
        val tmp = list[index - 1]; list[index - 1] = list[index]; list[index] = tmp
        uiState = uiState.copy(editorSlots = list)
    }

    fun moveEditorSlotDown(index: Int) {
        if (index < 0 || index >= uiState.editorSlots.size - 1) return
        val list = uiState.editorSlots.toMutableList()
        val tmp = list[index + 1]; list[index + 1] = list[index]; list[index] = tmp
        uiState = uiState.copy(editorSlots = list)
    }

    fun onEditorSlotKindChanged(index: Int, kind: RegimeSlotKind) {
        uiState = uiState.copy(
            editorSlots = uiState.editorSlots.mapIndexed { i, slot ->
                if (i == index) slot.copy(kind = kind, templateId = null) else slot
            }
        )
    }

    fun onEditorSlotTemplateChanged(index: Int, templateId: Long) {
        uiState = uiState.copy(
            editorSlots = uiState.editorSlots.mapIndexed { i, slot ->
                if (i == index) slot.copy(templateId = templateId) else slot
            }
        )
    }

    fun onEditorSlotGapChanged(index: Int, gap: String) {
        val digits = gap.filter { it.isDigit() }
        uiState = uiState.copy(
            editorSlots = uiState.editorSlots.mapIndexed { i, slot ->
                if (i == index) slot.copy(gapDays = digits) else slot
            }
        )
    }

    fun dismissOverwrite() {
        uiState = uiState.copy(pendingOverwriteName = null)
    }

    fun saveEditor(overwrite: Boolean = false) {
        val state = uiState
        if (state.editorName.trim().isEmpty()) {
            uiState = state.copy(message = "Enter a regime name.")
            return
        }
        if (state.editorSlots.isEmpty()) {
            uiState = state.copy(message = "Add at least one workout slot.")
            return
        }
        if (state.editorSlots.any { it.templateId == null }) {
            uiState = state.copy(message = "Pick a template for every slot.")
            return
        }
        val slots = state.editorSlots.mapIndexed { index, draft ->
            RegimeSlot(
                slotIndex = index,
                kind = draft.kind,
                templateId = draft.templateId!!,
                gapDays = draft.gapDays.toIntOrNull() ?: 0
            )
        }
        val totalLoops = state.editorTotalLoops.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val loopGapDays = state.editorLoopGapDays.toIntOrNull() ?: 0
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                regimeRepository.upsertRegimeTemplate(
                    id = state.editingRegimeTemplateId,
                    name = state.editorName,
                    totalLoops = totalLoops,
                    loopGapDays = loopGapDays,
                    slots = slots,
                    overwriteOnNameConflict = overwrite
                )
            }
            when (result) {
                is RegimeTemplateUpsertResult.Saved -> {
                    uiState = uiState.copy(isEditorOpen = false, pendingOverwriteName = null)
                    refresh()
                }
                is RegimeTemplateUpsertResult.NameConflict ->
                    uiState = uiState.copy(pendingOverwriteName = result.conflictingName)
                RegimeTemplateUpsertResult.EmptyName ->
                    uiState = uiState.copy(message = "Enter a regime name.")
                RegimeTemplateUpsertResult.EmptySlots ->
                    uiState = uiState.copy(message = "Add at least one workout slot.")
                RegimeTemplateUpsertResult.NotFound ->
                    uiState = uiState.copy(message = "That regime no longer exists.")
                RegimeTemplateUpsertResult.Failed ->
                    uiState = uiState.copy(message = "Could not save the regime.")
            }
        }
    }

    fun deleteRegimeTemplate(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { regimeRepository.deleteRegimeTemplate(id) }
            refresh()
        }
    }

    private data class RegimeBundle(
        val timeline: RegimeTimeline?,
        val regimeTemplates: List<RegimeTemplate>,
        val strengthTemplates: List<WorkoutTemplate>,
        val hiitTemplates: List<HiitTemplate>
    )
}
