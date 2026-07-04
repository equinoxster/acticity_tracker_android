package fi.okko.training_calculator.workout

import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
import fi.okko.training_calculator.data.MoveSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutSetPlannerTest {

    private val reference = mapOf(
        LastLoopSetKey(moveId = 7, setNo = 1, side = MoveSide.BOTH) to LastLoopSet(5, 60.0),
        LastLoopSetKey(moveId = 9, setNo = 1, side = MoveSide.LEFT) to LastLoopSet(8, 12.5)
    )

    @Test
    fun null_reference_returns_null() {
        assertNull(WorkoutSetPlanner.lastLoopSetFor(null, 7, 1, MoveSide.BOTH))
    }

    @Test
    fun bilateral_lookup_matches_both_via_side_fallback() {
        // A bilateral move logs BOTH; the field defaults to LEFT — fallback must still find it.
        assertEquals(LastLoopSet(5, 60.0), WorkoutSetPlanner.lastLoopSetFor(reference, 7, 1, MoveSide.LEFT))
    }

    @Test
    fun unilateral_lookup_prefers_exact_side() {
        assertEquals(LastLoopSet(8, 12.5), WorkoutSetPlanner.lastLoopSetFor(reference, 9, 1, MoveSide.LEFT))
    }

    @Test
    fun missing_set_returns_null() {
        assertNull(WorkoutSetPlanner.lastLoopSetFor(reference, 7, 2, MoveSide.BOTH))
    }
}
