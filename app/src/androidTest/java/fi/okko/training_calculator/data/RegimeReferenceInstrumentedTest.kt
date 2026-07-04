package fi.okko.training_calculator.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RegimeReferenceInstrumentedTest {

    private lateinit var dbHelper: TrainingDbHelper
    private lateinit var moveRepository: MoveRepository
    private lateinit var workoutRepository: WorkoutRepository
    private lateinit var regimeRepository: RegimeRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(DB_NAME)
        dbHelper = TrainingDbHelper(context)
        moveRepository = MoveRepository(dbHelper)
        workoutRepository = WorkoutRepository(dbHelper)
        regimeRepository = RegimeRepository(dbHelper)
    }

    private fun createMove(name: String): Long {
        moveRepository.addMove(name)
        return moveRepository.getMoves(includeDisabled = true).first { it.name == name }.id
    }

    @After
    fun tearDown() {
        dbHelper.close()
    }

    private fun columnNames(table: String): Set<String> {
        val cols = mutableSetOf<String>()
        dbHelper.readableDatabase.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            while (c.moveToNext()) cols += c.getString(nameIdx)
        }
        return cols
    }

    @Test
    fun regime_tables_carry_performed_template_id_columns() {
        assertTrue(columnNames("active_regime").contains("in_progress_template_id"))
        assertTrue(columnNames("regime_log").contains("fulfilled_template_id"))
    }

    @Test
    fun previous_loop_lookup_is_like_for_like_by_template() {
        // A move + two strength templates.
        val squatId = createMove("Back Squat")
        val entries = listOf(WorkoutTemplateEntry(1, 1, squatId, "Back Squat", reps = 5, weight = 60.0))
        val t1 = (workoutRepository.upsertTemplate(null, "Push A", entries) as TemplateUpsertResult.Saved).templateId
        val t2 = (workoutRepository.upsertTemplate(null, "Pull A", entries) as TemplateUpsertResult.Saved).templateId

        // A regime of 2 loops with a single strength slot pointing at t1.
        val regimeId = (regimeRepository.upsertRegimeTemplate(
            id = null, name = "Split", totalLoops = 2, loopGapDays = 1,
            slots = listOf(RegimeSlot(slotIndex = 0, kind = RegimeSlotKind.STRENGTH, templateId = t1, gapDays = 0))
        ) as RegimeTemplateUpsertResult.Saved).regimeTemplateId
        regimeRepository.startRegime(regimeId, startDayMillis = 1_000)

        // Perform loop 1 with the scheduled template t1.
        assertTrue(regimeRepository.beginFulfillment(RegimeSlotKind.STRENGTH, t1, "Push A"))
        val loop1Workout = workoutRepository.startWorkout(startedAtMillis = 2_000)
        regimeRepository.recordInProgressWorkoutId(loop1Workout)
        workoutRepository.addWorkoutEntry(loop1Workout, squatId, reps = 5, weight = 60.0)
        workoutRepository.endWorkout(loop1Workout)
        assertTrue(regimeRepository.onWorkoutCompleted(loop1Workout, completedAtMillis = 3_000))

        // Now on loop 2, slot 0: same template t1 matches, other template t2 does not.
        assertEquals(loop1Workout, regimeRepository.findPreviousLoopStrengthWorkoutId(t1))
        assertNull(regimeRepository.findPreviousLoopStrengthWorkoutId(t2))
    }

    companion object {
        private const val DB_NAME = "training_tracker.db"
    }
}
