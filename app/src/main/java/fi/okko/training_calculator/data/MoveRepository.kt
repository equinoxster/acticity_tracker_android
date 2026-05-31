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
                    EXISTS(SELECT 1 FROM workout_sets ws WHERE ws.move_id = m.id) as is_used,
                    COALESCE(m.movement_height, 'LOWER') as movement_height,
                    COALESCE(m.movement_group, 'LEGS') as movement_group,
                    COALESCE(m.weight_note, '') as weight_note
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
                val weightNote = cursor.getString(6)
                items += MoveItem(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    isEnabled = cursor.getInt(2) == 1,
                    isUsed = cursor.getInt(3) == 1,
                    weightNote = weightNote,
                    movementHeight = try { MovementHeight.valueOf(heightStr) } catch (_: Exception) { MovementHeight.LOWER },
                    movementGroup = try { MovementGroup.valueOf(groupStr) } catch (_: Exception) { MovementGroup.LEGS }
                )
            }
            return items
        }
    }

    fun addMove(
        name: String,
        movementHeight: MovementHeight = MovementHeight.LOWER,
        movementGroup: MovementGroup = MovementGroup.LEGS,
        weightNote: String = ""
    ): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val normalizedWeightNote = weightNote.trim()
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("is_enabled", 1)
                put("movement_height", movementHeight.name)
                put("movement_group", movementGroup.name)
                put("weight_note", normalizedWeightNote)
            }
            db.insertOrThrow("moves", null, values)
            MoveSaveResult.Saved
        } catch (_: Exception) {
            MoveSaveResult.DuplicateName
        }
    }

    fun updateMove(
        moveId: Long,
        name: String,
        movementHeight: MovementHeight = MovementHeight.LOWER,
        movementGroup: MovementGroup = MovementGroup.LEGS,
        weightNote: String = ""
    ): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val normalizedWeightNote = weightNote.trim()
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("movement_height", movementHeight.name)
                put("movement_group", movementGroup.name)
                put("weight_note", normalizedWeightNote)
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

    fun getMoveIdByName(name: String): Long? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT id FROM moves WHERE name = ? COLLATE NOCASE LIMIT 1",
            arrayOf(name)
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    /**
     * Inserts a move if no move with the same name (case-insensitive) already exists.
     * Returns the id of the newly inserted move, or null if it already existed.
     */
    fun addMoveIfNotExists(
        name: String,
        movementHeight: String = "LOWER",
        movementGroup: String = "LEGS",
        weightNote: String = "",
        isEnabled: Boolean = true
    ): Long? {
        val normalized = name.trim()
        if (normalized.isEmpty()) return null
        val existing = getMoveIdByName(normalized)
        if (existing != null) return null
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("is_enabled", if (isEnabled) 1 else 0)
                put("movement_height", movementHeight)
                put("movement_group", movementGroup)
                put("weight_note", weightNote.trim())
            }
            db.insertOrThrow("moves", null, values)
        } catch (_: Exception) {
            null
        }
    }

    fun getMoveCount(): Int {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT COUNT(*) FROM moves", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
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
}
