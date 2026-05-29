package fi.okko.training_calculator

import fi.okko.training_calculator.workout.WorkoutSetPlanner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun same_move_reuses_previous_set() {
        assertTrue(WorkoutSetPlanner.shouldReusePreviousSet(previousMoveId = 3L, selectedMoveId = 3L))
    }

    @Test
    fun different_move_starts_new_set() {
        assertFalse(WorkoutSetPlanner.shouldReusePreviousSet(previousMoveId = 3L, selectedMoveId = 4L))
    }

    @Test
    fun no_previous_move_starts_new_set() {
        assertFalse(WorkoutSetPlanner.shouldReusePreviousSet(previousMoveId = null, selectedMoveId = 4L))
    }
}