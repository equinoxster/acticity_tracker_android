package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

class MoveRepository(private val dbHelper: TrainingDbHelper) {

    fun getMoves(includeDisabled: Boolean): List<MoveItem> {
        val db = dbHelper.readableDatabase
        val query = buildString {
            append(
                """
                SELECT m.id, m.name, m.is_enabled,
                    EXISTS(SELECT 1 FROM workout_sets ws WHERE ws.move_id = m.id) as is_used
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
                items += MoveItem(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    isEnabled = cursor.getInt(2) == 1,
                    isUsed = cursor.getInt(3) == 1
                )
            }
            return items
        }
    }

    fun addMove(name: String): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("is_enabled", 1)
            }
            db.insertOrThrow("moves", null, values)
            MoveSaveResult.Saved
        } catch (_: Exception) {
            MoveSaveResult.DuplicateName
        }
    }

    fun updateMove(moveId: Long, name: String): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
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

    private fun isMoveUsed(db: SQLiteDatabase, moveId: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM workout_sets WHERE move_id = ? LIMIT 1)",
            arrayOf(moveId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }
}

