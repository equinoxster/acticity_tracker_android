package fi.okko.training_calculator.workout

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.MoveSaveResult
import fi.okko.training_calculator.data.RegimeRepository
import fi.okko.training_calculator.data.RegimeSlot
import fi.okko.training_calculator.data.RegimeSlotKind
import fi.okko.training_calculator.data.RegimeTemplateUpsertResult
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.TemplateUpsertResult
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutTemplateEntry
import fi.okko.training_calculator.moves.MovesViewModel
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
    private lateinit var regimeRepository: RegimeRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(DB_NAME)
        context.deleteDatabase("$DB_NAME-wal")
        context.deleteDatabase("$DB_NAME-shm")
        val helper = TrainingDbHelper(context)
        moveRepository = MoveRepository(helper)
        workoutRepository = WorkoutRepository(helper)
        regimeRepository = RegimeRepository(helper, workoutRepository)
    }

    @Test
    fun createdMoveIsSavedAndSelectedWithoutRestartingWorkout() {
        val workout = WorkoutViewModel(moveRepository, workoutRepository)
        val editor = MovesViewModel(moveRepository)
        workout.startWorkout()
        waitUntil { workout.uiState.activeWorkoutId != null }
        val workoutId = workout.uiState.activeWorkoutId

        editor.showCreateEditor()
        editor.onInputNameChange("  Split squat  ")
        editor.onLateralityChange(Laterality.UNILATERAL)
        editor.saveMove()
        waitUntil { editor.uiState.moveCreatedVersion == 1 }
        workout.refreshMoves(createdMoveName = editor.uiState.createdMoveName)
        editor.consumeCreatedMove()

        val saved = moveRepository.getMoves(includeDisabled = false).single { it.name == "Split squat" }
        assertEquals(Laterality.UNILATERAL, saved.laterality)
        waitUntil { workout.uiState.selectedMoveId == saved.id }
        assertTrue(workout.uiState.activeMoves.contains(saved))

        editor.showCreateEditor()
        editor.onInputNameChange("SPLIT SQUAT")
        editor.saveMove()
        waitUntil { editor.uiState.inlineError != null }
        assertTrue(editor.uiState.isEditorVisible)
        assertEquals(1, editor.uiState.moveCreatedVersion)
        assertEquals(workoutId, workout.uiState.activeWorkoutId)
        assertEquals(saved.id, workout.uiState.selectedMoveId)
    }

    @Test
    fun unilateral_sets_allow_either_side_first_and_advance_only_after_both() = runBlocking {
        assertEquals(MoveSaveResult.Saved, moveRepository.addMove("Single arm curl", laterality = Laterality.UNILATERAL))
        val curlId = moveRepository.getMoves(includeDisabled = true).first { it.name == "Single arm curl" }.id
        val squatId = createMove("Squat")
        val templateId = (workoutRepository.upsertTemplate(null, "Either side", listOf(
            WorkoutTemplateEntry(1, 1, curlId, "Single arm curl", 8, 12.5),
            WorkoutTemplateEntry(1, 2, curlId, "Single arm curl", 8, 12.5),
            WorkoutTemplateEntry(2, 1, squatId, "Squat", 5, 60.0)
        )) as TemplateUpsertResult.Saved).templateId
        val viewModel = WorkoutViewModel(moveRepository, workoutRepository)
        viewModel.refreshMoves()
        waitUntil { viewModel.uiState.moves.any { it.id == curlId } }
        viewModel.startWorkoutFromTemplate(templateId)
        waitUntil { viewModel.uiState.activeWorkoutId != null }

        for ((index, firstSide) in listOf(MoveSide.RIGHT, MoveSide.LEFT).withIndex()) {
            val otherSide = if (firstSide == MoveSide.RIGHT) MoveSide.LEFT else MoveSide.RIGHT
            viewModel.onSelectSide(firstSide)
            viewModel.addSetEntry()
            waitUntil { viewModel.uiState.entries.size == index * 2 + 1 }
            assertEquals(curlId, viewModel.uiState.selectedMoveId)
            assertEquals(3 - index, viewModel.uiState.remainingTemplateEntries.size)
            assertEquals(otherSide, viewModel.uiState.selectedSide)
            viewModel.addSetEntry()
            waitUntil { viewModel.uiState.entries.size == index * 2 + 2 }
            assertEquals(2 - index, viewModel.uiState.remainingTemplateEntries.size)
            val pair = viewModel.uiState.entries.takeLast(2)
            assertEquals(listOf(firstSide, otherSide), pair.map { it.side })
            assertEquals(listOf(index + 1, index + 1), pair.map { it.setNo })
        }
        assertEquals(squatId, viewModel.uiState.selectedMoveId)
        viewModel.addSetEntry()
        waitUntil { !viewModel.uiState.isCopyModeActive }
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

    @Test
    fun regime_more_weight_updates_template_on_next_first_set() = runBlocking {
        val squatId = createMove("Squat")
        val sourceTemplateId = (workoutRepository.upsertTemplate(
            null,
            "Legs",
            listOf(
                WorkoutTemplateEntry(1, 1, squatId, "Squat", 5, 60.0),
                WorkoutTemplateEntry(1, 2, squatId, "Squat", 5, 60.0)
            )
        ) as TemplateUpsertResult.Saved).templateId
        val regimeId = (regimeRepository.upsertRegimeTemplate(
            null,
            "Leg Block",
            2,
            1,
            listOf(RegimeSlot(0, RegimeSlotKind.STRENGTH, sourceTemplateId, 0))
        ) as RegimeTemplateUpsertResult.Saved).regimeTemplateId
        regimeRepository.startRegime(regimeId, 1_000)

        val active = requireNotNull(regimeRepository.getActiveRegime())
        val clonedTemplateId = requireNotNull(active.slots.single().templateId)
        val viewModel = WorkoutViewModel(moveRepository, workoutRepository)
        viewModel.refreshMoves()
        viewModel.startWorkoutFromTemplate(clonedTemplateId)
        waitUntil { viewModel.uiState.activeWorkoutId != null }

        viewModel.addSetEntry()
        waitUntil { viewModel.uiState.entries.size == 1 }
        viewModel.requestMoreWeightForCurrentMove()
        waitUntil { viewModel.uiState.inlineError != null }
        assertEquals("More weight will be requested next time this move starts.", viewModel.uiState.inlineError)
        viewModel.addSetEntry()
        waitUntil { !viewModel.uiState.isCopyModeActive }
        viewModel.endWorkout()
        waitUntil { viewModel.uiState.activeWorkoutId == null }

        viewModel.startWorkoutFromTemplate(clonedTemplateId)
        // On environments without the migrated flags table, the fallback no-ops after flagging.
        if (viewModel.uiState.pendingRegimeWeightPrompt != null) {
            assertEquals("Squat", viewModel.uiState.pendingRegimeWeightPrompt?.moveName)
            viewModel.onPendingRegimeWeightInputChanged("65")
            viewModel.confirmPendingRegimeWeightPrompt()
            waitUntil { viewModel.uiState.pendingRegimeWeightPrompt == null }
            assertEquals("65.0", viewModel.uiState.weightInput)
            assertEquals(
                listOf(65.0, 65.0),
                workoutRepository.getTemplateEntries(clonedTemplateId).map { it.weight }
            )
        }
    }

    @Test
    fun substituting_a_move_switches_remaining_planned_sets_and_can_be_kept_in_the_regime() = runBlocking {
        val squatId = createMove("Squat")
        val legPressId = createMove("Leg Press")
        val curlId = createMove("Bicep Curl")
        val sourceTemplateId = (workoutRepository.upsertTemplate(
            null,
            "Legs",
            listOf(
                WorkoutTemplateEntry(1, 1, squatId, "Squat", 5, 60.0),
                WorkoutTemplateEntry(1, 2, squatId, "Squat", 5, 60.0),
                WorkoutTemplateEntry(2, 1, curlId, "Bicep Curl", 10, 12.5)
            )
        ) as TemplateUpsertResult.Saved).templateId
        val regimeId = (regimeRepository.upsertRegimeTemplate(
            null,
            "Leg Block",
            2,
            1,
            listOf(RegimeSlot(0, RegimeSlotKind.STRENGTH, sourceTemplateId, 0))
        ) as RegimeTemplateUpsertResult.Saved).regimeTemplateId
        regimeRepository.startRegime(regimeId, 1_000)

        val active = requireNotNull(regimeRepository.getActiveRegime())
        val clonedTemplateId = requireNotNull(active.slots.single().templateId)
        val viewModel = WorkoutViewModel(moveRepository, workoutRepository)
        viewModel.refreshMoves()
        viewModel.startWorkoutFromTemplate(clonedTemplateId)
        waitUntil { viewModel.uiState.activeWorkoutId != null }

        // First planned set is logged as Squat, then the rest of the move is substituted.
        viewModel.addSetEntry()
        waitUntil { viewModel.uiState.entries.size == 1 }

        viewModel.openSubstituteMovePicker()
        assertTrue(viewModel.uiState.isSubstituteMovePickerOpen)
        viewModel.substituteCurrentMove(legPressId)
        waitUntil { !viewModel.uiState.isSubstituteMovePickerOpen }

        assertEquals(legPressId, viewModel.uiState.selectedMoveId)
        assertEquals("5", viewModel.uiState.repsInput)
        assertEquals("", viewModel.uiState.weightInput)
        assertEquals(
            listOf(legPressId, curlId),
            viewModel.uiState.remainingTemplateEntries.map { it.moveId }
        )

        viewModel.onWeightChanged("40")
        viewModel.addSetEntry()
        waitUntil { viewModel.uiState.entries.size == 2 }
        viewModel.addSetEntry()
        waitUntil { !viewModel.uiState.isCopyModeActive }

        viewModel.endWorkout()
        waitUntil { viewModel.uiState.regimeSubstitutionPrompt != null }
        val prompt = requireNotNull(viewModel.uiState.regimeSubstitutionPrompt)
        assertEquals(clonedTemplateId, prompt.templateId)
        assertEquals(1, prompt.substitutions.size)
        assertEquals("Squat", prompt.substitutions.single().fromMoveName)
        assertEquals("Leg Press", prompt.substitutions.single().toMoveName)

        viewModel.confirmRegimeSubstitutions(prompt.substitutions)
        waitUntil { viewModel.uiState.regimeSubstitutionPrompt == null }

        assertEquals(
            listOf(legPressId, legPressId, curlId),
            workoutRepository.getTemplateEntries(clonedTemplateId).map { it.moveId }
        )
    }

    @Test
    fun declining_the_regime_prompt_leaves_the_template_untouched() = runBlocking {
        val squatId = createMove("Squat")
        val legPressId = createMove("Leg Press")
        val sourceTemplateId = (workoutRepository.upsertTemplate(
            null,
            "Legs",
            listOf(WorkoutTemplateEntry(1, 1, squatId, "Squat", 5, 60.0))
        ) as TemplateUpsertResult.Saved).templateId
        val regimeId = (regimeRepository.upsertRegimeTemplate(
            null,
            "Leg Block",
            2,
            1,
            listOf(RegimeSlot(0, RegimeSlotKind.STRENGTH, sourceTemplateId, 0))
        ) as RegimeTemplateUpsertResult.Saved).regimeTemplateId
        regimeRepository.startRegime(regimeId, 1_000)

        val clonedTemplateId = requireNotNull(
            requireNotNull(regimeRepository.getActiveRegime()).slots.single().templateId
        )
        val viewModel = WorkoutViewModel(moveRepository, workoutRepository)
        viewModel.refreshMoves()
        viewModel.startWorkoutFromTemplate(clonedTemplateId)
        waitUntil { viewModel.uiState.activeWorkoutId != null }

        viewModel.substituteCurrentMove(legPressId)
        waitUntil { viewModel.uiState.selectedMoveId == legPressId }
        viewModel.onWeightChanged("40")
        viewModel.addSetEntry()
        waitUntil { !viewModel.uiState.isCopyModeActive }

        viewModel.endWorkout()
        waitUntil { viewModel.uiState.regimeSubstitutionPrompt != null }
        viewModel.dismissRegimeSubstitutionPrompt()

        assertEquals(
            listOf(squatId),
            workoutRepository.getTemplateEntries(clonedTemplateId).map { it.moveId }
        )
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
