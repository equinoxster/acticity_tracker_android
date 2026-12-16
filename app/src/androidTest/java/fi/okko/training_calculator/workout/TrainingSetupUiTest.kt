package fi.okko.training_calculator.workout

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import fi.okko.training_calculator.data.WorkoutMode
import fi.okko.training_calculator.data.WorkoutTemplate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TrainingSetupUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun emptyHiitOffersTemplateSetup() {
        var opened = 0
        compose.setContent {
            WorkoutScreen(
                uiState = WorkoutUiState(selectedWorkoutMode = WorkoutMode.HIIT),
                onOpenTemplates = { opened++ }
            )
        }
        compose.onNodeWithText("Set up a HIIT template").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun templatesAfterRunShowStrengthAndRequireDeleteConfirmation() {
        var deleted = 0
        compose.setContent {
            TemplateManagementScreen(
                uiState = WorkoutUiState(
                    selectedWorkoutMode = WorkoutMode.RUN,
                    templates = listOf(WorkoutTemplate(1L, "Leg day", createdAtMillis = 0L)),
                    selectedTemplateId = 1L
                ),
                onDeleteSelectedTemplate = { deleted++ }
            )
        }
        compose.onNodeWithText("Strength").assertIsSelected()
        compose.onNodeWithText("Delete template").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, deleted) }
        compose.onNodeWithText("Delete template").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle { assertEquals(1, deleted) }
    }
}
