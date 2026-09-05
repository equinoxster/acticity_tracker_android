package fi.okko.training_calculator.workout

/**
 * Countdown math for the time-tracked move timer on the workout screen.
 *
 * The countdown is derived from a monotonic start anchor rather than accumulated in a
 * tick loop, so a slow tick, a sleeping screen or a trip to another tab cannot make it
 * drift: whenever the UI asks, the remaining time is recomputed from the clock.
 */
object MoveTimer {

    /**
     * Whole seconds left of [targetSeconds], rounded up so the display shows the full
     * target until the first second has actually passed and hits 00:00 exactly on time.
     * Clamped to 0..[targetSeconds] against clock jumps in either direction.
     */
    fun remainingSeconds(targetSeconds: Int, startMillis: Long, nowMillis: Long): Int {
        val remainingMillis = targetSeconds * 1000L - (nowMillis - startMillis)
        if (remainingMillis <= 0L) return 0
        val ceiled = (remainingMillis + 999L) / 1000L
        return ceiled.coerceAtMost(targetSeconds.toLong()).toInt()
    }

    /**
     * Seconds the countdown has already consumed — what a stop before zero logs as the
     * set's real duration. Always the complement of [remainingSeconds], so the number
     * logged is the one that was on screen.
     */
    fun elapsedSeconds(targetSeconds: Int, startMillis: Long, nowMillis: Long): Int {
        return targetSeconds - remainingSeconds(targetSeconds, startMillis, nowMillis)
    }

    /** Countdown display: always zero-padded MM:SS, never negative. */
    fun formatCountdown(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }
}
