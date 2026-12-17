package fi.okko.training_calculator.sync

import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.BloodPressureRepository
import fi.okko.training_calculator.data.BodyGirthRepository
import fi.okko.training_calculator.data.BodyWeightRepository
import fi.okko.training_calculator.data.ProfileRepository
import fi.okko.training_calculator.data.RunRepository
import fi.okko.training_calculator.run.TrackPoint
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
    val importedHiitTemplates: Int = 0,
    val importedBodyWeights: Int = 0,
    val importedBloodPressures: Int = 0,
    val importedBodyGirths: Int = 0,
    val importedProfile: Boolean = false,
    val importedRunWorkouts: Int = 0
)

data class RestUploadStats(
    val uploadedMoves: Int = 0,
    val uploadedWorkouts: Int = 0,
    val uploadedHiitWorkouts: Int = 0,
    val uploadedTemplates: Int = 0,
    val uploadedHiitTemplates: Int = 0,
    val uploadedBodyWeights: Int = 0,
    val uploadedBloodPressures: Int = 0,
    val uploadedBodyGirths: Int = 0,
    val uploadedRunWorkouts: Int = 0
)

/** Result of the two-way full sync (push all, then pull + LWW merge). */
sealed class RestSyncAllResult {
    data class Success(val pushed: RestUploadStats, val pulled: RestImportStats) : RestSyncAllResult()
    data object NotConfigured : RestSyncAllResult()
    data object SkippedActiveSession : RestSyncAllResult()
    data class Failure(val message: String) : RestSyncAllResult()
}

sealed class RestLoginResult {
    data class Success(val username: String, val role: String) : RestLoginResult()
    data object BadCredentials : RestLoginResult()
    data object NotConfigured : RestLoginResult()
    data class Failure(val message: String) : RestLoginResult()
}

// ── Service ────────────────────────────────────────────────────────────────────

