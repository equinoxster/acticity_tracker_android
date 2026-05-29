package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

class WorkoutRepository(private val dbHelper: TrainingDbHelper) {

    private fun calculateWorkoutComposition(db: SQLiteDatabase, workoutId: Long): MoveComposition? {
        db.rawQuery(
            """
            SELECT 
                COUNT(DISTINCT CASE WHEN m.movement_height = 'UPPER' THEN ws.move_id ELSE NULL END) as upper_count,
                COUNT(DISTINCT CASE WHEN m.movement_height = 'LOWER' THEN ws.move_id ELSE NULL END) as lower_count,
                COUNT(DISTINCT CASE WHEN m.movement_group = 'LEGS' THEN ws.move_id ELSE NULL END) as legs_count,
                COUNT(DISTINCT CASE WHEN m.movement_group = 'PUSH' THEN ws.move_id ELSE NULL END) as push_count,
                COUNT(DISTINCT CASE WHEN m.movement_group = 'PULL' THEN ws.move_id ELSE NULL END) as pull_count,
                COUNT(DISTINCT ws.move_id) as total_moves
            FROM workout_sets ws
            INNER JOIN moves m ON m.id = ws.move_id
            WHERE ws.workout_id = ?
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val totalMoves = cursor.getInt(5)
                if (totalMoves == 0) return null

                return MoveComposition(
                    upperPercentage = (cursor.getInt(0).toDouble() / totalMoves) * 100,
                    lowerPercentage = (cursor.getInt(1).toDouble() / totalMoves) * 100,
                    legsPercentage = (cursor.getInt(2).toDouble() / totalMoves) * 100,
                    pushPercentage = (cursor.getInt(3).toDouble() / totalMoves) * 100,
                    pullPercentage = (cursor.getInt(4).toDouble() / totalMoves) * 100
                )
            }
            return null
        }
    }

    fun startWorkout(startedAtMillis: Long = System.currentTimeMillis()): Long {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("started_at", startedAtMillis)
        }
        return db.insertOrThrow("workouts", null, values)
    }

    fun endWorkout(workoutId: Long) {
        val db = dbHelper.writableDatabase
        val startedAt = getWorkoutStart(db, workoutId) ?: return
        val endedAt = System.currentTimeMillis()
        val durationSeconds = ((endedAt - startedAt) / 1000L).coerceAtLeast(0)
        val values = ContentValues().apply {
            put("ended_at", endedAt)
            put("duration_seconds", durationSeconds)
        }
        db.update("workouts", values, "id = ?", arrayOf(workoutId.toString()))
    }

    fun addWorkoutEntry(
        workoutId: Long,
        moveId: Long,
        reps: Int,
        weight: Double,
        forceNewSet: Boolean = false
    ) {
        val db = dbHelper.writableDatabase
        val performedAt = System.currentTimeMillis()
        val last = getLastEntryInfoForWorkout(workoutId)
        val setId = if (!forceNewSet && last != null && last.moveId == moveId) {
            last.setId
        } else {
            createNewSet(db, workoutId, moveId)
        }

        val values = ContentValues().apply {
            put("workout_set_id", setId)
            put("reps", reps)
            put("weight", weight)
            put("performed_at", performedAt)
        }
        db.insertOrThrow("workout_entries", null, values)
    }

    fun getLastEntryInfoForWorkout(workoutId: Long): LastEntryInfo? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT ws.move_id, we.weight, ws.id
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
                    setId = cursor.getLong(2)
                )
            }
            return null
        }
    }

    fun getWorkoutStartMillis(workoutId: Long): Long? {
        val db = dbHelper.readableDatabase
        return getWorkoutStart(db, workoutId)
    }

    fun getWorkoutEntries(workoutId: Long): List<WorkoutEntryItem> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT ws.set_index, ws.move_id, m.name, we.reps, we.weight, we.performed_at
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            INNER JOIN moves m ON m.id = ws.move_id
            WHERE ws.workout_id = ?
            ORDER BY ws.set_index ASC, we.id ASC
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            val entries = mutableListOf<WorkoutEntryItem>()
            while (cursor.moveToNext()) {
                entries += WorkoutEntryItem(
                    setIndex = cursor.getInt(0),
                    moveId = cursor.getLong(1),
                    moveName = cursor.getString(2),
                    reps = cursor.getInt(3),
                    weight = cursor.getDouble(4),
                    performedAtMillis = cursor.getLong(5)
                )
            }
            return entries
        }
    }

    fun getWorkoutHistory(): List<WorkoutSummary> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT w.id,
                   w.started_at,
                   COALESCE(w.ended_at, 0),
                   COALESCE(w.duration_seconds, 0),
                   COALESCE((SELECT COUNT(*) FROM workout_sets ws WHERE ws.workout_id = w.id), 0),
                   COALESCE((
                     SELECT COUNT(*)
                     FROM workout_entries we
                     INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                     WHERE ws.workout_id = w.id
                   ), 0)
            FROM workouts w
            WHERE w.ended_at IS NOT NULL
            ORDER BY w.started_at DESC
            """.trimIndent(),
            null
        ).use { cursor ->
            val items = mutableListOf<WorkoutSummary>()
            while (cursor.moveToNext()) {
                val workoutId = cursor.getLong(0)
                val composition = calculateWorkoutComposition(db, workoutId)
                items += WorkoutSummary(
                    id = workoutId,
                    startedAtMillis = cursor.getLong(1),
                    endedAtMillis = cursor.getLong(2),
                    durationSeconds = cursor.getLong(3),
                    setCount = cursor.getInt(4),
                    entryCount = cursor.getInt(5),
                    composition = composition
                )
            }
            return items
        }
    }

