package fi.okko.training_calculator.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Xml
import fi.okko.training_calculator.data.TrainingDbHelper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.xmlpull.v1.XmlPullParser

class XmlBackupService(context: Context) {

    private val appContext = context.applicationContext
    private val dbHelper = TrainingDbHelper(context.applicationContext)

    fun exportToUri(uri: Uri): Result<Unit> = runCatching {
        val resolver = appContext.contentResolver
        resolver.openOutputStream(uri)?.use { stream ->
            writeBackup(stream)
        } ?: throw IOException("Unable to open output stream.")
    }

    fun exportToBytes(): Result<ByteArray> = runCatching {
        val out = ByteArrayOutputStream()
        writeBackup(out)
        out.toByteArray()
    }

    fun importFromUri(uri: Uri): Result<Unit> = runCatching {
        val resolver = appContext.contentResolver
        val parsedRows = resolver.openInputStream(uri)?.use { stream ->
            parseBackup(stream)
        } ?: throw IOException("Unable to open input stream.")

        overwriteAllData(parsedRows)
    }

    fun importFromBytes(bytes: ByteArray): Result<Unit> = runCatching {
        val parsedRows = ByteArrayInputStream(bytes).use { input ->
            parseBackup(input)
        }
        overwriteAllData(parsedRows)
    }

    private fun writeBackup(stream: OutputStream) {
        val serializer = Xml.newSerializer()
        serializer.setOutput(stream, "UTF-8")
        serializer.startDocument("UTF-8", true)
        serializer.startTag(null, "backup")
        serializer.attribute(null, "version", "1")
        serializer.attribute(null, "exported_at", System.currentTimeMillis().toString())

        val db = dbHelper.readableDatabase
        TABLES_FOR_BACKUP.forEach { tableName ->
            writeTable(serializer = serializer, db = db, tableName = tableName)
        }

        serializer.endTag(null, "backup")
        serializer.endDocument()
    }

    private fun writeTable(
        serializer: org.xmlpull.v1.XmlSerializer,
        db: SQLiteDatabase,
        tableName: String
    ) {
        serializer.startTag(null, "table")
        serializer.attribute(null, "name", tableName)

        db.rawQuery("SELECT * FROM $tableName", null).use { cursor ->
            val columnNames = cursor.columnNames
            while (cursor.moveToNext()) {
                serializer.startTag(null, "row")
                for (index in columnNames.indices) {
                    serializer.startTag(null, "col")
                    serializer.attribute(null, "name", columnNames[index])
                    val value = cursor.getString(index) ?: ""
                    serializer.text(value)
                    serializer.endTag(null, "col")
                }
                serializer.endTag(null, "row")
            }
        }

        serializer.endTag(null, "table")
    }

    private fun parseBackup(parser: XmlPullParser): Map<String, List<ContentValues>> {
        val tableRows = mutableMapOf<String, MutableList<ContentValues>>()
        var currentTableName: String? = null
        var currentRow: ContentValues? = null
        var currentColumnName: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "table" -> {
                        currentTableName = parser.getAttributeValue(null, "name")
                        if (currentTableName != null && !tableRows.containsKey(currentTableName)) {
                            tableRows[currentTableName] = mutableListOf()
                        }
                    }

                    "row" -> currentRow = ContentValues()
                    "col" -> currentColumnName = parser.getAttributeValue(null, "name")
                }

                XmlPullParser.TEXT -> {
                    val row = currentRow
                    val colName = currentColumnName
                    if (row != null && colName != null) {
                        row.put(colName, parser.text)
                    }
                }

