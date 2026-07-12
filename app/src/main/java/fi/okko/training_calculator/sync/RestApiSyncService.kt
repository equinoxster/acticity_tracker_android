package fi.okko.training_calculator.sync

import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.RegimeRepository
import fi.okko.training_calculator.data.RegimeSlotKind
import fi.okko.training_calculator.data.RemoteHiitPhase
import fi.okko.training_calculator.data.RemoteHiitRound
import fi.okko.training_calculator.data.RemoteTemplateEntry
import fi.okko.training_calculator.data.RemoteWorkoutEntry
import fi.okko.training_calculator.data.SyncMeta
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.WorkoutEntryItem
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.settings.SyncSettingsStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

// ── Result types ───────────────────────────────────────────────────────────────

sealed class RestApiResult {
    data object Success : RestApiResult()
    data object NotConfigured : RestApiResult()
    data class Failure(val message: String) : RestApiResult()
}

data class RestImportStats(
    val importedMoves: Int = 0,
    val importedWorkouts: Int = 0,
    val importedHiitWorkouts: Int = 0,
    val importedTemplates: Int = 0,
    val importedHiitTemplates: Int = 0
)

data class RestUploadStats(
    val uploadedMoves: Int = 0,
    val uploadedWorkouts: Int = 0,
    val uploadedHiitWorkouts: Int = 0,
    val uploadedTemplates: Int = 0,
    val uploadedHiitTemplates: Int = 0
)

sealed class RestSyncResult {
    data class Success(val stats: RestImportStats) : RestSyncResult()
    data object NotConfigured : RestSyncResult()
    data class Failure(val message: String) : RestSyncResult()
}

sealed class RestUploadResult {
    data class Success(val stats: RestUploadStats) : RestUploadResult()
    data object NotConfigured : RestUploadResult()
    data class Failure(val message: String) : RestUploadResult()
}

/** Result of the two-way full sync (push all, then pull + LWW merge). */
sealed class RestSyncAllResult {
    data class Success(val pushed: RestUploadStats, val pulled: RestImportStats) : RestSyncAllResult()
    data object NotConfigured : RestSyncAllResult()
    data object SkippedActiveSession : RestSyncAllResult()
    data class Failure(val message: String) : RestSyncAllResult()
}

// ── Service ────────────────────────────────────────────────────────────────────

