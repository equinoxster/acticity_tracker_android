package fi.okko.training_calculator.workout

import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
import fi.okko.training_calculator.data.MoveSide

object WorkoutSetPlanner {
    fun shouldReusePreviousSet(previousMoveId: Long?, selectedMoveId: Long): Boolean {
        return previousMoveId != null && previousMoveId == selectedMoveId
    }

    /**
     * Resolves the previous-loop reference for a planned set: an exact side match first, then a
     * BOTH (bilateral) entry. Returns null when there is no reference (first loop, substituted slot,
     * or a new exercise) so callers keep their existing template prefill.
     */
    fun lastLoopSetFor(
        reference: Map<LastLoopSetKey, LastLoopSet>?,
        moveId: Long,
        setNo: Int,
        side: MoveSide
    ): LastLoopSet? {
        if (reference == null) return null
        return reference[LastLoopSetKey(moveId, setNo, side)]
            ?: reference[LastLoopSetKey(moveId, setNo, MoveSide.BOTH)]
    }
}
