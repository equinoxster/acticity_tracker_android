package fi.okko.training_calculator.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutRecoveryTest {

    private val hour = 60L * 60L * 1000L

    @Test
    fun `workout interrupted moments ago resumes`() {
        assertTrue(WorkoutRecovery.shouldResume(startedAtMillis = 1_000_000L, nowMillis = 1_060_000L))
    }

    @Test
    fun `workout started hours ago within the window resumes`() {
        assertTrue(WorkoutRecovery.shouldResume(startedAtMillis = 0L, nowMillis = 11 * hour))
    }

    @Test
    fun `workout older than the resume window is not resumed`() {
        assertFalse(WorkoutRecovery.shouldResume(startedAtMillis = 0L, nowMillis = 13 * hour))
    }

    @Test
    fun `future start time from a moved-back clock still resumes`() {
        assertTrue(WorkoutRecovery.shouldResume(startedAtMillis = 2 * hour, nowMillis = 0L))
    }
}
