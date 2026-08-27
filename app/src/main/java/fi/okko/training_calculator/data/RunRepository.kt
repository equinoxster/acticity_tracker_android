package fi.okko.training_calculator.data

import android.content.ContentValues
import androidx.core.database.sqlite.transaction
import fi.okko.training_calculator.heartrate.HeartRateSample
import fi.okko.training_calculator.run.TrackPoint
import java.util.Calendar

data class RunSummary(
    val id: Long,
    val startedAtMillis: Long,
    val endedAtMillis: Long?,
    val activityType: String,
    val routeTag: String,
    val distanceM: Double,
    val durationS: Long,
    val avgPaceSPerKm: Double?,
    val maxSpeedMps: Double,
    val avgHeartRateBpm: Int?,
    val maxHeartRateBpm: Int?,
    val splitsJson: String,
    val updatedAtMillis: Long
)

data class OpenRun(
    val id: Long,
    val startedAtMillis: Long,
    val activityType: String,
    val routeTag: String,
    val durationS: Long,
    val pointCount: Int
)

data class RunStats(
    val totalRuns: Int,
    val totalDistanceM: Double,
    val totalDurationS: Long,
    // Pace numerator/denominator over sessions WITH a distance — treadmill sessions
    // without an entered distance must not drag the average pace down.
    val paceDistanceM: Double = 0.0,
    val paceDurationS: Long = 0
)

data class ActivityStats(
    val activityType: String,
    val count: Int,
    val totalDistanceM: Double,
    val totalDurationS: Long
)

/** GPS run/walk workouts: open-session persistence, finished-run history, tags, stats, sync. */
class RunRepository(private val dbHelper: TrainingDbHelper) {