                XmlPullParser.END_TAG -> when (parser.name) {
                    "col" -> currentColumnName = null
                    "row" -> {
                        val tableName = currentTableName
                        val row = currentRow
                        if (tableName != null && row != null) {
                            tableRows.getOrPut(tableName) { mutableListOf() }.add(row)
                        }
                        currentRow = null
                    }

                    "table" -> currentTableName = null
                }
            }
            eventType = parser.next()
        }

        return tableRows
    }

    private fun parseBackup(inputStream: InputStream): Map<String, List<ContentValues>> {
        val parser = Xml.newPullParser()
        parser.setInput(inputStream, "UTF-8")
        return parseBackup(parser)
    }

    private fun overwriteAllData(tableRows: Map<String, List<ContentValues>>) {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("PRAGMA foreign_keys=OFF")

            TABLES_DELETE_ORDER.forEach { table ->
                db.delete(table, null, null)
            }

            TABLES_INSERT_ORDER.forEach { table ->
                tableRows[table].orEmpty().forEach { values ->
                    val typed = convertTypes(values, table)
                    db.insertOrThrow(table, null, typed)
                }
            }

            db.execSQL("PRAGMA foreign_keys=ON")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            db.execSQL("PRAGMA foreign_keys=ON")
        }
    }

    private fun convertTypes(values: ContentValues, table: String): ContentValues {
        val converted = ContentValues()
        when (table) {
            "moves" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("name", values.getAsString("name") ?: "")
                converted.put("is_enabled", values.getAsString("is_enabled")?.toIntOrNull() ?: 1)
                converted.put("movement_height", values.getAsString("movement_height") ?: "LOWER")
                converted.put("movement_group", values.getAsString("movement_group") ?: "LEGS")
            }

            "workouts" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("started_at", values.getAsString("started_at")?.toLongOrNull() ?: 0L)
                converted.put("ended_at", values.getAsString("ended_at")?.toLongOrNull())
                converted.put("duration_seconds", values.getAsString("duration_seconds")?.toLongOrNull())
            }

            "workout_sets" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("workout_id", values.getAsString("workout_id")?.toLongOrNull() ?: 0L)
                converted.put("move_id", values.getAsString("move_id")?.toLongOrNull() ?: 0L)
                converted.put("move_index", values.getAsString("move_index")?.toIntOrNull() ?: 0)
            }

            "workout_entries" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("workout_set_id", values.getAsString("workout_set_id")?.toLongOrNull() ?: 0L)
                converted.put("set_no", values.getAsString("set_no")?.toIntOrNull() ?: 0)
                converted.put("reps", values.getAsString("reps")?.toIntOrNull() ?: 0)
                converted.put("weight", values.getAsString("weight")?.toDoubleOrNull() ?: 0.0)
                converted.put("performed_at", values.getAsString("performed_at")?.toLongOrNull() ?: 0L)
            }

            "workout_templates" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("name", values.getAsString("name") ?: "")
                converted.put("created_at", values.getAsString("created_at")?.toLongOrNull() ?: 0L)
            }

            "workout_template_entries" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("template_id", values.getAsString("template_id")?.toLongOrNull() ?: 0L)
                converted.put("move_index", values.getAsString("move_index")?.toIntOrNull() ?: 0)
                converted.put("set_no", values.getAsString("set_no")?.toIntOrNull() ?: 0)
                converted.put("move_id", values.getAsString("move_id")?.toLongOrNull() ?: 0L)
                converted.put("reps", values.getAsString("reps")?.toIntOrNull() ?: 0)
                converted.put("weight", values.getAsString("weight")?.toDoubleOrNull() ?: 0.0)
            }
        }
        return converted
    }

    companion object {
        private val TABLES_FOR_BACKUP = listOf(
            "moves",
            "workouts",
            "workout_sets",
            "workout_entries",
            "workout_templates",
            "workout_template_entries"
        )

        private val TABLES_DELETE_ORDER = listOf(
            "workout_entries",
            "workout_sets",
            "workouts",
            "workout_template_entries",
            "workout_templates",
            "moves"
        )

        private val TABLES_INSERT_ORDER = listOf(
            "moves",
            "workout_templates",
            "workout_template_entries",
            "workouts",
            "workout_sets",
            "workout_entries"
        )
    }
}
