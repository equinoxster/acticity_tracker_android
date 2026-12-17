package fi.okko.training_calculator.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * Sync contract v2 wire types and JSON codec, shared by push (build) and pull (parse).
 * Pure Kotlin + org.json so the whole codec is JVM-unit-testable. Field names match
 * the server contract exactly; parsing is tolerant of missing fields (v1 payloads):
 * absent updated_at reads as 0, absent sections as empty/null.
 */

data class SyncMoveDto(
    val uuid: String = "",
    val name: String,
    val movementHeight: String,
    val movementGroup: String,
    val weightNote: String,
    val isEnabled: Boolean,
    val laterality: String,
    val trackingMode: String,
    val updatedAt: Long,
    val youtubeUrl: String? = null
)

data class SyncTemplateEntryDto(
    val moveName: String,
    val moveUuid: String? = null,
    val moveIdx: Int,
    val setNo: Int,
    val reps: Int,
    val weight: Double,
    val durationSeconds: Int
)

data class SyncTemplateDto(
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val entries: List<SyncTemplateEntryDto>
)

data class SyncHiitRoundDto(
    val roundIndex: Int,
    val moveName: String,
    val moveUuid: String? = null,
    val activitySeconds: Int,
    val restSeconds: Int
)

data class SyncHiitTemplateDto(
    val name: String,
    val warmupSeconds: Int,
    val cooldownSeconds: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val rounds: List<SyncHiitRoundDto>
)

data class SyncWorkoutEntryDto(
    val moveName: String,
    val moveUuid: String? = null,
    val moveIdx: Int,
    val setNo: Int,
    val reps: Int,
    val weight: Double,
    val performedAt: Long,
    val side: String,
    val durationSeconds: Int,
    val isSkipped: Boolean = false
)

data class SyncWorkoutDto(
    val startedAt: Long,
    val endedAt: Long,
    val durationSeconds: Long,
    val avgHeartRateBpm: Int? = null,
    val maxHeartRateBpm: Int? = null,
    val updatedAt: Long,
    val entries: List<SyncWorkoutEntryDto>
)

data class SyncHiitPhaseDto(
    val phaseIndex: Int,
    val phaseType: String,
    val roundIndex: Int?,
    val moveName: String?,
    val moveUuid: String? = null,
    val durationSeconds: Int
)

data class SyncHiitWorkoutDto(
    val startedAt: Long,
    val endedAt: Long,
    val durationSeconds: Long,
    val warmupSeconds: Int,
    val cooldownSeconds: Int,
    val roundCount: Int,
    val totalActivitySeconds: Int,
    val totalRestSeconds: Int,
    val avgHeartRateBpm: Int? = null,
    val maxHeartRateBpm: Int? = null,
    val templateName: String,
    val updatedAt: Long,
    val phases: List<SyncHiitPhaseDto>
)

data class SyncRegimeSlotDto(
    val slotIndex: Int,
    val kind: String,
    val templateName: String,
    val gapDays: Int
)

data class SyncRegimeTemplateDto(
    val name: String,
    val totalLoops: Int,
    val loopGapDays: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val slots: List<SyncRegimeSlotDto>
)

data class SyncRegimeLogDto(
    val loopNo: Int,
    val slotIndex: Int,
    val fulfilledKind: String,
    val workoutStartedAt: Long?,
    val hiitWorkoutStartedAt: Long?,
    val fulfilledTemplateName: String?,
    val label: String,
    val completedAt: Long
)

data class SyncActiveRegimeDto(
    val name: String,
    val totalLoops: Int,
    val loopGapDays: Int,
    val startedAt: Long,
    val currentLoop: Int,
    val currentSlotIndex: Int,
    val currentSlotDueAt: Long,
    val status: String,
    val updatedAt: Long,
    val slots: List<SyncRegimeSlotDto>,
    val log: List<SyncRegimeLogDto>
)

data class SyncTombstoneDto(
    val entity: String,
    val key: String,
    val deletedAt: Long
)

data class SyncRunSplitDto(val km: Int, val seconds: Int)

