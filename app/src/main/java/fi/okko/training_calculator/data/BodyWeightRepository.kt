package fi.okko.training_calculator.data

/** Body-weight log: one entry per YYYY-MM-DD date key, weight stored as integer grams. */
class BodyWeightRepository(private val dbHelper: TrainingDbHelper) {

    fun list(): List<BodyWeightEntry> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<BodyWeightEntry>()
        db.rawQuery(
            "SELECT date_key, grams, updated_at FROM body_weights ORDER BY date_key",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += BodyWeightEntry(cursor.getString(0), cursor.getLong(1), cursor.getLong(2))
            }
        }
        return result
    }

    fun latest(): BodyWeightEntry? = list().lastOrNull()

    /** Inserts or overwrites the entry for [dateKey], stamping updated_at now. */
    fun upsert(dateKey: String, grams: Long): Boolean {
        if (dateKey.isBlank() || grams <= 0) return false
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO body_weights (date_key, grams, updated_at) VALUES (?, ?, ?)
            ON CONFLICT(date_key) DO UPDATE SET grams = excluded.grams, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any>(dateKey, grams, System.currentTimeMillis())
        )
        return true
    }

    fun delete(dateKey: String) {
        val db = dbHelper.writableDatabase
        val deleted = db.delete("body_weights", "date_key = ?", arrayOf(dateKey))
        if (deleted > 0) {
            SyncMeta.recordTombstone(db, SyncMeta.BODY_WEIGHT, dateKey)
        }
    }

    /** LWW merge of a remote entry: inserts when missing, overwrites only when strictly newer. */
    fun applyRemote(dateKey: String, grams: Long, updatedAtMillis: Long): Boolean {
        if (dateKey.isBlank() || grams <= 0) return false
        val db = dbHelper.writableDatabase
        val localUpdatedAt = db.rawQuery(
            "SELECT updated_at FROM body_weights WHERE date_key = ?",
            arrayOf(dateKey)
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (localUpdatedAt != null && updatedAtMillis <= localUpdatedAt) return false
        db.execSQL(
            """
            INSERT INTO body_weights (date_key, grams, updated_at) VALUES (?, ?, ?)
            ON CONFLICT(date_key) DO UPDATE SET grams = excluded.grams, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any>(dateKey, grams, updatedAtMillis)
        )
        return true
    }
}
