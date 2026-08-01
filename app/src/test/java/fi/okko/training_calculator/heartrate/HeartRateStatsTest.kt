package fi.okko.training_calculator.heartrate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeartRateStatsTest {

    @Test
    fun `computeHeartRateStats handles timestamped samples`() {
        val stats = computeHeartRateStatsFromSamples(
            listOf(
                HeartRateSample(recordedAtMillis = 1_000L, bpm = 120),
                HeartRateSample(recordedAtMillis = 2_000L, bpm = 135),
                HeartRateSample(recordedAtMillis = 3_000L, bpm = 145),
            )
        )

        assertEquals(133, stats.avgBpm)
        assertEquals(145, stats.maxBpm)
    }

    @Test
    fun `computeHeartRateStats returns nulls for empty timestamped samples`() {
        val stats = computeHeartRateStatsFromSamples(emptyList<HeartRateSample>())

        assertNull(stats.avgBpm)
        assertNull(stats.maxBpm)
    }
}
