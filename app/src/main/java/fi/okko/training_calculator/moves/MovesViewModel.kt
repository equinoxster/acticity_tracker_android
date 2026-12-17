package fi.okko.training_calculator.moves

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.videoLink
import fi.okko.training_calculator.data.youtubeId
import fi.okko.training_calculator.data.watchUrl
import fi.okko.training_calculator.data.MoveDeleteResult
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveSaveResult
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.MovementHeight
import fi.okko.training_calculator.data.MovementGroup
import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.TrackingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MovesUiState(
    val inputName: String = "",
    val inputVideo: String = "",
    val inputWeightNote: String = "",
    val editingMoveId: Long? = null,
    val inlineError: String? = null,
    val filterText: String = "",
    val showDisabled: Boolean = false,
    val usedMoveDialog: MoveItem? = null,
    val moves: List<MoveItem> = emptyList(),
    val isSaving: Boolean = false,
    val createdMoveName: String? = null,
    val moveCreatedVersion: Int = 0,
    val isEditorVisible: Boolean = false,
    val selectedHeight: MovementHeight = MovementHeight.LOWER,
    val selectedGroup: MovementGroup = MovementGroup.LEGS,
    val selectedLaterality: Laterality = Laterality.BILATERAL,
    val selectedTrackingMode: TrackingMode = TrackingMode.WEIGHT,
    val confirmLateralitySwitch: Boolean = false
) {
    val isEditing: Boolean get() = editingMoveId != null

    /** Tracking mode is locked once a move has been used in any workout. */
    val isTrackingModeLocked: Boolean
        get() = moves.firstOrNull { it.id == editingMoveId }?.isUsed == true
    val visibleMoves: List<MoveItem>
        get() {
            val query = filterText.trim()
            val filteredByEnabled = if (showDisabled) moves else moves.filter { it.isEnabled }
            if (query.isEmpty()) return filteredByEnabled
            val lowerQuery = query.lowercase()
            return filteredByEnabled.filter { move ->
                val haystack = "${move.name} ${move.weightNote}".lowercase()
                haystack.contains(lowerQuery)
            }
        }
}

