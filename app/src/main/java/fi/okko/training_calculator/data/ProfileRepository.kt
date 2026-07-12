package fi.okko.training_calculator.data

data class UserProfile(val heightCm: Int?, val updatedAtMillis: Long)

/** Single-row user profile (currently just height in cm). No tombstones: null height = cleared. */
class ProfileRepository(private val dbHelper: TrainingDbHelper) {

    fun getProfile(): UserProfile? {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT height_cm, updated_at FROM user_profile WHERE id = 1", null).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val height = if (cursor.isNull(0)) null else cursor.getInt(0)
            return UserProfile(height, cursor.getLong(1))
        }
    }

    /** Sets (or clears, with null) the current height, stamping updated_at now. */
    fun setHeightCm(heightCm: Int?) {
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO user_profile (id, height_cm, updated_at) VALUES (1, ?, ?)
            ON CONFLICT(id) DO UPDATE SET height_cm = excluded.height_cm, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any?>(heightCm, System.currentTimeMillis())
        )
    }

    /** LWW merge of the remote profile: applies only when strictly newer than the local row. */
    fun applyRemote(heightCm: Int?, updatedAtMillis: Long): Boolean {
        val local = getProfile()
        if (local != null && updatedAtMillis <= local.updatedAtMillis) return false
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO user_profile (id, height_cm, updated_at) VALUES (1, ?, ?)
            ON CONFLICT(id) DO UPDATE SET height_cm = excluded.height_cm, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any?>(heightCm, updatedAtMillis)
        )
        return true
    }
}
