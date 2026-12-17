@file:Suppress("unused")

package fi.okko.training_calculator.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Xml
import androidx.core.database.sqlite.transaction
import fi.okko.training_calculator.data.TrainingDbHelper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.xmlpull.v1.XmlPullParser

@Suppress("unused")
class XmlBackupService(context: Context, private val dbHelper: TrainingDbHelper) {

    private val appContext = context.applicationContext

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
                    if (columnNames[index] == "youtube_url" && cursor.isNull(index)) continue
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
                    "col" -> {
                        currentColumnName = parser.getAttributeValue(null, "name")
                        if (currentColumnName == "youtube_url") currentRow?.put("youtube_url", "")
                    }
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
        // Known limitation: the pragma is connection-wide on the shared helper, so a
        // writer queued behind this transaction can briefly run before the finally
        // re-enables enforcement. Harmless for well-formed writes; the alternative
        // (app-level locking around every write) is not worth it.
        db.execSQL("PRAGMA foreign_keys=OFF")
        try {
            db.transaction {
                TABLES_DELETE_ORDER.forEach { table ->
                    db.delete(table, null, null)
                }
                // Restoring a backup is a local reset: stale tombstones must not delete
                // freshly restored rows on the next REST sync.
                db.delete("sync_tombstones", null, null)

                TABLES_INSERT_ORDER.forEach { table ->
                    tableRows[table].orEmpty().forEach { values ->
                        val typed = convertTypes(values, table)
                        db.insertOrThrow(table, null, typed)
                    }
                }
            }
        } finally {
            db.execSQL("PRAGMA foreign_keys=ON")
        }
    }

    private fun convertTypes(values: ContentValues, table: String): ContentValues {
        val converted = ContentValues()
        when (table) {
            "run_workouts" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("started_at", values.getAsString("started_at")?.toLongOrNull() ?: 0L)
                converted.put("ended_at", values.getAsString("ended_at")?.toLongOrNull())
                converted.put("activity_type", values.getAsString("activity_type") ?: "running")
                converted.put("route_tag", values.getAsString("route_tag") ?: "")
                converted.put("distance_m", values.getAsString("distance_m")?.toDoubleOrNull() ?: 0.0)
                converted.put("duration_s", values.getAsString("duration_s")?.toLongOrNull() ?: 0L)
                converted.put("avg_pace_s_per_km", values.getAsString("avg_pace_s_per_km")?.toDoubleOrNull())
                converted.put("max_speed_mps", values.getAsString("max_speed_mps")?.toDoubleOrNull() ?: 0.0)
                converted.put("splits_json", values.getAsString("splits_json") ?: "[]")
            }
            "run_points" -> {
                converted.put("run_id", values.getAsString("run_id")?.toLongOrNull())
                converted.put("seq", values.getAsString("seq")?.toLongOrNull() ?: 0L)
                converted.put("lat", values.getAsString("lat")?.toDoubleOrNull() ?: 0.0)
                converted.put("lon", values.getAsString("lon")?.toDoubleOrNull() ?: 0.0)
                converted.put("t", values.getAsString("t")?.toLongOrNull() ?: 0L)
            }
            "run_records" -> {
                converted.put("distance_km", values.getAsString("distance_km")?.toIntOrNull() ?: 0)
                converted.put("seconds", values.getAsString("seconds")?.toIntOrNull() ?: 0)
                converted.put("run_started_at", values.getAsString("run_started_at")?.toLongOrNull() ?: 0L)
                // updated_at deliberately omitted, same as body_weights.
            }
            "body_weights" -> {
                converted.put("date_key", values.getAsString("date_key") ?: "")
                converted.put("grams", values.getAsString("grams")?.toLongOrNull() ?: 0L)
                // updated_at deliberately omitted (defaults to 0), matching every other
                // table: a restore is a local reset, and the server re-wins on next sync.
            }
            "user_profile" -> {
                converted.put("id", 1L)
                converted.put("height_cm", values.getAsString("height_cm")?.toIntOrNull())
                // updated_at deliberately omitted, same as body_weights.
            }
            "blood_pressures" -> {
                converted.put("date", values.getAsString("date") ?: "")
                converted.put("slot", values.getAsString("slot") ?: "morning")
                converted.put("systolic", values.getAsString("systolic")?.toIntOrNull() ?: 0)
                converted.put("diastolic", values.getAsString("diastolic")?.toIntOrNull() ?: 0)
                converted.put("pulse", values.getAsString("pulse")?.toIntOrNull())
                // updated_at deliberately omitted, same as body_weights.
            }
            "body_girths" -> {
                converted.put("date", values.getAsString("date") ?: "")
                converted.put("kind", values.getAsString("kind") ?: "waist")
                converted.put("mm", values.getAsString("mm")?.toIntOrNull() ?: 0)
                // updated_at deliberately omitted, same as body_weights.
            }
            "moves" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                val moveName = values.getAsString("name") ?: ""
                converted.put("name", moveName)
                // Old backups predate uuids: derive the deterministic one.
                converted.put(
                    "uuid",
                    values.getAsString("uuid") ?: fi.okko.training_calculator.data.MoveUuid.derive(moveName)
                )
                converted.put("is_enabled", values.getAsString("is_enabled")?.toIntOrNull() ?: 1)
                converted.put("movement_height", values.getAsString("movement_height") ?: "LOWER")
                converted.put("movement_group", values.getAsString("movement_group") ?: "LEGS")
                converted.put("youtube_url", values.getAsString("youtube_url"))
                converted.put("weight_note", values.getAsString("weight_note") ?: "")
                converted.put("laterality", values.getAsString("laterality") ?: "BILATERAL")
                converted.put("tracking_mode", values.getAsString("tracking_mode") ?: "WEIGHT")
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
                converted.put("side", values.getAsString("side") ?: "BOTH")
                converted.put("duration_seconds", values.getAsString("duration_seconds")?.toIntOrNull() ?: 0)
                converted.put("is_skipped", values.getAsString("is_skipped")?.toIntOrNull() ?: 0)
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
                converted.put("duration_seconds", values.getAsString("duration_seconds")?.toIntOrNull() ?: 0)
            }

            "hiit_templates" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("name", values.getAsString("name") ?: "")
                converted.put("warmup_seconds", values.getAsString("warmup_seconds")?.toIntOrNull() ?: 0)
                converted.put("cooldown_seconds", values.getAsString("cooldown_seconds")?.toIntOrNull() ?: 0)
                converted.put("created_at", values.getAsString("created_at")?.toLongOrNull() ?: 0L)
            }

            "hiit_template_rounds" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("template_id", values.getAsString("template_id")?.toLongOrNull() ?: 0L)
                converted.put("round_index", values.getAsString("round_index")?.toIntOrNull() ?: 0)
                converted.put("move_id", values.getAsString("move_id")?.toLongOrNull() ?: 0L)
                converted.put("activity_seconds", values.getAsString("activity_seconds")?.toIntOrNull() ?: 0)
                converted.put("rest_seconds", values.getAsString("rest_seconds")?.toIntOrNull() ?: 0)
            }

            "hiit_workouts" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("template_id", values.getAsString("template_id")?.toLongOrNull() ?: 0L)
                converted.put("started_at", values.getAsString("started_at")?.toLongOrNull() ?: 0L)
                converted.put("ended_at", values.getAsString("ended_at")?.toLongOrNull())
                converted.put("duration_seconds", values.getAsString("duration_seconds")?.toLongOrNull())
                converted.put("warmup_seconds", values.getAsString("warmup_seconds")?.toIntOrNull() ?: 0)
                converted.put("cooldown_seconds", values.getAsString("cooldown_seconds")?.toIntOrNull() ?: 0)
                converted.put("round_count", values.getAsString("round_count")?.toIntOrNull() ?: 0)
                converted.put("total_activity_seconds", values.getAsString("total_activity_seconds")?.toIntOrNull() ?: 0)
                converted.put("total_rest_seconds", values.getAsString("total_rest_seconds")?.toIntOrNull() ?: 0)
            }

            "hiit_workout_phases" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("hiit_workout_id", values.getAsString("hiit_workout_id")?.toLongOrNull() ?: 0L)
                converted.put("phase_index", values.getAsString("phase_index")?.toIntOrNull() ?: 0)
                converted.put("phase_type", values.getAsString("phase_type") ?: "WARMUP")
                converted.put("round_index", values.getAsString("round_index")?.toIntOrNull())
                converted.put("move_id", values.getAsString("move_id")?.toLongOrNull())
                converted.put("duration_seconds", values.getAsString("duration_seconds")?.toIntOrNull() ?: 0)
            }

            "regime_templates" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("name", values.getAsString("name") ?: "")
                converted.put("total_loops", values.getAsString("total_loops")?.toIntOrNull() ?: 0)
                converted.put("loop_gap_days", values.getAsString("loop_gap_days")?.toIntOrNull() ?: 0)
                converted.put("created_at", values.getAsString("created_at")?.toLongOrNull() ?: 0L)
            }

            "regime_template_slots" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("regime_template_id", values.getAsString("regime_template_id")?.toLongOrNull() ?: 0L)
                converted.put("slot_index", values.getAsString("slot_index")?.toIntOrNull() ?: 0)
                converted.put("template_kind", values.getAsString("template_kind") ?: "STRENGTH")
                converted.put("template_id", values.getAsString("template_id")?.toLongOrNull() ?: 0L)
                converted.put("gap_days", values.getAsString("gap_days")?.toIntOrNull() ?: 0)
            }

            "active_regime" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("regime_template_id", values.getAsString("regime_template_id")?.toLongOrNull())
                converted.put("name", values.getAsString("name") ?: "")
                converted.put("total_loops", values.getAsString("total_loops")?.toIntOrNull() ?: 0)
                converted.put("loop_gap_days", values.getAsString("loop_gap_days")?.toIntOrNull() ?: 0)
                converted.put("started_at", values.getAsString("started_at")?.toLongOrNull() ?: 0L)
                converted.put("current_loop", values.getAsString("current_loop")?.toIntOrNull() ?: 0)
                converted.put("current_slot_index", values.getAsString("current_slot_index")?.toIntOrNull() ?: 0)
                converted.put("current_slot_due_at", values.getAsString("current_slot_due_at")?.toLongOrNull() ?: 0L)
                converted.put("status", values.getAsString("status") ?: "ACTIVE")
                // The armed in-progress fulfillment is transient session state: the session
                // that armed it cannot survive a restore, and an imported armed binding
                // would attach itself to whatever workout the user starts next and silently
                // advance the regime. Always restore it cleared.
                converted.putNull("in_progress_kind")
                converted.putNull("in_progress_label")
                converted.putNull("in_progress_template_id")
                converted.putNull("in_progress_workout_id")
                converted.putNull("in_progress_hiit_workout_id")
            }

            "active_regime_slots" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("active_regime_id", values.getAsString("active_regime_id")?.toLongOrNull() ?: 0L)
                converted.put("slot_index", values.getAsString("slot_index")?.toIntOrNull() ?: 0)
                converted.put("template_kind", values.getAsString("template_kind") ?: "STRENGTH")
                converted.put("template_id", values.getAsString("template_id")?.toLongOrNull())
                converted.put("template_name", values.getAsString("template_name") ?: "")
                converted.put("gap_days", values.getAsString("gap_days")?.toIntOrNull() ?: 0)
            }

            "regime_log" -> {
                converted.put("id", values.getAsString("id")?.toLongOrNull())
                converted.put("active_regime_id", values.getAsString("active_regime_id")?.toLongOrNull() ?: 0L)
                converted.put("loop_no", values.getAsString("loop_no")?.toIntOrNull() ?: 0)
                converted.put("slot_index", values.getAsString("slot_index")?.toIntOrNull() ?: 0)
                converted.put("fulfilled_kind", values.getAsString("fulfilled_kind") ?: "STRENGTH")
                converted.put("workout_id", values.getAsString("workout_id")?.toLongOrNull())
                converted.put("hiit_workout_id", values.getAsString("hiit_workout_id")?.toLongOrNull())
                converted.put("fulfilled_template_id", values.getAsString("fulfilled_template_id")?.toLongOrNull())
                converted.put("label", values.getAsString("label") ?: "")
                converted.put("completed_at", values.getAsString("completed_at")?.toLongOrNull() ?: 0L)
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
            "workout_template_entries",
            "hiit_templates",
            "hiit_template_rounds",
            "hiit_workouts",
            "hiit_workout_phases",
            "regime_templates",
            "regime_template_slots",
            "active_regime",
            "active_regime_slots",
            "regime_log",
            "body_weights",
            "user_profile",
            "blood_pressures",
            "body_girths",
            "run_workouts",
            "run_points",
            "run_records"
        )

        // Regime tables first: they reference workouts/templates (soft refs) and each other.
        private val TABLES_DELETE_ORDER = listOf(
            "regime_log",
            "active_regime_slots",
            "active_regime",
            "regime_template_slots",
            "regime_templates",
            "workout_entries",
            "workout_sets",
            "workouts",
            "workout_template_entries",
            "workout_templates",
            "hiit_workout_phases",
            "hiit_workouts",
            "hiit_template_rounds",
            "hiit_templates",
            "moves",
            "run_records",
            "run_points",
            "run_workouts",
            "body_weights",
            "body_girths",
            "blood_pressures",
            "user_profile"
        )

        private val TABLES_INSERT_ORDER = listOf(
            "moves",
            "workout_templates",
            "workout_template_entries",
            "hiit_templates",
            "hiit_template_rounds",
            "hiit_workouts",
            "hiit_workout_phases",
            "workouts",
            "workout_sets",
            "workout_entries",
            "regime_templates",
            "regime_template_slots",
            "active_regime",
            "active_regime_slots",
            "regime_log",
            "body_weights",
            "user_profile",
            "blood_pressures",
            "body_girths",
            "run_workouts",
            "run_points",
            "run_records"
        )
    }
}
