package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction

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
                    COALESCE(m.laterality, 'BILATERAL') as laterality,
                    COALESCE(m.weight_note, '') as weight_note,
                    COALESCE(m.tracking_mode, 'WEIGHT') as tracking_mode,
                    COALESCE(m.updated_at, 0) as updated_at, m.youtube_url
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
                val lateralityStr = cursor.getString(6)
                val weightNote = cursor.getString(7)
                val trackingModeStr = cursor.getString(8)
                items += MoveItem(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    isEnabled = cursor.getInt(2) == 1,
                    isUsed = cursor.getInt(3) == 1,
                    weightNote = weightNote,
                    movementHeight = try { MovementHeight.valueOf(heightStr) } catch (_: Exception) { MovementHeight.LOWER },
                    movementGroup = try { MovementGroup.valueOf(groupStr) } catch (_: Exception) { MovementGroup.LEGS },
                    laterality = try { Laterality.valueOf(lateralityStr) } catch (_: Exception) { Laterality.BILATERAL },
                    trackingMode = try { TrackingMode.valueOf(trackingModeStr) } catch (_: Exception) { TrackingMode.WEIGHT },
                    updatedAtMillis = cursor.getLong(9),
                    youtubeUrl = cursor.getString(10)
                )
            }
            return items
        }
    }

    fun addMove(
        name: String,
        movementHeight: MovementHeight = MovementHeight.LOWER,
        movementGroup: MovementGroup = MovementGroup.LEGS,
        weightNote: String = "",
        laterality: Laterality = Laterality.BILATERAL,
        trackingMode: TrackingMode = TrackingMode.WEIGHT,
        youtubeUrl: String? = null
    ): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val normalizedWeightNote = weightNote.trim()
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("uuid", MoveUuid.random())
                put("is_enabled", 1)
                put("movement_height", movementHeight.name)
                put("movement_group", movementGroup.name)
                youtubeUrl?.let { put("youtube_url", it) }
                put("weight_note", normalizedWeightNote)
                put("laterality", laterality.name)
                put("tracking_mode", trackingMode.name)
                put("updated_at", System.currentTimeMillis())
            }
            db.insertOrThrow("moves", null, values)
            MoveSaveResult.Saved
        } catch (_: SQLiteConstraintException) {
            // The unique name index is the only realistic constraint on this insert.
            MoveSaveResult.DuplicateName
        } catch (_: Exception) {
            MoveSaveResult.Failed
        }
    }

    fun updateMove(
        moveId: Long,
        name: String,
        movementHeight: MovementHeight = MovementHeight.LOWER,
        movementGroup: MovementGroup = MovementGroup.LEGS,
        weightNote: String = "",
        laterality: Laterality = Laterality.BILATERAL,
        trackingMode: TrackingMode = TrackingMode.WEIGHT,
        youtubeUrl: String? = null
    ): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val normalizedWeightNote = weightNote.trim()
        val db = dbHelper.writableDatabase
        val previous = currentLaterality(db, moveId)
        if (currentTrackingMode(db, moveId) != trackingMode && hasLoggedWorkoutSets(db, moveId)) {
            return MoveSaveResult.TrackingModeLocked
        }
        return try {
            db.beginTransaction()
            if (isNameTakenByOtherMove(db, normalized, moveId)) {
                return MoveSaveResult.DuplicateName
            }
            val values = ContentValues().apply {
                put("name", normalized)
                put("movement_height", movementHeight.name)
                put("movement_group", movementGroup.name)
                youtubeUrl?.let { put("youtube_url", it) }
                put("weight_note", normalizedWeightNote)
                put("laterality", laterality.name)
                put("tracking_mode", trackingMode.name)
                put("updated_at", System.currentTimeMillis())
            }
            db.update("moves", values, "id = ?", arrayOf(moveId.toString()))
            if (previous == Laterality.BILATERAL && laterality == Laterality.UNILATERAL) {
                splitBothEntriesIntoSides(db, moveId)
            }
            db.setTransactionSuccessful()
            MoveSaveResult.Saved
        } catch (_: SQLiteConstraintException) {
            // The only realistic constraint inside this transaction is the unique name
            // index (the history-split inserts copy rows read within the same transaction).
            MoveSaveResult.DuplicateName
        } catch (_: Exception) {
            MoveSaveResult.Failed
        } finally {
            if (db.inTransaction()) db.endTransaction()
        }
    }

    private fun isNameTakenByOtherMove(db: SQLiteDatabase, name: String, moveId: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM moves WHERE name = ? COLLATE NOCASE AND id != ?)",
            arrayOf(name, moveId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    private fun currentLaterality(db: SQLiteDatabase, moveId: Long): Laterality {
        db.rawQuery(
            "SELECT COALESCE(laterality, 'BILATERAL') FROM moves WHERE id = ?",
            arrayOf(moveId.toString())
        ).use { c ->
            return if (c.moveToFirst()) {
                try { Laterality.valueOf(c.getString(0)) } catch (_: Exception) { Laterality.BILATERAL }
            } else {
                Laterality.BILATERAL
            }
        }
    }

    private fun currentTrackingMode(db: SQLiteDatabase, moveId: Long): TrackingMode {
        db.rawQuery(
            "SELECT COALESCE(tracking_mode, 'WEIGHT') FROM moves WHERE id = ?",
            arrayOf(moveId.toString())
        ).use { c ->
            return if (c.moveToFirst()) {
                try { TrackingMode.valueOf(c.getString(0)) } catch (_: Exception) { TrackingMode.WEIGHT }
            } else {
                TrackingMode.WEIGHT
            }
        }
    }

    /**
     * For every BOTH entry of this move, relabel it LEFT and insert a matching RIGHT
     * sibling (same set_no/reps/weight/performed_at/duration_seconds). L and R share set_no so the set
     * count is unchanged; volume/reps for this move's history now reflect both sides.
     */
    private fun splitBothEntriesIntoSides(db: SQLiteDatabase, moveId: Long) {
        data class Row(val id: Long, val setId: Long, val setNo: Int, val reps: Int, val weight: Double, val performedAt: Long, val durationSeconds: Int)
        val rows = mutableListOf<Row>()
        db.rawQuery(
            """
            SELECT we.id, we.workout_set_id, we.set_no, we.reps, we.weight, we.performed_at, we.duration_seconds
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            WHERE ws.move_id = ? AND we.side = 'BOTH'
            """.trimIndent(),
            arrayOf(moveId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                rows += Row(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getDouble(4), c.getLong(5), c.getInt(6))
            }
        }
        rows.forEach { r ->
            db.update(
                "workout_entries",
                ContentValues().apply { put("side", MoveSide.LEFT.name) },
                "id = ?",
                arrayOf(r.id.toString())
            )
            db.insertOrThrow("workout_entries", null, ContentValues().apply {
                put("workout_set_id", r.setId)
                put("set_no", r.setNo)
                put("reps", r.reps)
                put("weight", r.weight)
                put("performed_at", r.performedAt)
                put("side", MoveSide.RIGHT.name)
                put("duration_seconds", r.durationSeconds)
            })
        }
    }

    fun setMoveEnabled(moveId: Long, enabled: Boolean) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("is_enabled", if (enabled) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        db.update("moves", values, "id = ?", arrayOf(moveId.toString()))
    }

    fun deleteMoveIfUnused(moveId: Long): MoveDeleteResult {
        val db = dbHelper.writableDatabase
        return try {
            db.transaction {
                if (isMoveReferencedAnywhere(this, moveId)) {
                    return@transaction MoveDeleteResult.UsedCannotDelete
                }
                val name = moveName(this, moveId)
                val uuid = moveUuid(this, moveId)
                val deleted = delete("moves", "id = ?", arrayOf(moveId.toString()))
                if (deleted > 0) {
                    when {
                        uuid != null -> SyncMeta.recordTombstone(this, SyncMeta.MOVE, uuid)
                        name != null -> SyncMeta.recordTombstone(this, SyncMeta.MOVE, SyncMeta.nameKey(name))
                    }
                    MoveDeleteResult.Deleted
                } else {
                    MoveDeleteResult.NotFound
                }
            }
        } catch (_: SQLiteConstraintException) {
            // A reference inserted concurrently (e.g. background REST pull) tripped an
            // ON DELETE RESTRICT foreign key.
            MoveDeleteResult.UsedCannotDelete
        }
    }

    private fun moveName(db: SQLiteDatabase, moveId: Long): String? {
        db.rawQuery("SELECT name FROM moves WHERE id = ?", arrayOf(moveId.toString())).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun moveUuid(db: SQLiteDatabase, moveId: Long): String? {
        db.rawQuery("SELECT uuid FROM moves WHERE id = ?", arrayOf(moveId.toString())).use { cursor ->
            return if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
    }

    fun getMoveIdByUuid(uuid: String): Long? {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT id FROM moves WHERE uuid = ? LIMIT 1", arrayOf(uuid)).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    /** uuid -> exact current name, for resolving entry move_uuid on import. */
    fun getMoveNamesByUuid(): Map<String, String> {
        val db = dbHelper.readableDatabase
        val result = mutableMapOf<String, String>()
        db.rawQuery("SELECT uuid, name FROM moves WHERE uuid IS NOT NULL", null).use { cursor ->
            while (cursor.moveToNext()) {
                result[cursor.getString(0)] = cursor.getString(1)
            }
        }
        return result
    }

    /** Normalized name -> uuid, for stamping entry move_uuid at export time. */
    fun getMoveUuidsByName(): Map<String, String> {
        val db = dbHelper.readableDatabase
        val result = mutableMapOf<String, String>()
        db.rawQuery("SELECT name, uuid FROM moves WHERE uuid IS NOT NULL", null).use { cursor ->
            while (cursor.moveToNext()) {
                result[SyncMeta.nameKey(cursor.getString(0))] = cursor.getString(1)
            }
        }
        return result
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
        isEnabled: Boolean = true,
        laterality: String = "BILATERAL",
        trackingMode: String = "WEIGHT",
        updatedAtMillis: Long = System.currentTimeMillis(),
        uuid: String? = null,
        youtubeUrl: String? = null
    ): Long? {
        val normalized = name.trim()
        if (normalized.isEmpty()) return null
        val existing = getMoveIdByName(normalized)
        if (existing != null) return null
        val db = dbHelper.writableDatabase
        return try {
            val values = ContentValues().apply {
                put("name", normalized)
                put("uuid", uuid ?: MoveUuid.derive(normalized))
                put("is_enabled", if (isEnabled) 1 else 0)
                put("movement_height", movementHeight)
                put("movement_group", movementGroup)
                youtubeUrl?.let { put("youtube_url", it) }
                put("weight_note", weightNote.trim())
                put("laterality", laterality)
                put("tracking_mode", trackingMode)
                put("updated_at", updatedAtMillis)
            }
            db.insertOrThrow("moves", null, values)
        } catch (_: SQLiteConstraintException) {
            // Lost a race with a concurrent insert of the same name — genuinely
            // "already existed". Unexpected failures propagate to the caller
            // (RestApiSyncService import paths run inside try/catch) instead of
            // being mislabeled as a duplicate.
            null
        }
    }

    /** LWW merge of a remote move: updates the existing row only when the remote is strictly newer. */
    fun applyRemoteMove(
        name: String,
        movementHeight: String,
        movementGroup: String,
        weightNote: String,
        isEnabled: Boolean,
        laterality: String,
        trackingMode: String,
        updatedAtMillis: Long,
        youtubeUrl: String? = null
    ): Boolean {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("movement_height", movementHeight)
            put("movement_group", movementGroup)
            youtubeUrl?.let { put("youtube_url", it) }
            put("weight_note", weightNote.trim())
            put("is_enabled", if (isEnabled) 1 else 0)
            put("laterality", laterality)
            put("tracking_mode", trackingMode)
            put("updated_at", updatedAtMillis)
        }
        val updated = db.update(
            "moves",
            values,
            "name = ? COLLATE NOCASE AND updated_at < ?",
            arrayOf(name.trim(), updatedAtMillis.toString())
        )
        return updated > 0
    }

    /**
     * v4 LWW merge keyed by uuid: applies attrs AND name (renames follow the uuid).
     * Returns false when the local copy is newer, the uuid is unknown, or the new
     * name collides with a different move (the rename loses, sync continues).
     */
    fun applyRemoteMoveByUuid(
        uuid: String,
        name: String,
        movementHeight: String,
        movementGroup: String,
        weightNote: String,
        isEnabled: Boolean,
        laterality: String,
        trackingMode: String,
        updatedAtMillis: Long,
        youtubeUrl: String? = null
    ): Boolean {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("name", name.trim())
            put("movement_height", movementHeight)
            put("movement_group", movementGroup)
            youtubeUrl?.let { put("youtube_url", it) }
            put("weight_note", weightNote.trim())
            put("is_enabled", if (isEnabled) 1 else 0)
            put("laterality", laterality)
            put("tracking_mode", trackingMode)
            put("updated_at", updatedAtMillis)
        }
        return try {
            db.update(
                "moves",
                values,
                "uuid = ? AND updated_at < ?",
                arrayOf(uuid, updatedAtMillis.toString())
            ) > 0
        } catch (_: SQLiteConstraintException) {
            false
        }
    }

    fun getMoveCount(): Int {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT COUNT(*) FROM moves", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    /** Narrow check: the move has logged workout data. Gates edits (e.g. tracking mode)
     * that would reinterpret existing entries — not sufficient as a delete guard. */
    private fun hasLoggedWorkoutSets(db: SQLiteDatabase, moveId: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM workout_sets WHERE move_id = ? LIMIT 1)",
            arrayOf(moveId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    /** Broad check covering every table with an ON DELETE RESTRICT FK to moves;
     * deleting a move referenced by any of them would throw SQLiteConstraintException. */
    private fun isMoveReferencedAnywhere(db: SQLiteDatabase, moveId: Long): Boolean {
        val arg = moveId.toString()
        db.rawQuery(
            """
            SELECT EXISTS(SELECT 1 FROM workout_sets WHERE move_id = ?)
                OR EXISTS(SELECT 1 FROM workout_template_entries WHERE move_id = ?)
                OR EXISTS(SELECT 1 FROM hiit_template_rounds WHERE move_id = ?)
                OR EXISTS(SELECT 1 FROM hiit_workout_phases WHERE move_id = ?)
            """.trimIndent(),
            arrayOf(arg, arg, arg, arg)
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }
}
