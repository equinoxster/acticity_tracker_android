package fi.okko.training_calculator.data

import android.database.sqlite.SQLiteDatabase

/** Sync-contract metadata: tombstone entities, key normalization, tombstone recording. */
object SyncMeta {
    const val MOVE = "move"
    const val WORKOUT_TEMPLATE = "workout_template"
    const val HIIT_TEMPLATE = "hiit_template"
    const val WORKOUT = "workout"
    const val HIIT_WORKOUT = "hiit_workout"
    const val REGIME_TEMPLATE = "regime_template"
    const val ACTIVE_REGIME = "active_regime"
    const val ACTIVE_REGIME_KEY = "active"
    const val BODY_WEIGHT = "body_weight"
    const val BLOOD_PRESSURE = "blood_pressure"
    const val BODY_GIRTH = "body_girth"
    const val RUN_WORKOUT = "run_workout"
    const val RUN_RECORD = "run_record"

    fun nameKey(name: String): String = name.trim().lowercase()
    fun startedAtKey(startedAtMillis: Long): String = startedAtMillis.toString()

    /** Records a deletion for sync; keeps the newest deleted_at on repeat deletes. */
    fun recordTombstone(
        db: SQLiteDatabase,
        entity: String,
        key: String,
        deletedAtMillis: Long = System.currentTimeMillis()
    ) {
        db.execSQL(
            """
            INSERT INTO sync_tombstones (entity, key, deleted_at) VALUES (?, ?, ?)
            ON CONFLICT(entity, key) DO UPDATE SET deleted_at = MAX(deleted_at, excluded.deleted_at)
            """.trimIndent(),
            arrayOf<Any>(entity, key, deletedAtMillis)
        )
    }

    /** Merges a remote tombstone locally (max deleted_at), without applying it. */
    fun mergeTombstone(db: SQLiteDatabase, entity: String, key: String, deletedAtMillis: Long) {
        recordTombstone(db, entity, key, deletedAtMillis)
    }

    /** True when a stored tombstone is strictly newer than [updatedAt] — the item stays deleted. */
    fun isTombstonedAfter(db: SQLiteDatabase, entity: String, key: String, updatedAt: Long): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM sync_tombstones WHERE entity = ? AND key = ? AND deleted_at > ?)",
            arrayOf(entity, key, updatedAt.toString())
        ).use { cursor -> return cursor.moveToFirst() && cursor.getInt(0) == 1 }
    }
}
