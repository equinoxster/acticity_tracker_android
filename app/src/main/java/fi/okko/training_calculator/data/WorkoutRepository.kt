package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

class WorkoutRepository(private val dbHelper: TrainingDbHelper) {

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
                items += WorkoutSummary(
                    id = cursor.getLong(0),
                    startedAtMillis = cursor.getLong(1),
                    endedAtMillis = cursor.getLong(2),
                    durationSeconds = cursor.getLong(3),
                    setCount = cursor.getInt(4),
                    entryCount = cursor.getInt(5)
                )
            }
            return items
        }
    }

    fun deleteWorkout(workoutId: Long): Boolean {
        val db = dbHelper.writableDatabase
        val deleted = db.delete("workouts", "id = ?", arrayOf(workoutId.toString()))
        return deleted > 0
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
}
