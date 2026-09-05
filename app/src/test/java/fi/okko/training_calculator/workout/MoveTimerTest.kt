package fi.okko.training_calculator.workout

import org.junit.Assert.assertEquals
import org.junit.Test

class MoveTimerTest {

    @Test
    fun `countdown shows the full target before the first second elapses`() {
        assertEquals(60, MoveTimer.remainingSeconds(60, startMillis = 0L, nowMillis = 0L))
        assertEquals(60, MoveTimer.remainingSeconds(60, startMillis = 0L, nowMillis = 999L))
    }

    @Test
    fun `countdown drops a second on each whole second boundary`() {
        assertEquals(59, MoveTimer.remainingSeconds(60, startMillis = 0L, nowMillis = 1000L))
        assertEquals(58, MoveTimer.remainingSeconds(60, startMillis = 0L, nowMillis = 2000L))
    }

    @Test
    fun `countdown reaches zero exactly at the target`() {
        assertEquals(0, MoveTimer.remainingSeconds(30, startMillis = 0L, nowMillis = 30_000L))
    }

    @Test
    fun `countdown never goes below zero when the app was away past the target`() {
        assertEquals(0, MoveTimer.remainingSeconds(30, startMillis = 0L, nowMillis = 300_000L))
    }

    @Test
    fun `backwards clock reading never shows more than the target`() {
        assertEquals(30, MoveTimer.remainingSeconds(30, startMillis = 2000L, nowMillis = 1000L))
    }

    @Test
    fun `elapsed matches what the countdown has already counted down`() {
        assertEquals(0, MoveTimer.elapsedSeconds(60, startMillis = 0L, nowMillis = 999L))
        assertEquals(1, MoveTimer.elapsedSeconds(60, startMillis = 0L, nowMillis = 1000L))
        assertEquals(42, MoveTimer.elapsedSeconds(60, startMillis = 0L, nowMillis = 42_000L))
    }

    @Test
    fun `elapsed is capped at the target so a late stop cannot log overtime`() {
        assertEquals(60, MoveTimer.elapsedSeconds(60, startMillis = 0L, nowMillis = 90_000L))
    }

    @Test
    fun `countdown is formatted as zero-padded minutes and seconds`() {
        assertEquals("00:00", MoveTimer.formatCountdown(0))
        assertEquals("00:09", MoveTimer.formatCountdown(9))
        assertEquals("01:05", MoveTimer.formatCountdown(65))
        assertEquals("10:00", MoveTimer.formatCountdown(600))
    }

    @Test
    fun `negative seconds are formatted as zero`() {
        assertEquals("00:00", MoveTimer.formatCountdown(-5))
    }
}