class RestApiSyncService(
    private val syncSettingsStore: SyncSettingsStore,
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository,
    private val regimeRepository: RegimeRepository? = null,
    private val dbHelper: TrainingDbHelper? = null
) {

    private data class MoveResolution(
        val moveId: Long,
        val inserted: Boolean
    )

    companion object {
        const val SYNC_PATH = "/sync"
        const val MOVES_PATH = "/moves"

        // Single serializer for workout entries so the per-workout upload and the
        // bulk /sync upload cannot drift apart: the pull side defaults a missing
        // "side" to BOTH, which silently flattens unilateral LEFT/RIGHT history.
        fun workoutEntryJson(e: WorkoutEntryItem): JSONObject = JSONObject().apply {
            put("move_name", e.moveName)
            put("move_idx", e.moveIdx)
            put("set_no", e.setNo)
            put("reps", e.reps)
            put("weight", e.weight)
            put("performed_at", e.performedAtMillis)
            put("side", e.side.name)
            put("duration_seconds", e.durationSeconds)
        }

        // Single serializer for moves so pushMoves and the bulk /sync upload
        // cannot drift apart.
        fun moveJson(m: MoveItem): JSONObject = JSONObject().apply {
            put("name", m.name)
            put("movement_height", m.movementHeight.name)
            put("movement_group", m.movementGroup.name)
            put("weight_note", m.weightNote)
            put("is_enabled", m.isEnabled)
            put("laterality", m.laterality.name)
            put("tracking_mode", m.trackingMode.name)
            put("updated_at", m.updatedAtMillis)
        }

        // Android's org.json optString() coerces a JSON null value to the
        // literal string "null" (unlike the reference JSON-java used in unit
        // tests), so string reads on the import path must go through this
        // isNull guard.
        fun optStringOrDefault(json: JSONObject, key: String, fallback: String = ""): String =
            if (json.isNull(key)) fallback else json.optString(key, fallback)
    }

    // ── Upload workout (called after standard workout completion) ──────────────

    fun uploadWorkout(workoutId: Long): RestApiResult {
        val (baseUrl, apiKey, postPath) = getRestConfig() ?: return RestApiResult.NotConfigured

        val summary = workoutRepository.getWorkoutSummaryById(workoutId)
            ?: return RestApiResult.Failure("Workout $workoutId not found.")
        val entries = workoutRepository.getWorkoutEntries(workoutId)

        val json = JSONObject().apply {
            put("type", "standard")
            put("started_at", summary.startedAtMillis)
            put("ended_at", summary.endedAtMillis)
            put("duration_seconds", summary.durationSeconds)
            put("updated_at", summary.updatedAtMillis)
            put("entries", JSONArray().also { arr ->
                entries.forEach { e -> arr.put(workoutEntryJson(e)) }
            })
        }

        return doPost(joinUrl(baseUrl, postPath), apiKey, json.toString())
    }

    // ── Upload HIIT workout (called after HIIT workout completion) ─────────────

    fun uploadHiitWorkout(workoutId: Long): RestApiResult {
        val (baseUrl, apiKey, postPath) = getRestConfig() ?: return RestApiResult.NotConfigured

        val summary = workoutRepository.getHiitWorkoutSummaryById(workoutId)
            ?: return RestApiResult.Failure("HIIT workout $workoutId not found.")
        val phases = workoutRepository.getHiitWorkoutPhasesDetailed(workoutId)

        val json = JSONObject().apply {
            put("type", "hiit")
            put("started_at", summary.startedAtMillis)
            put("ended_at", summary.endedAtMillis)
            put("duration_seconds", summary.durationSeconds)
            put("updated_at", summary.updatedAtMillis)
            put("warmup_seconds", summary.warmupSeconds)
            put("cooldown_seconds", summary.cooldownSeconds)
            put("round_count", summary.roundCount)
            put("total_activity_seconds", summary.totalActivitySeconds)
            put("total_rest_seconds", summary.totalRestSeconds)
            put("template_name", summary.templateName)
            put("phases", JSONArray().also { arr ->
                phases.forEach { p ->
                    arr.put(JSONObject().apply {
                        put("phase_index", p.phaseIndex)
                        put("phase_type", p.phaseType.name)
                        if (p.roundIndex != null) put("round_index", p.roundIndex)
                        if (p.moveName != null) put("move_name", p.moveName)
                        put("duration_seconds", p.durationSeconds)
                    })
                }
            })
        }

        return doPost(joinUrl(baseUrl, postPath), apiKey, json.toString())
    }

    // ── Push moves to server ───────────────────────────────────────────────────

    /**
     * Pushes moves to the server.
     * @param moveIds if null, push all moves; otherwise push only the specified IDs.
     */
    fun pushMoves(moveIds: List<Long>? = null): RestApiResult {
        val (baseUrl, apiKey, _) = getRestConfig() ?: return RestApiResult.NotConfigured

        val allMoves = moveRepository.getMoves(includeDisabled = true)
        val movesToPush = if (moveIds == null) allMoves else allMoves.filter { it.id in moveIds }
        if (movesToPush.isEmpty()) return RestApiResult.Failure("No moves to push.")

        val json = JSONArray().also { arr ->
            movesToPush.forEach { m -> arr.put(moveJson(m)) }
        }

        return doPost(joinUrl(baseUrl, MOVES_PATH), apiKey, json.toString())
    }

    // ── Pull all remote data and import missing items ──────────────────────────

    fun pullAndImportData(): RestSyncResult {
        val (baseUrl, apiKey, _) = getRestConfig() ?: return RestSyncResult.NotConfigured

        val syncUrl = joinUrl(baseUrl, SYNC_PATH)
        val response = doGet(syncUrl, apiKey)
        val body = response.getOrElse { return RestSyncResult.Failure(it.message ?: "Network error") }

        return try {
            val json = JSONObject(body)
            val stats = importRemoteData(json)
            RestSyncResult.Success(stats)
        } catch (e: Exception) {
            RestSyncResult.Failure("Failed to parse server response: ${e.message}")
        }
    }

    /**
     * Uploads all local data to the server as one JSON document.
     * Target endpoint: POST <baseUrl>/sync
     */
    fun pushAllDataToServer(): RestUploadResult {
        val (baseUrl, apiKey, _) = getRestConfig() ?: return RestUploadResult.NotConfigured

        return try {
            val moves = moveRepository.getMoves(includeDisabled = true)
            val templates = workoutRepository.getTemplates()
            val hiitTemplates = workoutRepository.getHiitTemplates()
            // The upload payload never uses workout composition; skip computing it.
            val workouts = workoutRepository.getWorkoutHistory(includeComposition = false)
            val hiitWorkouts = workoutRepository.getHiitWorkoutHistory()

            val payload = JSONObject().apply {
                put("moves", JSONArray().also { arr ->
                    moves.forEach { move -> arr.put(moveJson(move)) }
                })

                put("workout_templates", JSONArray().also { arr ->
                    templates.forEach { template ->
                        val entries = workoutRepository.getTemplateEntries(template.id)
                        arr.put(JSONObject().apply {
                            put("name", template.name)
                            put("created_at", template.createdAtMillis)
                            put("entries", JSONArray().also { entriesArray ->
                                entries.forEach { entry ->
                                    entriesArray.put(JSONObject().apply {
                                        put("move_name", entry.moveName)
                                        put("move_idx", entry.moveIdx)
                                        put("set_no", entry.setNo)
                                        put("reps", entry.reps)
                                        put("weight", entry.weight)
                                        put("duration_seconds", entry.durationSeconds)
                                    })
                                }
                            })
                        })
                    }
                })

                put("hiit_templates", JSONArray().also { arr ->
                    hiitTemplates.forEach { template ->
                        val rounds = workoutRepository.getHiitTemplateRounds(template.id)
                        arr.put(JSONObject().apply {
                            put("name", template.name)
                            put("warmup_seconds", template.warmupSeconds)
                            put("cooldown_seconds", template.cooldownSeconds)
                            put("created_at", template.createdAtMillis)
                            put("rounds", JSONArray().also { roundsArray ->
                                rounds.forEach { round ->
                                    roundsArray.put(JSONObject().apply {
                                        put("round_index", round.roundIndex)
                                        put("move_name", round.moveName)
                                        put("activity_seconds", round.activitySeconds)
                                        put("rest_seconds", round.restSeconds)
                                    })
                                }
                            })
                        })
                    }
                })

                put("workouts", JSONArray().also { arr ->
                    workouts.forEach { workout ->
                        val entries = workoutRepository.getWorkoutEntries(workout.id)
                        arr.put(JSONObject().apply {
                            put("started_at", workout.startedAtMillis)
                            put("ended_at", workout.endedAtMillis)
                            put("duration_seconds", workout.durationSeconds)
                            put("entries", JSONArray().also { entriesArray ->
                                entries.forEach { entry -> entriesArray.put(workoutEntryJson(entry)) }
                            })
                        })
                    }
                })

                put("hiit_workouts", JSONArray().also { arr ->
                    hiitWorkouts.forEach { workout ->
                        val phases = workoutRepository.getHiitWorkoutPhasesDetailed(workout.id)
                        arr.put(JSONObject().apply {
                            put("started_at", workout.startedAtMillis)
                            put("ended_at", workout.endedAtMillis)
                            put("duration_seconds", workout.durationSeconds)
                            put("warmup_seconds", workout.warmupSeconds)
                            put("cooldown_seconds", workout.cooldownSeconds)
                            put("round_count", workout.roundCount)
                            put("total_activity_seconds", workout.totalActivitySeconds)
                            put("total_rest_seconds", workout.totalRestSeconds)
                            put("template_name", workout.templateName)
                            put("phases", JSONArray().also { phasesArray ->
                                phases.forEach { phase ->
                                    phasesArray.put(JSONObject().apply {
                                        put("phase_index", phase.phaseIndex)
                                        put("phase_type", phase.phaseType.name)
                                        if (phase.roundIndex != null) put("round_index", phase.roundIndex)
                                        if (phase.moveName != null) put("move_name", phase.moveName)
                                        put("duration_seconds", phase.durationSeconds)
                                    })
                                }
                            })
                        })
                    }
                })
            }

            when (val postResult = doPost(joinUrl(baseUrl, SYNC_PATH), apiKey, payload.toString())) {
                RestApiResult.Success -> RestUploadResult.Success(
                    RestUploadStats(
                        uploadedMoves = moves.size,
                        uploadedWorkouts = workouts.size,
                        uploadedHiitWorkouts = hiitWorkouts.size,
                        uploadedTemplates = templates.size,
                        uploadedHiitTemplates = hiitTemplates.size
                    )
                )
                RestApiResult.NotConfigured -> RestUploadResult.NotConfigured
                is RestApiResult.Failure -> RestUploadResult.Failure(postResult.message)
            }
        } catch (e: Exception) {
            RestUploadResult.Failure("Failed to build upload payload: ${e.message}")
        }
    }

    // ── Internal: import logic ─────────────────────────────────────────────────

    private fun importRemoteData(json: JSONObject): RestImportStats {
        var importedMoves = 0
        var importedWorkouts = 0
        var importedHiitWorkouts = 0
        var importedTemplates = 0
        var importedHiitTemplates = 0

        // 1. Import moves first (other data references them by name)
        val movesArray = json.optJSONArray("moves") ?: JSONArray()
        for (i in 0 until movesArray.length()) {
            val m = movesArray.getJSONObject(i)
            val name = optStringOrDefault(m, "name").trim()
            if (name.isBlank()) continue
            val newId = moveRepository.addMoveIfNotExists(
                name = name,
                movementHeight = optStringOrDefault(m, "movement_height", "LOWER"),
                movementGroup = optStringOrDefault(m, "movement_group", "LEGS"),
                weightNote = optStringOrDefault(m, "weight_note"),
                isEnabled = m.optBoolean("is_enabled", true),
                laterality = optStringOrDefault(m, "laterality", "BILATERAL"),
                trackingMode = optStringOrDefault(m, "tracking_mode", "WEIGHT")
            )
            if (newId != null) importedMoves++
        }

        // Build move name -> ID lookup (case-insensitive). Keys must come from
        // normalizeMoveKey, and remote move names are trimmed at parse time,
        // because WorkoutRepository's insert*FromRemote consumers probe this
        // map with moveName.lowercase() without trimming.
        val moveIdByName: MutableMap<String, Long> = moveRepository.getMoves(includeDisabled = true)
            .associate { normalizeMoveKey(it.name) to it.id }
            .toMutableMap()

        // 2. Import workout templates
        val templatesArray = json.optJSONArray("workout_templates") ?: JSONArray()
        for (i in 0 until templatesArray.length()) {
            val t = templatesArray.getJSONObject(i)
            val name = optStringOrDefault(t, "name").trim()
            if (name.isBlank()) continue
            if (workoutRepository.templateExistsByName(name)) continue
            val createdAt = t.optLong("created_at", System.currentTimeMillis())
            val entriesArr = t.optJSONArray("entries") ?: JSONArray()
            val entries = (0 until entriesArr.length()).map { j ->
                val e = entriesArr.getJSONObject(j)
                RemoteTemplateEntry(
                    moveName = optStringOrDefault(e, "move_name").trim(),
                    moveIdx = e.optInt("move_idx", 1),
                    setNo = e.optInt("set_no", 1),
                    reps = e.optInt("reps", 0),
                    weight = e.optDouble("weight", 0.0),
                    durationSeconds = e.optInt("duration_seconds", 0)
                )
            }
            entries.forEach { entry ->
                resolveMove(entry.moveName, moveIdByName)?.let { resolution ->
                    if (resolution.inserted) importedMoves += 1
                }
            }
            if (workoutRepository.insertWorkoutTemplateFromRemote(name, createdAt, entries, moveIdByName)) {
                importedTemplates++
            }
        }

        // 3. Import HIIT templates
        val hiitTemplatesArray = json.optJSONArray("hiit_templates") ?: JSONArray()
        for (i in 0 until hiitTemplatesArray.length()) {
            val t = hiitTemplatesArray.getJSONObject(i)
            val name = optStringOrDefault(t, "name").trim()
            if (name.isBlank()) continue
            if (workoutRepository.hiitTemplateExistsByName(name)) continue
            val warmupSeconds = t.optInt("warmup_seconds", 0)
            val cooldownSeconds = t.optInt("cooldown_seconds", 0)
            val createdAt = t.optLong("created_at", System.currentTimeMillis())
            val roundsArr = t.optJSONArray("rounds") ?: JSONArray()
            val rounds = (0 until roundsArr.length()).map { j ->
                val r = roundsArr.getJSONObject(j)
                RemoteHiitRound(
                    roundIndex = r.optInt("round_index", j + 1),
                    moveName = optStringOrDefault(r, "move_name").trim(),
                    activitySeconds = r.optInt("activity_seconds", 30),
                    restSeconds = r.optInt("rest_seconds", 15)
                )
            }
            rounds.forEach { round ->
                resolveMove(round.moveName, moveIdByName)?.let { resolution ->
                    if (resolution.inserted) importedMoves += 1
                }
            }
            val newId = workoutRepository.insertHiitTemplateFromRemote(
                name, warmupSeconds, cooldownSeconds, createdAt, rounds, moveIdByName
            )
            if (newId != null) importedHiitTemplates++
        }

        // 4. Import standard workouts
        val workoutsArray = json.optJSONArray("workouts") ?: JSONArray()
        for (i in 0 until workoutsArray.length()) {
            val w = workoutsArray.getJSONObject(i)
            val startedAt = w.optLong("started_at", 0L)
            if (startedAt == 0L) continue
            if (workoutRepository.workoutExistsByStartedAt(startedAt)) continue
            val endedAt = w.optLong("ended_at", startedAt)
            val durationSeconds = w.optLong("duration_seconds", 0L)
            val entriesArr = w.optJSONArray("entries") ?: JSONArray()
            val entries = (0 until entriesArr.length()).map { j ->
                val e = entriesArr.getJSONObject(j)
                RemoteWorkoutEntry(
                    moveName = optStringOrDefault(e, "move_name").trim(),
                    moveIdx = e.optInt("move_idx", 1),
                    setNo = e.optInt("set_no", 1),
                    reps = e.optInt("reps", 0),
                    weight = e.optDouble("weight", 0.0),
                    performedAt = e.optLong("performed_at", startedAt),
                    side = optStringOrDefault(e, "side", "BOTH"),
                    durationSeconds = e.optInt("duration_seconds", 0)
                )
            }
            entries.forEach { entry ->
                resolveMove(entry.moveName, moveIdByName)?.let { resolution ->
                    if (resolution.inserted) importedMoves += 1
                }
            }
            if (workoutRepository.insertWorkoutFromRemote(startedAt, endedAt, durationSeconds, entries, moveIdByName)) {
                importedWorkouts++
            }
        }

        // 5. Import HIIT workouts (templates must exist first)
        val hiitWorkoutsArray = json.optJSONArray("hiit_workouts") ?: JSONArray()
        for (i in 0 until hiitWorkoutsArray.length()) {
            val w = hiitWorkoutsArray.getJSONObject(i)
            val startedAt = w.optLong("started_at", 0L)
            if (startedAt == 0L) continue
            if (workoutRepository.hiitWorkoutExistsByStartedAt(startedAt)) continue
            val endedAt = w.optLong("ended_at", startedAt)
            val durationSeconds = w.optLong("duration_seconds", 0L)
            val warmupSeconds = w.optInt("warmup_seconds", 0)
            val cooldownSeconds = w.optInt("cooldown_seconds", 0)
            val roundCount = w.optInt("round_count", 0)
            val totalActivitySeconds = w.optInt("total_activity_seconds", 0)
            val totalRestSeconds = w.optInt("total_rest_seconds", 0)
            val templateName = optStringOrDefault(w, "template_name").trim()
            val templateId = workoutRepository.findOrCreateHiitTemplateByName(templateName) ?: continue
            val phasesArr = w.optJSONArray("phases") ?: JSONArray()
            val phases = (0 until phasesArr.length()).map { j ->
                val p = phasesArr.getJSONObject(j)
                RemoteHiitPhase(
                    phaseIndex = p.optInt("phase_index", j + 1),
                    phaseType = optStringOrDefault(p, "phase_type", "WORK"),
                    roundIndex = if (p.isNull("round_index")) null else p.optInt("round_index"),
                    moveName = if (p.isNull("move_name")) null else p.optString("move_name").trim(),
                    durationSeconds = p.optInt("duration_seconds", 30)
                )
            }
            phases.forEach { phase ->
                resolveMove(phase.moveName, moveIdByName)?.let { resolution ->
                    if (resolution.inserted) importedMoves += 1
                }
            }
            if (workoutRepository.insertHiitWorkoutFromRemote(
                    startedAt, endedAt, durationSeconds,
                    warmupSeconds, cooldownSeconds, roundCount,
                    totalActivitySeconds, totalRestSeconds,
                    templateId, phases, moveIdByName
                )
            ) {
                importedHiitWorkouts++
            }
        }

        return RestImportStats(
            importedMoves = importedMoves,
            importedWorkouts = importedWorkouts,
            importedHiitWorkouts = importedHiitWorkouts,
            importedTemplates = importedTemplates,
            importedHiitTemplates = importedHiitTemplates
        )
    }

    // ── Two-way full sync (contract v2) ─────────────────────────────────────────

    /**
     * Stateless two-way sync: push the complete local dataset (server merges LWW),
     * then pull the server's dataset and merge it locally by the same rules. Any
     * successful run converges both sides, so a lost after-workout upload needs no
     * retry bookkeeping. Skipped while a session is open so live rows are never
     * replaced mid-workout.
     */
    fun syncAll(): RestSyncAllResult {
        val (baseUrl, apiKey, _) = getRestConfig() ?: return RestSyncAllResult.NotConfigured
        if (regimeRepository == null || dbHelper == null) {
            return RestSyncAllResult.Failure("Sync service is missing its regime/db wiring.")
        }
        if (workoutRepository.hasOpenSession()) return RestSyncAllResult.SkippedActiveSession

        val local = try {
            buildSyncDataset()
        } catch (e: Exception) {
            return RestSyncAllResult.Failure("Failed to build sync payload: ${e.message}")
        }
        val pushedStats = RestUploadStats(
            uploadedMoves = local.moves.size,
            uploadedWorkouts = local.workouts.size,
            uploadedHiitWorkouts = local.hiitWorkouts.size,
            uploadedTemplates = local.workoutTemplates.size,
            uploadedHiitTemplates = local.hiitTemplates.size
        )

        when (val postResult = doPost(joinUrl(baseUrl, SYNC_PATH), apiKey, local.toJson().toString())) {
            RestApiResult.Success -> Unit
            RestApiResult.NotConfigured -> return RestSyncAllResult.NotConfigured
            is RestApiResult.Failure -> return RestSyncAllResult.Failure(postResult.message)
        }

        val body = doGet(joinUrl(baseUrl, SYNC_PATH), apiKey)
            .getOrElse { return RestSyncAllResult.Failure(it.message ?: "Network error") }
        val remote = try {
            parseSyncDataset(JSONObject(body))
        } catch (e: Exception) {
            return RestSyncAllResult.Failure("Failed to parse server response: ${e.message}")
        }
        return try {
            RestSyncAllResult.Success(pushedStats, applySyncDataset(remote))
        } catch (e: Exception) {
            RestSyncAllResult.Failure("Failed to apply server data: ${e.message}")
        }
    }

    private fun buildSyncDataset(): SyncDataset {
        val moves = moveRepository.getMoves(includeDisabled = true).map { m ->
            SyncMoveDto(
                name = m.name,
                movementHeight = m.movementHeight.name,
                movementGroup = m.movementGroup.name,
                weightNote = m.weightNote,
                isEnabled = m.isEnabled,
                laterality = m.laterality.name,
                trackingMode = m.trackingMode.name,
                updatedAt = m.updatedAtMillis
            )
        }
        val workoutTemplates = workoutRepository.getTemplates().map { template ->
            SyncTemplateDto(
                name = template.name,
                createdAt = template.createdAtMillis,
                updatedAt = template.updatedAtMillis,
                entries = workoutRepository.getTemplateEntries(template.id).map { e ->
                    SyncTemplateEntryDto(
                        moveName = e.moveName,
                        moveIdx = e.moveIdx,
                        setNo = e.setNo,
                        reps = e.reps,
                        weight = e.weight,
                        durationSeconds = e.durationSeconds
                    )
                }
            )
        }
        val hiitTemplates = workoutRepository.getHiitTemplates().map { template ->
            SyncHiitTemplateDto(
                name = template.name,
                warmupSeconds = template.warmupSeconds,
                cooldownSeconds = template.cooldownSeconds,
                createdAt = template.createdAtMillis,
                updatedAt = template.updatedAtMillis,
                rounds = workoutRepository.getHiitTemplateRounds(template.id).map { r ->
                    SyncHiitRoundDto(
                        roundIndex = r.roundIndex,
                        moveName = r.moveName,
                        activitySeconds = r.activitySeconds,
                        restSeconds = r.restSeconds
                    )
                }
            )
        }
        val workouts = workoutRepository.getWorkoutHistory(includeComposition = false).map { w ->
            SyncWorkoutDto(
                startedAt = w.startedAtMillis,
                endedAt = w.endedAtMillis,
                durationSeconds = w.durationSeconds,
                updatedAt = w.updatedAtMillis,
                entries = workoutRepository.getWorkoutEntries(w.id).map { e ->
                    SyncWorkoutEntryDto(
                        moveName = e.moveName,
                        moveIdx = e.moveIdx,
                        setNo = e.setNo,
                        reps = e.reps,
                        weight = e.weight,
                        performedAt = e.performedAtMillis,
                        side = e.side.name,
                        durationSeconds = e.durationSeconds
                    )
                }
            )
        }
        val hiitWorkouts = workoutRepository.getHiitWorkoutHistory().map { w ->
            SyncHiitWorkoutDto(
                startedAt = w.startedAtMillis,
                endedAt = w.endedAtMillis,
                durationSeconds = w.durationSeconds,
                warmupSeconds = w.warmupSeconds,
                cooldownSeconds = w.cooldownSeconds,
                roundCount = w.roundCount,
                totalActivitySeconds = w.totalActivitySeconds,
                totalRestSeconds = w.totalRestSeconds,
                templateName = w.templateName,
                updatedAt = w.updatedAtMillis,
                phases = workoutRepository.getHiitWorkoutPhasesDetailed(w.id).map { p ->
                    SyncHiitPhaseDto(
                        phaseIndex = p.phaseIndex,
                        phaseType = p.phaseType.name,
                        roundIndex = p.roundIndex,
                        moveName = p.moveName,
                        durationSeconds = p.durationSeconds
                    )
                }
            )
        }
        val tombstones = mutableListOf<SyncTombstoneDto>()
        requireNotNull(dbHelper).readableDatabase.rawQuery(
            "SELECT entity, key, deleted_at FROM sync_tombstones ORDER BY entity, key",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tombstones += SyncTombstoneDto(
                    entity = cursor.getString(0),
                    key = cursor.getString(1),
                    deletedAt = cursor.getLong(2)
                )
            }
        }
        val regime = requireNotNull(regimeRepository)
        return SyncDataset(
            moves = moves,
            workoutTemplates = workoutTemplates,
            hiitTemplates = hiitTemplates,
            workouts = workouts,
            hiitWorkouts = hiitWorkouts,
            regimeTemplates = regime.exportRegimeTemplates(),
            activeRegime = regime.exportActiveRegime(
                workoutStartedAtResolver = workoutRepository::getWorkoutStartedAt,
                hiitWorkoutStartedAtResolver = workoutRepository::getHiitWorkoutStartedAt
            ),
            tombstones = tombstones
        )
    }

    /**
     * LWW merge of the server dataset into the local DB. Each item applies in its
     * own repository transaction — deliberately NOT one outer transaction, because a
     * single bad item must not roll back the rest, and the merge is idempotent (the
     * next sync re-applies anything missed).
     */
    private fun applySyncDataset(remote: SyncDataset): RestImportStats {
        val db = requireNotNull(dbHelper).writableDatabase
        val regime = requireNotNull(regimeRepository)
        var importedMoves = 0
        var importedWorkouts = 0
        var importedHiitWorkouts = 0
        var importedTemplates = 0
        var importedHiitTemplates = 0

        // 1. Tombstones: merge, then apply (delete strictly-older local rows).
        remote.tombstones.forEach { t ->
            SyncMeta.mergeTombstone(db, t.entity, t.key, t.deletedAt)
            applyRemoteTombstone(db, t)
        }

        // 2. Moves: LWW update existing, insert missing (unless tombstoned newer).
        remote.moves.forEach { m ->
            val name = m.name.trim()
            if (name.isEmpty()) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.MOVE, SyncMeta.nameKey(name), m.updatedAt)) return@forEach
            if (moveRepository.getMoveIdByName(name) != null) {
                if (moveRepository.applyRemoteMove(
                        name, m.movementHeight, m.movementGroup, m.weightNote,
                        m.isEnabled, m.laterality, m.trackingMode.ifEmpty { "WEIGHT" }, m.updatedAt
                    )
                ) {
                    importedMoves++
                }
            } else if (
                moveRepository.addMoveIfNotExists(
                    name = name,
                    movementHeight = m.movementHeight,
                    movementGroup = m.movementGroup,
                    weightNote = m.weightNote,
                    isEnabled = m.isEnabled,
                    laterality = m.laterality,
                    trackingMode = m.trackingMode.ifEmpty { "WEIGHT" },
                    updatedAtMillis = m.updatedAt
                ) != null
            ) {
                importedMoves++
            }
        }

        val moveIdByName: MutableMap<String, Long> = moveRepository.getMoves(includeDisabled = true)
            .associate { normalizeMoveKey(it.name) to it.id }
            .toMutableMap()

        fun ensureMove(moveName: String?): Long? {
            val trimmed = moveName?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            moveIdByName[normalizeMoveKey(trimmed)]?.let { return it }
            val newId = moveRepository.addMoveIfNotExists(trimmed) ?: moveRepository.getMoveIdByName(trimmed)
            if (newId != null) {
                moveIdByName[normalizeMoveKey(trimmed)] = newId
                importedMoves++
            }
            return newId
        }

        // 3. Workout templates.
        remote.workoutTemplates.forEach { t ->
            val name = t.name.trim()
            if (name.isEmpty()) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.WORKOUT_TEMPLATE, SyncMeta.nameKey(name), t.updatedAt)) return@forEach
            t.entries.forEach { ensureMove(it.moveName) }
            val entries = t.entries.map { e ->
                RemoteTemplateEntry(
                    moveName = e.moveName.trim(), moveIdx = e.moveIdx, setNo = e.setNo,
                    reps = e.reps, weight = e.weight, durationSeconds = e.durationSeconds
                )
            }
            val applied = if (workoutRepository.templateExistsByName(name)) {
                workoutRepository.replaceWorkoutTemplateFromRemote(name, t.createdAt, entries, moveIdByName, t.updatedAt)
            } else {
                workoutRepository.insertWorkoutTemplateFromRemote(name, t.createdAt, entries, moveIdByName, t.updatedAt)
            }
            if (applied) importedTemplates++
        }

        // 4. HIIT templates.
        remote.hiitTemplates.forEach { t ->
            val name = t.name.trim()
            if (name.isEmpty()) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.HIIT_TEMPLATE, SyncMeta.nameKey(name), t.updatedAt)) return@forEach
            t.rounds.forEach { ensureMove(it.moveName) }
            val rounds = t.rounds.map { r ->
                RemoteHiitRound(
                    roundIndex = r.roundIndex, moveName = r.moveName.trim(),
                    activitySeconds = r.activitySeconds, restSeconds = r.restSeconds
                )
            }
            val applied = if (workoutRepository.hiitTemplateExistsByName(name)) {
                workoutRepository.replaceHiitTemplateFromRemote(
                    name, t.warmupSeconds, t.cooldownSeconds, t.createdAt, rounds, moveIdByName, t.updatedAt
                )
            } else {
                workoutRepository.insertHiitTemplateFromRemote(
                    name, t.warmupSeconds, t.cooldownSeconds, t.createdAt, rounds, moveIdByName, t.updatedAt
                ) != null
            }
            if (applied) importedHiitTemplates++
        }

        // 5. Workouts.
        remote.workouts.forEach { w ->
            if (w.startedAt == 0L) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.WORKOUT, SyncMeta.startedAtKey(w.startedAt), w.updatedAt)) return@forEach
            w.entries.forEach { ensureMove(it.moveName) }
            val entries = w.entries.map { e ->
                RemoteWorkoutEntry(
                    moveName = e.moveName.trim(), moveIdx = e.moveIdx, setNo = e.setNo,
                    reps = e.reps, weight = e.weight, performedAt = e.performedAt,
                    side = e.side, durationSeconds = e.durationSeconds
                )
            }
            val applied = if (workoutRepository.workoutExistsByStartedAt(w.startedAt)) {
                workoutRepository.replaceWorkoutFromRemote(
                    w.startedAt, w.endedAt, w.durationSeconds, entries, moveIdByName, w.updatedAt
                )
            } else {
                workoutRepository.insertWorkoutFromRemote(
                    w.startedAt, w.endedAt, w.durationSeconds, entries, moveIdByName, w.updatedAt
                )
            }
            if (applied) importedWorkouts++
        }

        // 6. HIIT workouts.
        remote.hiitWorkouts.forEach { w ->
            if (w.startedAt == 0L) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.HIIT_WORKOUT, SyncMeta.startedAtKey(w.startedAt), w.updatedAt)) return@forEach
            val templateId = workoutRepository.findOrCreateHiitTemplateByName(w.templateName.trim()) ?: return@forEach
            w.phases.forEach { ensureMove(it.moveName) }
            val phases = w.phases.map { p ->
                RemoteHiitPhase(
                    phaseIndex = p.phaseIndex, phaseType = p.phaseType,
                    roundIndex = p.roundIndex, moveName = p.moveName?.trim(),
                    durationSeconds = p.durationSeconds
                )
            }
            val applied = if (workoutRepository.hiitWorkoutExistsByStartedAt(w.startedAt)) {
                workoutRepository.replaceHiitWorkoutFromRemote(
                    w.startedAt, w.endedAt, w.durationSeconds, w.warmupSeconds, w.cooldownSeconds,
                    w.roundCount, w.totalActivitySeconds, w.totalRestSeconds, templateId, phases,
                    moveIdByName, w.updatedAt
                )
            } else {
                workoutRepository.insertHiitWorkoutFromRemote(
                    w.startedAt, w.endedAt, w.durationSeconds, w.warmupSeconds, w.cooldownSeconds,
                    w.roundCount, w.totalActivitySeconds, w.totalRestSeconds, templateId, phases,
                    moveIdByName, w.updatedAt
                )
            }
            if (applied) importedHiitWorkouts++
        }

        // 7. Regime documents (after templates and workouts, so references resolve).
        val templateIdResolver: (RegimeSlotKind, String) -> Long? = { kind, name ->
            when (kind) {
                RegimeSlotKind.HIIT -> workoutRepository.getHiitTemplates()
                    .firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.id
                else -> workoutRepository.getTemplates()
                    .firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.id
            }
        }
        remote.regimeTemplates.forEach { t ->
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.REGIME_TEMPLATE, SyncMeta.nameKey(t.name), t.updatedAt)) return@forEach
            regime.applyRemoteRegimeTemplate(t, templateIdResolver)
        }
        remote.activeRegime?.let { activeDto ->
            if (!SyncMeta.isTombstonedAfter(db, SyncMeta.ACTIVE_REGIME, SyncMeta.ACTIVE_REGIME_KEY, activeDto.updatedAt)) {
                regime.applyRemoteActiveRegime(
                    dto = activeDto,
                    templateIdResolver = templateIdResolver,
                    workoutIdByStartedAt = workoutRepository::findWorkoutIdByStartedAt,
                    hiitWorkoutIdByStartedAt = workoutRepository::findHiitWorkoutIdByStartedAt
                )
            }
        }

        return RestImportStats(
            importedMoves = importedMoves,
            importedWorkouts = importedWorkouts,
            importedHiitWorkouts = importedHiitWorkouts,
            importedTemplates = importedTemplates,
            importedHiitTemplates = importedHiitTemplates
        )
    }

    /** Deletes the strictly-older local row a remote tombstone points at. */
    private fun applyRemoteTombstone(db: android.database.sqlite.SQLiteDatabase, t: SyncTombstoneDto) {
        try {
            when (t.entity) {
                SyncMeta.MOVE ->
                    // ON DELETE RESTRICT throws when the move is still referenced by
                    // history — keep it in that case (the tombstone stays merged).
                    db.execSQL(
                        "DELETE FROM moves WHERE name = ? COLLATE NOCASE AND updated_at < ?",
                        arrayOf<Any>(t.key, t.deletedAt)
                    )
                SyncMeta.WORKOUT_TEMPLATE ->
                    db.execSQL(
                        "DELETE FROM workout_templates WHERE name = ? COLLATE NOCASE AND updated_at < ?",
                        arrayOf<Any>(t.key, t.deletedAt)
                    )
                SyncMeta.HIIT_TEMPLATE ->
                    db.execSQL(
                        "DELETE FROM hiit_templates WHERE name = ? COLLATE NOCASE AND updated_at < ?",
                        arrayOf<Any>(t.key, t.deletedAt)
                    )
                SyncMeta.WORKOUT ->
                    t.key.toLongOrNull()?.let { startedAt ->
                        db.execSQL(
                            "DELETE FROM workouts WHERE started_at = ? AND updated_at < ? AND ended_at IS NOT NULL",
                            arrayOf<Any>(startedAt, t.deletedAt)
                        )
                    }
                SyncMeta.HIIT_WORKOUT ->
                    t.key.toLongOrNull()?.let { startedAt ->
                        db.execSQL(
                            "DELETE FROM hiit_workouts WHERE started_at = ? AND updated_at < ? AND ended_at IS NOT NULL",
                            arrayOf<Any>(startedAt, t.deletedAt)
                        )
                    }
                SyncMeta.REGIME_TEMPLATE ->
                    regimeRepository?.applyRemoteRegimeTombstone(SyncMeta.REGIME_TEMPLATE, t.deletedAt, t.key)
                SyncMeta.ACTIVE_REGIME ->
                    regimeRepository?.applyRemoteRegimeTombstone(SyncMeta.ACTIVE_REGIME, t.deletedAt, t.key)
            }
        } catch (_: Exception) {
            // Constraint-restricted deletes (referenced moves/templates) stay in place.
        }
    }

    // ── HTTP helpers ───────────────────────────────────────────────────────────

    private data class RestConfig(val baseUrl: String, val apiKey: String, val workoutPostPath: String)

    private fun getRestConfig(): RestConfig? {
        val baseUrl = syncSettingsStore.getRestApiUrl().trim()
        val apiKey = syncSettingsStore.getRestApiKey().trim()
        val postPath = syncSettingsStore.getRestWorkoutPostPath().trim().ifBlank { SyncSettingsStore.DEFAULT_REST_WORKOUT_POST_PATH }
        if (baseUrl.isEmpty() || apiKey.isEmpty()) return null
        return RestConfig(baseUrl, apiKey, postPath)
    }

    private fun normalizeMoveKey(name: String): String = name.trim().lowercase()

    private fun resolveMove(moveName: String?, moveIdByName: MutableMap<String, Long>): MoveResolution? {
        val normalizedName = moveName?.trim().orEmpty()
        if (normalizedName.isEmpty()) return null
        val key = normalizeMoveKey(normalizedName)
        val existing = moveIdByName[key]
        if (existing != null) {
            return MoveResolution(moveId = existing, inserted = false)
        }
        val insertedId = moveRepository.addMoveIfNotExists(normalizedName)
        val moveId = insertedId ?: moveRepository.getMoveIdByName(normalizedName) ?: return null
        moveIdByName[key] = moveId
        return MoveResolution(moveId = moveId, inserted = insertedId != null)
    }

    private fun joinUrl(baseUrl: String, suffix: String): String {
        val normalizedSuffix = if (suffix.startsWith('/')) suffix else "/$suffix"
        return baseUrl.trimEnd('/') + normalizedSuffix
    }

    private fun doPost(url: String, apiKey: String, body: String): RestApiResult {
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("X-Api-Key", apiKey)
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            connection.doOutput = true

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }

            val code = connection.responseCode
            if (code in 200..299) {
                RestApiResult.Success
            } else {
                val errorBody = runCatching {
                    BufferedReader(InputStreamReader(connection.errorStream)).readText()
                }.getOrDefault("")
                RestApiResult.Failure("HTTP $code: $errorBody")
            }
        } catch (e: Exception) {
            RestApiResult.Failure("Network error: ${e.message}")
        }
    }

    private fun doGet(url: String, apiKey: String): Result<String> {
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-Api-Key", apiKey)
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000

            val code = connection.responseCode
            if (code in 200..299) {
                val body = BufferedReader(InputStreamReader(connection.inputStream)).readText()
                Result.success(body)
            } else {
                val errorBody = runCatching {
                    BufferedReader(InputStreamReader(connection.errorStream)).readText()
                }.getOrDefault("")
                Result.failure(Exception("HTTP $code: $errorBody"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}



