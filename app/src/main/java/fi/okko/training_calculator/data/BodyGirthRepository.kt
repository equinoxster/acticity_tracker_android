package fi.okko.training_calculator.data

data class BodyGirthEntry(
    val dateKey: String,
    val kind: String,
    val mm: Int,
    val updatedAtMillis: Long
)

/** Circumference log: one reading per (YYYY-MM-DD date key, waist|chest kind), integer mm. */
class BodyGirthRepository(private val dbHelper: TrainingDbHelper) {

    fun list(): List<BodyGirthEntry> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<BodyGirthEntry>()
        db.rawQuery(
            """
            SELECT date, kind, mm, updated_at FROM body_girths
            ORDER BY date, CASE kind WHEN 'waist' THEN 0 ELSE 1 END
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += BodyGirthEntry(
                    dateKey = cursor.getString(0),
                    kind = cursor.getString(1),
                    mm = cursor.getInt(2),
                    updatedAtMillis = cursor.getLong(3)
                )
            }
        }
        return result
    }

    /** Inserts or overwrites the reading for (dateKey, kind), stamping updated_at now. */
    fun upsert(dateKey: String, kind: String, mm: Int): Boolean {
        if (!isValid(dateKey, kind, mm)) return false
        write(dateKey, kind, mm, System.currentTimeMillis())
        return true
    }

    fun delete(dateKey: String, kind: String) {
        val db = dbHelper.writableDatabase
        val deleted = db.delete("body_girths", "date = ? AND kind = ?", arrayOf(dateKey, kind))
        if (deleted > 0) {
            SyncMeta.recordTombstone(db, SyncMeta.BODY_GIRTH, "$dateKey|$kind")
        }
    }

    /** LWW merge of a remote reading: inserts when missing, overwrites only when strictly newer. */
    fun applyRemote(dateKey: String, kind: String, mm: Int, updatedAtMillis: Long): Boolean {
        if (!isValid(dateKey, kind, mm)) return false
        val db = dbHelper.writableDatabase
        val localUpdatedAt = db.rawQuery(
            "SELECT updated_at FROM body_girths WHERE date = ? AND kind = ?",
            arrayOf(dateKey, kind)
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (localUpdatedAt != null && updatedAtMillis <= localUpdatedAt) return false
        write(dateKey, kind, mm, updatedAtMillis)
        return true
    }

    private fun write(dateKey: String, kind: String, mm: Int, updatedAt: Long) {
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO body_girths (date, kind, mm, updated_at) VALUES (?, ?, ?, ?)
            ON CONFLICT(date, kind) DO UPDATE SET mm = excluded.mm, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any>(dateKey, kind, mm, updatedAt)
        )
    }

    private fun isValid(dateKey: String, kind: String, mm: Int): Boolean =
        dateKey.isNotBlank() && (kind == KIND_WAIST || kind == KIND_CHEST) && mm in 100..3000

    companion object {
        const val KIND_WAIST = "waist"
        const val KIND_CHEST = "chest"
    }
}