class RestApiSyncService(
    private val syncSettingsStore: SyncSettingsStore,
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository,
    private val regimeRepository: RegimeRepository? = null,
    private val dbHelper: TrainingDbHelper? = null,
    private val bodyWeightRepository: BodyWeightRepository? = null,
    private val profileRepository: ProfileRepository? = null,
    private val bloodPressureRepository: BloodPressureRepository? = null,
    private val bodyGirthRepository: BodyGirthRepository? = null,
    private val runRepository: RunRepository? = null
) {

    companion object {
        const val SYNC_PATH = "/api/sync"
        const val WORKOUTS_PATH = "/api/workouts"
        const val LOGIN_PATH = "/api/auth/login"
        const val LOGOUT_PATH = "/api/auth/logout"
        const val LOGIN_REQUIRED_MESSAGE = "Login required."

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
            put("is_skipped", e.isSkipped)
        }

        // Single serializer for moves so pushMoves and the bulk /sync upload
        // cannot drift apart.
        fun moveJson(m: MoveItem): JSONObject = JSONObject().apply {
            put("name", m.name)
            put("movement_height", m.movementHeight.name)
            put("movement_group", m.movementGroup.name)
            put("weight_note", m.weightNote)
            put("youtube_url", m.youtubeUrl)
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
        val (baseUrl, token) = getRestConfig() ?: return RestApiResult.NotConfigured

        val summary = workoutRepository.getWorkoutSummaryById(workoutId)
            ?: return RestApiResult.Failure("Workout $workoutId not found.")
        val entries = workoutRepository.getWorkoutEntries(workoutId)

        val json = JSONObject().apply {
            put("type", "standard")
            put("started_at", summary.startedAtMillis)
            put("ended_at", summary.endedAtMillis)
            put("duration_seconds", summary.durationSeconds)
            if (summary.avgHeartRateBpm != null) put("avg_heart_rate_bpm", summary.avgHeartRateBpm)
            if (summary.maxHeartRateBpm != null) put("max_heart_rate_bpm", summary.maxHeartRateBpm)
            put("updated_at", summary.updatedAtMillis)
            put("entries", JSONArray().also { arr ->
                entries.forEach { e -> arr.put(workoutEntryJson(e)) }
            })
        }

        return doPost(joinUrl(baseUrl, WORKOUTS_PATH), token, json.toString())
    }

    // ── Upload HIIT workout (called after HIIT workout completion) ─────────────

    fun uploadHiitWorkout(workoutId: Long): RestApiResult {
        val (baseUrl, token) = getRestConfig() ?: return RestApiResult.NotConfigured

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
            if (summary.avgHeartRateBpm != null) put("avg_heart_rate_bpm", summary.avgHeartRateBpm)
            if (summary.maxHeartRateBpm != null) put("max_heart_rate_bpm", summary.maxHeartRateBpm)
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

        return doPost(joinUrl(baseUrl, WORKOUTS_PATH), token, json.toString())
    }

    // ── Account ──────────────────────────────────────────────────────────────────

    /** Logs in and stores the bearer token + username on success. */
    fun login(username: String, password: String): RestLoginResult {
        val baseUrl = syncSettingsStore.getRestApiUrl().trim()
        if (baseUrl.isEmpty()) return RestLoginResult.NotConfigured
        val body = JSONObject().apply {
            put("username", username)
            put("password", password)
        }
        return try {
            val connection = URL(joinUrl(baseUrl, LOGIN_PATH)).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            when (val code = connection.responseCode) {
                in 200..299 -> {
                    val response = JSONObject(BufferedReader(InputStreamReader(connection.inputStream)).readText())
                    val token = response.optString("token")
                    val user = response.optString("username", username)
                    if (token.isEmpty()) return RestLoginResult.Failure("Server returned no token.")
                    syncSettingsStore.setAuthToken(token)
                    syncSettingsStore.setLoggedInUsername(user)
                    RestLoginResult.Success(user, response.optString("role", "user"))
                }
                401 -> RestLoginResult.BadCredentials
                429 -> RestLoginResult.Failure("Too many attempts — try again later.")
                else -> RestLoginResult.Failure("HTTP $code")
            }
        } catch (e: Exception) {
            RestLoginResult.Failure("Network error: ${e.message}")
        }
    }

    /** Revokes the server session (best effort) and clears the local one. */
    fun logout() {
        getRestConfig()?.let { (baseUrl, token) ->
            runCatching { doPost(joinUrl(baseUrl, LOGOUT_PATH), token, "{}") }
        }
        syncSettingsStore.clearAuthSession()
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
        val (baseUrl, token) = getRestConfig() ?: return RestSyncAllResult.NotConfigured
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
            uploadedHiitTemplates = local.hiitTemplates.size,
            uploadedBodyWeights = local.bodyWeights.size,
            uploadedBloodPressures = local.bloodPressures.size,
            uploadedBodyGirths = local.bodyGirths.size,
            uploadedRunWorkouts = local.runWorkouts.size
        )

        when (val postResult = doPost(joinUrl(baseUrl, SYNC_PATH), token, local.toJson().toString())) {
            RestApiResult.Success -> Unit
            RestApiResult.NotConfigured -> return RestSyncAllResult.NotConfigured
            is RestApiResult.Failure -> return RestSyncAllResult.Failure(postResult.message)
        }

        val body = doGet(joinUrl(baseUrl, SYNC_PATH), token)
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
        val uuidByName = moveRepository.getMoveUuidsByName()
        fun uuidFor(name: String?): String? = name?.let { uuidByName[SyncMeta.nameKey(it)] }
        val moves = moveRepository.getMoves(includeDisabled = true).map { m ->
            SyncMoveDto(
                uuid = uuidFor(m.name).orEmpty(),
                name = m.name,
                movementHeight = m.movementHeight.name,
                movementGroup = m.movementGroup.name,
                weightNote = m.weightNote,
                youtubeUrl = m.youtubeUrl,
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
                        moveUuid = uuidFor(e.moveName),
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
                        moveUuid = uuidFor(r.moveName),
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
                avgHeartRateBpm = w.avgHeartRateBpm,
                maxHeartRateBpm = w.maxHeartRateBpm,
                updatedAt = w.updatedAtMillis,
                entries = workoutRepository.getWorkoutEntries(w.id).map { e ->
                    SyncWorkoutEntryDto(
                        moveName = e.moveName,
                        moveUuid = uuidFor(e.moveName),
                        moveIdx = e.moveIdx,
                        setNo = e.setNo,
                        reps = e.reps,
                        weight = e.weight,
                        performedAt = e.performedAtMillis,
                        side = e.side.name,
                        durationSeconds = e.durationSeconds,
                        isSkipped = e.isSkipped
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
                avgHeartRateBpm = w.avgHeartRateBpm,
                maxHeartRateBpm = w.maxHeartRateBpm,
                templateName = w.templateName,
                updatedAt = w.updatedAtMillis,
                phases = workoutRepository.getHiitWorkoutPhasesDetailed(w.id).map { p ->
                    SyncHiitPhaseDto(
                        phaseIndex = p.phaseIndex,
                        phaseType = p.phaseType.name,
                        roundIndex = p.roundIndex,
                        moveName = p.moveName,
                        moveUuid = uuidFor(p.moveName),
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
        val runWorkouts = requireNotNull(runRepository).exportFinishedRuns().map { (summary, points) ->
            val splits = org.json.JSONArray(summary.splitsJson).let { arr ->
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    SyncRunSplitDto(km = o.optInt("km"), seconds = o.optInt("seconds"))
                }
            }
            SyncRunWorkoutDto(
                startedAt = summary.startedAtMillis,
                endedAt = summary.endedAtMillis ?: summary.startedAtMillis,
                activityType = summary.activityType,
                routeTag = summary.routeTag,
                distanceM = summary.distanceM,
                durationS = summary.durationS,
                avgPaceSPerKm = summary.avgPaceSPerKm,
                maxSpeedMps = summary.maxSpeedMps,
                avgHeartRateBpm = summary.avgHeartRateBpm,
                maxHeartRateBpm = summary.maxHeartRateBpm,
                splits = splits,
                points = points.map { SyncRunPointDto(lat = it.latDeg, lon = it.lonDeg, t = it.epochMs) },
                updatedAt = summary.updatedAtMillis
            )
        }
        val bodyWeights = requireNotNull(bodyWeightRepository).list().map { b ->
            SyncBodyWeightDto(date = b.dateKey, grams = b.grams, updatedAt = b.updatedAtMillis)
        }
        val profile = requireNotNull(profileRepository).getProfile()?.let { p ->
            SyncProfileDto(heightCm = p.heightCm, updatedAt = p.updatedAtMillis)
        }
        val bloodPressures = requireNotNull(bloodPressureRepository).list().map { b ->
            SyncBloodPressureDto(
                date = b.dateKey, slot = b.slot, systolic = b.systolic,
                diastolic = b.diastolic, pulse = b.pulse, updatedAt = b.updatedAtMillis
            )
        }
        val bodyGirths = requireNotNull(bodyGirthRepository).list().map { g ->
            SyncBodyGirthDto(date = g.dateKey, kind = g.kind, mm = g.mm, updatedAt = g.updatedAtMillis)
        }
        val runRecords = requireNotNull(runRepository).getRunRecords().map { r ->
            SyncRunRecordDto(
                distanceKm = r.distanceKm, seconds = r.seconds,
                runStartedAt = r.runStartedAtMillis, updatedAt = r.updatedAtMillis
            )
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
            runWorkouts = runWorkouts,
            bodyWeights = bodyWeights,
            profile = profile,
            bloodPressures = bloodPressures,
            bodyGirths = bodyGirths,
            runRecords = runRecords,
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

        // Run workouts: LWW by started_at (finished runs only on the wire).
        var importedRunWorkouts = 0
        remote.runWorkouts.forEach { r ->
            if (r.startedAt <= 0) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.RUN_WORKOUT, SyncMeta.startedAtKey(r.startedAt), r.updatedAt)) {
                return@forEach
            }
            val splitsJson = org.json.JSONArray().also { arr ->
                r.splits.forEach { split ->
                    arr.put(org.json.JSONObject().apply {
                        put("km", split.km)
                        put("seconds", split.seconds)
                    })
                }
            }.toString()
            val applied = requireNotNull(runRepository).applyRemoteRun(
                startedAt = r.startedAt,
                endedAt = r.endedAt,
                activityType = r.activityType,
                routeTag = r.routeTag,
                distanceM = r.distanceM,
                durationS = r.durationS,
                avgPaceSPerKm = r.avgPaceSPerKm,
                maxSpeedMps = r.maxSpeedMps,
                avgHeartRateBpm = r.avgHeartRateBpm,
                maxHeartRateBpm = r.maxHeartRateBpm,
                splitsJson = splitsJson,
                points = r.points.map { TrackPoint(it.lat, it.lon, it.t) },
                updatedAtMillis = r.updatedAt
            )
            if (applied) importedRunWorkouts++
        }

        // Body weights: LWW by date key.
        var importedBodyWeights = 0
        remote.bodyWeights.forEach { b ->
            if (b.date.isBlank()) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.BODY_WEIGHT, b.date, b.updatedAt)) return@forEach
            if (requireNotNull(bodyWeightRepository).applyRemote(b.date, b.grams, b.updatedAt)) {
                importedBodyWeights++
            }
        }

        // Body girths: LWW by (date, kind).
        var importedBodyGirths = 0
        remote.bodyGirths.forEach { g ->
            if (g.date.isBlank()) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.BODY_GIRTH, "${g.date}|${g.kind}", g.updatedAt)) return@forEach
            if (requireNotNull(bodyGirthRepository).applyRemote(g.date, g.kind, g.mm, g.updatedAt)) {
                importedBodyGirths++
            }
        }

        // Run records: LWW by distance.
        remote.runRecords.forEach { r ->
            if (r.distanceKm <= 0) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.RUN_RECORD, r.distanceKm.toString(), r.updatedAt)) return@forEach
            requireNotNull(runRepository).applyRemoteRecord(r.distanceKm, r.seconds, r.runStartedAt, r.updatedAt)
        }

        // Profile: single value, LWW (no tombstone — null height means cleared).
        val importedProfile = remote.profile?.let { p ->
            requireNotNull(profileRepository).applyRemote(p.heightCm, p.updatedAt)
        } ?: false

        // Blood pressures: LWW by (date, slot).
        var importedBloodPressures = 0
        remote.bloodPressures.forEach { b ->
            if (b.date.isBlank()) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.BLOOD_PRESSURE, "${b.date}|${b.slot}", b.updatedAt)) return@forEach
            if (requireNotNull(bloodPressureRepository)
                    .applyRemote(b.date, b.slot, b.systolic, b.diastolic, b.pulse, b.updatedAt)
            ) {
                importedBloodPressures++
            }
        }

        // 2. Moves: LWW keyed by uuid (renames follow it); name path covers v3 docs.
        remote.moves.forEach { m ->
            val name = m.name.trim()
            if (name.isEmpty()) return@forEach
            val remoteUuid = m.uuid.trim().lowercase().ifEmpty { null }
            if (remoteUuid != null &&
                SyncMeta.isTombstonedAfter(db, SyncMeta.MOVE, remoteUuid, m.updatedAt)
            ) {
                return@forEach
            }
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.MOVE, SyncMeta.nameKey(name), m.updatedAt)) return@forEach
            val byUuidId = remoteUuid?.let { moveRepository.getMoveIdByUuid(it) }
            if (byUuidId != null) {
                if (moveRepository.applyRemoteMoveByUuid(
                        remoteUuid, name, m.movementHeight, m.movementGroup, m.weightNote,
                        m.isEnabled, m.laterality, m.trackingMode.ifEmpty { "WEIGHT" }, m.updatedAt, m.youtubeUrl
                    )
                ) {
                    importedMoves++
                }
            } else if (moveRepository.getMoveIdByName(name) != null) {
                if (moveRepository.applyRemoteMove(
                        name, m.movementHeight, m.movementGroup, m.weightNote,
                        m.isEnabled, m.laterality, m.trackingMode.ifEmpty { "WEIGHT" }, m.updatedAt, m.youtubeUrl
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
                    updatedAtMillis = m.updatedAt,
                    uuid = remoteUuid,
                    youtubeUrl = m.youtubeUrl
                ) != null
            ) {
                importedMoves++
            }
        }

        val moveIdByName: MutableMap<String, Long> = moveRepository.getMoves(includeDisabled = true)
            .associate { normalizeMoveKey(it.name) to it.id }
            .toMutableMap()

        // Entries prefer move_uuid: after the move-upsert phase the uuid maps to the
        // newest local name, so entries follow renames instead of splitting history.
        val nameByUuid = moveRepository.getMoveNamesByUuid()
        fun canonicalMoveName(moveName: String?, moveUuid: String?): String? =
            moveUuid?.let { nameByUuid[it.trim().lowercase()] } ?: moveName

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
            t.entries.forEach { ensureMove(canonicalMoveName(it.moveName, it.moveUuid)) }
            val entries = t.entries.map { e ->
                RemoteTemplateEntry(
                    moveName = (canonicalMoveName(e.moveName, e.moveUuid) ?: e.moveName).trim(),
                    moveIdx = e.moveIdx, setNo = e.setNo,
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
            t.rounds.forEach { ensureMove(canonicalMoveName(it.moveName, it.moveUuid)) }
            val rounds = t.rounds.map { r ->
                RemoteHiitRound(
                    roundIndex = r.roundIndex,
                    moveName = (canonicalMoveName(r.moveName, r.moveUuid) ?: r.moveName).trim(),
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
            w.entries.forEach { ensureMove(canonicalMoveName(it.moveName, it.moveUuid)) }
            val entries = w.entries.map { e ->
                RemoteWorkoutEntry(
                    moveName = (canonicalMoveName(e.moveName, e.moveUuid) ?: e.moveName).trim(),
                    moveIdx = e.moveIdx, setNo = e.setNo,
                    reps = e.reps, weight = e.weight, performedAt = e.performedAt,
                    side = e.side, durationSeconds = e.durationSeconds
                )
            }
            val applied = if (workoutRepository.workoutExistsByStartedAt(w.startedAt)) {
                workoutRepository.replaceWorkoutFromRemote(
                    startedAt = w.startedAt,
                    endedAt = w.endedAt,
                    durationSeconds = w.durationSeconds,
                    avgHeartRateBpm = w.avgHeartRateBpm,
                    maxHeartRateBpm = w.maxHeartRateBpm,
                    entries = entries,
                    moveIdByName = moveIdByName,
                    updatedAtMillis = w.updatedAt
                )
            } else {
                workoutRepository.insertWorkoutFromRemote(
                    startedAt = w.startedAt,
                    endedAt = w.endedAt,
                    durationSeconds = w.durationSeconds,
                    avgHeartRateBpm = w.avgHeartRateBpm,
                    maxHeartRateBpm = w.maxHeartRateBpm,
                    entries = entries,
                    moveIdByName = moveIdByName,
                    updatedAtMillis = w.updatedAt
                )
            }
            if (applied) importedWorkouts++
        }

        // 6. HIIT workouts.
        remote.hiitWorkouts.forEach { w ->
            if (w.startedAt == 0L) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.HIIT_WORKOUT, SyncMeta.startedAtKey(w.startedAt), w.updatedAt)) return@forEach
            val templateId = workoutRepository.findOrCreateHiitTemplateByName(w.templateName.trim()) ?: return@forEach
            w.phases.forEach { ensureMove(canonicalMoveName(it.moveName, it.moveUuid)) }
            val phases = w.phases.map { p ->
                RemoteHiitPhase(
                    phaseIndex = p.phaseIndex, phaseType = p.phaseType,
                    roundIndex = p.roundIndex,
                    moveName = canonicalMoveName(p.moveName, p.moveUuid)?.trim(),
                    durationSeconds = p.durationSeconds
                )
            }
            val applied = if (workoutRepository.hiitWorkoutExistsByStartedAt(w.startedAt)) {
                workoutRepository.replaceHiitWorkoutFromRemote(
                    w.startedAt, w.endedAt, w.durationSeconds, w.warmupSeconds, w.cooldownSeconds,
                    w.roundCount, w.totalActivitySeconds, w.totalRestSeconds, w.avgHeartRateBpm, w.maxHeartRateBpm, templateId, phases,
                    moveIdByName, w.updatedAt
                )
            } else {
                workoutRepository.insertHiitWorkoutFromRemote(
                    w.startedAt, w.endedAt, w.durationSeconds, w.warmupSeconds, w.cooldownSeconds,
                    w.roundCount, w.totalActivitySeconds, w.totalRestSeconds, w.avgHeartRateBpm, w.maxHeartRateBpm, templateId, phases,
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
            importedHiitTemplates = importedHiitTemplates,
            importedBodyWeights = importedBodyWeights,
            importedBloodPressures = importedBloodPressures,
            importedBodyGirths = importedBodyGirths,
            importedProfile = importedProfile,
            importedRunWorkouts = importedRunWorkouts
        )
    }

    /** Deletes the strictly-older local row a remote tombstone points at. */
    private fun applyRemoteTombstone(db: android.database.sqlite.SQLiteDatabase, t: SyncTombstoneDto) {
        try {
            when (t.entity) {
                SyncMeta.MOVE ->
                    // ON DELETE RESTRICT throws when the move is still referenced by
                    // history — keep it in that case (the tombstone stays merged).
                    if (fi.okko.training_calculator.data.MoveUuid.looksLikeUuid(t.key)) {
                        db.execSQL(
                            "DELETE FROM moves WHERE uuid = ? AND updated_at < ?",
                            arrayOf<Any>(t.key, t.deletedAt)
                        )
                    } else {
                        db.execSQL(
                            "DELETE FROM moves WHERE name = ? COLLATE NOCASE AND updated_at < ?",
                            arrayOf<Any>(t.key, t.deletedAt)
                        )
                    }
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
                SyncMeta.RUN_WORKOUT ->
                    t.key.toLongOrNull()?.let { startedAt ->
                        db.execSQL(
                            "DELETE FROM run_workouts WHERE started_at = ? AND updated_at < ? AND ended_at IS NOT NULL",
                            arrayOf<Any>(startedAt, t.deletedAt)
                        )
                    }
                SyncMeta.BODY_WEIGHT ->
                    db.execSQL(
                        "DELETE FROM body_weights WHERE date_key = ? AND updated_at < ?",
                        arrayOf<Any>(t.key, t.deletedAt)
                    )
                SyncMeta.RUN_RECORD ->
                    t.key.toIntOrNull()?.let { distance ->
                        db.execSQL(
                            "DELETE FROM run_records WHERE distance_km = ? AND updated_at < ?",
                            arrayOf<Any>(distance, t.deletedAt)
                        )
                    }
                SyncMeta.BODY_GIRTH -> {
                    val parts = t.key.split("|", limit = 2)
                    if (parts.size == 2) {
                        db.execSQL(
                            "DELETE FROM body_girths WHERE date = ? AND kind = ? AND updated_at < ?",
                            arrayOf<Any>(parts[0], parts[1], t.deletedAt)
                        )
                    }
                }
                SyncMeta.BLOOD_PRESSURE -> {
                    val parts = t.key.split("|", limit = 2)
                    if (parts.size == 2) {
                        db.execSQL(
                            "DELETE FROM blood_pressures WHERE date = ? AND slot = ? AND updated_at < ?",
                            arrayOf<Any>(parts[0], parts[1], t.deletedAt)
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Constraint-restricted deletes (referenced moves/templates) stay in place.
        }
    }

    // ── HTTP helpers ───────────────────────────────────────────────────────────

    private data class RestConfig(val baseUrl: String, val token: String)

    /** Configured and logged in; null when either the URL or the session is missing. */
    private fun getRestConfig(): RestConfig? {
        val baseUrl = syncSettingsStore.getRestApiUrl().trim()
        val token = syncSettingsStore.getAuthToken().trim()
        if (baseUrl.isEmpty() || token.isEmpty()) return null
        return RestConfig(baseUrl, token)
    }

    private fun normalizeMoveKey(name: String): String = name.trim().lowercase()


    private fun joinUrl(baseUrl: String, suffix: String): String {
        val normalizedSuffix = if (suffix.startsWith('/')) suffix else "/$suffix"
        return baseUrl.trimEnd('/') + normalizedSuffix
    }

    private fun doPost(url: String, auth: String, body: String): RestApiResult {
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (auth.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer " + auth)
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            connection.doOutput = true

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }

            val code = connection.responseCode
            if (code in 200..299) {
                RestApiResult.Success
            } else if (code == 401) {
                RestApiResult.Failure(LOGIN_REQUIRED_MESSAGE)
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

    private fun doGet(url: String, auth: String): Result<String> {
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            if (auth.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer " + auth)
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000

            val code = connection.responseCode
            if (code in 200..299) {
                val body = BufferedReader(InputStreamReader(connection.inputStream)).readText()
                Result.success(body)
            } else if (code == 401) {
                Result.failure(Exception(LOGIN_REQUIRED_MESSAGE))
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

