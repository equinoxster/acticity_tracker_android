package fi.okko.training_calculator.data

/**
 * Policy for workouts found still open (ended_at NULL) at startup — a state only process
 * death can produce, since the UI always ends or discards the active workout.
 */
object WorkoutRecovery {
    /** How long after its start an interrupted workout is still offered for resumption. */
    const val RESUME_WINDOW_MILLIS = 12L * 60L * 60L * 1000L

    /**
     * Recent interruptions resume as the active workout; older ones get finalized into
     * history instead. A start time in the future (wall clock moved back) still resumes —
     * finalizing a workout the user just started would be worse than a skewed duration.
     */
    fun shouldResume(startedAtMillis: Long, nowMillis: Long): Boolean {
        return nowMillis - startedAtMillis <= RESUME_WINDOW_MILLIS
    }
}
