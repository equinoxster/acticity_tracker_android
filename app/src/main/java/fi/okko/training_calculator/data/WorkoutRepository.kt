@file:Suppress("unused")

package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import fi.okko.training_calculator.heartrate.HeartRateSample

class WorkoutRepository(private val dbHelper: TrainingDbHelper) {

    private fun hasRegimeTemplateFlagsTable(db: SQLiteDatabase): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'workout_template_move_flags' LIMIT 1",
            null
        ).use { it.moveToFirst() }

    /** Flattened WEIGHT-tracked sets for statistics (see StatsAggregator). */
    fun getSetRows(range: DateRange): List<SetRow> {
        val db = dbHelper.readableDatabase
        val start = range.startMillis(System.currentTimeMillis()) ?: 0L
        val rows = mutableListOf<SetRow>()
        db.rawQuery(
            """
            SELECT m.id, m.name, COALESCE(m.movement_group,'LEGS'), COALESCE(m.movement_height,'LOWER'),
                   COALESCE(m.laterality,'BILATERAL'), e.reps, e.weight, COALESCE(e.side,'BOTH'),
                   e.performed_at, w.id, w.started_at, COALESCE(w.duration_seconds, 0)
            FROM workout_entries e
            JOIN workout_sets ws ON ws.id = e.workout_set_id
            JOIN workouts w ON w.id = ws.workout_id
            JOIN moves m ON m.id = ws.move_id
            WHERE w.ended_at IS NOT NULL AND w.started_at >= ?
              AND COALESCE(m.tracking_mode,'WEIGHT') = 'WEIGHT'
              AND COALESCE(e.is_skipped, 0) = 0
            ORDER BY e.performed_at
            """.trimIndent(),
            arrayOf(start.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows += SetRow(
                    moveId = cursor.getLong(0),
                    moveName = cursor.getString(1),
                    movementGroup = cursor.getString(2),
                    movementHeight = cursor.getString(3),
                    laterality = cursor.getString(4),
                    reps = cursor.getInt(5),
                    weight = cursor.getDouble(6),
                    side = cursor.getString(7),
                    performedAtMillis = cursor.getLong(8),
                    workoutId = cursor.getLong(9),
                    workoutStartedAtMillis = cursor.getLong(10),
                    workoutDurationSeconds = cursor.getLong(11)
                )
            }
        }
        return rows
    }

    /** (started_at, duration_seconds) of finished workouts in range (habits/activity minutes). */
    fun getWorkoutStartDurations(range: DateRange): List<Pair<Long, Long>> {
        val db = dbHelper.readableDatabase
        val start = range.startMillis(System.currentTimeMillis()) ?: 0L
        val result = mutableListOf<Pair<Long, Long>>()
        db.rawQuery(
            "SELECT started_at, COALESCE(duration_seconds, 0) FROM workouts WHERE ended_at IS NOT NULL AND started_at >= ?",
            arrayOf(start.toString())
        ).use { cursor -> while (cursor.moveToNext()) result += cursor.getLong(0) to cursor.getLong(1) }
        return result
    }

    /**
     * Move-type composition of every completed workout matching the started_at filter,
     * keyed by workout id. One grouped query so getWorkoutHistory does not pay a
     * per-workout composition query.
     */
    private fun calculateWorkoutCompositions(
        db: SQLiteDatabase,
        startedAtRangeClause: String,
        args: Array<String>
    ): Map<Long, MoveComposition> {
        val compositions = mutableMapOf<Long, MoveComposition>()
        db.rawQuery(
            """
            SELECT
                w.id,
                COUNT(DISTINCT CASE WHEN m.movement_height = 'UPPER' THEN ws.move_id ELSE NULL END) as upper_count,
                COUNT(DISTINCT CASE WHEN m.movement_height = 'LOWER' THEN ws.move_id ELSE NULL END) as lower_count,
                COUNT(DISTINCT CASE WHEN m.movement_group = 'LEGS' AND m.movement_height != 'CORE' THEN ws.move_id ELSE NULL END) as legs_count,
                COUNT(DISTINCT CASE WHEN m.movement_group = 'PUSH' AND m.movement_height != 'CORE' THEN ws.move_id ELSE NULL END) as push_count,
                COUNT(DISTINCT CASE WHEN m.movement_group = 'PULL' AND m.movement_height != 'CORE' THEN ws.move_id ELSE NULL END) as pull_count,
                COUNT(DISTINCT ws.move_id) as total_moves,
                COUNT(DISTINCT CASE WHEN m.movement_height = 'CORE' THEN ws.move_id ELSE NULL END) as core_count
            FROM workouts w
            INNER JOIN workout_sets ws ON ws.workout_id = w.id
            INNER JOIN moves m ON m.id = ws.move_id
            WHERE w.ended_at IS NOT NULL$startedAtRangeClause
            GROUP BY w.id
            """.trimIndent(),
            args
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val totalMoves = cursor.getInt(6)
                if (totalMoves == 0) continue
                compositions[cursor.getLong(0)] = MoveComposition(
                    upperPercentage = (cursor.getInt(1).toDouble() / totalMoves) * 100,
                    lowerPercentage = (cursor.getInt(2).toDouble() / totalMoves) * 100,
                    corePercentage = (cursor.getInt(7).toDouble() / totalMoves) * 100,
                    legsPercentage = (cursor.getInt(3).toDouble() / totalMoves) * 100,
                    pushPercentage = (cursor.getInt(4).toDouble() / totalMoves) * 100,
                    pullPercentage = (cursor.getInt(5).toDouble() / totalMoves) * 100
                )
            }
        }
        return compositions
    }

    fun startWorkout(startedAtMillis: Long = System.currentTimeMillis()): Long {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("started_at", startedAtMillis)
        }
        return db.insertOrThrow("workouts", null, values)
    }

    fun createRegimeTemplateClone(activeRegimeId: Long, sourceTemplateId: Long, cloneName: String): Long {
        val source = getTemplate(sourceTemplateId) ?: throw IllegalArgumentException("Template $sourceTemplateId not found")
        val entries = getTemplateEntries(sourceTemplateId)
        val db = dbHelper.writableDatabase
        return db.transaction {
            db.insertOrThrow(
                "workout_templates",
                null,
                ContentValues().apply {
                    put("name", cloneName)
                    put("is_hidden", 1)
                    put("clone_owner_active_regime_id", activeRegimeId)
                    put("source_template_id", sourceTemplateId)
                    put("created_at", source.createdAtMillis)
                    put("updated_at", System.currentTimeMillis())
                }
            ).also { cloneId ->
                normalizeTemplateEntries(entries).forEach { entry ->
                    db.insertOrThrow(
                        "workout_template_entries",
                        null,
                        ContentValues().apply {
                            put("template_id", cloneId)
                            put("move_index", entry.moveIdx)
                            put("set_no", entry.setNo)
                            put("move_id", entry.moveId)
                            put("reps", entry.reps)
                            put("weight", entry.weight)
                            put("duration_seconds", entry.durationSeconds)
                        }
                    )
                }
            }
        }
    }

    data class OpenWorkout(val workoutId: Long, val startedAtMillis: Long)

    /**
     * Recovers workouts left open (ended_at NULL) by process death. The newest one inside
     * the resume window is returned for the caller to adopt as the active workout; every
     * other open row is finalized in place — rows with logged entries get ended_at set to
     * their last entry time so the data reappears in history, empty rows are deleted.
     * Unfinished HIIT rows hold no user-entered data (phases are written on completion)
     * and are deleted outright.
     */
    fun recoverOpenWorkouts(nowMillis: Long = System.currentTimeMillis()): OpenWorkout? {
        val db = dbHelper.writableDatabase
        db.delete("hiit_workouts", "ended_at IS NULL", null)
        val open = mutableListOf<OpenWorkout>()
        db.rawQuery(
            "SELECT id, started_at FROM workouts WHERE ended_at IS NULL ORDER BY started_at DESC, id DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                open += OpenWorkout(cursor.getLong(0), cursor.getLong(1))
            }
        }
        val newest = open.firstOrNull() ?: return null
        val resume = WorkoutRecovery.shouldResume(newest.startedAtMillis, nowMillis)
        val toFinalize = if (resume) open.drop(1) else open
        toFinalize.forEach { finalizeOrphanWorkout(db, it.workoutId) }
        return if (resume) newest else null
    }

    private fun finalizeOrphanWorkout(db: SQLiteDatabase, workoutId: Long) {
        val lastEntryAt = db.rawQuery(
            """
            SELECT MAX(we.performed_at)
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            WHERE ws.workout_id = ?
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
        if (lastEntryAt == null) {
            deleteWorkout(workoutId)
            return
        }
        val startedAt = getWorkoutStart(db, workoutId) ?: lastEntryAt
        val values = ContentValues().apply {
            put("ended_at", lastEntryAt)
            put("duration_seconds", ((lastEntryAt - startedAt) / 1000L).coerceAtLeast(0))
        }
        db.update("workouts", values, "id = ?", arrayOf(workoutId.toString()))
    }

    /** True while the workout row exists and has not been ended. */
    fun isWorkoutOpen(workoutId: Long): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM workouts WHERE id = ? AND ended_at IS NULL)",
            arrayOf(workoutId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    /** True while the HIIT workout row exists and has not been ended. */
    fun isHiitWorkoutOpen(workoutId: Long): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM hiit_workouts WHERE id = ? AND ended_at IS NULL)",
            arrayOf(workoutId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    data class OpenHiitWorkout(
        val workoutId: Long,
        val templateId: Long,
        val startedAtMillis: Long
    )

    /** Newest HIIT workout row without an end timestamp; the service adopts it when
     *  Android restarts the process mid-session. */
    fun findOpenHiitWorkout(): OpenHiitWorkout? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT id, template_id, started_at
            FROM hiit_workouts
            WHERE ended_at IS NULL
            ORDER BY started_at DESC
            LIMIT 1
            """.trimIndent(),
            null
        ).use { cursor ->
            return if (cursor.moveToFirst()) {
                OpenHiitWorkout(
                    workoutId = cursor.getLong(0),
                    templateId = cursor.getLong(1),
                    startedAtMillis = cursor.getLong(2)
                )
            } else {
                null
            }
        }
    }

    fun endWorkout(
        workoutId: Long,
        avgHeartRateBpm: Int? = null,
        maxHeartRateBpm: Int? = null,
        heartRateSamples: List<HeartRateSample> = emptyList()
    ) {
        val db = dbHelper.writableDatabase
        val startedAt = getWorkoutStart(db, workoutId) ?: return
        val endedAt = System.currentTimeMillis()
        val durationSeconds = ((endedAt - startedAt) / 1000L).coerceAtLeast(0)
        db.transaction {
            val values = ContentValues().apply {
                put("ended_at", endedAt)
                put("duration_seconds", durationSeconds)
                if (avgHeartRateBpm != null) put("avg_heart_rate_bpm", avgHeartRateBpm) else putNull("avg_heart_rate_bpm")
                if (maxHeartRateBpm != null) put("max_heart_rate_bpm", maxHeartRateBpm) else putNull("max_heart_rate_bpm")
                put("updated_at", endedAt)
            }
            update("workouts", values, "id = ?", arrayOf(workoutId.toString()))
            replaceHeartRateSamples(
                ownerColumn = "workout_id",
                ownerId = workoutId,
                table = "workout_heart_rate_samples",
                samples = heartRateSamples
            )
        }
    }

    fun addWorkoutEntry(
        workoutId: Long,
        moveId: Long,
        reps: Int,
        weight: Double,
        side: MoveSide = MoveSide.BOTH,
        durationSeconds: Int = 0,
        isSkipped: Boolean = false
    ) {
        val db = dbHelper.writableDatabase
        val performedAt = System.currentTimeMillis()
        val last = getLastEntryInfoForWorkout(workoutId)
        val setId = if (last != null && last.moveId == moveId) {
            last.setId
        } else {
            createNewWorkoutMove(db, workoutId, moveId)
        }
        val setNo = nextSetNoForSide(db, setId, side)

        val values = ContentValues().apply {
            put("workout_set_id", setId)
            put("set_no", setNo)
            put("reps", reps)
            put("weight", weight)
            put("performed_at", performedAt)
            put("side", side.name)
            put("duration_seconds", durationSeconds)
            put("is_skipped", if (isSkipped) 1 else 0)
        }
        db.insertOrThrow("workout_entries", null, values)
    }

    fun getLastEntryInfoForWorkout(workoutId: Long): LastEntryInfo? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT ws.move_id, we.weight, ws.id, we.duration_seconds
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            WHERE ws.workout_id = ?
            ORDER BY we.performed_at DESC, we.id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return LastEntryInfo(
                    moveId = cursor.getLong(0),
                    weight = cursor.getDouble(1),
                    setId = cursor.getLong(2),
                    durationSeconds = cursor.getInt(3)
                )
            }
            return null
        }
    }

    fun getWorkoutStartMillis(workoutId: Long): Long? {
        val db = dbHelper.readableDatabase
        return getWorkoutStart(db, workoutId)
    }

    /**
     * Returns historical progressive-overload averages for [moveId] computed from the last
     * 10 *completed* workouts that include this move.
     *
     * - avgSets       : average number of logged sets per workout session
     * - avgRepsPerSet : average reps across all individual sets in those sessions
     * - avgWeight     : average weight (weight > 0 entries only); null if none exist
     *
     * Returns null when the move has no completed-workout history at all.
     */
    fun getMoveOverloadHint(moveId: Long): MoveOverloadHint? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT
                AVG(sets_in_session)       AS avg_sets,
                AVG(avg_reps_in_session)   AS avg_reps_per_set,
                AVG(avg_weight_in_session) AS avg_weight
            FROM (
                SELECT
                    ws.workout_id,
                    COUNT(we.id)                                          AS sets_in_session,
                    AVG(we.reps)                                          AS avg_reps_in_session,
                    AVG(CASE WHEN we.weight > 0 THEN we.weight ELSE NULL END) AS avg_weight_in_session
                FROM workout_entries we
                INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                INNER JOIN workouts    w  ON w.id  = ws.workout_id
                WHERE ws.move_id = ?
                  AND w.ended_at IS NOT NULL
                  AND COALESCE(we.is_skipped, 0) = 0
                GROUP BY ws.workout_id
                ORDER BY w.started_at DESC
                LIMIT 10
            )
            """.trimIndent(),
            arrayOf(moveId.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            if (cursor.isNull(0)) return null  // no rows in subquery
            return MoveOverloadHint(
                avgSets = cursor.getDouble(0),
                avgRepsPerSet = cursor.getDouble(1),
                avgWeight = if (cursor.isNull(2)) null else cursor.getDouble(2)
            )
        }
    }

    fun getWorkoutEntries(workoutId: Long): List<WorkoutEntryItem> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT ws.move_index, we.set_no, ws.move_id, m.name, COALESCE(m.weight_note, ''), we.reps, we.weight, we.performed_at, we.id, COALESCE(we.side, 'BOTH'), we.duration_seconds, COALESCE(m.tracking_mode, 'WEIGHT'), COALESCE(we.is_skipped, 0)
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            INNER JOIN moves m ON m.id = ws.move_id
            WHERE ws.workout_id = ?
            ORDER BY ws.move_index ASC, we.set_no ASC, we.id ASC
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            val entries = mutableListOf<WorkoutEntryItem>()
            while (cursor.moveToNext()) {
                entries += WorkoutEntryItem(
                    entryId = cursor.getLong(8),
                    moveIdx = cursor.getInt(0),
                    setNo = cursor.getInt(1),
                    moveId = cursor.getLong(2),
                    moveName = cursor.getString(3),
                    moveWeightNote = cursor.getString(4),
                    reps = cursor.getInt(5),
                    weight = cursor.getDouble(6),
                    performedAtMillis = cursor.getLong(7),
                    side = try { MoveSide.valueOf(cursor.getString(9)) } catch (_: Exception) { MoveSide.BOTH },
                    durationSeconds = cursor.getInt(10),
                    trackingMode = try { TrackingMode.valueOf(cursor.getString(11)) } catch (_: Exception) { TrackingMode.WEIGHT },
                    isSkipped = cursor.getInt(12) != 0
                )
            }
            return entries
        }
    }

    /**
     * Builds a lookup of the reps/weight performed in [workoutId], keyed by (move, set number,
     * side), for seeding "what you did last loop" prefill in a later regime workout. Time-tracked
     * entries are skipped (no reps/weight). On the rare duplicate key — the same move used in two
     * groups with the same set number — the later entry wins.
     */
    fun getLastLoopSetReference(workoutId: Long): Map<LastLoopSetKey, LastLoopSet> {
        return getWorkoutEntries(workoutId)
            .filter { it.trackingMode == TrackingMode.WEIGHT }
            .associate { entry ->
                LastLoopSetKey(entry.moveId, entry.setNo, entry.side) to
                    LastLoopSet(entry.reps, entry.weight)
            }
    }

    fun updateWorkoutEntry(entryId: Long, reps: Int, weight: Double, durationSeconds: Int = 0): Boolean {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("reps", reps)
            put("weight", weight)
            put("duration_seconds", durationSeconds)
        }
        val updated = db.update("workout_entries", values, "id = ?", arrayOf(entryId.toString())) > 0
        if (updated) {
            stampWorkoutOfEntry(db, entryId)
        }
        return updated
    }

    fun deleteWorkoutEntry(entryId: Long): Boolean {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            // Stamp before deleting: the parent lookup needs the entry row.
            stampWorkoutOfEntry(db, entryId)
            val deleted = db.delete("workout_entries", "id = ?", arrayOf(entryId.toString())) > 0
            if (deleted) {
                // Remove workout_sets rows whose entries are all gone so move counts stay accurate
                db.execSQL(
                    """
                    DELETE FROM workout_sets
                    WHERE NOT EXISTS (
                        SELECT 1 FROM workout_entries we WHERE we.workout_set_id = workout_sets.id
                    )
                    """.trimIndent()
                )
                db.setTransactionSuccessful()
            }
            return deleted
        } finally {
            db.endTransaction()
        }
    }

    /** History edits change the workout's synced content — bump its LWW timestamp. */
    private fun stampWorkoutOfEntry(db: SQLiteDatabase, entryId: Long) {
        db.execSQL(
            """
            UPDATE workouts SET updated_at = ?
            WHERE id = (
                SELECT ws.workout_id FROM workout_entries we
                INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                WHERE we.id = ?
            )
            """.trimIndent(),
            arrayOf<Any>(System.currentTimeMillis(), entryId)
        )
    }

    fun getWorkoutHistory(
        startedAtMinInclusive: Long? = null,
        startedAtMaxExclusive: Long? = null,
        includeComposition: Boolean = true
    ): List<WorkoutSummary> {
        val db = dbHelper.readableDatabase
        val args = mutableListOf<String>()
        val startedAtRangeClause = buildStartedAtRangeClause(startedAtMinInclusive, startedAtMaxExclusive, args)
        val queryArgs = args.toTypedArray()
        val compositions = if (includeComposition) {
            calculateWorkoutCompositions(db, startedAtRangeClause, queryArgs)
        } else {
            emptyMap()
        }
        db.rawQuery(
            """
            SELECT w.id,
                   w.started_at,
                   COALESCE(w.ended_at, 0),
                   COALESCE(w.duration_seconds, 0),
                   COALESCE((SELECT COUNT(*) FROM workout_sets ws WHERE ws.workout_id = w.id), 0),
                   COALESCE((
                     SELECT COUNT(DISTINCT we.workout_set_id || '-' || we.set_no)
                     FROM workout_entries we
                     INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                     WHERE ws.workout_id = w.id AND COALESCE(we.is_skipped, 0) = 0
                   ), 0),
                   COALESCE(w.updated_at, 0),
                   w.avg_heart_rate_bpm,
                   w.max_heart_rate_bpm
            FROM workouts w
                          WHERE w.ended_at IS NOT NULL$startedAtRangeClause
            ORDER BY w.started_at DESC
            """.trimIndent(),
                          queryArgs
        ).use { cursor ->
            val items = mutableListOf<WorkoutSummary>()
            while (cursor.moveToNext()) {
                val workoutId = cursor.getLong(0)
                items += WorkoutSummary(
                    id = workoutId,
                    startedAtMillis = cursor.getLong(1),
                    endedAtMillis = cursor.getLong(2),
                    durationSeconds = cursor.getLong(3),
                    moveCount = cursor.getInt(4),
                    setCount = cursor.getInt(5),
                    composition = compositions[workoutId],
                    updatedAtMillis = cursor.getLong(6),
                    avgHeartRateBpm = if (cursor.isNull(7)) null else cursor.getInt(7),
                    maxHeartRateBpm = if (cursor.isNull(8)) null else cursor.getInt(8)
                )
            }
            return items
        }
    }

    fun getHiitWorkoutHistory(
        startedAtMinInclusive: Long? = null,
        startedAtMaxExclusive: Long? = null
    ): List<HiitWorkoutSummary> {
        val db = dbHelper.readableDatabase
        val args = mutableListOf<String>()
        val startedAtRangeClause = buildStartedAtRangeClause(startedAtMinInclusive, startedAtMaxExclusive, args)
        db.rawQuery(
            """
            SELECT h.id,
                   h.started_at,
                   COALESCE(h.ended_at, 0),
                   COALESCE(h.duration_seconds, 0),
                   COALESCE(h.warmup_seconds, 0),
                   COALESCE(h.cooldown_seconds, 0),
                   COALESCE(h.round_count, 0),
                   COALESCE(h.total_activity_seconds, 0),
                   COALESCE(h.total_rest_seconds, 0),
                   t.name,
                   COALESCE(h.updated_at, 0),
                   h.avg_heart_rate_bpm,
                   h.max_heart_rate_bpm
            FROM hiit_workouts h
            INNER JOIN hiit_templates t ON t.id = h.template_id
            WHERE h.ended_at IS NOT NULL$startedAtRangeClause
            ORDER BY h.started_at DESC
            """.trimIndent(),
            args.toTypedArray()
        ).use { cursor ->
            val items = mutableListOf<HiitWorkoutSummary>()
            while (cursor.moveToNext()) {
                items += HiitWorkoutSummary(
                    id = cursor.getLong(0),
                    startedAtMillis = cursor.getLong(1),
                    endedAtMillis = cursor.getLong(2),
                    durationSeconds = cursor.getLong(3),
                    warmupSeconds = cursor.getInt(4),
                    cooldownSeconds = cursor.getInt(5),
                    roundCount = cursor.getInt(6),
                    totalActivitySeconds = cursor.getInt(7),
                    totalRestSeconds = cursor.getInt(8),
                    templateName = cursor.getString(9),
                    updatedAtMillis = cursor.getLong(10),
                    avgHeartRateBpm = if (cursor.isNull(11)) null else cursor.getInt(11),
                    maxHeartRateBpm = if (cursor.isNull(12)) null else cursor.getInt(12)
                )
            }
            return items
        }
    }

    fun getMoveStats(dateRange: DateRange = DateRange.ALL_TIME): List<MoveStats> {
        val db = dbHelper.readableDatabase
        val nowMillis = System.currentTimeMillis()
        val (rangeClause, rangeArgs) = dateRangeSql(dateRange, nowMillis)
        db.rawQuery(
            """
            WITH filtered_workouts AS (
                SELECT id
                FROM workouts w
                WHERE w.ended_at IS NOT NULL$rangeClause
            )
            SELECT m.id,
                   m.name,
                   COALESCE(m.weight_note, ''),
                   COALESCE((
                       SELECT COUNT(DISTINCT ws.workout_id)
                       FROM workout_sets ws
                        INNER JOIN workout_entries we ON we.workout_set_id = ws.id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND COALESCE(we.is_skipped, 0) = 0
                   ), 0) AS workout_use_count,
                   COALESCE((
                       SELECT COUNT(DISTINCT ws.id || '-' || we.set_no)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                       INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                       WHERE ws.move_id = m.id AND COALESCE(we.is_skipped, 0) = 0
                   ), 0) AS total_sets,
                   COALESCE((
                       SELECT SUM(we.reps)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id
                   ), 0) AS total_reps,
                   (
                       SELECT MAX(we.weight)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND we.weight > 0 AND COALESCE(we.is_skipped, 0) = 0
                   ) AS heaviest_weight,
                   (
                       SELECT MAX(we.reps * we.weight)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND we.weight > 0 AND COALESCE(we.is_skipped, 0) = 0
                   ) AS max_load,
                   COALESCE((
                       SELECT COUNT(*)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND we.weight = 0 AND COALESCE(we.is_skipped, 0) = 0
                   ), 0) AS bodyweight_entry_count
                   ,COALESCE((
                        SELECT SUM(CASE WHEN we.weight > 0 THEN we.reps * we.weight ELSE 0 END)
                        FROM workout_entries we
                        INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND COALESCE(we.is_skipped, 0) = 0
                    ), 0) AS total_volume
                   ,(
                        SELECT MAX(we.weight * (1.0 + we.reps / 30.0))
                        FROM workout_entries we
                        INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND we.weight > 0 AND COALESCE(we.is_skipped, 0) = 0
                    ) AS best_e1rm
                   ,COALESCE(m.tracking_mode, 'WEIGHT') AS tracking_mode
                   ,COALESCE((
                        SELECT SUM(we.duration_seconds)
                        FROM workout_entries we
                        INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND COALESCE(we.is_skipped, 0) = 0
                    ), 0) AS total_duration
                   ,COALESCE((
                        SELECT MAX(we.duration_seconds)
                        FROM workout_entries we
                        INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                        INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                        WHERE ws.move_id = m.id AND COALESCE(we.is_skipped, 0) = 0
                    ), 0) AS longest_hold
            FROM moves m
            WHERE EXISTS(
               SELECT 1
               FROM workout_sets ws
                INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                WHERE ws.move_id = m.id
            )
            ORDER BY m.name COLLATE NOCASE ASC
            """.trimIndent(),
            rangeArgs
        ).use { cursor ->
            val stats = mutableListOf<MoveStats>()
            while (cursor.moveToNext()) {
                val heaviestWeight = if (cursor.isNull(6)) null else cursor.getDouble(6)
                val maxLoad = if (cursor.isNull(7)) null else cursor.getDouble(7)
                stats += MoveStats(
                    moveId = cursor.getLong(0),
                    moveName = cursor.getString(1),
                    moveWeightNote = cursor.getString(2),
                    usedInWorkoutsCount = cursor.getInt(3),
                    totalSets = cursor.getInt(4),
                    totalReps = cursor.getInt(5),
                    heaviestWeight = heaviestWeight,
                    maxLoadPerSet = maxLoad,
                    bodyweightEntryCount = cursor.getInt(8),
                    totalVolume = cursor.getDouble(9),
                    bestEstimatedOneRepMax = if (cursor.isNull(10)) null else cursor.getDouble(10),
                    trackingMode = try { TrackingMode.valueOf(cursor.getString(11)) } catch (_: Exception) { TrackingMode.WEIGHT },
                    totalDurationSeconds = cursor.getInt(12),
                    longestHoldSeconds = cursor.getInt(13)
                )
            }
            return stats
        }
    }

    /**
     * Per-side aggregates for unilateral moves with logged history in range, plus an
     * imbalance read. Imbalance is judged on best estimated 1RM when both sides have
     * weighted entries, otherwise on total reps (covers bodyweight moves). Requires at
     * least one set on each side, else strongerSide/imbalancePercent are null.
     */
    fun getMoveAsymmetry(dateRange: DateRange = DateRange.ALL_TIME): List<MoveAsymmetry> {
        val db = dbHelper.readableDatabase
        val nowMillis = System.currentTimeMillis()
        val (rangeClause, rangeArgs) = dateRangeSql(dateRange, nowMillis)
        data class Agg(val sets: Int, val reps: Int, val heaviest: Double?, val e1rm: Double?, val volume: Double)
        val byMove = LinkedHashMap<Long, Pair<String, MutableMap<MoveSide, Agg>>>()
        db.rawQuery(
            """
            SELECT m.id, m.name, we.side,
                   COUNT(DISTINCT ws.id || '-' || we.set_no) AS sets,
                   COALESCE(SUM(we.reps), 0) AS reps,
                   MAX(CASE WHEN we.weight > 0 THEN we.weight END) AS heaviest,
                   MAX(CASE WHEN we.weight > 0 THEN we.weight * (1.0 + we.reps / 30.0) END) AS e1rm,
                   COALESCE(SUM(CASE WHEN we.weight > 0 THEN we.reps * we.weight ELSE 0 END), 0) AS volume
            FROM moves m
            INNER JOIN workout_sets ws ON ws.move_id = m.id
            INNER JOIN workout_entries we ON we.workout_set_id = ws.id
            INNER JOIN workouts w ON w.id = ws.workout_id
            WHERE m.laterality = 'UNILATERAL' AND we.side IN ('LEFT','RIGHT')
              AND w.ended_at IS NOT NULL$rangeClause
              AND COALESCE(we.is_skipped, 0) = 0
            GROUP BY m.id, we.side
            ORDER BY m.name COLLATE NOCASE ASC
            """.trimIndent(),
            rangeArgs
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1)
                val side = try { MoveSide.valueOf(c.getString(2)) } catch (_: Exception) { MoveSide.BOTH }
                if (side == MoveSide.BOTH) continue
                val agg = Agg(
                    sets = c.getInt(3),
                    reps = c.getInt(4),
                    heaviest = if (c.isNull(5)) null else c.getDouble(5),
                    e1rm = if (c.isNull(6)) null else c.getDouble(6),
                    volume = c.getDouble(7)
                )
                byMove.getOrPut(id) { name to mutableMapOf() }.second[side] = agg
            }
        }
        fun sideStats(side: MoveSide, a: Agg?): MoveSideStats =
            MoveSideStats(side, a?.sets ?: 0, a?.reps ?: 0, a?.heaviest, a?.e1rm, a?.volume ?: 0.0)

        return byMove.map { (id, pair) ->
            val (name, sides) = pair
            val left = sideStats(MoveSide.LEFT, sides[MoveSide.LEFT])
            val right = sideStats(MoveSide.RIGHT, sides[MoveSide.RIGHT])
            val bothPresent = left.totalSets > 0 && right.totalSets > 0
            val useWeight = (left.bestEstimatedOneRepMax != null) && (right.bestEstimatedOneRepMax != null)
            val lv = if (useWeight) left.bestEstimatedOneRepMax!! else left.totalReps.toDouble()
            val rv = if (useWeight) right.bestEstimatedOneRepMax!! else right.totalReps.toDouble()
            val stronger: MoveSide?
            val pct: Double?
            if (!bothPresent || lv <= 0.0 || rv <= 0.0) {
                stronger = null; pct = null
            } else if (lv == rv) {
                stronger = null; pct = 0.0
            } else {
                val hi = maxOf(lv, rv); val lo = minOf(lv, rv)
                stronger = if (lv > rv) MoveSide.LEFT else MoveSide.RIGHT
                pct = (hi - lo) / lo * 100.0
            }
            MoveAsymmetry(id, name, left, right, stronger, pct)
        }
    }

    fun getMoveTrendPoints(dateRange: DateRange = DateRange.ALL_TIME): List<MoveTrendPoint> {
        val db = dbHelper.readableDatabase
        val nowMillis = System.currentTimeMillis()
        val (rangeClause, rangeArgs) = dateRangeSql(dateRange, nowMillis)
        db.rawQuery(
            """
            SELECT ws.move_id, we.performed_at, ws.move_index, we.set_no, we.reps, we.weight
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            INNER JOIN workouts w ON w.id = ws.workout_id
            WHERE w.ended_at IS NOT NULL$rangeClause
              AND COALESCE(we.is_skipped, 0) = 0
            ORDER BY ws.move_id ASC, we.performed_at ASC, we.id ASC
            """.trimIndent(),
            rangeArgs
        ).use { cursor ->
            val points = mutableListOf<MoveTrendPoint>()
            while (cursor.moveToNext()) {
                points += MoveTrendPoint(
                    moveId = cursor.getLong(0),
                    performedAtMillis = cursor.getLong(1),
                    moveIdx = cursor.getInt(2),
                    setNo = cursor.getInt(3),
                    reps = cursor.getInt(4),
                    weight = cursor.getDouble(5)
                )
            }
            return points
        }
    }

    fun getWorkoutTemplateEntries(workoutId: Long): List<WorkoutTemplateEntry> {
        val db = dbHelper.readableDatabase
        // One unilateral set is stored as two rows (LEFT + RIGHT sharing set_no, see
        // nextSetNoForSide); collapse each (group, set_no) into a single planned entry
        // taking the max reps/weight/duration across sides. Bilateral BOTH sets are one
        // row per set_no and pass through unchanged.
        db.rawQuery(
            """
            SELECT ws.move_index, we.set_no, ws.move_id, m.name,
                   MAX(we.reps), MAX(we.weight), MAX(we.duration_seconds)
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            INNER JOIN workouts w ON w.id = ws.workout_id
            INNER JOIN moves m ON m.id = ws.move_id
            WHERE ws.workout_id = ? AND w.ended_at IS NOT NULL
            GROUP BY ws.id, we.set_no
            ORDER BY ws.move_index ASC, we.set_no ASC
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            val templateEntries = mutableListOf<WorkoutTemplateEntry>()
            while (cursor.moveToNext()) {
                templateEntries += WorkoutTemplateEntry(
                    moveIdx = cursor.getInt(0),
                    setNo = cursor.getInt(1),
                    moveId = cursor.getLong(2),
                    moveName = cursor.getString(3),
                    reps = cursor.getInt(4),
                    weight = cursor.getDouble(5),
                    durationSeconds = cursor.getInt(6)
                )
            }
            return templateEntries
        }
    }

    fun getTemplates(): List<WorkoutTemplate> {
        return getTemplates(includeHidden = false)
    }

    fun getTemplates(includeHidden: Boolean): List<WorkoutTemplate> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT id, name, is_hidden, clone_owner_active_regime_id, source_template_id, created_at, updated_at
            FROM workout_templates
            ${if (includeHidden) "" else "WHERE is_hidden = 0"}
            ORDER BY name COLLATE NOCASE ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            val templates = mutableListOf<WorkoutTemplate>()
            while (cursor.moveToNext()) {
                templates += WorkoutTemplate(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    isHidden = cursor.getInt(2) == 1,
                    cloneOwnerActiveRegimeId = if (cursor.isNull(3)) null else cursor.getLong(3),
                    sourceTemplateId = if (cursor.isNull(4)) null else cursor.getLong(4),
                    isRegimeClone = !cursor.isNull(3),
                    createdAtMillis = cursor.getLong(5),
                    updatedAtMillis = cursor.getLong(6)
                )
            }
            return templates
        }
    }

    fun getTemplate(templateId: Long): WorkoutTemplate? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT id, name, is_hidden, clone_owner_active_regime_id, source_template_id, created_at, updated_at
            FROM workout_templates
            WHERE id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(templateId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) {
                WorkoutTemplate(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    isHidden = cursor.getInt(2) == 1,
                    cloneOwnerActiveRegimeId = if (cursor.isNull(3)) null else cursor.getLong(3),
                    sourceTemplateId = if (cursor.isNull(4)) null else cursor.getLong(4),
                    isRegimeClone = !cursor.isNull(3),
                    createdAtMillis = cursor.getLong(5),
                    updatedAtMillis = cursor.getLong(6)
                )
            } else {
                null
            }
        }
    }

    fun getTemplateEntries(templateId: Long): List<WorkoutTemplateEntry> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT wte.move_index, wte.set_no, wte.move_id, m.name, wte.reps, wte.weight, wte.duration_seconds
            FROM workout_template_entries wte
            INNER JOIN moves m ON m.id = wte.move_id
            WHERE wte.template_id = ?
            ORDER BY wte.move_index ASC, wte.set_no ASC, wte.id ASC
            """.trimIndent(),
            arrayOf(templateId.toString())
        ).use { cursor ->
            val entries = mutableListOf<WorkoutTemplateEntry>()
            while (cursor.moveToNext()) {
                entries += WorkoutTemplateEntry(
                    moveIdx = cursor.getInt(0),
                    setNo = cursor.getInt(1),
                    moveId = cursor.getLong(2),
                    moveName = cursor.getString(3),
                    reps = cursor.getInt(4),
                    weight = cursor.getDouble(5),
                    durationSeconds = cursor.getInt(6)
                )
            }
            return entries
        }
    }

    fun flagRegimeTemplateMoveForWeightUpdate(templateId: Long, moveId: Long): Boolean {
        val db = dbHelper.writableDatabase
        val template = getTemplate(templateId) ?: return false
        if (!template.isRegimeClone) return false
        if (!hasRegimeTemplateFlagsTable(db)) return true
        db.insertWithOnConflict(
            "workout_template_move_flags",
            null,
            ContentValues().apply {
                put("template_id", templateId)
                put("move_id", moveId)
                put("needs_weight_update", 1)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
        return true
    }

    fun getPendingRegimeTemplateWeightPrompt(templateId: Long, moveId: Long): RegimeTemplateWeightUpdatePrompt? {
        val db = dbHelper.readableDatabase
        if (!hasRegimeTemplateFlagsTable(db)) return null
        val template = getTemplate(templateId) ?: return null
        if (!template.isRegimeClone) return null
        db.rawQuery(
            """
            SELECT f.needs_weight_update, m.name,
                   COALESCE((
                       SELECT weight
                       FROM workout_template_entries
                       WHERE template_id = ? AND move_id = ?
                       ORDER BY move_index ASC, set_no ASC, id ASC
                       LIMIT 1
                   ), 0)
            FROM workout_template_move_flags f
            INNER JOIN moves m ON m.id = f.move_id
            WHERE f.template_id = ? AND f.move_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(templateId.toString(), moveId.toString(), templateId.toString(), moveId.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst() || cursor.getInt(0) != 1) return null
            return RegimeTemplateWeightUpdatePrompt(
                templateId = templateId,
                moveId = moveId,
                moveName = cursor.getString(1),
                suggestedWeight = cursor.getDouble(2)
            )
        }
    }

    fun applyRegimeTemplateWeightUpdate(templateId: Long, moveId: Long, newWeight: Double): Boolean {
        val db = dbHelper.writableDatabase
        val template = getTemplate(templateId) ?: return false
        if (!template.isRegimeClone) return false
        if (!hasRegimeTemplateFlagsTable(db)) return false
        return db.transaction {
            val updatedRows = db.update(
                "workout_template_entries",
                ContentValues().apply { put("weight", newWeight) },
                "template_id = ? AND move_id = ?",
                arrayOf(templateId.toString(), moveId.toString())
            )
            if (updatedRows <= 0) return@transaction false
            db.delete(
                "workout_template_move_flags",
                "template_id = ? AND move_id = ?",
                arrayOf(templateId.toString(), moveId.toString())
            )
            db.update(
                "workout_templates",
                ContentValues().apply { put("updated_at", System.currentTimeMillis()) },
                "id = ?",
                arrayOf(templateId.toString())
            )
            true
        }
    }

    /**
     * Swaps every planned entry of [fromMoveId] to [toMoveId] in a regime clone template, so a
     * substitution made mid-workout carries into the next cycle. The weight is cleared because a
     * different move rarely uses the same load; the user sets it on the first logged set.
     */
    fun applyRegimeTemplateMoveSubstitution(templateId: Long, fromMoveId: Long, toMoveId: Long): Boolean {
        if (fromMoveId == toMoveId) return false
        val db = dbHelper.writableDatabase
        val template = getTemplate(templateId) ?: return false
        if (!template.isRegimeClone) return false
        return db.transaction {
            val updatedRows = db.update(
                "workout_template_entries",
                ContentValues().apply {
                    put("move_id", toMoveId)
                    put("weight", 0.0)
                },
                "template_id = ? AND move_id = ?",
                arrayOf(templateId.toString(), fromMoveId.toString())
            )
            if (updatedRows <= 0) return@transaction false
            if (hasRegimeTemplateFlagsTable(db)) {
                db.delete(
                    "workout_template_move_flags",
                    "template_id = ? AND move_id = ?",
                    arrayOf(templateId.toString(), fromMoveId.toString())
                )
            }
            db.update(
                "workout_templates",
                ContentValues().apply { put("updated_at", System.currentTimeMillis()) },
                "id = ?",
                arrayOf(templateId.toString())
            )
            true
        }
    }

    fun deleteRegimeTemplateClones(activeRegimeId: Long) {
        val db = dbHelper.writableDatabase
        db.transaction {
            db.delete("hiit_templates", "clone_owner_active_regime_id = ?", arrayOf(activeRegimeId.toString()))
            db.delete("workout_templates", "clone_owner_active_regime_id = ?", arrayOf(activeRegimeId.toString()))
        }
    }

    fun getHiitTemplates(): List<HiitTemplate> {
        return getHiitTemplates(includeHidden = false)
    }

    fun getHiitTemplates(includeHidden: Boolean): List<HiitTemplate> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT id, name, warmup_seconds, cooldown_seconds, created_at, updated_at
            FROM hiit_templates
            ${if (includeHidden) "" else "WHERE is_hidden = 0"}
            ORDER BY name COLLATE NOCASE ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            val templates = mutableListOf<HiitTemplate>()
            while (cursor.moveToNext()) {
                templates += HiitTemplate(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    warmupSeconds = cursor.getInt(2),
                    cooldownSeconds = cursor.getInt(3),
                    createdAtMillis = cursor.getLong(4),
                    updatedAtMillis = cursor.getLong(5)
                )
            }
            return templates
        }
    }

    fun createRegimeHiitTemplateClone(activeRegimeId: Long, sourceTemplateId: Long, cloneName: String): Long {
        val db = dbHelper.writableDatabase
        val source = getHiitTemplate(db, sourceTemplateId)
            ?: throw IllegalArgumentException("HIIT template $sourceTemplateId not found")
        val rounds = getHiitTemplateRounds(sourceTemplateId)
        return db.transaction {
            db.insertOrThrow(
                "hiit_templates",
                null,
                ContentValues().apply {
                    put("name", cloneName)
                    put("is_hidden", 1)
                    put("clone_owner_active_regime_id", activeRegimeId)
                    put("source_template_id", sourceTemplateId)
                    put("warmup_seconds", source.warmupSeconds)
                    put("cooldown_seconds", source.cooldownSeconds)
                    put("created_at", source.createdAtMillis)
                    put("updated_at", System.currentTimeMillis())
                }
            ).also { cloneId ->
                normalizeHiitRounds(rounds).forEach { round ->
                    db.insertOrThrow(
                        "hiit_template_rounds",
                        null,
                        ContentValues().apply {
                            put("template_id", cloneId)
                            put("round_index", round.roundIndex)
                            put("move_id", round.moveId)
                            put("activity_seconds", round.activitySeconds)
                            put("rest_seconds", round.restSeconds)
                        }
                    )
                }
            }
        }
    }

    fun getHiitTemplateRounds(templateId: Long): List<HiitTemplateRound> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT r.round_index, r.move_id, m.name, r.activity_seconds, r.rest_seconds
            FROM hiit_template_rounds r
            INNER JOIN moves m ON m.id = r.move_id
            WHERE r.template_id = ?
            ORDER BY r.round_index ASC, r.id ASC
            """.trimIndent(),
            arrayOf(templateId.toString())
        ).use { cursor ->
            val rounds = mutableListOf<HiitTemplateRound>()
            while (cursor.moveToNext()) {
                rounds += HiitTemplateRound(
                    roundIndex = cursor.getInt(0),
                    moveId = cursor.getLong(1),
                    moveName = cursor.getString(2),
                    activitySeconds = cursor.getInt(3),
                    restSeconds = cursor.getInt(4)
                )
            }
            return rounds
        }
    }

    fun upsertHiitTemplate(
        templateId: Long?,
        templateName: String,
        warmupSeconds: Int,
        cooldownSeconds: Int,
        rounds: List<HiitTemplateRound>,
        overwriteOnNameConflict: Boolean = false
    ): HiitTemplateUpsertResult {
        val name = templateName.trim()
        if (name.isEmpty()) return HiitTemplateUpsertResult.EmptyName
        if (rounds.isEmpty()) return HiitTemplateUpsertResult.EmptyRounds

        val normalizedRounds = normalizeHiitRounds(rounds)
        val db = dbHelper.writableDatabase
        return try {
            db.transaction {
                if (templateId != null && !hiitTemplateExists(db, templateId)) {
                    return@transaction HiitTemplateUpsertResult.NotFound
                }

            val conflictingId = findHiitTemplateIdByName(db, name)
            val hasConflict = conflictingId != null && conflictingId != templateId
            if (hasConflict && !overwriteOnNameConflict) {
                val conflictId = requireNotNull(conflictingId)
                val conflictName = getHiitTemplateName(db, conflictId)
                return@transaction HiitTemplateUpsertResult.NameConflict(conflictId, conflictName ?: name)
            }

            val targetTemplateId = when {
                templateId == null && conflictingId == null -> {
                    db.insertOrThrow(
                        "hiit_templates",
                        null,
                        ContentValues().apply {
                            put("name", name)
                            put("warmup_seconds", warmupSeconds.coerceAtLeast(0))
                            put("cooldown_seconds", cooldownSeconds.coerceAtLeast(0))
                            put("created_at", System.currentTimeMillis())
                            put("updated_at", System.currentTimeMillis())
                        }
                    )
                }
                hasConflict -> requireNotNull(conflictingId)
                else -> templateId!!
            }

            db.update(
                "hiit_templates",
                ContentValues().apply {
                    put("name", name)
                    put("warmup_seconds", warmupSeconds.coerceAtLeast(0))
                    put("cooldown_seconds", cooldownSeconds.coerceAtLeast(0))
                    put("updated_at", System.currentTimeMillis())
                },
                "id = ?",
                arrayOf(targetTemplateId.toString())
            )

            db.delete(
                "hiit_template_rounds",
                "template_id = ?",
                arrayOf(targetTemplateId.toString())
            )

            normalizedRounds.forEach { round ->
                db.insertOrThrow(
                    "hiit_template_rounds",
                    null,
                    ContentValues().apply {
                        put("template_id", targetTemplateId)
                        put("round_index", round.roundIndex)
                        put("move_id", round.moveId)
                        put("activity_seconds", round.activitySeconds.coerceAtLeast(1))
                        put("rest_seconds", round.restSeconds.coerceAtLeast(0))
                    }
                )
            }

            // Keep the original template when logged HIIT workouts still reference it
            // (template_id is ON DELETE RESTRICT); deleting would abort the whole overwrite.
            if (templateId != null &&
                shouldDeleteOriginalTemplate(templateId, conflictingId) &&
                !hiitTemplateHasWorkouts(db, templateId)
            ) {
                val originalName = singleString(db, "SELECT name FROM hiit_templates WHERE id = ?", templateId)
                db.delete("hiit_templates", "id = ?", arrayOf(templateId.toString()))
                if (originalName != null) {
                    SyncMeta.recordTombstone(db, SyncMeta.HIIT_TEMPLATE, SyncMeta.nameKey(originalName))
                }
            }

                HiitTemplateUpsertResult.Saved(targetTemplateId)
            }
        } catch (_: Exception) {
            HiitTemplateUpsertResult.Failed
        }
    }

    fun deleteHiitTemplate(templateId: Long): Boolean {
        val db = dbHelper.writableDatabase
        // hiit_workouts.template_id is ON DELETE RESTRICT: a bare delete throws
        // SQLiteConstraintException once the template has logged workouts. The check and
        // delete share a transaction so a workout logged in between cannot break the delete;
        // the catch covers writers outside this connection.
        return try {
            db.transaction {
                if (hiitTemplateHasWorkouts(db, templateId)) return@transaction false
                val name = singleString(db, "SELECT name FROM hiit_templates WHERE id = ?", templateId)
                val deleted = db.delete("hiit_templates", "id = ?", arrayOf(templateId.toString())) > 0
                if (deleted && name != null) {
                    SyncMeta.recordTombstone(db, SyncMeta.HIIT_TEMPLATE, SyncMeta.nameKey(name))
                }
                deleted
            }
        } catch (_: SQLiteConstraintException) {
            false
        }
    }

    fun getHiitWorkoutStartMillis(workoutId: Long): Long? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT started_at FROM hiit_workouts WHERE id = ?",
            arrayOf(workoutId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    fun startHiitWorkout(templateId: Long, startedAtMillis: Long = System.currentTimeMillis()): Long {
        val db = dbHelper.writableDatabase
        val template = getHiitTemplate(db, templateId) ?: error("HIIT template not found.")
        val values = ContentValues().apply {
            put("template_id", templateId)
            put("started_at", startedAtMillis)
            put("warmup_seconds", template.warmupSeconds)
            put("cooldown_seconds", template.cooldownSeconds)
        }
        return db.insertOrThrow("hiit_workouts", null, values)
    }

    fun completeHiitWorkout(
        workoutId: Long,
        templateId: Long,
        startedAtMillis: Long,
        endedAtMillis: Long,
        phases: List<HiitWorkoutPhaseRecord>,
        avgHeartRateBpm: Int? = null,
        maxHeartRateBpm: Int? = null,
        heartRateSamples: List<HeartRateSample> = emptyList()
    ) {
        val db = dbHelper.writableDatabase
        getHiitTemplate(db, templateId) ?: return
        // Every recorded quantity derives from the phases that actually ran (the caller
        // truncates them on an early Finish) — taking warmup/cooldown from the template
        // would claim time that never happened.
        val totalActivitySeconds = phases.filter { it.phaseType == HiitPhaseType.WORK }.sumOf { it.durationSeconds }
        val totalRestSeconds = phases.filter { it.phaseType == HiitPhaseType.REST }.sumOf { it.durationSeconds }
        val warmupSeconds = phases.filter { it.phaseType == HiitPhaseType.WARMUP }.sumOf { it.durationSeconds }
        val cooldownSeconds = phases.filter { it.phaseType == HiitPhaseType.COOLDOWN }.sumOf { it.durationSeconds }
        val roundCount = phases.count { it.phaseType == HiitPhaseType.WORK }
        val durationSeconds = ((endedAtMillis - startedAtMillis) / 1000L).coerceAtLeast(0)

        db.transaction {
            db.update(
                "hiit_workouts",
                ContentValues().apply {
                    put("ended_at", endedAtMillis)
                    put("duration_seconds", durationSeconds)
                    put("round_count", roundCount)
                    put("total_activity_seconds", totalActivitySeconds)
                    put("total_rest_seconds", totalRestSeconds)
                    put("warmup_seconds", warmupSeconds)
                    put("cooldown_seconds", cooldownSeconds)
                    if (avgHeartRateBpm != null) put("avg_heart_rate_bpm", avgHeartRateBpm) else putNull("avg_heart_rate_bpm")
                    if (maxHeartRateBpm != null) put("max_heart_rate_bpm", maxHeartRateBpm) else putNull("max_heart_rate_bpm")
                    put("updated_at", endedAtMillis)
                },
                "id = ?",
                arrayOf(workoutId.toString())
            )

            db.delete("hiit_workout_phases", "hiit_workout_id = ?", arrayOf(workoutId.toString()))
            phases.forEach { phase ->
                db.insertOrThrow(
                    "hiit_workout_phases",
                    null,
                    ContentValues().apply {
                        put("hiit_workout_id", workoutId)
                        put("phase_index", phase.phaseIndex)
                        put("phase_type", phase.phaseType.name)
                        put("round_index", phase.roundIndex)
                        put("move_id", phase.moveId)
                        put("duration_seconds", phase.durationSeconds)
                    }
                )
            }
            replaceHeartRateSamples(
                ownerColumn = "workout_id",
                ownerId = workoutId,
                table = "hiit_workout_heart_rate_samples",
                samples = heartRateSamples
            )
        }
    }

    fun getHiitWorkoutStats(dateRange: DateRange = DateRange.ALL_TIME): HiitWorkoutStats? {
        val db = dbHelper.readableDatabase
        val nowMillis = System.currentTimeMillis()
        val (rangeClause, rangeArgs) = dateRangeSqlForHiitEndedAt(dateRange, nowMillis)
        db.rawQuery(
            """
            SELECT COUNT(*) AS total_workouts,
                   COALESCE(AVG(duration_seconds), 0) AS avg_duration,
                   COALESCE(MAX(duration_seconds), 0) AS max_duration,
                   COALESCE(AVG(round_count), 0) AS avg_round_count,
                   COALESCE(MAX(round_count), 0) AS max_round_count,
                   COALESCE(MIN(round_count), 0) AS min_round_count,
                   COALESCE(AVG(warmup_seconds), 0) AS avg_warmup,
                   COALESCE(AVG(cooldown_seconds), 0) AS avg_cooldown,
                   COALESCE(SUM(total_activity_seconds), 0) AS total_activity_seconds,
                   COALESCE(SUM(total_rest_seconds), 0) AS total_rest_seconds,
                   MAX(ended_at) AS last_workout_at
            FROM hiit_workouts h
            WHERE h.ended_at IS NOT NULL$rangeClause
            """.trimIndent(),
            rangeArgs
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val totalWorkouts = cursor.getInt(0)
            if (totalWorkouts == 0) return null

            val lastWorkoutAt = if (cursor.isNull(10)) null else cursor.getLong(10)
            val cadence = calculateWorkoutCadence(db, "hiit_workouts h", rangeClause, rangeArgs, nowMillis, lastWorkoutAt)

            return HiitWorkoutStats(
                totalWorkouts = totalWorkouts,
                avgDurationSeconds = cursor.getLong(1),
                maxDurationSeconds = cursor.getLong(2),
                avgRoundCount = cursor.getDouble(3),
                maxRoundCount = cursor.getInt(4),
                minRoundCount = cursor.getInt(5),
                avgWarmupSeconds = cursor.getDouble(6),
                avgCooldownSeconds = cursor.getDouble(7),
                totalActivitySeconds = cursor.getLong(8),
                totalRestSeconds = cursor.getLong(9),
                daysSinceLastWorkout = cadence.daysSinceLastWorkout,
                avgDaysBetweenWorkouts = cadence.avgDaysBetweenWorkouts
            )
        }
    }

    fun getHiitMoveStats(dateRange: DateRange = DateRange.ALL_TIME): List<HiitMoveStats> {
        val db = dbHelper.readableDatabase
        val nowMillis = System.currentTimeMillis()
        val (rangeClause, rangeArgs) = dateRangeSqlForHiitEndedAt(dateRange, nowMillis)
        db.rawQuery(
            """
            SELECT m.id,
                   m.name,
                   COALESCE(COUNT(DISTINCT CASE WHEN p.phase_type = 'WORK' THEN p.hiit_workout_id ELSE NULL END), 0) AS workout_uses,
                   COALESCE(SUM(CASE WHEN p.phase_type = 'WORK' THEN p.duration_seconds ELSE 0 END), 0) AS work_seconds,
                   COALESCE(SUM(CASE WHEN p.phase_type = 'REST' THEN p.duration_seconds ELSE 0 END), 0) AS rest_seconds,
                   COALESCE(COUNT(CASE WHEN p.phase_type = 'WORK' THEN p.id ELSE NULL END), 0) AS work_phases
            FROM moves m
            INNER JOIN hiit_workout_phases p ON p.move_id = m.id
            INNER JOIN hiit_workouts h ON h.id = p.hiit_workout_id
            WHERE h.ended_at IS NOT NULL$rangeClause
            GROUP BY m.id, m.name
            ORDER BY m.name COLLATE NOCASE ASC
            """.trimIndent(),
            rangeArgs
        ).use { cursor ->
            val stats = mutableListOf<HiitMoveStats>()
            while (cursor.moveToNext()) {
                stats += HiitMoveStats(
                    moveId = cursor.getLong(0),
                    moveName = cursor.getString(1),
                    totalWorkoutUses = cursor.getInt(2),
                    totalWorkSeconds = cursor.getInt(3),
                    totalRestSeconds = cursor.getInt(4),
                    totalWorkPhases = cursor.getInt(5)
                )
            }
            return stats
        }
    }

    data class HiitWorkoutPhaseRecord(
        val phaseIndex: Int,
        val phaseType: HiitPhaseType,
        val roundIndex: Int?,
        val moveId: Long?,
        val durationSeconds: Int
    )

    fun saveWorkoutAsTemplate(workoutId: Long, templateName: String): Boolean {
        val name = templateName.trim()
        if (name.isEmpty()) return false

        val entries = getWorkoutTemplateEntries(workoutId)
        if (entries.isEmpty()) return false

        val db = dbHelper.writableDatabase
        return try {
            db.transaction {
                val templateId = db.insertOrThrow(
                    "workout_templates",
                    null,
                    ContentValues().apply {
                        put("name", name)
                        put("created_at", System.currentTimeMillis())
                        put("updated_at", System.currentTimeMillis())
                    }
                )

            entries.forEach { entry ->
                db.insertOrThrow(
                    "workout_template_entries",
                    null,
                    ContentValues().apply {
                        put("template_id", templateId)
                        put("move_index", entry.moveIdx)
                        put("set_no", entry.setNo)
                        put("move_id", entry.moveId)
                        put("reps", entry.reps)
                        put("weight", entry.weight)
                        put("duration_seconds", entry.durationSeconds)
                    }
                )
            }

                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun upsertTemplate(
        templateId: Long?,
        templateName: String,
        entries: List<WorkoutTemplateEntry>,
        overwriteOnNameConflict: Boolean = false
    ): TemplateUpsertResult {
        val name = templateName.trim()
        if (name.isEmpty()) return TemplateUpsertResult.EmptyName
        if (entries.isEmpty()) return TemplateUpsertResult.EmptyEntries

        val normalizedEntries = normalizeTemplateEntries(entries)

        val db = dbHelper.writableDatabase
        return try {
            db.transaction {
                if (templateId != null && !templateExists(db, templateId)) {
                    return@transaction TemplateUpsertResult.NotFound
                }

            val conflictingId = findTemplateIdByName(db, name)
            val hasConflict = conflictingId != null && conflictingId != templateId
            if (hasConflict && !overwriteOnNameConflict) {
                val conflictId = requireNotNull(conflictingId)
                val conflictName = getTemplateName(db, conflictId)
                return@transaction TemplateUpsertResult.NameConflict(conflictId, conflictName ?: name)
            }

            val targetTemplateId = when {
                templateId == null && conflictingId == null -> {
                    db.insertOrThrow(
                        "workout_templates",
                        null,
                        ContentValues().apply {
                            put("name", name)
                            put("created_at", System.currentTimeMillis())
                            put("updated_at", System.currentTimeMillis())
                        }
                    )
                }
                hasConflict -> requireNotNull(conflictingId)
                else -> templateId!!
            }

            db.update(
                "workout_templates",
                ContentValues().apply {
                    put("name", name)
                    put("updated_at", System.currentTimeMillis())
                },
                "id = ?",
                arrayOf(targetTemplateId.toString())
            )

            db.delete(
                "workout_template_entries",
                "template_id = ?",
                arrayOf(targetTemplateId.toString())
            )

            normalizedEntries.forEach { entry ->
                db.insertOrThrow(
                    "workout_template_entries",
                    null,
                    ContentValues().apply {
                        put("template_id", targetTemplateId)
                        put("move_index", entry.moveIdx)
                        put("set_no", entry.setNo)
                        put("move_id", entry.moveId)
                        put("reps", entry.reps)
                        put("weight", entry.weight)
                        put("duration_seconds", entry.durationSeconds)
                    }
                )
            }

            if (shouldDeleteOriginalTemplate(templateId, conflictingId)) {
                val originalName = singleString(db, "SELECT name FROM workout_templates WHERE id = ?", templateId!!)
                db.delete("workout_templates", "id = ?", arrayOf(templateId.toString()))
                if (originalName != null) {
                    SyncMeta.recordTombstone(db, SyncMeta.WORKOUT_TEMPLATE, SyncMeta.nameKey(originalName))
                }
            }

                TemplateUpsertResult.Saved(targetTemplateId)
            }
        } catch (_: Exception) {
            TemplateUpsertResult.Failed
        }
    }

    fun deleteTemplate(templateId: Long): Boolean {
        val db = dbHelper.writableDatabase
        val name = singleString(db, "SELECT name FROM workout_templates WHERE id = ?", templateId)
        val deleted = db.delete("workout_templates", "id = ?", arrayOf(templateId.toString())) > 0
        if (deleted && name != null) {
            SyncMeta.recordTombstone(db, SyncMeta.WORKOUT_TEMPLATE, SyncMeta.nameKey(name))
        }
        return deleted
    }

    fun deleteWorkout(workoutId: Long): Boolean {
        val db = dbHelper.writableDatabase
        val startedAt = singleLong(db, "SELECT started_at FROM workouts WHERE id = ?", workoutId)
        val deleted = db.delete("workouts", "id = ?", arrayOf(workoutId.toString())) > 0
        if (deleted && startedAt != null) {
            SyncMeta.recordTombstone(db, SyncMeta.WORKOUT, SyncMeta.startedAtKey(startedAt))
        }
        return deleted
    }

    fun deleteHiitWorkout(workoutId: Long): Boolean {
        val db = dbHelper.writableDatabase
        val startedAt = singleLong(db, "SELECT started_at FROM hiit_workouts WHERE id = ?", workoutId)
        val deleted = db.delete("hiit_workouts", "id = ?", arrayOf(workoutId.toString())) > 0
        if (deleted && startedAt != null) {
            SyncMeta.recordTombstone(db, SyncMeta.HIIT_WORKOUT, SyncMeta.startedAtKey(startedAt))
        }
        return deleted
    }

    private fun singleString(db: SQLiteDatabase, sql: String, id: Long): String? {
        db.rawQuery(sql, arrayOf(id.toString())).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun singleLong(db: SQLiteDatabase, sql: String, id: Long): Long? {
        db.rawQuery(sql, arrayOf(id.toString())).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    fun getWorkoutStats(dateRange: DateRange = DateRange.ALL_TIME): WorkoutStats? {
        val db = dbHelper.readableDatabase
        val nowMillis = System.currentTimeMillis()
        val (rangeClause, rangeArgs) = dateRangeSql(dateRange, nowMillis)

        // Calculate overall composition
        var avgComposition: MoveComposition? = null
        db.rawQuery(
            """
            SELECT
                AVG(CAST(upper_count AS REAL) / total_moves * 100) as avg_upper,
                AVG(CAST(lower_count AS REAL) / total_moves * 100) as avg_lower,
                AVG(CAST(legs_count AS REAL) / total_moves * 100) as avg_legs,
                AVG(CAST(push_count AS REAL) / total_moves * 100) as avg_push,
                AVG(CAST(pull_count AS REAL) / total_moves * 100) as avg_pull,
                AVG(CAST(core_count AS REAL) / total_moves * 100) as avg_core
            FROM (
                SELECT
                    w.id,
                    COUNT(DISTINCT CASE WHEN m.movement_height = 'UPPER' THEN ws.move_id ELSE NULL END) as upper_count,
                    COUNT(DISTINCT CASE WHEN m.movement_height = 'LOWER' THEN ws.move_id ELSE NULL END) as lower_count,
                    COUNT(DISTINCT CASE WHEN m.movement_group = 'LEGS' AND m.movement_height != 'CORE' THEN ws.move_id ELSE NULL END) as legs_count,
                    COUNT(DISTINCT CASE WHEN m.movement_group = 'PUSH' AND m.movement_height != 'CORE' THEN ws.move_id ELSE NULL END) as push_count,
                    COUNT(DISTINCT CASE WHEN m.movement_group = 'PULL' AND m.movement_height != 'CORE' THEN ws.move_id ELSE NULL END) as pull_count,
                    COUNT(DISTINCT CASE WHEN m.movement_height = 'CORE' THEN ws.move_id ELSE NULL END) as core_count,
                    COUNT(DISTINCT ws.move_id) as total_moves
                FROM workouts w
                INNER JOIN workout_sets ws ON ws.workout_id = w.id
                INNER JOIN moves m ON m.id = ws.move_id
                        WHERE w.ended_at IS NOT NULL$rangeClause
                GROUP BY w.id
            )
            """.trimIndent(),
                    rangeArgs
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                if (!cursor.isNull(0)) {
                    avgComposition = MoveComposition(
                        upperPercentage = cursor.getDouble(0),
                        lowerPercentage = cursor.getDouble(1),
                        corePercentage = cursor.getDouble(5),
                        legsPercentage = cursor.getDouble(2),
                        pushPercentage = cursor.getDouble(3),
                        pullPercentage = cursor.getDouble(4)
                    )
                }
            }
        }

        db.rawQuery(
            """
            SELECT COUNT(*) AS total_workouts,
                   COALESCE(AVG(duration_seconds), 0) AS avg_duration,
                   COALESCE(MAX(duration_seconds), 0) AS max_duration,
                   AVG(avg_weight_per_workout) AS avg_weight,
                   MAX(max_weight_per_workout) AS max_weight,
                   COALESCE(AVG(workout_move_count), 0) AS avg_workout_moves,
                   COALESCE(MAX(workout_move_count), 0) AS max_workout_moves,
                   COALESCE(MIN(workout_move_count), 0) AS min_workout_moves,
                   COALESCE(AVG(move_set_count), 0) AS avg_move_sets,
                   COALESCE(MAX(move_set_count), 0) AS max_move_sets,
                   COALESCE(MIN(move_set_count), 0) AS min_move_sets,
                   COALESCE(AVG(move_count), 0) AS avg_unique_moves,
                   COALESCE(MIN(move_count), 0) AS min_unique_moves,
                   COALESCE(MAX(move_count), 0) AS max_unique_moves,
                   COALESCE(SUM(total_volume), 0) AS total_training_volume,
                   COALESCE(AVG(total_volume), 0) AS avg_training_volume_per_workout,
                   MAX(ended_at) AS last_workout_at,
                   COALESCE(SUM(duration_seconds), 0) AS total_duration,
                   COALESCE(SUM(move_set_count), 0) AS total_sets,
                   COALESCE(SUM(total_reps), 0) AS total_reps,
                   MIN(ended_at) AS first_workout_at
            FROM (
                SELECT w.id,
                       w.duration_seconds,
                       w.ended_at,
                       COALESCE(set_counts.workout_move_count, 0) AS workout_move_count,
                       COALESCE(entry_counts.move_set_count, 0) AS move_set_count,
                       COALESCE(entry_counts.total_reps, 0) AS total_reps,
                       COALESCE(set_counts.move_count, 0) AS move_count,
                       weight_stats.avg_weight_per_workout,
                       weight_stats.max_weight_per_workout,
                       COALESCE(volume_stats.total_volume, 0) AS total_volume
                FROM workouts w
                LEFT JOIN (
                    SELECT ws.workout_id,
                           COUNT(*) AS workout_move_count,
                           COUNT(DISTINCT ws.move_id) AS move_count
                    FROM workout_sets ws
                    GROUP BY ws.workout_id
                ) set_counts ON set_counts.workout_id = w.id
                LEFT JOIN (
                    SELECT ws.workout_id,
                           COUNT(DISTINCT ws.id || '-' || we.set_no) AS move_set_count,
                           SUM(we.reps) AS total_reps
                    FROM workout_entries we
                    INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                    WHERE COALESCE(we.is_skipped, 0) = 0
                    GROUP BY ws.workout_id
                ) entry_counts ON entry_counts.workout_id = w.id
                LEFT JOIN (
                    SELECT ws.workout_id,
                           AVG(we.weight) AS avg_weight_per_workout,
                           MAX(we.weight) AS max_weight_per_workout
                    FROM workout_entries we
                    INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                    WHERE we.weight > 0 AND COALESCE(we.is_skipped, 0) = 0
                    GROUP BY ws.workout_id
                ) weight_stats ON weight_stats.workout_id = w.id
                LEFT JOIN (
                    SELECT ws.workout_id,
                           SUM(CASE WHEN we.weight > 0 THEN we.reps * we.weight ELSE 0 END) AS total_volume
                    FROM workout_entries we
                    INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                    WHERE COALESCE(we.is_skipped, 0) = 0
                    GROUP BY ws.workout_id
                ) volume_stats ON volume_stats.workout_id = w.id
                WHERE w.ended_at IS NOT NULL$rangeClause
            )
            """.trimIndent(),
            rangeArgs
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val totalWorkouts = cursor.getInt(0)
                if (totalWorkouts == 0) return null

                val avgWeight = if (cursor.isNull(3)) null else cursor.getDouble(3)
                val maxWeight = if (cursor.isNull(4)) null else cursor.getDouble(4)
                val totalTrainingVolume = cursor.getDouble(14)
                val avgTrainingVolumePerWorkout = cursor.getDouble(15)
                val lastWorkoutAt = if (cursor.isNull(16)) null else cursor.getLong(16)
                val totalDurationSeconds = cursor.getLong(17)
                val totalSets = cursor.getInt(18)
                val totalReps = cursor.getInt(19)
                val firstWorkoutAt = if (cursor.isNull(20)) null else cursor.getLong(20)

                val cadence = calculateWorkoutCadence(db, "workouts w", rangeClause, rangeArgs, nowMillis, lastWorkoutAt)

                return WorkoutStats(
                    totalWorkouts = totalWorkouts,
                    avgDurationSeconds = cursor.getLong(1),
                    maxDurationSeconds = cursor.getLong(2),
                    avgWeightPerWorkout = avgWeight,
                    maxWeightPerWorkout = maxWeight,
                    avgWorkoutMovesPerWorkout = cursor.getDouble(5),
                    maxWorkoutMovesPerWorkout = cursor.getInt(6),
                    minWorkoutMovesPerWorkout = cursor.getInt(7),
                    avgMoveSetsPerWorkout = cursor.getDouble(8),
                    maxMoveSetsPerWorkout = cursor.getInt(9),
                    minMoveSetsPerWorkout = cursor.getInt(10),
                    avgUniqueMoves = cursor.getDouble(11),
                    minUniqueMoves = cursor.getInt(12),
                    maxUniqueMoves = cursor.getInt(13),
                    avgComposition = avgComposition,
                    totalTrainingVolume = totalTrainingVolume,
                    avgTrainingVolumePerWorkout = avgTrainingVolumePerWorkout,
                    daysSinceLastWorkout = cadence.daysSinceLastWorkout,
                    avgDaysBetweenWorkouts = cadence.avgDaysBetweenWorkouts,
                    totalDurationSeconds = totalDurationSeconds,
                    totalSets = totalSets,
                    totalReps = totalReps,
                    workoutsPerWeek = firstWorkoutAt?.let {
                        val spanDays = (nowMillis - it).coerceAtLeast(RegimeSchedule.DAY_MILLIS).toDouble() / RegimeSchedule.DAY_MILLIS
                        totalWorkouts * 7.0 / spanDays
                    }
                )
            }
            return null
        }
    }

    private fun getWorkoutStart(db: SQLiteDatabase, workoutId: Long): Long? {
        db.rawQuery(
            "SELECT started_at FROM workouts WHERE id = ?",
            arrayOf(workoutId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun getHiitTemplate(db: SQLiteDatabase, templateId: Long): HiitTemplate? {
        db.rawQuery(
            """
            SELECT id, name, warmup_seconds, cooldown_seconds, created_at
            FROM hiit_templates
            WHERE id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(templateId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) {
                HiitTemplate(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    warmupSeconds = cursor.getInt(2),
                    cooldownSeconds = cursor.getInt(3),
                    createdAtMillis = cursor.getLong(4)
                )
            } else {
                null
            }
        }
    }

    private fun normalizeHiitRounds(rounds: List<HiitTemplateRound>): List<HiitTemplateRound> {
        return rounds.mapIndexed { index, round ->
            round.copy(roundIndex = index + 1)
        }
    }

    private fun hiitTemplateExists(db: SQLiteDatabase, templateId: Long): Boolean {
        db.rawQuery(
            "SELECT 1 FROM hiit_templates WHERE id = ? LIMIT 1",
            arrayOf(templateId.toString())
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun hiitTemplateHasWorkouts(db: SQLiteDatabase, templateId: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM hiit_workouts WHERE template_id = ?)",
            arrayOf(templateId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    private fun findHiitTemplateIdByName(db: SQLiteDatabase, templateName: String): Long? {
        db.rawQuery(
            "SELECT id FROM hiit_templates WHERE name = ? COLLATE NOCASE LIMIT 1",
            arrayOf(templateName)
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun getHiitTemplateName(db: SQLiteDatabase, templateId: Long): String? {
        db.rawQuery(
            "SELECT name FROM hiit_templates WHERE id = ? LIMIT 1",
            arrayOf(templateId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun createNewWorkoutMove(db: SQLiteDatabase, workoutId: Long, moveId: Long): Long {
        val nextIndex = getNextMoveIndex(db, workoutId)
        val setValues = ContentValues().apply {
            put("workout_id", workoutId)
            put("move_id", moveId)
            put("move_index", nextIndex)
        }
        return db.insertOrThrow("workout_sets", null, setValues)
    }

    private fun getNextMoveIndex(db: SQLiteDatabase, workoutId: Long): Int {
        db.rawQuery(
            "SELECT COALESCE(MAX(move_index), 0) + 1 FROM workout_sets WHERE workout_id = ?",
            arrayOf(workoutId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 1
        }
    }

    private fun getNextSetNo(db: SQLiteDatabase, workoutSetId: Long): Int {
        db.rawQuery(
            "SELECT COALESCE(MAX(set_no), 0) + 1 FROM workout_entries WHERE workout_set_id = ?",
            arrayOf(workoutSetId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 1
        }
    }

    /**
     * A RIGHT effort joins the current set when the latest entry in the group is a lone
     * LEFT (its set_no has no RIGHT yet); otherwise (BOTH/LEFT, or no open LEFT) it
     * starts a new set. This pairs the auto-alternating L,R flow into single sets while
     * letting single-side / out-of-order logging degrade into separate sets.
     */
    private fun nextSetNoForSide(db: SQLiteDatabase, workoutSetId: Long, side: MoveSide): Int {
        if (side == MoveSide.RIGHT) {
            db.rawQuery(
                """
                SELECT set_no, side
                FROM workout_entries
                WHERE workout_set_id = ?
                ORDER BY set_no DESC, id DESC
                LIMIT 1
                """.trimIndent(),
                arrayOf(workoutSetId.toString())
            ).use { cursor ->
                if (cursor.moveToFirst() && cursor.getString(1) == MoveSide.LEFT.name) {
                    val latestSetNo = cursor.getInt(0)
                    if (!hasSideInSet(db, workoutSetId, latestSetNo, MoveSide.RIGHT)) {
                        return latestSetNo
                    }
                }
            }
        }
        return getNextSetNo(db, workoutSetId)
    }

    private fun hasSideInSet(db: SQLiteDatabase, workoutSetId: Long, setNo: Int, side: MoveSide): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM workout_entries WHERE workout_set_id = ? AND set_no = ? AND side = ?)",
            arrayOf(workoutSetId.toString(), setNo.toString(), side.name)
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    private fun normalizeTemplateEntries(entries: List<WorkoutTemplateEntry>): List<WorkoutTemplateEntry> {
        var moveIdx = 0
        var previousMoveId: Long? = null
        var setNo = 0
        return entries.map { entry ->
            if (previousMoveId == null || previousMoveId != entry.moveId) {
                moveIdx += 1
                setNo = 1
            } else {
                setNo += 1
            }
            previousMoveId = entry.moveId
            entry.copy(moveIdx = moveIdx, setNo = setNo)
        }
    }

    private fun templateExists(db: SQLiteDatabase, templateId: Long): Boolean {
        db.rawQuery(
            "SELECT 1 FROM workout_templates WHERE id = ? LIMIT 1",
            arrayOf(templateId.toString())
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun findTemplateIdByName(db: SQLiteDatabase, templateName: String): Long? {
        db.rawQuery(
            "SELECT id FROM workout_templates WHERE name = ? COLLATE NOCASE LIMIT 1",
            arrayOf(templateName)
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun getTemplateName(db: SQLiteDatabase, templateId: Long): String? {
        db.rawQuery(
            "SELECT name FROM workout_templates WHERE id = ? LIMIT 1",
            arrayOf(templateId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    // ── REST API helpers ─────────────────────────────────────────────────────────

    fun getWorkoutSummaryById(workoutId: Long): WorkoutSummary? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT w.id, w.started_at, COALESCE(w.ended_at, 0), COALESCE(w.duration_seconds, 0),
                COALESCE((SELECT COUNT(*) FROM workout_sets ws WHERE ws.workout_id = w.id), 0),
                COALESCE((
                    SELECT COUNT(*) FROM workout_entries we
                    INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                    WHERE ws.workout_id = w.id AND COALESCE(we.is_skipped, 0) = 0
                ), 0),
                COALESCE(w.updated_at, 0),
                w.avg_heart_rate_bpm,
                w.max_heart_rate_bpm
            FROM workouts w WHERE w.id = ?
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return WorkoutSummary(
                id = cursor.getLong(0),
                startedAtMillis = cursor.getLong(1),
                endedAtMillis = cursor.getLong(2),
                durationSeconds = cursor.getLong(3),
                moveCount = cursor.getInt(4),
                setCount = cursor.getInt(5),
                updatedAtMillis = cursor.getLong(6),
                avgHeartRateBpm = if (cursor.isNull(7)) null else cursor.getInt(7),
                maxHeartRateBpm = if (cursor.isNull(8)) null else cursor.getInt(8)
            )
        }
    }

    fun getHiitWorkoutSummaryById(workoutId: Long): HiitWorkoutSummary? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT h.id, h.started_at, COALESCE(h.ended_at, 0), COALESCE(h.duration_seconds, 0),
                   COALESCE(h.warmup_seconds, 0), COALESCE(h.cooldown_seconds, 0),
                   COALESCE(h.round_count, 0), COALESCE(h.total_activity_seconds, 0),
                   COALESCE(h.total_rest_seconds, 0), t.name, COALESCE(h.updated_at, 0),
                   h.avg_heart_rate_bpm, h.max_heart_rate_bpm
            FROM hiit_workouts h
            INNER JOIN hiit_templates t ON t.id = h.template_id
            WHERE h.id = ?
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return HiitWorkoutSummary(
                id = cursor.getLong(0),
                startedAtMillis = cursor.getLong(1),
                endedAtMillis = cursor.getLong(2),
                durationSeconds = cursor.getLong(3),
                warmupSeconds = cursor.getInt(4),
                cooldownSeconds = cursor.getInt(5),
                roundCount = cursor.getInt(6),
                totalActivitySeconds = cursor.getInt(7),
                totalRestSeconds = cursor.getInt(8),
                templateName = cursor.getString(9),
                updatedAtMillis = cursor.getLong(10),
                avgHeartRateBpm = if (cursor.isNull(11)) null else cursor.getInt(11),
                maxHeartRateBpm = if (cursor.isNull(12)) null else cursor.getInt(12)
            )
        }
    }

    fun getWorkoutHeartRateSamples(workoutId: Long): List<HeartRateSample> =
        loadHeartRateSamples(
            ownerColumn = "workout_id",
            ownerId = workoutId,
            table = "workout_heart_rate_samples"
        )

    fun getHiitWorkoutHeartRateSamples(workoutId: Long): List<HeartRateSample> =
        loadHeartRateSamples(
            ownerColumn = "workout_id",
            ownerId = workoutId,
            table = "hiit_workout_heart_rate_samples"
        )

    private fun loadHeartRateSamples(
        ownerColumn: String,
        ownerId: Long,
        table: String
    ): List<HeartRateSample> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<HeartRateSample>()
        db.rawQuery(
            "SELECT recorded_at, bpm FROM $table WHERE $ownerColumn = ? ORDER BY seq",
            arrayOf(ownerId.toString())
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

    private fun SQLiteDatabase.replaceHeartRateSamples(
        ownerColumn: String,
        ownerId: Long,
        table: String,
        samples: List<HeartRateSample>
    ) {
        delete(table, "$ownerColumn = ?", arrayOf(ownerId.toString()))
        samples.forEachIndexed { index, sample ->
            execSQL(
                "INSERT INTO $table ($ownerColumn, seq, recorded_at, bpm) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(ownerId, index, sample.recordedAtMillis, sample.bpm)
            )
        }
    }

    fun getHiitWorkoutPhasesDetailed(workoutId: Long): List<HiitWorkoutPhaseDetail> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT p.phase_index, p.phase_type, p.round_index, m.name, p.duration_seconds
            FROM hiit_workout_phases p
            LEFT JOIN moves m ON m.id = p.move_id
            WHERE p.hiit_workout_id = ?
            ORDER BY p.phase_index ASC
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            val phases = mutableListOf<HiitWorkoutPhaseDetail>()
            while (cursor.moveToNext()) {
                phases += HiitWorkoutPhaseDetail(
                    phaseIndex = cursor.getInt(0),
                    phaseType = try { HiitPhaseType.valueOf(cursor.getString(1)) } catch (_: Exception) { HiitPhaseType.WORK },
                    roundIndex = if (cursor.isNull(2)) null else cursor.getInt(2),
                    moveName = if (cursor.isNull(3)) null else cursor.getString(3),
                    durationSeconds = cursor.getInt(4)
                )
            }
            return phases
        }
    }

    fun workoutExistsByStartedAt(startedAtMillis: Long): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT 1 FROM workouts WHERE started_at = ? LIMIT 1",
            arrayOf(startedAtMillis.toString())
        ).use { return it.moveToFirst() }
    }

    fun hiitWorkoutExistsByStartedAt(startedAtMillis: Long): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT 1 FROM hiit_workouts WHERE started_at = ? LIMIT 1",
            arrayOf(startedAtMillis.toString())
        ).use { return it.moveToFirst() }
    }

    fun templateExistsByName(name: String): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT 1 FROM workout_templates WHERE name = ? COLLATE NOCASE LIMIT 1",
            arrayOf(name)
        ).use { return it.moveToFirst() }
    }

    fun hiitTemplateExistsByName(name: String): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT 1 FROM hiit_templates WHERE name = ? COLLATE NOCASE LIMIT 1",
            arrayOf(name)
        ).use { return it.moveToFirst() }
    }

    /** Finds an existing HIIT template by name (case-insensitive), or creates a minimal placeholder. */
    fun findOrCreateHiitTemplateByName(name: String): Long? {
        if (name.isBlank()) return null
        val db = dbHelper.writableDatabase
        db.rawQuery(
            "SELECT id FROM hiit_templates WHERE name = ? COLLATE NOCASE LIMIT 1",
            arrayOf(name)
        ).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0)
        }
        return try {
            db.insertOrThrow("hiit_templates", null, ContentValues().apply {
                put("name", name)
                put("warmup_seconds", 0)
                put("cooldown_seconds", 0)
                put("created_at", System.currentTimeMillis())
            })
        } catch (_: Exception) { null }
    }

    /** Inserts a workout with entries from remote data. Returns true on success. */
    fun insertWorkoutFromRemote(
        startedAt: Long,
        endedAt: Long,
        durationSeconds: Long,
        avgHeartRateBpm: Int?,
        maxHeartRateBpm: Int?,
        entries: List<RemoteWorkoutEntry>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long = 0
    ): Boolean {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        return try {
            val workoutId = db.insertOrThrow("workouts", null, ContentValues().apply {
                put("started_at", startedAt)
                put("ended_at", endedAt)
                put("duration_seconds", durationSeconds)
                if (avgHeartRateBpm != null) put("avg_heart_rate_bpm", avgHeartRateBpm) else putNull("avg_heart_rate_bpm")
                if (maxHeartRateBpm != null) put("max_heart_rate_bpm", maxHeartRateBpm) else putNull("max_heart_rate_bpm")
                put("updated_at", updatedAtMillis)
            })
            val setIdByMoveIdx = mutableMapOf<Int, Long>()
            entries.forEach { entry ->
                val moveId = moveIdByName[entry.moveName.lowercase()] ?: return@forEach
                val setId = setIdByMoveIdx.getOrPut(entry.moveIdx) {
                    db.insertOrThrow("workout_sets", null, ContentValues().apply {
                        put("workout_id", workoutId)
                        put("move_id", moveId)
                        put("move_index", entry.moveIdx)
                    })
                }
                db.insertOrThrow("workout_entries", null, ContentValues().apply {
                    put("workout_set_id", setId)
                    put("set_no", entry.setNo)
                    put("reps", entry.reps)
                    put("weight", entry.weight)
                    put("performed_at", entry.performedAt)
                    put("side", entry.side)
                    put("duration_seconds", entry.durationSeconds)
                })
            }
            db.setTransactionSuccessful()
            true
        } catch (_: Exception) {
            false
        } finally {
            db.endTransaction()
        }
    }

    /** Inserts a HIIT workout with phases from remote data. Returns true on success. */
    fun insertHiitWorkoutFromRemote(
        startedAt: Long,
        endedAt: Long,
        durationSeconds: Long,
        warmupSeconds: Int,
        cooldownSeconds: Int,
        roundCount: Int,
        totalActivitySeconds: Int,
        totalRestSeconds: Int,
        avgHeartRateBpm: Int?,
        maxHeartRateBpm: Int?,
        templateId: Long,
        phases: List<RemoteHiitPhase>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long = 0
    ): Boolean {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        return try {
            val workoutId = db.insertOrThrow("hiit_workouts", null, ContentValues().apply {
                put("template_id", templateId)
                put("started_at", startedAt)
                put("ended_at", endedAt)
                put("duration_seconds", durationSeconds)
                put("warmup_seconds", warmupSeconds)
                put("cooldown_seconds", cooldownSeconds)
                put("round_count", roundCount)
                put("total_activity_seconds", totalActivitySeconds)
                put("total_rest_seconds", totalRestSeconds)
                if (avgHeartRateBpm != null) put("avg_heart_rate_bpm", avgHeartRateBpm) else putNull("avg_heart_rate_bpm")
                if (maxHeartRateBpm != null) put("max_heart_rate_bpm", maxHeartRateBpm) else putNull("max_heart_rate_bpm")
                put("updated_at", updatedAtMillis)
            })
            phases.forEach { phase ->
                val moveId = phase.moveName?.let { moveIdByName[it.lowercase()] }
                db.insertOrThrow("hiit_workout_phases", null, ContentValues().apply {
                    put("hiit_workout_id", workoutId)
                    put("phase_index", phase.phaseIndex)
                    put("phase_type", phase.phaseType)
                    if (phase.roundIndex != null) put("round_index", phase.roundIndex)
                    if (moveId != null) put("move_id", moveId)
                    put("duration_seconds", phase.durationSeconds)
                })
            }
            db.setTransactionSuccessful()
            true
        } catch (_: Exception) {
            false
        } finally {
            db.endTransaction()
        }
    }

    /** Inserts a workout template from remote data if the name doesn't already exist. Returns true on success. */
    fun insertWorkoutTemplateFromRemote(
        name: String,
        createdAt: Long,
        entries: List<RemoteTemplateEntry>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long = 0
    ): Boolean {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        return try {
            val templateId = db.insertOrThrow("workout_templates", null, ContentValues().apply {
                put("name", name)
                put("created_at", createdAt)
                put("updated_at", updatedAtMillis)
            })
            entries.forEach { entry ->
                val moveId = moveIdByName[entry.moveName.lowercase()] ?: return@forEach
                db.insertOrThrow("workout_template_entries", null, ContentValues().apply {
                    put("template_id", templateId)
                    put("move_index", entry.moveIdx)
                    put("set_no", entry.setNo)
                    put("move_id", moveId)
                    put("reps", entry.reps)
                    put("weight", entry.weight)
                    put("duration_seconds", entry.durationSeconds)
                })
            }
            db.setTransactionSuccessful()
            true
        } catch (_: Exception) {
            false
        } finally {
            db.endTransaction()
        }
    }

    /** Inserts a HIIT template from remote data. Returns new templateId or null on failure. */
    fun insertHiitTemplateFromRemote(
        name: String,
        warmupSeconds: Int,
        cooldownSeconds: Int,
        createdAt: Long,
        rounds: List<RemoteHiitRound>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long = 0
    ): Long? {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        return try {
            val templateId = db.insertOrThrow("hiit_templates", null, ContentValues().apply {
                put("name", name)
                put("warmup_seconds", warmupSeconds)
                put("cooldown_seconds", cooldownSeconds)
                put("created_at", createdAt)
                put("updated_at", updatedAtMillis)
            })
            rounds.forEach { round ->
                val moveId = moveIdByName[round.moveName.lowercase()] ?: return@forEach
                db.insertOrThrow("hiit_template_rounds", null, ContentValues().apply {
                    put("template_id", templateId)
                    put("round_index", round.roundIndex)
                    put("move_id", moveId)
                    put("activity_seconds", round.activitySeconds)
                    put("rest_seconds", round.restSeconds)
                })
            }
            db.setTransactionSuccessful()
            templateId
        } catch (_: Exception) {
            null
        } finally {
            db.endTransaction()
        }
    }

    /** True while any workout or HIIT session is still open — sync must not run then. */
    fun hasOpenSession(): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT EXISTS(SELECT 1 FROM workouts WHERE ended_at IS NULL)
                OR EXISTS(SELECT 1 FROM hiit_workouts WHERE ended_at IS NULL)
                OR EXISTS(SELECT 1 FROM run_workouts WHERE ended_at IS NULL)
            """.trimIndent(),
            null
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    fun getWorkoutStartedAt(workoutId: Long): Long? =
        singleLong(dbHelper.readableDatabase, "SELECT started_at FROM workouts WHERE id = ?", workoutId)

    fun getHiitWorkoutStartedAt(workoutId: Long): Long? =
        singleLong(dbHelper.readableDatabase, "SELECT started_at FROM hiit_workouts WHERE id = ?", workoutId)

    fun findWorkoutIdByStartedAt(startedAt: Long): Long? =
        singleLong(dbHelper.readableDatabase, "SELECT id FROM workouts WHERE started_at = ?", startedAt)

    fun findHiitWorkoutIdByStartedAt(startedAt: Long): Long? =
        singleLong(dbHelper.readableDatabase, "SELECT id FROM hiit_workouts WHERE started_at = ?", startedAt)

    fun getWorkoutUpdatedAt(startedAt: Long): Long? =
        singleLong(dbHelper.readableDatabase, "SELECT updated_at FROM workouts WHERE started_at = ?", startedAt)

    fun getHiitWorkoutUpdatedAt(startedAt: Long): Long? =
        singleLong(dbHelper.readableDatabase, "SELECT updated_at FROM hiit_workouts WHERE started_at = ?", startedAt)

    fun getTemplateUpdatedAtByName(name: String): Long? {
        dbHelper.readableDatabase.rawQuery(
            "SELECT updated_at FROM workout_templates WHERE name = ? COLLATE NOCASE",
            arrayOf(name.trim())
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }

    fun getHiitTemplateUpdatedAtByName(name: String): Long? {
        dbHelper.readableDatabase.rawQuery(
            "SELECT updated_at FROM hiit_templates WHERE name = ? COLLATE NOCASE",
            arrayOf(name.trim())
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }

    /**
     * LWW replace of a synced workout: only applies when the remote copy is strictly
     * newer than the local one, and never touches a still-open local session. The
     * local row is deleted (children cascade) and reinserted from the remote payload
     * WITHOUT recording a tombstone — this is a replacement, not a user deletion.
     */
    fun replaceWorkoutFromRemote(
        startedAt: Long,
        endedAt: Long,
        durationSeconds: Long,
        avgHeartRateBpm: Int?,
        maxHeartRateBpm: Int?,
        entries: List<RemoteWorkoutEntry>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long
    ): Boolean {
        val db = dbHelper.writableDatabase
        val localId = findWorkoutIdByStartedAt(startedAt) ?: return false
        val localUpdatedAt = getWorkoutUpdatedAt(startedAt) ?: 0
        if (updatedAtMillis <= localUpdatedAt) return false
        if (!isWorkoutClosed(db, localId)) return false
        db.delete("workouts", "id = ?", arrayOf(localId.toString()))
        return insertWorkoutFromRemote(
            startedAt = startedAt,
            endedAt = endedAt,
            durationSeconds = durationSeconds,
            avgHeartRateBpm = avgHeartRateBpm,
            maxHeartRateBpm = maxHeartRateBpm,
            entries = entries,
            moveIdByName = moveIdByName,
            updatedAtMillis = updatedAtMillis
        )
    }

    private fun isWorkoutClosed(db: SQLiteDatabase, workoutId: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM workouts WHERE id = ? AND ended_at IS NOT NULL)",
            arrayOf(workoutId.toString())
        ).use { cursor -> return cursor.moveToFirst() && cursor.getInt(0) == 1 }
    }

    fun replaceHiitWorkoutFromRemote(
        startedAt: Long,
        endedAt: Long,
        durationSeconds: Long,
        warmupSeconds: Int,
        cooldownSeconds: Int,
        roundCount: Int,
        totalActivitySeconds: Int,
        totalRestSeconds: Int,
        avgHeartRateBpm: Int?,
        maxHeartRateBpm: Int?,
        templateId: Long,
        phases: List<RemoteHiitPhase>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long
    ): Boolean {
        val db = dbHelper.writableDatabase
        val localId = findHiitWorkoutIdByStartedAt(startedAt) ?: return false
        val localUpdatedAt = getHiitWorkoutUpdatedAt(startedAt) ?: 0
        if (updatedAtMillis <= localUpdatedAt) return false
        if (!isHiitWorkoutClosed(db, localId)) return false
        db.delete("hiit_workouts", "id = ?", arrayOf(localId.toString()))
        return insertHiitWorkoutFromRemote(
            startedAt, endedAt, durationSeconds, warmupSeconds, cooldownSeconds,
            roundCount, totalActivitySeconds, totalRestSeconds, avgHeartRateBpm, maxHeartRateBpm, templateId, phases,
            moveIdByName, updatedAtMillis
        )
    }

    private fun isHiitWorkoutClosed(db: SQLiteDatabase, workoutId: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM hiit_workouts WHERE id = ? AND ended_at IS NOT NULL)",
            arrayOf(workoutId.toString())
        ).use { cursor -> return cursor.moveToFirst() && cursor.getInt(0) == 1 }
    }

    fun replaceWorkoutTemplateFromRemote(
        name: String,
        createdAt: Long,
        entries: List<RemoteTemplateEntry>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long
    ): Boolean {
        val db = dbHelper.writableDatabase
        val localUpdatedAt = getTemplateUpdatedAtByName(name) ?: return false
        if (updatedAtMillis <= localUpdatedAt) return false
        db.delete("workout_templates", "name = ? COLLATE NOCASE", arrayOf(name.trim()))
        return insertWorkoutTemplateFromRemote(name, createdAt, entries, moveIdByName, updatedAtMillis)
    }

    fun replaceHiitTemplateFromRemote(
        name: String,
        warmupSeconds: Int,
        cooldownSeconds: Int,
        createdAt: Long,
        rounds: List<RemoteHiitRound>,
        moveIdByName: Map<String, Long>,
        updatedAtMillis: Long
    ): Boolean {
        val db = dbHelper.writableDatabase
        val localUpdatedAt = getHiitTemplateUpdatedAtByName(name) ?: return false
        if (updatedAtMillis <= localUpdatedAt) return false
        // hiit_workouts.template_id is ON DELETE RESTRICT: replace content in place
        // instead of delete+insert when workouts reference the template.
        val templateId = singleLongByName(db, "SELECT id FROM hiit_templates WHERE name = ? COLLATE NOCASE", name.trim())
            ?: return false
        db.update(
            "hiit_templates",
            ContentValues().apply {
                put("warmup_seconds", warmupSeconds)
                put("cooldown_seconds", cooldownSeconds)
                put("created_at", createdAt)
                put("updated_at", updatedAtMillis)
            },
            "id = ?",
            arrayOf(templateId.toString())
        )
        db.delete("hiit_template_rounds", "template_id = ?", arrayOf(templateId.toString()))
        rounds.forEach { round ->
            val moveId = moveIdByName[round.moveName.lowercase()] ?: return@forEach
            db.insert("hiit_template_rounds", null, ContentValues().apply {
                put("template_id", templateId)
                put("round_index", round.roundIndex)
                put("move_id", moveId)
                put("activity_seconds", round.activitySeconds)
                put("rest_seconds", round.restSeconds)
            })
        }
        return true
    }

    private fun singleLongByName(db: SQLiteDatabase, sql: String, name: String): Long? {
        db.rawQuery(sql, arrayOf(name)).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    // ── end REST API helpers ─────────────────────────────────────────────────────

    private data class WorkoutCadence(
        val daysSinceLastWorkout: Int?,
        val avgDaysBetweenWorkouts: Double?
    )

    /**
     * Cadence figures shared by getWorkoutStats and getHiitWorkoutStats, computed from
     * the ascending ended_at list of the in-range [workoutTable] rows. [workoutTable]
     * must carry the alias that [rangeClause] references ("workouts w" / "hiit_workouts h").
     */
    private fun calculateWorkoutCadence(
        db: SQLiteDatabase,
        workoutTable: String,
        rangeClause: String,
        rangeArgs: Array<String>,
        nowMillis: Long,
        lastWorkoutAt: Long?
    ): WorkoutCadence {
        val workoutEndTimes = mutableListOf<Long>()
        db.rawQuery(
            """
            SELECT ended_at
            FROM $workoutTable
            WHERE ended_at IS NOT NULL$rangeClause
            ORDER BY ended_at ASC
            """.trimIndent(),
            rangeArgs
        ).use { cursor ->
            while (cursor.moveToNext()) {
                workoutEndTimes += cursor.getLong(0)
            }
        }
        val daysSinceLastWorkout = lastWorkoutAt?.let {
            ((nowMillis - it).coerceAtLeast(0L) / RegimeSchedule.DAY_MILLIS).toInt()
        }
        val avgDaysBetweenWorkouts = if (workoutEndTimes.size >= 2) {
            workoutEndTimes.zipWithNext { previous, next ->
                (next - previous).coerceAtLeast(0L).toDouble() / RegimeSchedule.DAY_MILLIS
            }.average()
        } else {
            null
        }
        return WorkoutCadence(daysSinceLastWorkout, avgDaysBetweenWorkouts)
    }

    private fun dateRangeSql(dateRange: DateRange, nowMillis: Long): Pair<String, Array<String>> {
        val startMillis = dateRange.startMillis(nowMillis) ?: return "" to emptyArray<String>()
        return " AND w.ended_at >= ?" to arrayOf(startMillis.toString())
    }

    private fun dateRangeSqlForHiitEndedAt(dateRange: DateRange, nowMillis: Long): Pair<String, Array<String>> {
        val startMillis = dateRange.startMillis(nowMillis) ?: return "" to emptyArray<String>()
        return " AND h.ended_at >= ?" to arrayOf(startMillis.toString())
    }

    private fun shouldDeleteOriginalTemplate(templateId: Long?, conflictingId: Long?): Boolean {
        return templateId != null && conflictingId != null && templateId != conflictingId
    }

    private fun buildStartedAtRangeClause(
        startedAtMinInclusive: Long?,
        startedAtMaxExclusive: Long?,
        args: MutableList<String>
    ): String {
        val clauses = mutableListOf<String>()
        if (startedAtMinInclusive != null) {
            clauses += "started_at >= ?"
            args += startedAtMinInclusive.toString()
        }
        if (startedAtMaxExclusive != null) {
            clauses += "started_at < ?"
            args += startedAtMaxExclusive.toString()
        }
        return if (clauses.isEmpty()) "" else " AND ${clauses.joinToString(" AND ")}"
    }
}