data class SyncRunPointDto(val lat: Double, val lon: Double, val t: Long)

data class SyncRunWorkoutDto(
    val startedAt: Long,
    val endedAt: Long,
    val activityType: String,
    val routeTag: String,
    val distanceM: Double,
    val durationS: Long,
    val avgPaceSPerKm: Double?,
    val maxSpeedMps: Double,
    val avgHeartRateBpm: Int? = null,
    val maxHeartRateBpm: Int? = null,
    val splits: List<SyncRunSplitDto>,
    val points: List<SyncRunPointDto>,
    val updatedAt: Long
)

data class SyncBodyWeightDto(
    val date: String,
    val grams: Long,
    val updatedAt: Long
)

data class SyncProfileDto(
    val heightCm: Int?,
    val updatedAt: Long
)

data class SyncBloodPressureDto(
    val date: String,
    val slot: String,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int?,
    val updatedAt: Long
)

data class SyncRunRecordDto(
    val distanceKm: Int,
    val seconds: Int,
    val runStartedAt: Long,
    val updatedAt: Long
)

data class SyncBodyGirthDto(
    val date: String,
    val kind: String,
    val mm: Int,
    val updatedAt: Long
)

data class SyncDataset(
    val moves: List<SyncMoveDto>,
    val workoutTemplates: List<SyncTemplateDto>,
    val hiitTemplates: List<SyncHiitTemplateDto>,
    val workouts: List<SyncWorkoutDto>,
    val hiitWorkouts: List<SyncHiitWorkoutDto>,
    val regimeTemplates: List<SyncRegimeTemplateDto>,
    val activeRegime: SyncActiveRegimeDto?,
    val runWorkouts: List<SyncRunWorkoutDto>,
    val bodyWeights: List<SyncBodyWeightDto>,
    val profile: SyncProfileDto?,
    val bloodPressures: List<SyncBloodPressureDto>,
    val bodyGirths: List<SyncBodyGirthDto>,
    val runRecords: List<SyncRunRecordDto>,
    val tombstones: List<SyncTombstoneDto>
)

/** LWW: an incoming item replaces the stored one only when strictly newer (absent local always loses). */
fun lwwShouldReplace(localUpdatedAt: Long?, incomingUpdatedAt: Long): Boolean =
    localUpdatedAt == null || incomingUpdatedAt > localUpdatedAt

/** A tombstone deletes an item only when strictly newer than the item's updated_at. */
fun tombstoneWins(deletedAt: Long, itemUpdatedAt: Long): Boolean = deletedAt > itemUpdatedAt

// ── JSON encoding ────────────────────────────────────────────────────────────

