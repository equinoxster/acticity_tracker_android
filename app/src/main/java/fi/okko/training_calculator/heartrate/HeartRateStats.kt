package fi.okko.training_calculator.heartrate

import kotlin.math.roundToInt

data class HeartRateStats(
    val avgBpm: Int?,
    val maxBpm: Int?
)

fun computeHeartRateStats(samples: List<Int>): HeartRateStats {
    if (samples.isEmpty()) return HeartRateStats(avgBpm = null, maxBpm = null)
    return HeartRateStats(
        avgBpm = samples.average().roundToInt(),
        maxBpm = samples.maxOrNull()
    )
}

fun computeHeartRateStatsFromSamples(samples: List<HeartRateSample>): HeartRateStats =
    computeHeartRateStats(samples.map { it.bpm })
