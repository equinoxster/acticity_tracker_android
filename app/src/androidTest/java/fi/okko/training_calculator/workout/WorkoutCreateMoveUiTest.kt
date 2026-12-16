package fi.okko.training_calculator.workout

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import fi.okko.training_calculator.data.WorkoutTemplateEntry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WorkoutCreateMoveUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun beforeStarting() = checkCreateButton(WorkoutUiState())

    @Test fun freeWorkout() = checkCreateButton(WorkoutUiState(activeWorkoutId = 1L))

    @Test fun plannedWorkoutWithActionsCollapsed() = checkCreateButton(
        WorkoutUiState(
            activeWorkoutId = 1L,
            copiedFromTemplateId = 2L,
            remainingTemplateEntries = listOf(WorkoutTemplateEntry(1, 1, 3L, "Squat", 5, 40.0))
        )
    )

    private fun checkCreateButton(state: WorkoutUiState) {
        var opened = false
        compose.setContent {
            WorkoutScreen(uiState = state, onCreateMove = { opened = true })
        }
        compose.onNodeWithText("Create new move").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(opened) }
    }
}
