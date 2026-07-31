package fi.okko.training_calculator.data

data class BloodPressureEntry(
    val dateKey: String,
    val slot: String,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int?,
    val updatedAtMillis: Long
)

/** Blood-pressure log: one reading per (YYYY-MM-DD date key, morning|evening slot). */
class BloodPressureRepository(private val dbHelper: TrainingDbHelper) {

    fun list(): List<BloodPressureEntry> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<BloodPressureEntry>()
        db.rawQuery(
            """
            SELECT date, slot, systolic, diastolic, pulse, updated_at FROM blood_pressures
            ORDER BY date, CASE slot WHEN 'morning' THEN 0 ELSE 1 END
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += BloodPressureEntry(
                    dateKey = cursor.getString(0),
                    slot = cursor.getString(1),
                    systolic = cursor.getInt(2),
                    diastolic = cursor.getInt(3),
                    pulse = if (cursor.isNull(4)) null else cursor.getInt(4),
                    updatedAtMillis = cursor.getLong(5)
                )
            }
        }
        return result
    }

    /** Inserts or overwrites the reading for (dateKey, slot), stamping updated_at now. */
    fun upsert(dateKey: String, slot: String, systolic: Int, diastolic: Int, pulse: Int?): Boolean {
        if (!isValid(dateKey, slot, systolic, diastolic, pulse)) return false
        write(dateKey, slot, systolic, diastolic, pulse, System.currentTimeMillis())
        return true
    }

    fun delete(dateKey: String, slot: String) {
        val db = dbHelper.writableDatabase
        val deleted = db.delete("blood_pressures", "date = ? AND slot = ?", arrayOf(dateKey, slot))
        if (deleted > 0) {
            SyncMeta.recordTombstone(db, SyncMeta.BLOOD_PRESSURE, "$dateKey|$slot")
        }
    }

    /** LWW merge of a remote reading: inserts when missing, overwrites only when strictly newer. */
    fun applyRemote(
        dateKey: String,
        slot: String,
        systolic: Int,
        diastolic: Int,
        pulse: Int?,
        updatedAtMillis: Long
    ): Boolean {
        if (!isValid(dateKey, slot, systolic, diastolic, pulse)) return false
        val db = dbHelper.writableDatabase
        val localUpdatedAt = db.rawQuery(
            "SELECT updated_at FROM blood_pressures WHERE date = ? AND slot = ?",
            arrayOf(dateKey, slot)
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (localUpdatedAt != null && updatedAtMillis <= localUpdatedAt) return false
        write(dateKey, slot, systolic, diastolic, pulse, updatedAtMillis)
        return true
    }

    private fun write(dateKey: String, slot: String, systolic: Int, diastolic: Int, pulse: Int?, updatedAt: Long) {
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO blood_pressures (date, slot, systolic, diastolic, pulse, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(date, slot) DO UPDATE SET
                systolic = excluded.systolic, diastolic = excluded.diastolic,
                pulse = excluded.pulse, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any?>(dateKey, slot, systolic, diastolic, pulse, updatedAt)
        )
    }

    private fun isValid(dateKey: String, slot: String, systolic: Int, diastolic: Int, pulse: Int?): Boolean =
        dateKey.isNotBlank() &&
            (slot == SLOT_MORNING || slot == SLOT_EVENING) &&
            systolic in 1..400 && diastolic in 1..400 &&
            (pulse == null || pulse in 1..400)

    companion object {
        const val SLOT_MORNING = "morning"
        const val SLOT_EVENING = "evening"
    }
}
