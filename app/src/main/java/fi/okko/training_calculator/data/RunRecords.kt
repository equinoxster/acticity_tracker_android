package fi.okko.training_calculator.data

import org.json.JSONArray

data class RunRecordEntry(
    val distanceKm: Int,
    val seconds: Int,
    val runStartedAtMillis: Long,
    val updatedAtMillis: Long
)

/** Best-time record math over a run's per-km splits (spec: run-records). */
object RunRecords {

    val DISTANCES_KM = listOf(1, 3, 5, 10)

    /** Split seconds from splits_json; empty on malformed input. */
    fun parseSplitSeconds(json: String): List<Int> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { arr.getJSONObject(it).getInt("seconds") }
    } catch (_: Exception) {
        emptyList()
    }

    /** Fastest k consecutive splits; null when the run has fewer than k full km. */
    fun bestWindowSeconds(splitSeconds: List<Int>, k: Int): Int? {
        if (k <= 0 || splitSeconds.size < k) return null
        var window = splitSeconds.take(k).sum()
        var best = window
        for (i in k until splitSeconds.size) {
            window += splitSeconds[i] - splitSeconds[i - k]
            if (window < best) best = window
        }
        return best
    }
}