fun SyncDataset.toJson(): JSONObject = JSONObject().apply {
    put("moves", JSONArray().also { arr ->
        moves.forEach { m ->
            arr.put(JSONObject().apply {
                put("uuid", m.uuid)
                put("name", m.name)
                put("movement_height", m.movementHeight)
                put("movement_group", m.movementGroup)
                put("weight_note", m.weightNote)
                put("youtube_url", m.youtubeUrl)
                put("is_enabled", m.isEnabled)
                put("laterality", m.laterality)
                put("tracking_mode", m.trackingMode)
                put("updated_at", m.updatedAt)
            })
        }
    })
    put("workout_templates", JSONArray().also { arr ->
        workoutTemplates.forEach { t ->
            arr.put(JSONObject().apply {
                put("name", t.name)
                put("created_at", t.createdAt)
                put("updated_at", t.updatedAt)
                put("entries", JSONArray().also { entriesArr ->
                    t.entries.forEach { e ->
                        entriesArr.put(JSONObject().apply {
                            put("move_name", e.moveName)
                        e.moveUuid?.let { put("move_uuid", it) }
                            put("move_idx", e.moveIdx)
                            put("set_no", e.setNo)
                            put("reps", e.reps)
                            put("weight", e.weight)
                            put("duration_seconds", e.durationSeconds)
                        })
                    }
                })
            })
        }
    })
    put("hiit_templates", JSONArray().also { arr ->
        hiitTemplates.forEach { t ->
            arr.put(JSONObject().apply {
                put("name", t.name)
                put("warmup_seconds", t.warmupSeconds)
                put("cooldown_seconds", t.cooldownSeconds)
                put("created_at", t.createdAt)
                put("updated_at", t.updatedAt)
                put("rounds", JSONArray().also { roundsArr ->
                    t.rounds.forEach { r ->
                        roundsArr.put(JSONObject().apply {
                            put("round_index", r.roundIndex)
                            put("move_name", r.moveName)
                        r.moveUuid?.let { put("move_uuid", it) }
                            put("activity_seconds", r.activitySeconds)
                            put("rest_seconds", r.restSeconds)
                        })
                    }
                })
            })
        }
    })
    put("workouts", JSONArray().also { arr ->
        workouts.forEach { w ->
            arr.put(JSONObject().apply {
                put("started_at", w.startedAt)
                put("ended_at", w.endedAt)
                put("duration_seconds", w.durationSeconds)
                if (w.avgHeartRateBpm != null) put("avg_heart_rate_bpm", w.avgHeartRateBpm)
                if (w.maxHeartRateBpm != null) put("max_heart_rate_bpm", w.maxHeartRateBpm)
                put("updated_at", w.updatedAt)
                put("entries", JSONArray().also { entriesArr ->
                    w.entries.forEach { e ->
                        entriesArr.put(JSONObject().apply {
                            put("move_name", e.moveName)
                        e.moveUuid?.let { put("move_uuid", it) }
                            put("move_idx", e.moveIdx)
                            put("set_no", e.setNo)
                            put("reps", e.reps)
                            put("weight", e.weight)
                            put("performed_at", e.performedAt)
                            put("side", e.side)
                            put("duration_seconds", e.durationSeconds)
                            put("is_skipped", e.isSkipped)
                        })
                    }
                })
            })
        }
    })
    put("hiit_workouts", JSONArray().also { arr ->
        hiitWorkouts.forEach { w ->
            arr.put(JSONObject().apply {
                put("started_at", w.startedAt)
                put("ended_at", w.endedAt)
                put("duration_seconds", w.durationSeconds)
                put("warmup_seconds", w.warmupSeconds)
                put("cooldown_seconds", w.cooldownSeconds)
                put("round_count", w.roundCount)
                put("total_activity_seconds", w.totalActivitySeconds)
                put("total_rest_seconds", w.totalRestSeconds)
                if (w.avgHeartRateBpm != null) put("avg_heart_rate_bpm", w.avgHeartRateBpm)
                if (w.maxHeartRateBpm != null) put("max_heart_rate_bpm", w.maxHeartRateBpm)
                put("template_name", w.templateName)
                put("updated_at", w.updatedAt)
                put("phases", JSONArray().also { phasesArr ->
                    w.phases.forEach { p ->
                        phasesArr.put(JSONObject().apply {
                            put("phase_index", p.phaseIndex)
                            put("phase_type", p.phaseType)
                            if (p.roundIndex != null) put("round_index", p.roundIndex)
                            if (p.moveName != null) put("move_name", p.moveName)
                            p.moveUuid?.let { put("move_uuid", it) }
                            put("duration_seconds", p.durationSeconds)
                        })
                    }
                })
            })
        }
    })
    put("regime_templates", JSONArray().also { arr ->
        regimeTemplates.forEach { t ->
            arr.put(JSONObject().apply {
                put("name", t.name)
                put("total_loops", t.totalLoops)
                put("loop_gap_days", t.loopGapDays)
                put("created_at", t.createdAt)
                put("updated_at", t.updatedAt)
                put("slots", slotsJson(t.slots))
            })
        }
    })
    put("active_regime", activeRegime?.let { a ->
        JSONObject().apply {
            put("name", a.name)
            put("total_loops", a.totalLoops)
            put("loop_gap_days", a.loopGapDays)
            put("started_at", a.startedAt)
            put("current_loop", a.currentLoop)
            put("current_slot_index", a.currentSlotIndex)
            put("current_slot_due_at", a.currentSlotDueAt)
            put("status", a.status)
            put("updated_at", a.updatedAt)
            put("slots", slotsJson(a.slots))
            put("log", JSONArray().also { logArr ->
                a.log.forEach { l ->
                    logArr.put(JSONObject().apply {
                        put("loop_no", l.loopNo)
                        put("slot_index", l.slotIndex)
                        put("fulfilled_kind", l.fulfilledKind)
                        if (l.workoutStartedAt != null) put("workout_started_at", l.workoutStartedAt)
                        if (l.hiitWorkoutStartedAt != null) put("hiit_workout_started_at", l.hiitWorkoutStartedAt)
                        if (l.fulfilledTemplateName != null) put("fulfilled_template_name", l.fulfilledTemplateName)
                        put("label", l.label)
                        put("completed_at", l.completedAt)
                    })
                }
            })
        }
    } ?: JSONObject.NULL)
    put("run_workouts", JSONArray().also { arr ->
        runWorkouts.forEach { r ->
            arr.put(JSONObject().apply {
                put("started_at", r.startedAt)
                put("ended_at", r.endedAt)
                put("activity_type", r.activityType)
                put("route_tag", r.routeTag)
                put("distance_m", r.distanceM)
                put("duration_s", r.durationS)
                if (r.avgPaceSPerKm != null) put("avg_pace_s_per_km", r.avgPaceSPerKm)
                put("max_speed_mps", r.maxSpeedMps)
                if (r.avgHeartRateBpm != null) put("avg_heart_rate_bpm", r.avgHeartRateBpm)
                if (r.maxHeartRateBpm != null) put("max_heart_rate_bpm", r.maxHeartRateBpm)
                put("splits", JSONArray().also { sArr ->
                    r.splits.forEach { split ->
                        sArr.put(JSONObject().apply {
                            put("km", split.km)
                            put("seconds", split.seconds)
                        })
                    }
                })
                put("points", JSONArray().also { pArr ->
                    r.points.forEach { point ->
                        pArr.put(JSONArray().put(point.lat).put(point.lon).put(point.t))
                    }
                })
                put("updated_at", r.updatedAt)
            })
        }
    })
    put("body_weights", JSONArray().also { arr ->
        bodyWeights.forEach { b ->
            arr.put(JSONObject().apply {
                put("date", b.date)
                put("grams", b.grams)
                put("updated_at", b.updatedAt)
            })
        }
    })
    profile?.let { p ->
        put("profile", JSONObject().apply {
            put("height_cm", p.heightCm ?: JSONObject.NULL)
            put("updated_at", p.updatedAt)
        })
    }
    put("blood_pressures", JSONArray().also { arr ->
        bloodPressures.forEach { b ->
            arr.put(JSONObject().apply {
                put("date", b.date)
                put("slot", b.slot)
                put("systolic", b.systolic)
                put("diastolic", b.diastolic)
                put("pulse", b.pulse ?: JSONObject.NULL)
                put("updated_at", b.updatedAt)
            })
        }
    })
    put("body_girths", JSONArray().also { arr ->
        bodyGirths.forEach { g ->
            arr.put(JSONObject().apply {
                put("date", g.date)
                put("kind", g.kind)
                put("mm", g.mm)
                put("updated_at", g.updatedAt)
            })
        }
    })
    put("run_records", JSONArray().also { arr ->
        runRecords.forEach { r ->
            arr.put(JSONObject().apply {
                put("distance_km", r.distanceKm)
                put("seconds", r.seconds)
                put("run_started_at", r.runStartedAt)
                put("updated_at", r.updatedAt)
            })
        }
    })
    put("tombstones", JSONArray().also { arr ->
        tombstones.forEach { t ->
            arr.put(JSONObject().apply {
                put("entity", t.entity)
                put("key", t.key)
                put("deleted_at", t.deletedAt)
            })
        }
    })
}