    fun startRun(activityType: String, routeTag: String, startedAtMillis: Long = System.currentTimeMillis()): Long {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("started_at", startedAtMillis)
            put("activity_type", activityType)
            put("route_tag", routeTag.trim())
        }
        return db.insertOrThrow("run_workouts", null, values)
    }

    /** Persists the accepted-point tail from [fromSeq] on (idempotent via REPLACE). */
    fun appendPoints(runId: Long, points: List<TrackPoint>, fromSeq: Int) {
        if (fromSeq >= points.size) return
        val db = dbHelper.writableDatabase
        db.transaction {
            for (seq in fromSeq until points.size) {
                val p = points[seq]
                execSQL(
                    "INSERT OR REPLACE INTO run_points (run_id, seq, lat, lon, t) VALUES (?, ?, ?, ?, ?)",
                    arrayOf<Any>(runId, seq, p.latDeg, p.lonDeg, p.epochMs)
                )
            }
        }
    }

    /** Periodic open-run checkpoint so recovery can resume; deliberately no updated_at stamp. */
    fun flushProgress(runId: Long, durationS: Long, distanceM: Double) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("duration_s", durationS)
            put("distance_m", distanceM)
        }
        db.update("run_workouts", values, "id = ?", arrayOf(runId.toString()))
    }

    fun finishRun(
        runId: Long,
        endedAtMillis: Long,
        routeTag: String,
        distanceM: Double,
        durationS: Long,
        avgPaceSPerKm: Double?,
        maxSpeedMps: Double,
        avgHeartRateBpm: Int?,
        maxHeartRateBpm: Int?,
        splitsJson: String,
        simplifiedPoints: List<TrackPoint>,
        heartRateSamples: List<HeartRateSample>
    ): Boolean {
        val db = dbHelper.writableDatabase
        db.transaction {
            val values = ContentValues().apply {
                put("ended_at", endedAtMillis)
                put("route_tag", routeTag.trim())
                put("distance_m", distanceM)
                put("duration_s", durationS)
                if (avgPaceSPerKm != null) put("avg_pace_s_per_km", avgPaceSPerKm) else putNull("avg_pace_s_per_km")
                put("max_speed_mps", maxSpeedMps)
                if (avgHeartRateBpm != null) put("avg_heart_rate_bpm", avgHeartRateBpm) else putNull("avg_heart_rate_bpm")
                if (maxHeartRateBpm != null) put("max_heart_rate_bpm", maxHeartRateBpm) else putNull("max_heart_rate_bpm")
                put("splits_json", splitsJson)
                put("updated_at", System.currentTimeMillis())
            }
            update("run_workouts", values, "id = ?", arrayOf(runId.toString()))
            delete("run_points", "run_id = ?", arrayOf(runId.toString()))
            simplifiedPoints.forEachIndexed { seq, p ->
                execSQL(
                    "INSERT INTO run_points (run_id, seq, lat, lon, t) VALUES (?, ?, ?, ?, ?)",
                    arrayOf<Any>(runId, seq, p.latDeg, p.lonDeg, p.epochMs)
                )
            }
            delete("run_heart_rate_samples", "run_id = ?", arrayOf(runId.toString()))
            heartRateSamples.forEachIndexed { seq, sample ->
                execSQL(
                    "INSERT INTO run_heart_rate_samples (run_id, seq, recorded_at, bpm) VALUES (?, ?, ?, ?)",
                    arrayOf<Any>(runId, seq, sample.recordedAtMillis, sample.bpm)
                )
            }
        }
        return true
    }

    /** Deletes an open (never-synced) run without recording a tombstone. */
    fun discardRun(runId: Long) {
        val db = dbHelper.writableDatabase
        db.delete("run_workouts", "id = ?", arrayOf(runId.toString()))
    }

    fun findOpenRun(): OpenRun? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT w.id, w.started_at, w.activity_type, w.route_tag, w.duration_s,
                   (SELECT COUNT(*) FROM run_points p WHERE p.run_id = w.id)
            FROM run_workouts w WHERE w.ended_at IS NULL ORDER BY w.started_at DESC LIMIT 1
            """.trimIndent(),
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return OpenRun(
                id = cursor.getLong(0),
                startedAtMillis = cursor.getLong(1),
                activityType = cursor.getString(2),
                routeTag = cursor.getString(3) ?: "",
                durationS = cursor.getLong(4),
                pointCount = cursor.getInt(5)
            )
        }
    }

    fun loadPoints(runId: Long): List<TrackPoint> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<TrackPoint>()
        db.rawQuery(
            "SELECT lat, lon, t FROM run_points WHERE run_id = ? ORDER BY seq",
            arrayOf(runId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += TrackPoint(cursor.getDouble(0), cursor.getDouble(1), cursor.getLong(2))
            }
        }
        return result
    }

    fun loadHeartRateSamples(runId: Long): List<HeartRateSample> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<HeartRateSample>()
        db.rawQuery(
            "SELECT recorded_at, bpm FROM run_heart_rate_samples WHERE run_id = ? ORDER BY seq",
            arrayOf(runId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += HeartRateSample(
                    recordedAtMillis = cursor.getLong(0),
                    bpm = cursor.getInt(1)
                )
            }
        }
        return result
    }

    /** Routes of the newest [limit] finished runs that have GPS points (route heatmap). */
    fun loadAllRoutePoints(limit: Int = 50): List<List<TrackPoint>> {
        val db = dbHelper.readableDatabase
        val runIds = mutableListOf<Long>()
        db.rawQuery(
            """
            SELECT DISTINCT w.id FROM run_workouts w
            JOIN run_points p ON p.run_id = w.id
            WHERE w.ended_at IS NOT NULL ORDER BY w.started_at DESC LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { cursor -> while (cursor.moveToNext()) runIds += cursor.getLong(0) }
        return runIds.map { loadPoints(it) }.filter { it.size >= 2 }
    }

    // ── best-time records (spec: run-records) ──────────────────────────────

    fun getRunRecords(): List<RunRecordEntry> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<RunRecordEntry>()
        db.rawQuery(
            "SELECT distance_km, seconds, run_started_at, updated_at FROM run_records ORDER BY distance_km",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += RunRecordEntry(cursor.getInt(0), cursor.getInt(1), cursor.getLong(2), cursor.getLong(3))
            }
        }
        return result
    }

    /** Post-finish record check; returns the distances this run now owns. Running only. */
    fun updateRecordsAfterRun(runId: Long): List<Int> {
        val run = getRunSummary(runId) ?: return emptyList()
        if (run.activityType != "running" || run.endedAtMillis == null) return emptyList()
        val splits = RunRecords.parseSplitSeconds(run.splitsJson)
        if (splits.isEmpty()) return emptyList()
        val current = getRunRecords().associateBy { it.distanceKm }
        val improved = mutableListOf<Int>()
        RunRecords.DISTANCES_KM.forEach { k ->
            val candidate = RunRecords.bestWindowSeconds(splits, k) ?: return@forEach
            val existing = current[k]
            if (existing == null || candidate < existing.seconds) {
                writeRecord(k, candidate, run.startedAtMillis)
                improved += k
            }
        }
        return improved
    }

    /** Recomputes every record from scratch when none exist yet (first launch after upgrade). */
    fun ensureRecordsBackfilled() {
        if (getRunRecords().isNotEmpty()) return
        recomputeRecords(RunRecords.DISTANCES_KM)
    }

    /** Recomputes [distances] from all finished running workouts; deletes + tombstones empties. */
    fun recomputeRecords(distances: List<Int>) {
        if (distances.isEmpty()) return
        val db = dbHelper.writableDatabase
        data class Candidate(val seconds: Int, val startedAt: Long)
        val best = mutableMapOf<Int, Candidate>()
        db.rawQuery(
            "SELECT started_at, splits_json FROM run_workouts WHERE ended_at IS NOT NULL AND activity_type = 'running'",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val startedAt = cursor.getLong(0)
                val splits = RunRecords.parseSplitSeconds(cursor.getString(1))
                distances.forEach { k ->
                    RunRecords.bestWindowSeconds(splits, k)?.let { seconds ->
                        val cur = best[k]
                        if (cur == null || seconds < cur.seconds) best[k] = Candidate(seconds, startedAt)
                    }
                }
            }
        }
        distances.forEach { k ->
            val candidate = best[k]
            if (candidate != null) {
                writeRecord(k, candidate.seconds, candidate.startedAt)
            } else {
                val deleted = db.delete("run_records", "distance_km = ?", arrayOf(k.toString()))
                if (deleted > 0) {
                    SyncMeta.recordTombstone(db, SyncMeta.RUN_RECORD, k.toString())
                }
            }
        }
    }

    /** LWW merge of a remote record. */
    fun applyRemoteRecord(distanceKm: Int, seconds: Int, runStartedAt: Long, updatedAtMillis: Long): Boolean {
        if (distanceKm <= 0 || seconds <= 0) return false
        val db = dbHelper.writableDatabase
        val localUpdatedAt = db.rawQuery(
            "SELECT updated_at FROM run_records WHERE distance_km = ?",
            arrayOf(distanceKm.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (localUpdatedAt != null && updatedAtMillis <= localUpdatedAt) return false
        db.execSQL(
            """
            INSERT INTO run_records (distance_km, seconds, run_started_at, updated_at) VALUES (?, ?, ?, ?)
            ON CONFLICT(distance_km) DO UPDATE SET seconds = excluded.seconds,
                run_started_at = excluded.run_started_at, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any>(distanceKm, seconds, runStartedAt, updatedAtMillis)
        )
        return true
    }

    private fun writeRecord(distanceKm: Int, seconds: Int, runStartedAt: Long) {
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO run_records (distance_km, seconds, run_started_at, updated_at) VALUES (?, ?, ?, ?)
            ON CONFLICT(distance_km) DO UPDATE SET seconds = excluded.seconds,
                run_started_at = excluded.run_started_at, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any>(distanceKm, seconds, runStartedAt, System.currentTimeMillis())
        )
    }

    fun getRunHistory(fromMillis: Long, toMillis: Long): List<RunSummary> {
        return querySummaries(
            "ended_at IS NOT NULL AND started_at >= ? AND started_at < ? ORDER BY started_at DESC",
            arrayOf(fromMillis.toString(), toMillis.toString())
        )
    }

    fun getRunSummary(runId: Long): RunSummary? =
        querySummaries("id = ?", arrayOf(runId.toString())).firstOrNull()

    fun updateRouteTag(runId: Long, routeTag: String) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("route_tag", routeTag.trim())
            put("updated_at", System.currentTimeMillis())
        }
        db.update("run_workouts", values, "id = ?", arrayOf(runId.toString()))
    }

    /** Deletes a finished run and records a tombstone keyed by started_at. */
    fun deleteRun(runId: Long) {
        val db = dbHelper.writableDatabase
        var deletedStartedAt: Long? = null
        db.transaction {
            val startedAt = rawQuery(
                "SELECT started_at FROM run_workouts WHERE id = ? AND ended_at IS NOT NULL",
                arrayOf(runId.toString())
            ).use { if (it.moveToFirst()) it.getLong(0) else null }
            if (startedAt != null) {
                deletedStartedAt = startedAt
                delete("run_workouts", "id = ?", arrayOf(runId.toString()))
                SyncMeta.recordTombstone(this, SyncMeta.RUN_WORKOUT, SyncMeta.startedAtKey(startedAt))
            }
        }
        // A record owned by the deleted run must be recomputed from what remains.
        deletedStartedAt?.let { startedAt ->
            val affected = getRunRecords().filter { it.runStartedAtMillis == startedAt }.map { it.distanceKm }
            recomputeRecords(affected)
        }
    }

    /** Finished, non-empty tags, case-insensitively deduped keeping the first spelling. */
    fun distinctRouteTags(): List<String> {
        val db = dbHelper.readableDatabase
        val seen = LinkedHashMap<String, String>()
        db.rawQuery(
            "SELECT route_tag FROM run_workouts WHERE ended_at IS NOT NULL AND TRIM(route_tag) != '' ORDER BY started_at",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val tag = cursor.getString(0)?.trim().orEmpty()
                if (tag.isEmpty()) continue
                seen.putIfAbsent(tag.lowercase(), tag)
            }
        }
        return seen.values.sortedBy { it.lowercase() }
    }

    fun getRunStats(range: DateRange): RunStats {
        val db = dbHelper.readableDatabase
        val start = range.startMillis(System.currentTimeMillis()) ?: 0L
        db.rawQuery(
            """
            SELECT COUNT(*), COALESCE(SUM(distance_m), 0), COALESCE(SUM(duration_s), 0),
                   COALESCE(SUM(CASE WHEN distance_m > 0 THEN distance_m END), 0),
                   COALESCE(SUM(CASE WHEN distance_m > 0 THEN duration_s END), 0)
            FROM run_workouts WHERE ended_at IS NOT NULL AND started_at >= ?
            """.trimIndent(),
            arrayOf(start.toString())
        ).use { cursor ->
            cursor.moveToFirst()
            return RunStats(
                cursor.getInt(0), cursor.getDouble(1), cursor.getLong(2),
                cursor.getDouble(3), cursor.getLong(4)
            )
        }
    }

    /** Finished runs in range grouped by activity, ordered running, walking, treadmill. */
    fun getActivityBreakdown(range: DateRange): List<ActivityStats> {
        val db = dbHelper.readableDatabase
        val start = range.startMillis(System.currentTimeMillis()) ?: 0L
        val result = mutableListOf<ActivityStats>()
        db.rawQuery(
            """
            SELECT activity_type, COUNT(*), COALESCE(SUM(distance_m), 0), COALESCE(SUM(duration_s), 0)
            FROM run_workouts WHERE ended_at IS NOT NULL AND started_at >= ?
            GROUP BY activity_type
            ORDER BY CASE activity_type
                WHEN 'running' THEN 0 WHEN 'walking' THEN 1 WHEN 'treadmill' THEN 2 ELSE 3 END
            """.trimIndent(),
            arrayOf(start.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += ActivityStats(
                    activityType = cursor.getString(0),
                    count = cursor.getInt(1),
                    totalDistanceM = cursor.getDouble(2),
                    totalDurationS = cursor.getLong(3)
                )
            }
        }
        return result
    }

    /** User-entered distance for a finished (typically treadmill) run; re-stamps updated_at. */
    fun updateRunDistance(runId: Long, distanceM: Double): Boolean {
        if (distanceM < 0) return false
        val db = dbHelper.writableDatabase
        val durationS = db.rawQuery(
            "SELECT duration_s FROM run_workouts WHERE id = ? AND ended_at IS NOT NULL",
            arrayOf(runId.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else return false }
        val pace: Double? = if (distanceM > 0) durationS / (distanceM / 1000.0) else null
        db.execSQL(
            "UPDATE run_workouts SET distance_m = ?, avg_pace_s_per_km = ?, updated_at = ? WHERE id = ?",
            arrayOf<Any?>(distanceM, pace, System.currentTimeMillis(), runId)
        )
        return true
    }

    /** (local Monday-00:00 week-start millis, meters) ascending. */
    fun getWeeklyDistance(range: DateRange): List<Pair<Long, Double>> {
        val start = range.startMillis(System.currentTimeMillis()) ?: 0L
        val byWeek = sortedMapOf<Long, Double>()
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT started_at, distance_m FROM run_workouts WHERE ended_at IS NOT NULL AND started_at >= ?",
            arrayOf(start.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val week = weekStartMillis(cursor.getLong(0))
                byWeek[week] = (byWeek[week] ?: 0.0) + cursor.getDouble(1)
            }
        }
        return byWeek.map { it.key to it.value }
    }

    fun getRunsByTag(routeTag: String): List<RunSummary> {
        return querySummaries(
            "ended_at IS NOT NULL AND LOWER(TRIM(route_tag)) = ? ORDER BY started_at",
            arrayOf(routeTag.trim().lowercase())
        )
    }

    fun exportFinishedRuns(): List<Pair<RunSummary, List<TrackPoint>>> {
        return querySummaries("ended_at IS NOT NULL ORDER BY started_at", emptyArray())
            .map { it to loadPoints(it.id) }
    }

    /** LWW merge of a remote finished run: insert when missing, replace only when strictly newer. */
    fun applyRemoteRun(
        startedAt: Long,
        endedAt: Long,
        activityType: String,
        routeTag: String,
        distanceM: Double,
        durationS: Long,
        avgPaceSPerKm: Double?,
        maxSpeedMps: Double,
        avgHeartRateBpm: Int?,
        maxHeartRateBpm: Int?,
        splitsJson: String,
        points: List<TrackPoint>,
        updatedAtMillis: Long
    ): Boolean {
        if (startedAt <= 0) return false
        val db = dbHelper.writableDatabase
        var applied = false
        db.transaction {
            val existing = rawQuery(
                "SELECT id, updated_at, ended_at FROM run_workouts WHERE started_at = ?",
                arrayOf(startedAt.toString())
            ).use { if (it.moveToFirst()) Triple(it.getLong(0), it.getLong(1), !it.isNull(2)) else null }
            if (existing != null) {
                val (localId, localUpdatedAt, isFinished) = existing
                if (!isFinished || updatedAtMillis <= localUpdatedAt) return@transaction
                delete("run_workouts", "id = ?", arrayOf(localId.toString()))
            }
            val values = ContentValues().apply {
                put("started_at", startedAt)
                put("ended_at", endedAt)
                put("activity_type", activityType)
                put("route_tag", routeTag.trim())
                put("distance_m", distanceM)
                put("duration_s", durationS)
                if (avgPaceSPerKm != null) put("avg_pace_s_per_km", avgPaceSPerKm) else putNull("avg_pace_s_per_km")
                put("max_speed_mps", maxSpeedMps)
                if (avgHeartRateBpm != null) put("avg_heart_rate_bpm", avgHeartRateBpm) else putNull("avg_heart_rate_bpm")
                if (maxHeartRateBpm != null) put("max_heart_rate_bpm", maxHeartRateBpm) else putNull("max_heart_rate_bpm")
                put("splits_json", splitsJson)
                put("updated_at", updatedAtMillis)
            }
            val newId = insertOrThrow("run_workouts", null, values)
            points.forEachIndexed { seq, p ->
                execSQL(
                    "INSERT INTO run_points (run_id, seq, lat, lon, t) VALUES (?, ?, ?, ?, ?)",
                    arrayOf<Any>(newId, seq, p.latDeg, p.lonDeg, p.epochMs)
                )
            }
            applied = true
        }
        return applied
    }

    private fun querySummaries(where: String, args: Array<String>): List<RunSummary> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<RunSummary>()
        db.rawQuery(
            """
            SELECT id, started_at, ended_at, activity_type, route_tag, distance_m, duration_s,
                   avg_pace_s_per_km, max_speed_mps, avg_heart_rate_bpm, max_heart_rate_bpm, splits_json, updated_at
            FROM run_workouts WHERE $where
            """.trimIndent(),
            args
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += RunSummary(
                    id = cursor.getLong(0),
                    startedAtMillis = cursor.getLong(1),
                    endedAtMillis = if (cursor.isNull(2)) null else cursor.getLong(2),
                    activityType = cursor.getString(3) ?: "",
                    routeTag = cursor.getString(4) ?: "",
                    distanceM = cursor.getDouble(5),
                    durationS = cursor.getLong(6),
                    avgPaceSPerKm = if (cursor.isNull(7)) null else cursor.getDouble(7),
                    maxSpeedMps = cursor.getDouble(8),
                    avgHeartRateBpm = if (cursor.isNull(9)) null else cursor.getInt(9),
                    maxHeartRateBpm = if (cursor.isNull(10)) null else cursor.getInt(10),
                    splitsJson = cursor.getString(11) ?: "",
                    updatedAtMillis = cursor.getLong(12)
                )
            }
        }
        return result
    }

    private fun weekStartMillis(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val daysFromMonday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        cal.add(Calendar.DAY_OF_MONTH, -daysFromMonday)
        return cal.timeInMillis
    }
}