    fun getMoveStats(): List<MoveStats> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT m.id,
                   m.name,
                   COALESCE((
                       SELECT COUNT(DISTINCT ws.workout_id)
                       FROM workout_sets ws
                       INNER JOIN workouts w ON w.id = ws.workout_id
                       WHERE ws.move_id = m.id AND w.ended_at IS NOT NULL
                   ), 0) AS workout_use_count,
                   COALESCE((
                       SELECT SUM(we.reps)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                       INNER JOIN workouts w ON w.id = ws.workout_id
                       WHERE ws.move_id = m.id AND w.ended_at IS NOT NULL
                   ), 0) AS total_reps,
                   (
                       SELECT MAX(we.weight)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                       INNER JOIN workouts w ON w.id = ws.workout_id
                       WHERE ws.move_id = m.id AND w.ended_at IS NOT NULL AND we.weight > 0
                   ) AS heaviest_weight,
                   (
                       SELECT MAX(we.reps * we.weight)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                       INNER JOIN workouts w ON w.id = ws.workout_id
                       WHERE ws.move_id = m.id AND w.ended_at IS NOT NULL AND we.weight > 0
                   ) AS max_load,
                   COALESCE((
                       SELECT COUNT(*)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                       INNER JOIN workouts w ON w.id = ws.workout_id
                       WHERE ws.move_id = m.id AND w.ended_at IS NOT NULL AND we.weight = 0
                   ), 0) AS bodyweight_entry_count
            FROM moves m
            WHERE EXISTS(
               SELECT 1
               FROM workout_sets ws
               INNER JOIN workouts w ON w.id = ws.workout_id
               WHERE ws.move_id = m.id AND w.ended_at IS NOT NULL
            )
            ORDER BY m.name COLLATE NOCASE ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            val stats = mutableListOf<MoveStats>()
            while (cursor.moveToNext()) {
                val heaviestWeight = if (cursor.isNull(4)) null else cursor.getDouble(4)
                val maxLoad = if (cursor.isNull(5)) null else cursor.getDouble(5)
                stats += MoveStats(
                    moveId = cursor.getLong(0),
                    moveName = cursor.getString(1),
                    usedInWorkoutsCount = cursor.getInt(2),
                    totalReps = cursor.getInt(3),
                    heaviestWeight = heaviestWeight,
                    maxLoadPerSet = maxLoad,
                    bodyweightEntryCount = cursor.getInt(6)
                )
            }
            return stats
        }
    }

    fun getMoveTrendPoints(): List<MoveTrendPoint> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT ws.move_id, we.performed_at, ws.set_index, we.reps, we.weight
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            INNER JOIN workouts w ON w.id = ws.workout_id
            WHERE w.ended_at IS NOT NULL
            ORDER BY ws.move_id ASC, we.performed_at ASC, we.id ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            val points = mutableListOf<MoveTrendPoint>()
            while (cursor.moveToNext()) {
                points += MoveTrendPoint(
                    moveId = cursor.getLong(0),
                    performedAtMillis = cursor.getLong(1),
                    setIndex = cursor.getInt(2),
                    reps = cursor.getInt(3),
                    weight = cursor.getDouble(4)
                )
            }
            return points
        }
    }

    fun getWorkoutTemplateEntries(workoutId: Long): List<WorkoutTemplateEntry> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT ws.move_id, m.name, we.reps, we.weight
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            INNER JOIN workouts w ON w.id = ws.workout_id
            INNER JOIN moves m ON m.id = ws.move_id
            WHERE ws.workout_id = ? AND w.ended_at IS NOT NULL
            ORDER BY ws.set_index ASC, we.id ASC
            """.trimIndent(),
            arrayOf(workoutId.toString())
        ).use { cursor ->
            val templateEntries = mutableListOf<WorkoutTemplateEntry>()
            var nextSetIndex = 1
            var previousMoveId: Long? = null
            while (cursor.moveToNext()) {
                val moveId = cursor.getLong(0)
                if (previousMoveId != null && previousMoveId != moveId) {
                    nextSetIndex += 1
                }
                templateEntries += WorkoutTemplateEntry(
                    setIndex = nextSetIndex,
                    moveId = moveId,
                    moveName = cursor.getString(1),
                    reps = cursor.getInt(2),
                    weight = cursor.getDouble(3)
                )
                previousMoveId = moveId
            }
            return templateEntries
        }
    }

    fun getTemplates(): List<WorkoutTemplate> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT id, name, created_at
            FROM workout_templates
            ORDER BY name COLLATE NOCASE ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            val templates = mutableListOf<WorkoutTemplate>()
            while (cursor.moveToNext()) {
                templates += WorkoutTemplate(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    createdAtMillis = cursor.getLong(2)
                )
            }
            return templates
        }
    }

    fun getTemplateEntries(templateId: Long): List<WorkoutTemplateEntry> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT wte.set_index, wte.move_id, m.name, wte.reps, wte.weight
            FROM workout_template_entries wte
            INNER JOIN moves m ON m.id = wte.move_id
            WHERE wte.template_id = ?
            ORDER BY wte.set_index ASC, wte.id ASC
            """.trimIndent(),
            arrayOf(templateId.toString())
        ).use { cursor ->
            val entries = mutableListOf<WorkoutTemplateEntry>()
            while (cursor.moveToNext()) {
                entries += WorkoutTemplateEntry(
                    setIndex = cursor.getInt(0),
                    moveId = cursor.getLong(1),
                    moveName = cursor.getString(2),
                    reps = cursor.getInt(3),
                    weight = cursor.getDouble(4)
                )
            }
            return entries
        }
    }

    fun saveWorkoutAsTemplate(workoutId: Long, templateName: String): Boolean {
        val name = templateName.trim()
        if (name.isEmpty()) return false

        val entries = getWorkoutTemplateEntries(workoutId)
        if (entries.isEmpty()) return false

        val db = dbHelper.writableDatabase
        db.beginTransaction()
        return try {
            val templateId = db.insertOrThrow(
                "workout_templates",
                null,
                ContentValues().apply {
                    put("name", name)
                    put("created_at", System.currentTimeMillis())
                }
            )

            entries.forEach { entry ->
                db.insertOrThrow(
                    "workout_template_entries",
                    null,
                    ContentValues().apply {
                        put("template_id", templateId)
                        put("set_index", entry.setIndex)
                        put("move_id", entry.moveId)
                        put("reps", entry.reps)
                        put("weight", entry.weight)
                    }
                )
            }

            db.setTransactionSuccessful()
            true
        } catch (_: Exception) {
            false
        } finally {
            db.endTransaction()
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

        val normalizedEntries = entries.mapIndexed { index, entry ->
            entry.copy(setIndex = index + 1)
        }

        val db = dbHelper.writableDatabase
        db.beginTransaction()
        return try {
            if (templateId != null && !templateExists(db, templateId)) {
                return TemplateUpsertResult.NotFound
            }

            val conflictingId = findTemplateIdByName(db, name)
            val hasConflict = conflictingId != null && conflictingId != templateId
            if (hasConflict && !overwriteOnNameConflict) {
                val conflictName = getTemplateName(db, conflictingId!!)
                return TemplateUpsertResult.NameConflict(conflictingId, conflictName ?: name)
            }

            val targetTemplateId = when {
                templateId == null && conflictingId == null -> {
                    db.insertOrThrow(
                        "workout_templates",
                        null,
                        ContentValues().apply {
                            put("name", name)
                            put("created_at", System.currentTimeMillis())
                        }
                    )
                }
                hasConflict -> conflictingId!!
                else -> templateId!!
            }

            db.update(
                "workout_templates",
                ContentValues().apply {
                    put("name", name)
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
                        put("set_index", entry.setIndex)
                        put("move_id", entry.moveId)
                        put("reps", entry.reps)
                        put("weight", entry.weight)
                    }
                )
            }

            if (templateId != null && templateId != targetTemplateId) {
                db.delete("workout_templates", "id = ?", arrayOf(templateId.toString()))
            }

            db.setTransactionSuccessful()
            TemplateUpsertResult.Saved(targetTemplateId)
        } catch (_: Exception) {
            TemplateUpsertResult.Failed
        } finally {
            db.endTransaction()
        }
    }

    fun deleteTemplate(templateId: Long): Boolean {
        val db = dbHelper.writableDatabase
        return db.delete("workout_templates", "id = ?", arrayOf(templateId.toString())) > 0
    }

    fun deleteWorkout(workoutId: Long): Boolean {
        val db = dbHelper.writableDatabase
        val deleted = db.delete("workouts", "id = ?", arrayOf(workoutId.toString()))
        return deleted > 0
    }

    fun getWorkoutStats(): WorkoutStats? {
        val db = dbHelper.readableDatabase

        // Calculate overall composition
        var avgComposition: MoveComposition? = null
        db.rawQuery(
            """
            SELECT 
                AVG(CAST(upper_count AS REAL) / total_moves * 100) as avg_upper,
                AVG(CAST(lower_count AS REAL) / total_moves * 100) as avg_lower,
                AVG(CAST(legs_count AS REAL) / total_moves * 100) as avg_legs,
                AVG(CAST(push_count AS REAL) / total_moves * 100) as avg_push,
                AVG(CAST(pull_count AS REAL) / total_moves * 100) as avg_pull
            FROM (
                SELECT 
                    w.id,
                    COUNT(DISTINCT CASE WHEN m.movement_height = 'UPPER' THEN ws.move_id ELSE NULL END) as upper_count,
                    COUNT(DISTINCT CASE WHEN m.movement_height = 'LOWER' THEN ws.move_id ELSE NULL END) as lower_count,
                    COUNT(DISTINCT CASE WHEN m.movement_group = 'LEGS' THEN ws.move_id ELSE NULL END) as legs_count,
                    COUNT(DISTINCT CASE WHEN m.movement_group = 'PUSH' THEN ws.move_id ELSE NULL END) as push_count,
                    COUNT(DISTINCT CASE WHEN m.movement_group = 'PULL' THEN ws.move_id ELSE NULL END) as pull_count,
                    COUNT(DISTINCT ws.move_id) as total_moves
                FROM workouts w
                INNER JOIN workout_sets ws ON ws.workout_id = w.id
                INNER JOIN moves m ON m.id = ws.move_id
                WHERE w.ended_at IS NOT NULL
                GROUP BY w.id
            )
            """.trimIndent(),
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                if (!cursor.isNull(0)) {
                    avgComposition = MoveComposition(
                        upperPercentage = cursor.getDouble(0),
                        lowerPercentage = cursor.getDouble(1),
                        legsPercentage = cursor.getDouble(2),
                        pushPercentage = cursor.getDouble(3),
                        pullPercentage = cursor.getDouble(4)
                    )
                }
            }
        }

        db.rawQuery(
            """
            SELECT COUNT(w.id) AS total_workouts,
                   COALESCE(AVG(w.duration_seconds), 0) AS avg_duration,
                   COALESCE(MAX(w.duration_seconds), 0) AS max_duration,
                   COALESCE(AVG(CASE WHEN we.weight > 0 THEN we.weight ELSE NULL END), NULL) AS avg_weight,
                   COALESCE(MAX(CASE WHEN we.weight > 0 THEN we.weight ELSE NULL END), NULL) AS max_weight,
                   COALESCE(AVG(set_counts.count), 0) AS avg_sets,
                   COALESCE(MAX(set_counts.count), 0) AS max_sets,
                   COALESCE(MIN(set_counts.count), 0) AS min_sets,
                   COALESCE(AVG(move_counts.count), 0) AS avg_unique_moves,
                   COALESCE(MIN(move_counts.count), 0) AS min_unique_moves,
                   COALESCE(MAX(move_counts.count), 0) AS max_unique_moves
            FROM workouts w
            LEFT JOIN workout_entries we ON we.workout_set_id IN (
                SELECT id FROM workout_sets WHERE workout_id = w.id
            )
            LEFT JOIN (
                SELECT ws.workout_id, COUNT(*) as count
                FROM workout_sets ws
                GROUP BY ws.workout_id
            ) set_counts ON set_counts.workout_id = w.id
            LEFT JOIN (
                SELECT ws.workout_id, COUNT(DISTINCT ws.move_id) as count
                FROM workout_sets ws
                GROUP BY ws.workout_id
            ) move_counts ON move_counts.workout_id = w.id
            WHERE w.ended_at IS NOT NULL
            """.trimIndent(),
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val totalWorkouts = cursor.getInt(0)
                if (totalWorkouts == 0) return null

                val avgWeight = if (cursor.isNull(3)) null else cursor.getDouble(3)
                val maxWeight = if (cursor.isNull(4)) null else cursor.getDouble(4)

                return WorkoutStats(
                    totalWorkouts = totalWorkouts,
                    avgDurationSeconds = cursor.getLong(1),
                    maxDurationSeconds = cursor.getLong(2),
                    avgWeightPerWorkout = avgWeight,
                    maxWeightPerWorkout = maxWeight,
                    avgSetsPerWorkout = cursor.getDouble(5),
                    maxSetsPerWorkout = cursor.getInt(6),
                    minSetsPerWorkout = cursor.getInt(7),
                    avgUniqueMoves = cursor.getDouble(8),
                    minUniqueMoves = cursor.getInt(9),
                    maxUniqueMoves = cursor.getInt(10),
                    avgComposition = avgComposition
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

    private fun createNewSet(db: SQLiteDatabase, workoutId: Long, moveId: Long): Long {
        val nextIndex = getNextSetIndex(db, workoutId)
        val setValues = ContentValues().apply {
            put("workout_id", workoutId)
            put("move_id", moveId)
            put("set_index", nextIndex)
        }
        return db.insertOrThrow("workout_sets", null, setValues)
    }

    private fun getNextSetIndex(db: SQLiteDatabase, workoutId: Long): Int {
        db.rawQuery(
            "SELECT COALESCE(MAX(set_index), 0) + 1 FROM workout_sets WHERE workout_id = ?",
            arrayOf(workoutId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 1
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
}