class MovesViewModel(
    private val repository: MoveRepository
) : ViewModel() {

    companion object {
        const val MAX_WEIGHT_NOTE_LENGTH = 200
    }

    var uiState by mutableStateOf(MovesUiState())
        private set

    init {
        refreshMoves()
    }

    fun refreshMoves() {
        viewModelScope.launch {
            val moves = withContext(Dispatchers.IO) {
                repository.getMoves(includeDisabled = true)
            }
            uiState = uiState.copy(moves = moves)
        }
    }

    fun onInputNameChange(value: String) {
        uiState = uiState.copy(inputName = value, inlineError = null)
    }

    fun onInputVideoChange(value: String) {
        uiState = uiState.copy(inputVideo = value, inlineError = null)
    }

    fun onInputWeightNoteChange(value: String) {
        uiState = uiState.copy(inputWeightNote = value, inlineError = null)
    }

    fun onFilterTextChange(value: String) {
        uiState = uiState.copy(filterText = value)
    }

    fun onHeightChange(height: MovementHeight) {
        uiState = uiState.copy(selectedHeight = height)
    }

    fun onGroupChange(group: MovementGroup) {
        uiState = uiState.copy(selectedGroup = group)
    }

    fun onLateralityChange(laterality: Laterality) {
        uiState = uiState.copy(selectedLaterality = laterality)
    }

    fun onTrackingModeChange(mode: TrackingMode) {
        uiState = uiState.copy(selectedTrackingMode = mode, inlineError = null)
    }

    fun toggleShowDisabled() {
        uiState = uiState.copy(showDisabled = !uiState.showDisabled)
    }

    fun startEditing(move: MoveItem) {
        uiState = uiState.copy(
            editingMoveId = move.id,
            inputName = move.name,
            inputVideo = move.videoLink,
            inputWeightNote = move.weightNote,
            isEditorVisible = true,
            selectedHeight = move.movementHeight,
            selectedGroup = move.movementGroup,
            selectedLaterality = move.laterality,
            selectedTrackingMode = move.trackingMode,
            inlineError = null
        )
    }

    /** Editor fields reset to create-new defaults; caller decides editor visibility. */
    private fun clearedEditorState(isEditorVisible: Boolean): MovesUiState = uiState.copy(
        editingMoveId = null,
        inputName = "",
        inputVideo = "",
        inputWeightNote = "",
        isEditorVisible = isEditorVisible,
        selectedHeight = MovementHeight.LOWER,
        selectedGroup = MovementGroup.LEGS,
        selectedLaterality = Laterality.BILATERAL,
        selectedTrackingMode = TrackingMode.WEIGHT,
        inlineError = null
    )

    fun showCreateEditor() {
        uiState = clearedEditorState(isEditorVisible = true)
    }

    fun consumeCreatedMove() {
        uiState = uiState.copy(createdMoveName = null)
    }

    fun cancelEditing() {
        if (uiState.isSaving) return
        uiState = clearedEditorState(isEditorVisible = false)
    }

    fun saveMove() {
        val editing = uiState.moves.firstOrNull { it.id == uiState.editingMoveId }
        val needsConfirm = editing != null && editing.isUsed &&
            editing.laterality == Laterality.BILATERAL &&
            uiState.selectedLaterality == Laterality.UNILATERAL
        if (needsConfirm) {
            uiState = uiState.copy(confirmLateralitySwitch = true)
            return
        }
        doSaveMove()
    }

    fun confirmLateralitySwitch() {
        uiState = uiState.copy(confirmLateralitySwitch = false)
        doSaveMove()
    }

    fun dismissLateralitySwitch() {
        uiState = uiState.copy(confirmLateralitySwitch = false)
    }

    private fun doSaveMove() {
        if (uiState.isSaving) return
        val editingId = uiState.editingMoveId
        val inputName = uiState.inputName
        val inputWeightNote = uiState.inputWeightNote.trim()
        val link = uiState.inputVideo.trim()
        val videoId = youtubeId(link)
        if (link.isNotEmpty() && videoId == null) {
            uiState = uiState.copy(inlineError = "Enter a valid HTTPS YouTube video link.")
            return
        }
        val youtubeUrl = videoId?.let(::watchUrl)
            ?: if (editingId != null) "" else null
        val height = uiState.selectedHeight
        val group = uiState.selectedGroup
        val laterality = uiState.selectedLaterality
        val trackingMode = uiState.selectedTrackingMode
        if (inputWeightNote.length > MAX_WEIGHT_NOTE_LENGTH) {
            uiState = uiState.copy(inlineError = "Weight note must be 200 characters or fewer.")
            return
        }
        uiState = uiState.copy(isSaving = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (editingId == null) {
                    repository.addMove(inputName, height, group, inputWeightNote, laterality, trackingMode, youtubeUrl)
                } else {
                    repository.updateMove(editingId, inputName, height, group, inputWeightNote, laterality, trackingMode, youtubeUrl)
                }
            }

            uiState = uiState.copy(isSaving = false)
            uiState = when (result) {
                MoveSaveResult.Saved -> clearedEditorState(isEditorVisible = false).copy(
                    createdMoveName = if (editingId == null) inputName.trim() else null,
                    moveCreatedVersion = uiState.moveCreatedVersion + if (editingId == null) 1 else 0
                )

                MoveSaveResult.EmptyName -> uiState.copy(
                    inlineError = "Move name cannot be empty."
                )

                MoveSaveResult.DuplicateName -> uiState.copy(
                    inlineError = "Move name already exists (case-insensitive)."
                )

                MoveSaveResult.TrackingModeLocked -> uiState.copy(
                    inlineError = "Can't change tracking type on a move that's already been used."
                )

                MoveSaveResult.Failed -> uiState.copy(
                    inlineError = "Could not save the move."
                )
            }

            if (result == MoveSaveResult.Saved) {
                refreshMoves()
            }
        }
    }

    fun requestDelete(move: MoveItem) {
        viewModelScope.launch {
            when (withContext(Dispatchers.IO) { repository.deleteMoveIfUnused(move.id) }) {
                MoveDeleteResult.Deleted -> {
                    if (uiState.editingMoveId == move.id) {
                        uiState = clearedEditorState(isEditorVisible = false)
                    }
                    refreshMoves()
                }

                MoveDeleteResult.UsedCannotDelete -> {
                    uiState = uiState.copy(usedMoveDialog = move)
                }

                MoveDeleteResult.NotFound -> {
                    uiState = uiState.copy(inlineError = "Move no longer exists.")
                    refreshMoves()
                }
            }
        }
    }

    fun dismissUsedMoveDialog() {
        uiState = uiState.copy(usedMoveDialog = null)
    }

    fun confirmDisableUsedMove() {
        val move = uiState.usedMoveDialog ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.setMoveEnabled(move.id, false)
            }
            uiState = uiState.copy(usedMoveDialog = null)
            refreshMoves()
        }
    }

    fun toggleMoveEnabled(move: MoveItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.setMoveEnabled(move.id, !move.isEnabled)
            }
            refreshMoves()
        }
    }
}
