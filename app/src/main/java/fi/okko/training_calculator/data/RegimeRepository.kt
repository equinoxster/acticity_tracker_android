package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction

/**
 * Persistence + scheduling orchestration for regimes.
 *
 * Two levels, mirroring templates vs workouts:
 *  - regime templates: reusable definitions (name, ordered slots, loops, loop gap).
 *  - active regime: the single running instance, snapshotting a template at start time.
 *
 * Pure due-date math lives in [RegimeSchedule]; this class only reads/writes SQLite.
 */
class RegimeRepository(private val dbHelper: TrainingDbHelper) {

    // ---- Regime template CRUD ----

    fun getRegimeTemplates(): List<RegimeTemplate> {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT id, name, total_loops, loop_gap_days, created_at
            FROM regime_templates
            ORDER BY name COLLATE NOCASE ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            val templates = mutableListOf<RegimeTemplate>()
            while (cursor.moveToNext()) {
                templates += RegimeTemplate(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    totalLoops = cursor.getInt(2),
                    loopGapDays = cursor.getInt(3),
                    createdAtMillis = cursor.getLong(4)
                )
            }
            return templates
        }
    }

    fun getRegimeTemplateItem(id: Long): RegimeTemplateItem? {
        val db = dbHelper.readableDatabase
        val template = db.rawQuery(
            """
            SELECT id, name, total_loops, loop_gap_days, created_at
            FROM regime_templates WHERE id = ?
            """.trimIndent(),
            arrayOf(id.toString())
        ).use { cursor ->
            if (!cursor.moveToNext()) return null
            RegimeTemplate(
                id = cursor.getLong(0),
                name = cursor.getString(1),
                totalLoops = cursor.getInt(2),
                loopGapDays = cursor.getInt(3),
                createdAtMillis = cursor.getLong(4)
            )
        }
        val slots = db.rawQuery(
            """
            SELECT slot_index, template_kind, template_id, gap_days
            FROM regime_template_slots
            WHERE regime_template_id = ?
            ORDER BY slot_index ASC, id ASC
            """.trimIndent(),
            arrayOf(id.toString())
        ).use { cursor ->
            val list = mutableListOf<RegimeSlot>()
            while (cursor.moveToNext()) {
                list += RegimeSlot(
                    slotIndex = cursor.getInt(0),
                    kind = RegimeSlotKind.valueOf(cursor.getString(1)),
                    templateId = cursor.getLong(2),
                    gapDays = cursor.getInt(3)
                )
            }
            list
        }
        return RegimeTemplateItem(template, slots)
    }

    fun upsertRegimeTemplate(
        id: Long?,
        name: String,
        totalLoops: Int,
        loopGapDays: Int,
        slots: List<RegimeSlot>,
        overwriteOnNameConflict: Boolean = false
    ): RegimeTemplateUpsertResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return RegimeTemplateUpsertResult.EmptyName
        if (slots.isEmpty()) return RegimeTemplateUpsertResult.EmptySlots

        val db = dbHelper.writableDatabase
        return try {
            db.transaction {
                if (id != null && !regimeTemplateExists(db, id)) {
                    return@transaction RegimeTemplateUpsertResult.NotFound
                }

                val conflictingId = findRegimeTemplateIdByName(db, trimmed)
                val hasConflict = conflictingId != null && conflictingId != id
                if (hasConflict && !overwriteOnNameConflict) {
                    val conflictId = requireNotNull(conflictingId)
                    val conflictName = getRegimeTemplateName(db, conflictId)
                    return@transaction RegimeTemplateUpsertResult.NameConflict(conflictId, conflictName ?: trimmed)
                }

                val targetId = when {
                    id == null && conflictingId == null -> db.insertOrThrow(
                        "regime_templates",
                        null,
                        ContentValues().apply {
                            put("name", trimmed)
                            put("total_loops", totalLoops)
                            put("loop_gap_days", loopGapDays)
                            put("created_at", System.currentTimeMillis())
                        }
                    )
                    hasConflict -> requireNotNull(conflictingId)
                    else -> id!!
                }

                db.update(
                    "regime_templates",
                    ContentValues().apply {
                        put("name", trimmed)
                        put("total_loops", totalLoops)
                        put("loop_gap_days", loopGapDays)
                    },
                    "id = ?",
                    arrayOf(targetId.toString())
                )

                db.delete("regime_template_slots", "regime_template_id = ?", arrayOf(targetId.toString()))

                slots.forEachIndexed { index, slot ->
                    db.insertOrThrow(
                        "regime_template_slots",
                        null,
                        ContentValues().apply {
                            put("regime_template_id", targetId)
                            put("slot_index", index)
                            put("template_kind", slot.kind.name)
                            put("template_id", slot.templateId)
                            put("gap_days", slot.gapDays)
                        }
                    )
                }

                // When overwriting a name-conflicting template while editing a different one,
                // remove the now-orphaned original.
                if (id != null && conflictingId != null && conflictingId != id) {
                    db.delete("regime_templates", "id = ?", arrayOf(id.toString()))
                }

                RegimeTemplateUpsertResult.Saved(targetId)
            }
        } catch (_: Exception) {
            RegimeTemplateUpsertResult.Failed
        }
    }

    fun deleteRegimeTemplate(id: Long): Boolean {
        val db = dbHelper.writableDatabase
        return db.delete("regime_templates", "id = ?", arrayOf(id.toString())) > 0
    }

    private fun regimeTemplateExists(db: SQLiteDatabase, id: Long): Boolean {
        db.rawQuery("SELECT 1 FROM regime_templates WHERE id = ?", arrayOf(id.toString())).use {
            return it.moveToNext()
        }
    }

    private fun findRegimeTemplateIdByName(db: SQLiteDatabase, name: String): Long? {
        db.rawQuery(
            "SELECT id FROM regime_templates WHERE name = ? COLLATE NOCASE",
            arrayOf(name)
        ).use { cursor ->
            return if (cursor.moveToNext()) cursor.getLong(0) else null
        }
    }

    private fun getRegimeTemplateName(db: SQLiteDatabase, id: Long): String? {
        db.rawQuery("SELECT name FROM regime_templates WHERE id = ?", arrayOf(id.toString())).use { cursor ->
            return if (cursor.moveToNext()) cursor.getString(0) else null
        }
    }
}
