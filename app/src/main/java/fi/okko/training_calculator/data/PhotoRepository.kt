package fi.okko.training_calculator.data

import android.content.ContentValues

/** Local cache index for progression photos; the server list is the source of truth. */
class PhotoRepository(private val dbHelper: TrainingDbHelper) {

    fun insert(takenAtMillis: Long, fileName: String, serverId: Long?, pendingUpload: Boolean): Long {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            if (serverId != null) put("server_id", serverId) else putNull("server_id")
            put("taken_at", takenAtMillis)
            put("file_name", fileName)
            put("pending_upload", if (pendingUpload) 1 else 0)
        }
        return db.insertOrThrow("progress_photos", null, values)
    }

    fun list(): List<ProgressPhoto> = query("1=1")

    fun pendingUploads(): List<ProgressPhoto> = query("pending_upload = 1")

    fun markUploaded(localId: Long, serverId: Long) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("server_id", serverId)
            put("pending_upload", 0)
        }
        db.update("progress_photos", values, "local_id = ?", arrayOf(localId.toString()))
    }

    fun deleteByLocalId(localId: Long) {
        val db = dbHelper.writableDatabase
        db.delete("progress_photos", "local_id = ?", arrayOf(localId.toString()))
    }

    fun knownServerIds(): Set<Long> {
        val db = dbHelper.readableDatabase
        val result = mutableSetOf<Long>()
        db.rawQuery("SELECT server_id FROM progress_photos WHERE server_id IS NOT NULL", null).use { cursor ->
            while (cursor.moveToNext()) result += cursor.getLong(0)
        }
        return result
    }

    fun findByServerId(serverId: Long): ProgressPhoto? =
        query("server_id = ?", arrayOf(serverId.toString())).firstOrNull()

    private fun query(where: String, args: Array<String> = emptyArray()): List<ProgressPhoto> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<ProgressPhoto>()
        db.rawQuery(
            """
            SELECT local_id, server_id, taken_at, file_name, pending_upload
            FROM progress_photos WHERE $where ORDER BY taken_at DESC, local_id DESC
            """.trimIndent(),
            args
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += ProgressPhoto(
                    localId = cursor.getLong(0),
                    serverId = if (cursor.isNull(1)) null else cursor.getLong(1),
                    takenAtMillis = cursor.getLong(2),
                    fileName = cursor.getString(3),
                    pendingUpload = cursor.getInt(4) == 1
                )
            }
        }
        return result
    }
}
