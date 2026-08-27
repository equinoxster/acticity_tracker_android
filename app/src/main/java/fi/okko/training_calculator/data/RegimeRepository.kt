package fi.okko.training_calculator.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import fi.okko.training_calculator.sync.SyncActiveRegimeDto
import fi.okko.training_calculator.sync.SyncRegimeLogDto
import fi.okko.training_calculator.sync.SyncRegimeSlotDto
import fi.okko.training_calculator.sync.SyncRegimeTemplateDto
import fi.okko.training_calculator.sync.lwwShouldReplace
import fi.okko.training_calculator.sync.tombstoneWins

/**
 * Persistence + scheduling orchestration for regimes.
 *
 * Two levels, mirroring templates vs workouts:
 *  - regime templates: reusable definitions (name, ordered slots, loops, loop gap).
 *  - active regime: the single running instance, snapshotting a template at start time.
 *
 * Pure due-date math lives in [RegimeSchedule]; this class only reads/writes SQLite.
 */
class RegimeRepository(
    private val dbHelper: TrainingDbHelper,
    private val workoutRepository: WorkoutRepository
) {

    fun migrateActiveRegimeTemplateCopiesIfNeeded() {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return
        if (active.status != RegimeStatus.ACTIVE) return
        if (active.slots.isEmpty()) return
        val regimeTemplateId = active.regimeTemplateId ?: return
        val template = getRegimeTemplateItem(regimeTemplateId) ?: return
        val templateSlotsByIndex = template.slots.associateBy { it.slotIndex }
        val needsMigration = active.slots.any { slot ->
            val sourceSlot = templateSlotsByIndex[slot.slotIndex] ?: return@any false
            slot.sourceTemplateId == null || slot.templateId == sourceSlot.templateId || !slot.isRegimeClone
        }
        if (!needsMigration) return

        db.transaction {
            active.slots.sortedBy { it.slotIndex }.forEach { slot ->
                val sourceSlot = templateSlotsByIndex[slot.slotIndex] ?: return@forEach
                val sourceName = templateName(db, sourceSlot.kind, sourceSlot.templateId) ?: slot.sourceTemplateName ?: slot.templateName
                val existingCloneId = slot.templateId?.takeIf {
                    templateExists(db, sourceSlot.kind, it) && isRegimeClone(db, sourceSlot.kind, it, active.id)
                }
                val cloneId = existingCloneId ?: when (sourceSlot.kind) {
                    RegimeSlotKind.STRENGTH -> workoutRepository.createRegimeTemplateClone(
                        activeRegimeId = active.id,
                        sourceTemplateId = sourceSlot.templateId,
                        cloneName = buildCloneName(active.name, sourceName, slot.slotIndex)
                    )
                    RegimeSlotKind.HIIT -> workoutRepository.createRegimeHiitTemplateClone(
                        activeRegimeId = active.id,
                        sourceTemplateId = sourceSlot.templateId,
                        cloneName = buildCloneName(active.name, sourceName, slot.slotIndex)
                    )
                }
                db.update(
                    "active_regime_slots",
                    ContentValues().apply {
                        put("template_id", cloneId)
                        put("template_name", templateName(db, sourceSlot.kind, cloneId) ?: sourceName)
                        put("source_template_id", sourceSlot.templateId)
                        put("source_template_name", sourceName)
                    },
                    "active_regime_id = ? AND slot_index = ?",
                    arrayOf(active.id.toString(), slot.slotIndex.toString())
                )
            }
        }
    }

    data class RegimeAdherence(
        val fulfilled: Int,
        val plannedSoFar: Int,
        val avgSlipDays: Double?,
        val completedLoops: Int
    )

    /** Adherence of the active regime; null when no regime is active. */
    fun getAdherence(): RegimeAdherence? {
        val db = dbHelper.readableDatabase
        val regime = db.rawQuery(
            "SELECT id, current_loop, current_slot_index FROM active_regime LIMIT 1",
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            Triple(cursor.getLong(0), cursor.getInt(1), cursor.getInt(2))
        }

        val (regimeId, currentLoop, currentSlotIndex) = regime
        val slotGaps = mutableMapOf<Int, Int>()
        db.rawQuery(
            "SELECT slot_index, gap_days FROM active_regime_slots WHERE active_regime_id = ? ORDER BY slot_index",
            arrayOf(regimeId.toString())
        ).use { cursor -> while (cursor.moveToNext()) slotGaps[cursor.getInt(0)] = cursor.getInt(1) }
        if (slotGaps.isEmpty()) return null

        data class LogRow(val slotIndex: Int, val completedAt: Long)
        val log = mutableListOf<LogRow>()
        db.rawQuery(
            "SELECT slot_index, completed_at FROM regime_log WHERE active_regime_id = ? ORDER BY completed_at",
            arrayOf(regimeId.toString())
        ).use { cursor -> while (cursor.moveToNext()) log += LogRow(cursor.getInt(0), cursor.getLong(1)) }

        val slotCount = slotGaps.size
        val plannedSoFar = maxOf(log.size, (currentLoop - 1).coerceAtLeast(0) * slotCount + currentSlotIndex)
        val slips = log.zipWithNext { a, b ->
            val plannedGap = slotGaps[b.slotIndex] ?: return@zipWithNext null
            (b.completedAt - a.completedAt) / 86_400_000.0 - plannedGap
        }.filterNotNull()
        return RegimeAdherence(
            fulfilled = log.size,
            plannedSoFar = plannedSoFar,
            avgSlipDays = if (slips.isEmpty()) null else slips.average(),
            completedLoops = (currentLoop - 1).coerceAtLeast(0)
        )
    }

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
                            put("updated_at", System.currentTimeMillis())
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
                        put("updated_at", System.currentTimeMillis())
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
                    val originalName = getRegimeTemplateName(db, id)
                    db.delete("regime_templates", "id = ?", arrayOf(id.toString()))
                    if (originalName != null) {
                        SyncMeta.recordTombstone(db, SyncMeta.REGIME_TEMPLATE, SyncMeta.nameKey(originalName))
                    }
                }

                RegimeTemplateUpsertResult.Saved(targetId)
            }
        } catch (_: Exception) {
            RegimeTemplateUpsertResult.Failed
        }
    }

    fun deleteRegimeTemplate(id: Long): Boolean {
        val db = dbHelper.writableDatabase
        val name = getRegimeTemplateName(db, id)
        val activeCloneOwnerIds = db.rawQuery(
            """
            SELECT id FROM active_regime
            WHERE regime_template_id = ?
            """.trimIndent(),
            arrayOf(id.toString())
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getLong(0))
            }
        }
        activeCloneOwnerIds.forEach { workoutRepository.deleteRegimeTemplateClones(it) }
        val deleted = db.delete("regime_templates", "id = ?", arrayOf(id.toString())) > 0
        if (deleted && name != null) {
            SyncMeta.recordTombstone(db, SyncMeta.REGIME_TEMPLATE, SyncMeta.nameKey(name))
        }
        return deleted
    }

    // ---- Active regime ----

    fun getActiveRegime(): ActiveRegime? = readActiveRegime(dbHelper.readableDatabase)

    fun startRegime(regimeTemplateId: Long, startDayMillis: Long): StartRegimeResult {
        val db = dbHelper.writableDatabase
        // Only a genuinely in-progress regime blocks starting; a terminal (COMPLETED) row is
        // cleared below so "Start new" works from the completed-regime screen.
        val existing = readActiveRegime(db)
        if (existing != null && existing.status == RegimeStatus.ACTIVE) return StartRegimeResult.AlreadyActive
        val item = getRegimeTemplateItem(regimeTemplateId) ?: return StartRegimeResult.TemplateNotFound
        val startDay = RegimeSchedule.startOfDay(startDayMillis)
        return try {
            db.transaction {
                if (existing != null) clearActiveRegime(db)
                val activeId = db.insertOrThrow(
                    "active_regime",
                    null,
                    ContentValues().apply {
                        put("regime_template_id", regimeTemplateId)
                        put("name", item.template.name)
                        put("total_loops", item.template.totalLoops)
                        put("loop_gap_days", item.template.loopGapDays)
                        put("started_at", startDay)
                        put("current_loop", 1)
                        put("current_slot_index", 0)
                        put("current_slot_due_at", startDay)
                        put("status", RegimeStatus.ACTIVE.name)
                        put("updated_at", System.currentTimeMillis())
                    }
                )
                item.slots.sortedBy { it.slotIndex }.forEachIndexed { index, slot ->
                    val sourceName = templateName(db, slot.kind, slot.templateId) ?: "(deleted template)"
                    val clonedTemplateId = when (slot.kind) {
                        RegimeSlotKind.STRENGTH -> workoutRepository.createRegimeTemplateClone(
                            activeRegimeId = activeId,
                            sourceTemplateId = slot.templateId,
                            cloneName = buildCloneName(item.template.name, sourceName, index)
                        )
                        RegimeSlotKind.HIIT -> workoutRepository.createRegimeHiitTemplateClone(
                            activeRegimeId = activeId,
                            sourceTemplateId = slot.templateId,
                            cloneName = buildCloneName(item.template.name, sourceName, index)
                        )
                    }
                    val name = templateName(db, slot.kind, clonedTemplateId) ?: sourceName
                    db.insertOrThrow(
                        "active_regime_slots",
                        null,
                        ContentValues().apply {
                            put("active_regime_id", activeId)
                            put("slot_index", index)
                            put("template_kind", slot.kind.name)
                            put("template_id", clonedTemplateId)
                            put("template_name", name)
                            put("source_template_id", slot.templateId)
                            put("source_template_name", sourceName)
                            put("gap_days", slot.gapDays)
                        }
                    )
                }
                StartRegimeResult.Started(activeId)
            }
        } catch (_: Exception) {
            StartRegimeResult.Failed
        }
    }

    fun endRegime() {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db)
        val hadActive = active != null
        active?.let { workoutRepository.deleteRegimeTemplateClones(it.id) }
        clearActiveRegime(db)
        if (hadActive) {
            SyncMeta.recordTombstone(db, SyncMeta.ACTIVE_REGIME, SyncMeta.ACTIVE_REGIME_KEY)
        }
    }

    /** Removes the active-regime row; slots and log rows follow via ON DELETE CASCADE. */
    private fun clearActiveRegime(db: SQLiteDatabase) {
        db.delete("active_regime", null, null)
    }

    /**
     * Arms the current slot for fulfillment. Returns false without touching anything when
     * the armed state is already bound to a workout that is still open: re-arming nulls the
     * binding, so a stray second Start tap would sever the in-progress slot workout from
     * its slot and completing it would no longer advance the regime.
     */
    fun beginFulfillment(kind: RegimeSlotKind, templateId: Long?, label: String): Boolean {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return false
        if (active.inProgressKind != null && isBoundWorkoutOpen(db, active)) return false
        db.update(
            "active_regime",
            ContentValues().apply {
                put("in_progress_kind", kind.name)
                put("in_progress_label", label)
                if (templateId != null) put("in_progress_template_id", templateId)
                else putNull("in_progress_template_id")
                putNull("in_progress_workout_id")
                putNull("in_progress_hiit_workout_id")
            },
            "id = ?",
            arrayOf(active.id.toString())
        )
        return true
    }

    /**
     * Startup reconciliation: an armed fulfillment whose bound workout is not open belongs
     * to a session that died — process death between arming and starting, or an interrupted
     * workout that recovery finalized. Left armed, the next manual workout of the matching
     * kind would be captured into the slot. Callers run this before any launch in the
     * current process, so an unbound armed state seen here is always stale.
     */
    fun reconcileInProgressFulfillment() {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return
        if (active.inProgressKind == null || isBoundWorkoutOpen(db, active)) return
        cancelInProgressFulfillment()
    }

    private fun isBoundWorkoutOpen(db: SQLiteDatabase, active: ActiveRegime): Boolean {
        val (table, boundId) = when {
            active.inProgressWorkoutId != null -> "workouts" to active.inProgressWorkoutId
            active.inProgressHiitWorkoutId != null -> "hiit_workouts" to active.inProgressHiitWorkoutId
            else -> return false
        }
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM $table WHERE id = ? AND ended_at IS NULL)",
            arrayOf(boundId.toString())
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    /**
     * Clears an armed fulfillment without logging or advancing, e.g. when the launched
     * workout is discarded. Left armed, a later unrelated workout of the same kind would
     * be recorded into the slot and silently advance the regime.
     */
    fun cancelInProgressFulfillment() {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return
        if (active.inProgressKind == null) return
        db.update(
            "active_regime",
            ContentValues().apply {
                putNull("in_progress_kind")
                putNull("in_progress_label")
                putNull("in_progress_template_id")
                putNull("in_progress_workout_id")
                putNull("in_progress_hiit_workout_id")
            },
            "id = ?",
            arrayOf(active.id.toString())
        )
    }

    fun recordInProgressWorkoutId(workoutId: Long) {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return
        if (active.inProgressKind != RegimeSlotKind.STRENGTH) return
        db.update(
            "active_regime",
            ContentValues().apply { put("in_progress_workout_id", workoutId) },
            "id = ?",
            arrayOf(active.id.toString())
        )
    }

    fun recordInProgressHiitWorkoutId(workoutId: Long) {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return
        if (active.inProgressKind != RegimeSlotKind.HIIT) return
        db.update(
            "active_regime",
            ContentValues().apply { put("in_progress_hiit_workout_id", workoutId) },
            "id = ?",
            arrayOf(active.id.toString())
        )
    }

    /** Returns true if the completed workout fulfilled the current slot and the regime advanced. */
    fun onWorkoutCompleted(workoutId: Long, completedAtMillis: Long): Boolean {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return false
        if (active.inProgressKind != RegimeSlotKind.STRENGTH || active.inProgressWorkoutId != workoutId) return false
        return advanceFulfilled(db, active, RegimeSlotKind.STRENGTH, workoutId, null, completedAtMillis)
    }

    /** Returns true if the completed HIIT workout fulfilled the current slot and the regime advanced. */
    fun onHiitWorkoutCompleted(workoutId: Long, completedAtMillis: Long): Boolean {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return false
        if (active.inProgressKind != RegimeSlotKind.HIIT || active.inProgressHiitWorkoutId != workoutId) return false
        return advanceFulfilled(db, active, RegimeSlotKind.HIIT, null, workoutId, completedAtMillis)
    }

    fun getTimeline(): RegimeTimeline? {
        val db = dbHelper.readableDatabase
        val active = readActiveRegime(db) ?: return null
        val completed = getRegimeLog(db, active.id)
        if (active.status == RegimeStatus.COMPLETED) {
            return RegimeTimeline(active, completed, current = null, upcoming = emptyList())
        }
        val gaps = active.slots.sortedBy { it.slotIndex }.map { it.gapDays }
        val projected = RegimeSchedule.project(
            currentLoop = active.currentLoop,
            currentSlotIndex = active.currentSlotIndex,
            currentDueAtMillis = active.currentSlotDueAtMillis,
            slotGapDays = gaps,
            totalLoops = active.totalLoops,
            loopGapDays = active.loopGapDays
        ).map { pos ->
            val slot = active.slots.getOrNull(pos.slotIndex)
            ProjectedSlot(
                loopNo = pos.loop,
                slotIndex = pos.slotIndex,
                kind = slot?.kind ?: RegimeSlotKind.STRENGTH,
                templateName = slot?.sourceTemplateName ?: slot?.templateName ?: "(unknown)",
                templateId = slot?.templateId,
                launchLabel = slot?.sourceTemplateName ?: slot?.templateName,
                projectedDueAtMillis = pos.dueAtMillis
            )
        }
        return RegimeTimeline(
            activeRegime = active,
            completed = completed,
            current = projected.firstOrNull(),
            upcoming = projected.drop(1)
        )
    }

    private fun advanceFulfilled(
        db: SQLiteDatabase,
        active: ActiveRegime,
        kind: RegimeSlotKind,
        workoutId: Long?,
        hiitWorkoutId: Long?,
        completedAtMillis: Long
    ): Boolean {
        val orderedSlots = active.slots.sortedBy { it.slotIndex }
        val label = active.inProgressLabel
            ?: orderedSlots.getOrNull(active.currentSlotIndex)?.templateName
            ?: "Workout"
        val gaps = orderedSlots.map { it.gapDays }
        return try {
            db.transaction {
                db.insertOrThrow(
                    "regime_log",
                    null,
                    ContentValues().apply {
                        put("active_regime_id", active.id)
                        put("loop_no", active.currentLoop)
                        put("slot_index", active.currentSlotIndex)
                        put("fulfilled_kind", kind.name)
                        if (workoutId != null) put("workout_id", workoutId) else putNull("workout_id")
                        if (hiitWorkoutId != null) put("hiit_workout_id", hiitWorkoutId) else putNull("hiit_workout_id")
                        if (active.inProgressTemplateId != null) put("fulfilled_template_id", active.inProgressTemplateId)
                        else putNull("fulfilled_template_id")
                        put("label", label)
                        put("completed_at", completedAtMillis)
                    }
                )
                val advance = RegimeSchedule.advance(
                    currentLoop = active.currentLoop,
                    currentSlotIndex = active.currentSlotIndex,
                    slotGapDays = gaps,
                    totalLoops = active.totalLoops,
                    loopGapDays = active.loopGapDays,
                    completionDayMillis = completedAtMillis
                )
                val values = ContentValues().apply {
                    putNull("in_progress_kind")
                    putNull("in_progress_label")
                    putNull("in_progress_template_id")
                    putNull("in_progress_workout_id")
                    putNull("in_progress_hiit_workout_id")
                    // Advancing is a durable, synced state change (unlike the transient
                    // in_progress_* arming writes, which never bump the LWW timestamp).
                    put("updated_at", System.currentTimeMillis())
                }
                when (advance) {
                    is RegimeSchedule.Advance.Next -> {
                        values.put("current_loop", advance.loop)
                        values.put("current_slot_index", advance.slotIndex)
                        values.put("current_slot_due_at", advance.dueAtMillis)
                    }
                    RegimeSchedule.Advance.Completed -> values.put("status", RegimeStatus.COMPLETED.name)
                }
                db.update("active_regime", values, "id = ?", arrayOf(active.id.toString()))
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readActiveRegime(db: SQLiteDatabase): ActiveRegime? {
        val base = db.rawQuery(
            """
            SELECT id, name, total_loops, loop_gap_days, started_at, current_loop, current_slot_index,
                   current_slot_due_at, status, in_progress_kind, in_progress_label,
                   in_progress_workout_id, in_progress_hiit_workout_id, in_progress_template_id
            FROM active_regime LIMIT 1
            """.trimIndent(),
            null
        ).use { cursor ->
            if (!cursor.moveToNext()) return null
            ActiveRegimeRow(
                id = cursor.getLong(0),
                name = cursor.getString(1),
                totalLoops = cursor.getInt(2),
                loopGapDays = cursor.getInt(3),
                startedAt = cursor.getLong(4),
                currentLoop = cursor.getInt(5),
                currentSlotIndex = cursor.getInt(6),
                currentSlotDueAt = cursor.getLong(7),
                status = RegimeStatus.valueOf(cursor.getString(8)),
                inProgressKind = cursor.getString(9)?.let { RegimeSlotKind.valueOf(it) },
                inProgressLabel = cursor.getString(10),
                inProgressWorkoutId = if (cursor.isNull(11)) null else cursor.getLong(11),
                inProgressHiitWorkoutId = if (cursor.isNull(12)) null else cursor.getLong(12),
                inProgressTemplateId = if (cursor.isNull(13)) null else cursor.getLong(13)
            )
        }
        val slots = db.rawQuery(
            """
            SELECT slot_index, template_kind, template_id, template_name, gap_days, source_template_id, source_template_name
            FROM active_regime_slots WHERE active_regime_id = ?
            ORDER BY slot_index ASC, id ASC
            """.trimIndent(),
            arrayOf(base.id.toString())
        ).use { cursor ->
            val list = mutableListOf<RegimeSlotView>()
            while (cursor.moveToNext()) {
                val kind = RegimeSlotKind.valueOf(cursor.getString(1))
                val snapshotId = if (cursor.isNull(2)) null else cursor.getLong(2)
                // null out the id if the referenced template no longer exists (drives "Start scheduled" disabled)
                val liveId = snapshotId?.takeIf { templateExists(db, kind, it) }
                list += RegimeSlotView(
                    slotIndex = cursor.getInt(0),
                    kind = kind,
                    templateId = liveId,
                    templateName = cursor.getString(3),
                    gapDays = cursor.getInt(4),
                    sourceTemplateId = if (cursor.isNull(5)) null else cursor.getLong(5),
                    sourceTemplateName = cursor.getString(6),
                    isRegimeClone = snapshotId != null
                )
            }
            list
        }
        return ActiveRegime(
            id = base.id,
            regimeTemplateId = activeRegimeTemplateId(db, base.id),
            name = base.name,
            totalLoops = base.totalLoops,
            loopGapDays = base.loopGapDays,
            startedAtMillis = base.startedAt,
            currentLoop = base.currentLoop,
            currentSlotIndex = base.currentSlotIndex,
            currentSlotDueAtMillis = base.currentSlotDueAt,
            status = base.status,
            inProgressKind = base.inProgressKind,
            inProgressLabel = base.inProgressLabel,
            inProgressWorkoutId = base.inProgressWorkoutId,
            inProgressHiitWorkoutId = base.inProgressHiitWorkoutId,
            inProgressTemplateId = base.inProgressTemplateId,
            slots = slots
        )
    }

    /**
     * The workout id from the most recent prior loop that fulfilled the current slot with the same
     * template as [templateId]. Returns null when there was no like-for-like prior loop (first loop,
     * a substituted session, or an unguided workout) — the caller then shows no reference.
     */
    fun findPreviousLoopStrengthWorkoutId(templateId: Long): Long? {
        val db = dbHelper.readableDatabase
        val active = readActiveRegime(db) ?: return null
        db.rawQuery(
            """
            SELECT workout_id FROM regime_log
            WHERE active_regime_id = ?
              AND slot_index = ?
              AND fulfilled_kind = 'STRENGTH'
              AND fulfilled_template_id = ?
              AND loop_no < ?
              AND workout_id IS NOT NULL
            ORDER BY loop_no DESC, id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                active.id.toString(),
                active.currentSlotIndex.toString(),
                templateId.toString(),
                active.currentLoop.toString()
            )
        ).use { cursor ->
            return if (cursor.moveToNext()) cursor.getLong(0) else null
        }
    }

    private fun getRegimeLog(db: SQLiteDatabase, activeRegimeId: Long): List<RegimeLogEntry> {
        db.rawQuery(
            """
            SELECT id, loop_no, slot_index, fulfilled_kind, workout_id, hiit_workout_id, label, completed_at
            FROM regime_log WHERE active_regime_id = ?
            ORDER BY completed_at ASC, id ASC
            """.trimIndent(),
            arrayOf(activeRegimeId.toString())
        ).use { cursor ->
            val list = mutableListOf<RegimeLogEntry>()
            while (cursor.moveToNext()) {
                list += RegimeLogEntry(
                    id = cursor.getLong(0),
                    loopNo = cursor.getInt(1),
                    slotIndex = cursor.getInt(2),
                    fulfilledKind = RegimeSlotKind.valueOf(cursor.getString(3)),
                    workoutId = if (cursor.isNull(4)) null else cursor.getLong(4),
                    hiitWorkoutId = if (cursor.isNull(5)) null else cursor.getLong(5),
                    label = cursor.getString(6),
                    completedAtMillis = cursor.getLong(7)
                )
            }
            return list
        }
    }

    private fun templateExists(db: SQLiteDatabase, kind: RegimeSlotKind, id: Long): Boolean {
        val table = if (kind == RegimeSlotKind.HIIT) "hiit_templates" else "workout_templates"
        db.rawQuery("SELECT 1 FROM $table WHERE id = ?", arrayOf(id.toString())).use {
            return it.moveToNext()
        }
    }

    private fun templateName(db: SQLiteDatabase, kind: RegimeSlotKind, id: Long): String? {
        val table = if (kind == RegimeSlotKind.HIIT) "hiit_templates" else "workout_templates"
        db.rawQuery("SELECT name FROM $table WHERE id = ?", arrayOf(id.toString())).use { cursor ->
            return if (cursor.moveToNext()) cursor.getString(0) else null
        }
    }

    private fun isRegimeClone(db: SQLiteDatabase, kind: RegimeSlotKind, templateId: Long, activeRegimeId: Long): Boolean {
        val table = if (kind == RegimeSlotKind.HIIT) "hiit_templates" else "workout_templates"
        db.rawQuery(
            "SELECT 1 FROM $table WHERE id = ? AND clone_owner_active_regime_id = ? LIMIT 1",
            arrayOf(templateId.toString(), activeRegimeId.toString())
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private data class ActiveRegimeRow(
        val id: Long,
        val name: String,
        val totalLoops: Int,
        val loopGapDays: Int,
        val startedAt: Long,
        val currentLoop: Int,
        val currentSlotIndex: Int,
        val currentSlotDueAt: Long,
        val status: RegimeStatus,
        val inProgressKind: RegimeSlotKind?,
        val inProgressLabel: String?,
        val inProgressWorkoutId: Long?,
        val inProgressHiitWorkoutId: Long?,
        val inProgressTemplateId: Long?
    )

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

    private fun activeRegimeTemplateId(db: SQLiteDatabase, activeRegimeId: Long): Long? {
        db.rawQuery("SELECT regime_template_id FROM active_regime WHERE id = ?", arrayOf(activeRegimeId.toString())).use { cursor ->
            return if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }

    private fun buildCloneName(regimeName: String, sourceTemplateName: String, slotIndex: Int): String =
        "__regime__${regimeName.trim()}__slot${slotIndex + 1}__${sourceTemplateName.trim()}__${System.currentTimeMillis()}"

    // ── REST sync v2: regime documents ───────────────────────────────────────────

    fun exportRegimeTemplates(): List<SyncRegimeTemplateDto> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<SyncRegimeTemplateDto>()
        db.rawQuery(
            """
            SELECT id, name, total_loops, loop_gap_days, created_at, updated_at
            FROM regime_templates ORDER BY name COLLATE NOCASE ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val templateId = cursor.getLong(0)
                val slots = mutableListOf<SyncRegimeSlotDto>()
                db.rawQuery(
                    """
                    SELECT slot_index, template_kind, template_id, gap_days
                    FROM regime_template_slots WHERE regime_template_id = ?
                    ORDER BY slot_index ASC, id ASC
                    """.trimIndent(),
                    arrayOf(templateId.toString())
                ).use { slotCursor ->
                    while (slotCursor.moveToNext()) {
                        val kind = RegimeSlotKind.valueOf(slotCursor.getString(1))
                        val name = templateName(db, kind, slotCursor.getLong(2)) ?: continue
                        slots += SyncRegimeSlotDto(
                            slotIndex = slotCursor.getInt(0),
                            kind = kind.name,
                            templateName = name,
                            gapDays = slotCursor.getInt(3)
                        )
                    }
                }
                result += SyncRegimeTemplateDto(
                    name = cursor.getString(1),
                    totalLoops = cursor.getInt(2),
                    loopGapDays = cursor.getInt(3),
                    createdAt = cursor.getLong(4),
                    updatedAt = cursor.getLong(5),
                    slots = slots
                )
            }
        }
        return result
    }

    /**
     * The active regime as a wire document; workout references travel as started_at
     * (row ids are device-local). Transient in_progress_* state is excluded.
     */
    fun exportActiveRegime(
        workoutStartedAtResolver: (Long) -> Long?,
        hiitWorkoutStartedAtResolver: (Long) -> Long?
    ): SyncActiveRegimeDto? {
        val db = dbHelper.readableDatabase
        val active = readActiveRegime(db) ?: return null
        val updatedAt = activeRegimeUpdatedAt(db) ?: 0
        val log = mutableListOf<SyncRegimeLogDto>()
        db.rawQuery(
            """
            SELECT loop_no, slot_index, fulfilled_kind, workout_id, hiit_workout_id,
                   fulfilled_template_id, label, completed_at
            FROM regime_log WHERE active_regime_id = ?
            ORDER BY completed_at ASC, id ASC
            """.trimIndent(),
            arrayOf(active.id.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val kind = RegimeSlotKind.valueOf(cursor.getString(2))
                val fulfilledTemplateId = if (cursor.isNull(5)) null else cursor.getLong(5)
                log += SyncRegimeLogDto(
                    loopNo = cursor.getInt(0),
                    slotIndex = cursor.getInt(1),
                    fulfilledKind = kind.name,
                    workoutStartedAt = if (cursor.isNull(3)) null else workoutStartedAtResolver(cursor.getLong(3)),
                    hiitWorkoutStartedAt = if (cursor.isNull(4)) null else hiitWorkoutStartedAtResolver(cursor.getLong(4)),
                    fulfilledTemplateName = fulfilledTemplateId?.let { templateName(db, kind, it) },
                    label = cursor.getString(6),
                    completedAt = cursor.getLong(7)
                )
            }
        }
        return SyncActiveRegimeDto(
            name = active.name,
            totalLoops = active.totalLoops,
            loopGapDays = active.loopGapDays,
            startedAt = active.startedAtMillis,
            currentLoop = active.currentLoop,
            currentSlotIndex = active.currentSlotIndex,
            currentSlotDueAt = active.currentSlotDueAtMillis,
            status = active.status.name,
            updatedAt = updatedAt,
            slots = active.slots.map { slot ->
                SyncRegimeSlotDto(
                    slotIndex = slot.slotIndex,
                    kind = slot.kind.name,
                    templateName = slot.templateName,
                    gapDays = slot.gapDays
                )
            },
            log = log
        )
    }

    fun getRegimeTemplateUpdatedAtByName(name: String): Long? {
        dbHelper.readableDatabase.rawQuery(
            "SELECT updated_at FROM regime_templates WHERE name = ? COLLATE NOCASE",
            arrayOf(name.trim())
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }

    private fun activeRegimeUpdatedAt(db: SQLiteDatabase): Long? {
        db.rawQuery("SELECT updated_at FROM active_regime LIMIT 1", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    /**
     * LWW import of a remote regime template. Skipped (false) when the local copy is
     * newer/equal or any slot's workout/HIIT template cannot be resolved by name —
     * the next sync retries once the templates have arrived.
     */
    fun applyRemoteRegimeTemplate(
        dto: SyncRegimeTemplateDto,
        templateIdResolver: (RegimeSlotKind, String) -> Long?
    ): Boolean {
        val name = dto.name.trim()
        if (name.isEmpty()) return false
        val local = getRegimeTemplateUpdatedAtByName(name)
        if (local != null && !lwwShouldReplace(local, dto.updatedAt)) return false
        val resolvedSlots = dto.slots.map { slot ->
            val kind = try { RegimeSlotKind.valueOf(slot.kind) } catch (_: Exception) { return false }
            val templateId = templateIdResolver(kind, slot.templateName) ?: return false
            Triple(slot, kind, templateId)
        }
        val db = dbHelper.writableDatabase
        return try {
            db.transaction {
                db.delete("regime_templates", "name = ? COLLATE NOCASE", arrayOf(name))
                val newId = db.insertOrThrow(
                    "regime_templates",
                    null,
                    ContentValues().apply {
                        put("name", name)
                        put("total_loops", dto.totalLoops)
                        put("loop_gap_days", dto.loopGapDays)
                        put("created_at", dto.createdAt)
                        put("updated_at", dto.updatedAt)
                    }
                )
                resolvedSlots.forEach { (slot, kind, templateId) ->
                    db.insertOrThrow(
                        "regime_template_slots",
                        null,
                        ContentValues().apply {
                            put("regime_template_id", newId)
                            put("slot_index", slot.slotIndex)
                            put("template_kind", kind.name)
                            put("template_id", templateId)
                            put("gap_days", slot.gapDays)
                        }
                    )
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * LWW replace of the active-regime document. Preserves the local transient
     * in_progress_* binding while its workout row is still open; unresolvable slot
     * templates import with a null template_id (the snapshot keeps the name), and
     * log workout references resolve to local ids or NULL.
     */
    fun applyRemoteActiveRegime(
        dto: SyncActiveRegimeDto,
        templateIdResolver: (RegimeSlotKind, String) -> Long?,
        workoutIdByStartedAt: (Long) -> Long?,
        hiitWorkoutIdByStartedAt: (Long) -> Long?
    ): Boolean {
        val db = dbHelper.writableDatabase
        return try {
            db.transaction {
                val local = readActiveRegime(db)
                val localUpdatedAt = if (local != null) activeRegimeUpdatedAt(db) ?: 0 else null
                if (!lwwShouldReplace(localUpdatedAt, dto.updatedAt)) return@transaction false
                val preserveInProgress = local != null && local.inProgressKind != null && isBoundWorkoutOpen(db, local)
                clearActiveRegime(db)
                val regimeTemplateId = findRegimeTemplateIdByName(db, dto.name)
                val activeId = db.insertOrThrow(
                    "active_regime",
                    null,
                    ContentValues().apply {
                        if (regimeTemplateId != null) put("regime_template_id", regimeTemplateId)
                        else putNull("regime_template_id")
                        put("name", dto.name)
                        put("total_loops", dto.totalLoops)
                        put("loop_gap_days", dto.loopGapDays)
                        put("started_at", dto.startedAt)
                        put("current_loop", dto.currentLoop)
                        put("current_slot_index", dto.currentSlotIndex)
                        put("current_slot_due_at", dto.currentSlotDueAt)
                        put("status", dto.status)
                        put("updated_at", dto.updatedAt)
                        if (preserveInProgress && local != null) {
                            put("in_progress_kind", local.inProgressKind?.name)
                            put("in_progress_label", local.inProgressLabel)
                            if (local.inProgressWorkoutId != null) put("in_progress_workout_id", local.inProgressWorkoutId)
                            if (local.inProgressHiitWorkoutId != null) put("in_progress_hiit_workout_id", local.inProgressHiitWorkoutId)
                            if (local.inProgressTemplateId != null) put("in_progress_template_id", local.inProgressTemplateId)
                        }
                    }
                )
                dto.slots.forEach { slot ->
                    val kind = try { RegimeSlotKind.valueOf(slot.kind) } catch (_: Exception) { return@forEach }
                    val templateId = templateIdResolver(kind, slot.templateName)
                    db.insertOrThrow(
                        "active_regime_slots",
                        null,
                        ContentValues().apply {
                            put("active_regime_id", activeId)
                            put("slot_index", slot.slotIndex)
                            put("template_kind", kind.name)
                            if (templateId != null) put("template_id", templateId) else putNull("template_id")
                            put("template_name", slot.templateName)
                            put("gap_days", slot.gapDays)
                        }
                    )
                }
                dto.log.forEach { entry ->
                    val kind = try { RegimeSlotKind.valueOf(entry.fulfilledKind) } catch (_: Exception) { return@forEach }
                    val fulfilledTemplateId = entry.fulfilledTemplateName?.let { templateIdResolver(kind, it) }
                    db.insertOrThrow(
                        "regime_log",
                        null,
                        ContentValues().apply {
                            put("active_regime_id", activeId)
                            put("loop_no", entry.loopNo)
                            put("slot_index", entry.slotIndex)
                            put("fulfilled_kind", kind.name)
                            val workoutId = entry.workoutStartedAt?.let(workoutIdByStartedAt)
                            if (workoutId != null) put("workout_id", workoutId) else putNull("workout_id")
                            val hiitId = entry.hiitWorkoutStartedAt?.let(hiitWorkoutIdByStartedAt)
                            if (hiitId != null) put("hiit_workout_id", hiitId) else putNull("hiit_workout_id")
                            if (fulfilledTemplateId != null) put("fulfilled_template_id", fulfilledTemplateId)
                            else putNull("fulfilled_template_id")
                            put("label", entry.label)
                            put("completed_at", entry.completedAt)
                        }
                    )
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Applies a remote regime tombstone: deletes strictly-older local state, no new tombstone. */
    fun applyRemoteRegimeTombstone(entity: String, deletedAt: Long, nameKey: String) {
        val db = dbHelper.writableDatabase
        when (entity) {
            SyncMeta.REGIME_TEMPLATE -> {
                val local = getRegimeTemplateUpdatedAtByName(nameKey)
                if (local != null && tombstoneWins(deletedAt, local)) {
                    db.delete("regime_templates", "name = ? COLLATE NOCASE", arrayOf(nameKey))
                }
            }
            SyncMeta.ACTIVE_REGIME -> {
                val local = activeRegimeUpdatedAt(db)
                if (local != null && tombstoneWins(deletedAt, local)) {
                    clearActiveRegime(db)
                }
            }
        }
    }
}
