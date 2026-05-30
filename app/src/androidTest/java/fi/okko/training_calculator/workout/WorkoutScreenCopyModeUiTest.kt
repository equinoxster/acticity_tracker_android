package fi.okko.training_calculator.workout

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.WorkoutTemplateEntry
import org.junit.Rule
import org.junit.Test

class WorkoutScreenCopyModeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun move_picker_is_disabled_in_copy_mode_and_enabled_otherwise() {
        val move = MoveItem(id = 1L, name = "Bicep Curl", isEnabled = true, isUsed = true)

        composeRule.setContent {
            WorkoutScreen(
                uiState = WorkoutUiState(
                    activeWorkoutId = 10L,
                    workoutStartMillis = 1_000L,
                    selectedMoveId = move.id,
                    repsInput = "10",
                    weightInput = "15",
                    moves = listOf(move),
                    remainingTemplateEntries = listOf(
                        WorkoutTemplateEntry(
                            moveIdx = 1,
                            setNo = 1,
                            moveId = move.id,
                            moveName = move.name,
                            reps = 10,
                            weight = 15.0
                        )
                    ),
                    copiedFromWorkoutId = 2L
                ),
                onSelectMove = {},
                onRepsChanged = {},
                onWeightChanged = {},
                onStartWorkout = {},
                onAddSet = {},
                onEndWorkout = {}
            )
        }

        composeRule.onNodeWithText("Bicep Curl").assertIsNotEnabled()

        composeRule.setContent {
            WorkoutScreen(
                uiState = WorkoutUiState(
                    activeWorkoutId = 11L,
                    workoutStartMillis = 1_000L,
                    selectedMoveId = move.id,
                    repsInput = "10",
                    weightInput = "15",
                    moves = listOf(move),
                    copiedFromWorkoutId = null,
                    remainingTemplateEntries = emptyList()
                ),
                onSelectMove = {},
                onRepsChanged = {},
                onWeightChanged = {},
                onStartWorkout = {},
                onAddSet = {},
                onEndWorkout = {}
            )
        }

        composeRule.onNodeWithText("Bicep Curl").assertIsEnabled()
    }
}

