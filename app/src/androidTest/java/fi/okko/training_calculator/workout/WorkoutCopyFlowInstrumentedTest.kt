package fi.okko.training_calculator.workout

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.MoveSaveResult
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.WorkoutRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutCopyFlowInstrumentedTest {

    private lateinit var moveRepository: MoveRepository
    private lateinit var workoutRepository: WorkoutRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(DB_NAME)
        val helper = TrainingDbHelper(context)
        moveRepository = MoveRepository(helper)
        workoutRepository = WorkoutRepository(helper)
    }

    @Test
    fun copied_workout_locks_move_sequence_then_unlocks_after_last_planned_entry() = runBlocking {
        val curlId = createMove("Bicep Curl")
        val squatId = createMove("Squat")

        val sourceWorkoutId = workoutRepository.startWorkout(startedAtMillis = 1_000)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, curlId, reps = 10, weight = 12.5)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, squatId, reps = 8, weight = 50.0)
        workoutRepository.endWorkout(sourceWorkoutId)

        val viewModel = WorkoutViewModel(moveRepository, workoutRepository)
        viewModel.refreshMoves()
        viewModel.startWorkoutFromHistory(sourceWorkoutId)

        waitUntil { viewModel.uiState.activeWorkoutId != null }
        assertTrue(viewModel.uiState.isCopyModeActive)
        assertEquals(curlId, viewModel.uiState.selectedMoveId)

        viewModel.onSelectMove(squatId)
        assertEquals(curlId, viewModel.uiState.selectedMoveId)

        viewModel.addSetEntry()
        waitUntil { viewModel.uiState.entries.size == 1 }
        assertTrue(viewModel.uiState.isCopyModeActive)
        assertEquals(squatId, viewModel.uiState.selectedMoveId)

        viewModel.addSetEntry()
        waitUntil { !viewModel.uiState.isCopyModeActive }
        assertFalse(viewModel.uiState.isCopyModeActive)
        assertNotNull(viewModel.uiState.inlineError)

        viewModel.onSelectMove(curlId)
        assertEquals(curlId, viewModel.uiState.selectedMoveId)
    }

    private fun createMove(name: String): Long {
        val result = moveRepository.addMove(name)
        assertEquals(MoveSaveResult.Saved, result)
        return moveRepository.getMoves(includeDisabled = true).first { it.name == name }.id
    }

    private fun waitUntil(timeoutMs: Long = 2_000, condition: () -> Boolean) {
        val started = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - started > timeoutMs) {
                throw AssertionError("Condition was not met within $timeoutMs ms")
            }
            Thread.sleep(20)
        }
    }

    companion object {
        private const val DB_NAME = "training_tracker.db"
    }
}

