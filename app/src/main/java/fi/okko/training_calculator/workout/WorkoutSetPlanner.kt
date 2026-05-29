package fi.okko.training_calculator.workout

object WorkoutSetPlanner {
    fun shouldReusePreviousSet(previousMoveId: Long?, selectedMoveId: Long): Boolean {
        return previousMoveId != null && previousMoveId == selectedMoveId
    }
}

