package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

class TrainingRepository(private val dbHelper: TrainingDbHelper) {

    fun getMoves(includeDisabled: Boolean): List<MoveItem> {
        val db = dbHelper.readableDatabase
        val query = buildString {
            append(
                """
                SELECT m.id, m.name, m.is_enabled,
                    EXISTS(SELECT 1 FROM workout_sets ws WHERE ws.move_id = m.id) as is_used,
                    COALESCE(m.movement_height, 'LOWER') as movement_height,
                    COALESCE(m.movement_group, 'LEGS') as movement_group
                FROM moves m
                """.trimIndent()
            )
            if (!includeDisabled) {
                append(" WHERE m.is_enabled = 1")
            }
            append(" ORDER BY m.name COLLATE NOCASE ASC")
        }

        db.rawQuery(query, null).use { cursor ->
            val items = mutableListOf<MoveItem>()
            while (cursor.moveToNext()) {
                val heightStr = cursor.getString(4)
                val groupStr = cursor.getString(5)
                items += MoveItem(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    isEnabled = cursor.getInt(2) == 1,
                    isUsed = cursor.getInt(3) == 1,
                    movementHeight = try { MovementHeight.valueOf(heightStr) } catch (_: Exception) { MovementHeight.LOWER },
                    movementGroup = try { MovementGroup.valueOf(groupStr) } catch (_: Exception) { MovementGroup.LEGS }
                )
            }
            return items
        }
    }

    fun addMove(name: String, movementHeight: MovementHeight = MovementHeight.LOWER, movementGroup: MovementGroup = MovementGroup.LEGS): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("is_enabled", 1)
                put("movement_height", movementHeight.name)
                put("movement_group", movementGroup.name)
            }
            db.insertOrThrow("moves", null, values)
            MoveSaveResult.Saved
        } catch (_: Exception) {
            MoveSaveResult.DuplicateName
        }
    }

    fun updateMove(moveId: Long, name: String, movementHeight: MovementHeight = MovementHeight.LOWER, movementGroup: MovementGroup = MovementGroup.LEGS): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("movement_height", movementHeight.name)
                put("movement_group", movementGroup.name)
            }
            db.update("moves", values, "id = ?", arrayOf(moveId.toString()))
            MoveSaveResult.Saved
        } catch (_: Exception) {
            MoveSaveResult.DuplicateName
        }
    }

    fun setMoveEnabled(moveId: Long, enabled: Boolean) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("is_enabled", if (enabled) 1 else 0)
        }
        db.update("moves", values, "id = ?", arrayOf(moveId.toString()))
    }

    fun deleteMoveIfUnused(moveId: Long): MoveDeleteResult {
        val db = dbHelper.writableDatabase
        if (isMoveUsed(db, moveId)) {
            return MoveDeleteResult.UsedCannotDelete
        }
        val deleted = db.delete("moves", "id = ?", arrayOf(moveId.toString()))
        return if (deleted > 0) MoveDeleteResult.Deleted else MoveDeleteResult.NotFound
    }

    fun startWorkout(): Long {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("started_at", System.currentTimeMillis())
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

    fun addWorkoutEntry(workoutId: Long, moveId: Long, reps: Int, weight: Double) {
        val db = dbHelper.writableDatabase
        val performedAt = System.currentTimeMillis()
        val last = getLastEntryInfoForWorkout(workoutId)
        val setId = if (last != null && last.moveId == moveId) {
            last.setId
        } else {
            createNewWorkoutMove(db, workoutId, moveId)
        }
        val setNo = getNextSetNo(db, setId)

        val values = ContentValues().apply {
            put("workout_set_id", setId)
            put("set_no", setNo)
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
            SELECT ws.move_index, we.set_no, ws.move_id, m.name, we.reps, we.weight, we.performed_at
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
                    moveIdx = cursor.getInt(0),
                    setNo = cursor.getInt(1),
                    moveId = cursor.getLong(2),
                    moveName = cursor.getString(3),
                    reps = cursor.getInt(4),
                    weight = cursor.getDouble(5),
                    performedAtMillis = cursor.getLong(6)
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
                items += WorkoutSummary(
                    id = cursor.getLong(0),
                    startedAtMillis = cursor.getLong(1),
                    endedAtMillis = cursor.getLong(2),
                    durationSeconds = cursor.getLong(3),
                    moveCount = cursor.getInt(4),
                    setCount = cursor.getInt(5)
                )
            }
            return items
        }
    }

    private fun isMoveUsed(db: SQLiteDatabase, moveId: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM workout_sets WHERE move_id = ? LIMIT 1)",
            arrayOf(moveId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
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
}

