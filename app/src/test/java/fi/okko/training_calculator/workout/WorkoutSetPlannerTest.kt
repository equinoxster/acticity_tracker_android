package fi.okko.training_calculator.workout

import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.WorkoutEntryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutSetPlannerTest {
    private fun entry(id: Long, side: MoveSide, setNo: Int = 1, moveIdx: Int = 1) =
        WorkoutEntryItem(id, moveIdx, setNo, 9, "Curl", reps = 8, weight = 12.5,
            performedAtMillis = id, side = side)

    @Test
    fun unilateral_set_requires_both_sides_in_either_order() {
        for ((first, second) in listOf(MoveSide.LEFT to MoveSide.RIGHT, MoveSide.RIGHT to MoveSide.LEFT)) {
            val entries = listOf(entry(1, first))
            assertEquals(false, WorkoutSetPlanner.isLatestSetComplete(entries))
            assertEquals(true, WorkoutSetPlanner.isLatestSetComplete(entries + entry(2, second)))
        }
    }

    @Test
    fun previous_sets_and_moves_do_not_complete_the_current_set() {
        val completed = listOf(entry(1, MoveSide.LEFT), entry(2, MoveSide.RIGHT))
        assertEquals(false, WorkoutSetPlanner.isLatestSetComplete(completed + entry(3, MoveSide.RIGHT, setNo = 2)))
        assertEquals(false, WorkoutSetPlanner.isLatestSetComplete(completed + entry(3, MoveSide.LEFT, moveIdx = 2)))
        assertEquals(false, WorkoutSetPlanner.isLatestSetComplete(listOf(entry(1, MoveSide.LEFT), entry(2, MoveSide.LEFT))))
    }

    @Test
    fun bilateral_set_is_complete_but_skipped_side_is_not() {
        assertEquals(true, WorkoutSetPlanner.isLatestSetComplete(listOf(entry(1, MoveSide.BOTH))))
        assertEquals(false, WorkoutSetPlanner.isLatestSetComplete(listOf(entry(1, MoveSide.LEFT), entry(2, MoveSide.RIGHT).copy(isSkipped = true))))
        assertEquals(false, WorkoutSetPlanner.isLatestSetComplete(emptyList()))
    }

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