private fun slotsJson(slots: List<SyncRegimeSlotDto>): JSONArray = JSONArray().also { arr ->
    slots.forEach { s ->
        arr.put(JSONObject().apply {
            put("slot_index", s.slotIndex)
            put("kind", s.kind)
            put("template_name", s.templateName)
            put("gap_days", s.gapDays)
        })
    }
}

// ── JSON decoding ────────────────────────────────────────────────────────────

fun parseSyncDataset(json: JSONObject): SyncDataset {
    val moves = json.optJSONArray("moves").mapObjects { m ->
        SyncMoveDto(
            uuid = m.optString("uuid", ""),
            name = m.optString("name"),
            movementHeight = m.optString("movement_height", "LOWER"),
            movementGroup = m.optString("movement_group", "LEGS"),
            weightNote = m.optString("weight_note", ""),
            youtubeUrl = m.opt("youtube_url") as? String,
            isEnabled = m.optBoolean("is_enabled", true),
            laterality = m.optString("laterality", "BILATERAL"),
            trackingMode = m.optString("tracking_mode", ""),
            updatedAt = m.optLong("updated_at", 0)
        )
    }
    val workoutTemplates = json.optJSONArray("workout_templates").mapObjects { t ->
        SyncTemplateDto(
            name = t.optString("name"),
            createdAt = t.optLong("created_at", 0),
            updatedAt = t.optLong("updated_at", 0),
            entries = t.optJSONArray("entries").mapObjects { e ->
                SyncTemplateEntryDto(
                    moveName = e.optString("move_name"),
            moveUuid = e.optString("move_uuid").ifEmpty { null },
                    moveIdx = e.optInt("move_idx", 1),
                    setNo = e.optInt("set_no", 1),
                    reps = e.optInt("reps", 0),
                    weight = e.optDouble("weight", 0.0),
                    durationSeconds = e.optInt("duration_seconds", 0)
                )
            }
        )
    }
    val hiitTemplates = json.optJSONArray("hiit_templates").mapObjects { t ->
        SyncHiitTemplateDto(
            name = t.optString("name"),
            warmupSeconds = t.optInt("warmup_seconds", 0),
            cooldownSeconds = t.optInt("cooldown_seconds", 0),
            createdAt = t.optLong("created_at", 0),
            updatedAt = t.optLong("updated_at", 0),
            rounds = t.optJSONArray("rounds").mapObjects { r ->
                SyncHiitRoundDto(
                    roundIndex = r.optInt("round_index", 1),
                    moveName = r.optString("move_name"),
            moveUuid = r.optString("move_uuid").ifEmpty { null },
                    activitySeconds = r.optInt("activity_seconds", 30),
                    restSeconds = r.optInt("rest_seconds", 15)
                )
            }
        )
    }
    val workouts = json.optJSONArray("workouts").mapObjects { w ->
        SyncWorkoutDto(
            startedAt = w.optLong("started_at", 0),
            endedAt = w.optLong("ended_at", 0),
            durationSeconds = w.optLong("duration_seconds", 0),
            avgHeartRateBpm = if (w.has("avg_heart_rate_bpm") && !w.isNull("avg_heart_rate_bpm")) w.optInt("avg_heart_rate_bpm") else null,
            maxHeartRateBpm = if (w.has("max_heart_rate_bpm") && !w.isNull("max_heart_rate_bpm")) w.optInt("max_heart_rate_bpm") else null,
            updatedAt = w.optLong("updated_at", 0),
            entries = w.optJSONArray("entries").mapObjects { e ->
                SyncWorkoutEntryDto(
                    moveName = e.optString("move_name"),
            moveUuid = e.optString("move_uuid").ifEmpty { null },
                    moveIdx = e.optInt("move_idx", 1),
                    setNo = e.optInt("set_no", 1),
                    reps = e.optInt("reps", 0),
                    weight = e.optDouble("weight", 0.0),
                    performedAt = e.optLong("performed_at", 0),
                    side = e.optString("side", "BOTH"),
                    durationSeconds = e.optInt("duration_seconds", 0),
                    isSkipped = e.optBoolean("is_skipped", false)
                )
            }
        )
    }
    val hiitWorkouts = json.optJSONArray("hiit_workouts").mapObjects { w ->
        SyncHiitWorkoutDto(
            startedAt = w.optLong("started_at", 0),
            endedAt = w.optLong("ended_at", 0),
            durationSeconds = w.optLong("duration_seconds", 0),
            warmupSeconds = w.optInt("warmup_seconds", 0),
            cooldownSeconds = w.optInt("cooldown_seconds", 0),
            roundCount = w.optInt("round_count", 0),
            totalActivitySeconds = w.optInt("total_activity_seconds", 0),
            totalRestSeconds = w.optInt("total_rest_seconds", 0),
            avgHeartRateBpm = if (w.has("avg_heart_rate_bpm") && !w.isNull("avg_heart_rate_bpm")) w.optInt("avg_heart_rate_bpm") else null,
            maxHeartRateBpm = if (w.has("max_heart_rate_bpm") && !w.isNull("max_heart_rate_bpm")) w.optInt("max_heart_rate_bpm") else null,
            templateName = w.optString("template_name", ""),
            updatedAt = w.optLong("updated_at", 0),
            phases = w.optJSONArray("phases").mapObjects { p ->
                SyncHiitPhaseDto(
                    phaseIndex = p.optInt("phase_index", 1),
                    phaseType = p.optString("phase_type", "WORK"),
                    roundIndex = if (p.isNull("round_index")) null else p.optInt("round_index"),
                    moveName = if (p.isNull("move_name")) null else p.optString("move_name"),
                    moveUuid = p.optString("move_uuid").ifEmpty { null },
                    durationSeconds = p.optInt("duration_seconds", 0)
                )
            }
        )
    }
    val regimeTemplates = json.optJSONArray("regime_templates").mapObjects { t ->
        SyncRegimeTemplateDto(
            name = t.optString("name"),
            totalLoops = t.optInt("total_loops", 1),
            loopGapDays = t.optInt("loop_gap_days", 0),
            createdAt = t.optLong("created_at", 0),
            updatedAt = t.optLong("updated_at", 0),
            slots = parseSlots(t.optJSONArray("slots"))
        )
    }
    val activeRegime = json.optJSONObject("active_regime")?.let { a ->
        SyncActiveRegimeDto(
            name = a.optString("name"),
            totalLoops = a.optInt("total_loops", 1),
            loopGapDays = a.optInt("loop_gap_days", 0),
            startedAt = a.optLong("started_at", 0),
            currentLoop = a.optInt("current_loop", 1),
            currentSlotIndex = a.optInt("current_slot_index", 0),
            currentSlotDueAt = a.optLong("current_slot_due_at", 0),
            status = a.optString("status", "ACTIVE"),
            updatedAt = a.optLong("updated_at", 0),
            slots = parseSlots(a.optJSONArray("slots")),
            log = a.optJSONArray("log").mapObjects { l ->
                SyncRegimeLogDto(
                    loopNo = l.optInt("loop_no", 1),
                    slotIndex = l.optInt("slot_index", 0),
                    fulfilledKind = l.optString("fulfilled_kind", "STRENGTH"),
                    workoutStartedAt = if (l.isNull("workout_started_at")) null else l.optLong("workout_started_at"),
                    hiitWorkoutStartedAt = if (l.isNull("hiit_workout_started_at")) null else l.optLong("hiit_workout_started_at"),
                    fulfilledTemplateName = if (l.isNull("fulfilled_template_name")) null else l.optString("fulfilled_template_name"),
                    label = l.optString("label", ""),
                    completedAt = l.optLong("completed_at", 0)
                )
            }
        )
    }
    val tombstones = json.optJSONArray("tombstones").mapObjects { t ->
        SyncTombstoneDto(
            entity = t.optString("entity"),
            key = t.optString("key"),
            deletedAt = t.optLong("deleted_at", 0)
        )
    }
    val runWorkouts = json.optJSONArray("run_workouts").mapObjects { r ->
        SyncRunWorkoutDto(
            startedAt = r.optLong("started_at", 0),
            endedAt = r.optLong("ended_at", 0),
            activityType = r.optString("activity_type", "running"),
            routeTag = r.optString("route_tag", ""),
            distanceM = r.optDouble("distance_m", 0.0),
            durationS = r.optLong("duration_s", 0),
            avgPaceSPerKm = if (r.has("avg_pace_s_per_km") && !r.isNull("avg_pace_s_per_km")) {
                r.optDouble("avg_pace_s_per_km")
            } else {
                null
            },
            maxSpeedMps = r.optDouble("max_speed_mps", 0.0),
            avgHeartRateBpm = if (r.has("avg_heart_rate_bpm") && !r.isNull("avg_heart_rate_bpm")) r.optInt("avg_heart_rate_bpm") else null,
            maxHeartRateBpm = if (r.has("max_heart_rate_bpm") && !r.isNull("max_heart_rate_bpm")) r.optInt("max_heart_rate_bpm") else null,
            splits = r.optJSONArray("splits").mapObjects { split ->
                SyncRunSplitDto(km = split.optInt("km"), seconds = split.optInt("seconds"))
            },
            points = run {
                val pArr = r.optJSONArray("points")
                if (pArr == null) {
                    emptyList()
                } else {
                    (0 until pArr.length()).map { i ->
                        val p = pArr.getJSONArray(i)
                        SyncRunPointDto(lat = p.getDouble(0), lon = p.getDouble(1), t = p.getLong(2))
                    }
                }
            },
            updatedAt = r.optLong("updated_at", 0)
        )
    }

    val bodyWeights = json.optJSONArray("body_weights").mapObjects { b ->
        SyncBodyWeightDto(
            date = b.optString("date"),
            grams = b.optLong("grams", 0),
            updatedAt = b.optLong("updated_at", 0)
        )
    }

    val profile = json.optJSONObject("profile")?.let { p ->
        SyncProfileDto(
            heightCm = if (p.isNull("height_cm")) null else p.optInt("height_cm"),
            updatedAt = p.optLong("updated_at", 0)
        )
    }

    val bloodPressures = json.optJSONArray("blood_pressures").mapObjects { b ->
        SyncBloodPressureDto(
            date = b.optString("date"),
            slot = b.optString("slot"),
            systolic = b.optInt("systolic", 0),
            diastolic = b.optInt("diastolic", 0),
            pulse = if (b.isNull("pulse")) null else b.optInt("pulse"),
            updatedAt = b.optLong("updated_at", 0)
        )
    }

    val bodyGirths = json.optJSONArray("body_girths").mapObjects { g ->
        SyncBodyGirthDto(
            date = g.optString("date"),
            kind = g.optString("kind"),
            mm = g.optInt("mm", 0),
            updatedAt = g.optLong("updated_at", 0)
        )
    }

    val runRecords = json.optJSONArray("run_records").mapObjects { r ->
        SyncRunRecordDto(
            distanceKm = r.optInt("distance_km", 0),
            seconds = r.optInt("seconds", 0),
            runStartedAt = r.optLong("run_started_at", 0),
            updatedAt = r.optLong("updated_at", 0)
        )
    }

    return SyncDataset(
        moves = moves,
        workoutTemplates = workoutTemplates,
        hiitTemplates = hiitTemplates,
        workouts = workouts,
        hiitWorkouts = hiitWorkouts,
        regimeTemplates = regimeTemplates,
        activeRegime = activeRegime,
        runWorkouts = runWorkouts,
        bodyWeights = bodyWeights,
        profile = profile,
        bloodPressures = bloodPressures,
        bodyGirths = bodyGirths,
        runRecords = runRecords,
        tombstones = tombstones
    )
}

private fun parseSlots(array: JSONArray?): List<SyncRegimeSlotDto> = array.mapObjects { s ->
    SyncRegimeSlotDto(
        slotIndex = s.optInt("slot_index", 0),
        kind = s.optString("kind", "STRENGTH"),
        templateName = s.optString("template_name", ""),
        gapDays = s.optInt("gap_days", 0)
    )
}

private inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val result = ArrayList<T>(length())
    for (i in 0 until length()) {
        result.add(transform(getJSONObject(i)))
    }
    return result
}
