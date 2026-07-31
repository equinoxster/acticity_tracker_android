package fi.okko.training_calculator.workout

object HiitTimer {
    /**
     * Whole seconds elapsed between two monotonic-clock readings, never negative.
     * Drives HIIT tick catch-up: each tick consumes exactly one whole second, so the
     * caller advances its anchor by the returned count and carries the remainder.
     */
    fun elapsedWholeSeconds(fromMillis: Long, toMillis: Long): Int {
        return ((toMillis - fromMillis) / 1000L).coerceAtLeast(0L).toInt()
    }
}
