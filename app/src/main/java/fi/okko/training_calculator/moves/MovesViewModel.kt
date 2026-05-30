package fi.okko.training_calculator.moves

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.MoveDeleteResult
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveSaveResult
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.MovementHeight
import fi.okko.training_calculator.data.MovementGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MovesUiState(
    val inputName: String = "",
    val inputWeightNote: String = "",
    val editingMoveId: Long? = null,
    val inlineError: String? = null,
    val showDisabled: Boolean = false,
    val usedMoveDialog: MoveItem? = null,
    val moves: List<MoveItem> = emptyList(),
    val isEditorVisible: Boolean = false,
    val selectedHeight: MovementHeight = MovementHeight.LOWER,
    val selectedGroup: MovementGroup = MovementGroup.LEGS
) {
    val isEditing: Boolean get() = editingMoveId != null
    val visibleMoves: List<MoveItem>
        get() = if (showDisabled) moves else moves.filter { it.isEnabled }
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

    fun onInputWeightNoteChange(value: String) {
        uiState = uiState.copy(inputWeightNote = value, inlineError = null)
    }

    fun onHeightChange(height: MovementHeight) {
        uiState = uiState.copy(selectedHeight = height)
    }

    fun onGroupChange(group: MovementGroup) {
        uiState = uiState.copy(selectedGroup = group)
    }

    fun toggleShowDisabled() {
        uiState = uiState.copy(showDisabled = !uiState.showDisabled)
    }

    fun startEditing(move: MoveItem) {
        uiState = uiState.copy(
            editingMoveId = move.id,
            inputName = move.name,
            inputWeightNote = move.weightNote,
            isEditorVisible = true,
            selectedHeight = move.movementHeight,
            selectedGroup = move.movementGroup,
            inlineError = null
        )
    }

    fun showCreateEditor() {
        uiState = uiState.copy(
            editingMoveId = null,
            inputName = "",
            inputWeightNote = "",
            isEditorVisible = true,
            selectedHeight = MovementHeight.LOWER,
            selectedGroup = MovementGroup.LEGS,
            inlineError = null
        )
    }

    fun cancelEditing() {
        uiState = uiState.copy(
            editingMoveId = null,
            inputName = "",
            inputWeightNote = "",
            isEditorVisible = false,
            selectedHeight = MovementHeight.LOWER,
            selectedGroup = MovementGroup.LEGS,
            inlineError = null
        )
    }

    fun saveMove() {
        val editingId = uiState.editingMoveId
        val inputName = uiState.inputName
        val inputWeightNote = uiState.inputWeightNote.trim()
        val height = uiState.selectedHeight
        val group = uiState.selectedGroup
        if (inputWeightNote.length > MAX_WEIGHT_NOTE_LENGTH) {
            uiState = uiState.copy(inlineError = "Weight note must be 200 characters or fewer.")
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (editingId == null) {
                    repository.addMove(inputName, height, group, inputWeightNote)
                } else {
                    repository.updateMove(editingId, inputName, height, group, inputWeightNote)
                }
            }

            uiState = when (result) {
                MoveSaveResult.Saved -> uiState.copy(
                    inputName = "",
                    inputWeightNote = "",
                    editingMoveId = null,
                    isEditorVisible = false,
                    selectedHeight = MovementHeight.LOWER,
                    selectedGroup = MovementGroup.LEGS,
                    inlineError = null
                )

                MoveSaveResult.EmptyName -> uiState.copy(
                    inlineError = "Move name cannot be empty."
                )

                MoveSaveResult.DuplicateName -> uiState.copy(
                    inlineError = "Move name already exists (case-insensitive)."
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
                        uiState = uiState.copy(
                            editingMoveId = null,
                            inputName = "",
                            inputWeightNote = "",
                            isEditorVisible = false,
                            selectedHeight = MovementHeight.LOWER,
                            selectedGroup = MovementGroup.LEGS,
                            inlineError = null
                        )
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
