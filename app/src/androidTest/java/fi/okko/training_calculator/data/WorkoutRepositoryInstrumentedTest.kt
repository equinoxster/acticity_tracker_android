package fi.okko.training_calculator.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutRepositoryInstrumentedTest {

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
    fun move_stats_excludes_bodyweight_from_max_load_metrics() {
        val curlId = createMove("Bicep Curl")
        val pushupId = createMove("Push-up")

        val workout1 = workoutRepository.startWorkout(startedAtMillis = 1_000)
        workoutRepository.addWorkoutEntry(workout1, curlId, reps = 10, weight = 20.0)
        workoutRepository.addWorkoutEntry(workout1, curlId, reps = 8, weight = 22.5)
        workoutRepository.addWorkoutEntry(workout1, pushupId, reps = 15, weight = 0.0)
        workoutRepository.endWorkout(workout1)

        val workout2 = workoutRepository.startWorkout(startedAtMillis = 2_000)
        workoutRepository.addWorkoutEntry(workout2, curlId, reps = 6, weight = 25.0)
        workoutRepository.addWorkoutEntry(workout2, pushupId, reps = 20, weight = 0.0)
        workoutRepository.endWorkout(workout2)

        val statsByName = workoutRepository.getMoveStats().associateBy { it.moveName }

        val curls = statsByName["Bicep Curl"]
        assertNotNull(curls)
        assertEquals(2, curls?.usedInWorkoutsCount)
        assertEquals(24, curls?.totalReps)
        assertEquals(25.0, curls?.heaviestWeight ?: 0.0, 0.0001)
        assertEquals(200.0, curls?.maxLoadPerSet ?: 0.0, 0.0001)
        assertEquals(0, curls?.bodyweightEntryCount)

        val pushups = statsByName["Push-up"]
        assertNotNull(pushups)
        assertEquals(2, pushups?.usedInWorkoutsCount)
        assertEquals(35, pushups?.totalReps)
        assertNull(pushups?.heaviestWeight)
        assertNull(pushups?.maxLoadPerSet)
        assertEquals(2, pushups?.bodyweightEntryCount)
    }

    @Test
    fun workout_template_entries_are_flattened_with_recalculated_set_indexes() {
        val curlId = createMove("Bicep Curl")
        val squatId = createMove("Squat")

        val sourceWorkoutId = workoutRepository.startWorkout(startedAtMillis = 3_000)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, curlId, reps = 10, weight = 12.5)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, curlId, reps = 9, weight = 12.5)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, squatId, reps = 8, weight = 60.0)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, curlId, reps = 7, weight = 15.0)
        workoutRepository.endWorkout(sourceWorkoutId)

        val templateEntries = workoutRepository.getWorkoutTemplateEntries(sourceWorkoutId)

        assertEquals(4, templateEntries.size)
        assertEquals(listOf(1, 1, 2, 3), templateEntries.map { it.setIndex })
        assertEquals(listOf(curlId, curlId, squatId, curlId), templateEntries.map { it.moveId })
        assertEquals(listOf(10, 9, 8, 7), templateEntries.map { it.reps })
    }

    private fun createMove(name: String): Long {
        val result = moveRepository.addMove(name)
        assertEquals(MoveSaveResult.Saved, result)
        return moveRepository.getMoves(includeDisabled = true).first { it.name == name }.id
    }

    companion object {
        private const val DB_NAME = "training_tracker.db"
    }
}

