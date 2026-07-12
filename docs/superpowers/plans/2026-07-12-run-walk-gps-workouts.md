# Running/Walking GPS Workouts Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** GPS-tracked running/walking workouts: foreground-service tracking that survives screen-off, unit-tested noise filtering, OSM route maps, route tags with per-route stats, and full-route LWW sync (app + backend + webapp).

**Architecture:** `RunSessionService` copies the proven `HiitSessionService` skeleton (companion action helpers, `START_REDELIVER_INTENT` recovery, wake lock, chronometer-style notification, `RunSessionHolder` snapshot-state bridge) but is a `location`-type FGS fed by `FusedLocationProviderClient`. All GPS math lives in a pure-Kotlin `RunTracker` engine (mirrors `HiitSessionEngine`'s testability). Data flows through the standard synced-entity pattern proven by body weights: SQLite tables + repository + tombstones → `run_workouts` array in the sync document → per-user Postgres table → webapp dataset store.

**Tech Stack:** adds `play-services-location` (fused GPS) + `osmdroid` (app map), `leaflet` (webapp map). Everything else unchanged.

**Spec:** `docs/superpowers/specs/2026-07-12-run-walk-gps-workouts-design.md`.

## Global Constraints

- Location: fused provider, `PRIORITY_HIGH_ACCURACY`, 1000 ms interval. Noise rules (exact values): drop accuracy > **25 m**; reject implied speed > **10 m/s**; accept a new point only when moved ≥ `max(5 m, accuracy/2)` from the last accepted point; current pace = rolling **30 s** window; Douglas-Peucker tolerance **5 m** on finish.
- Only **finished** runs sync. Entity `run_workout`, key = decimal `started_at` (same as workouts). Wire shape: `{started_at, ended_at, activity_type, route_tag, distance_m, duration_s, avg_pace_s_per_km, max_speed_mps, splits: [{km, seconds}], points: [[lat, lon, t], ...], updated_at}`. `route_tag` empty-string when untagged; tag matching is case-insensitive, stored as typed (trimmed).
- `duration_s` = active seconds only (pauses excluded). Discarding an open run deletes without a tombstone.
- App `DB_VERSION` 12 → **13**; backend migration **0006_run_workouts.sql**; README v3.1 section extended to cover both arrays (retitle "migrations 0005–0006").
- Runs do NOT participate in regimes. Runs DO block logout/sync while open (`hasOpenSession`).
- Git rules (all repos): branch `feature/run-workouts` from `development`, merge back, no push, no branch deletion, no AI attribution, stage files explicitly (never `git add -A`; never commit AGENTS.md/CLAUDE.md/TODO_EDIT_WORKOUT.md/docs/dbpw.txt).
- Verify — app: `./gradlew assembleDebug :app:testDebugUnitTest lint`; backend: `go build ./... && go vet ./... && go test ./...`; webapp: `npx vitest run && npm run build`.

---

### Task 1: Backend — migration 0006, model, store, tests, README; merge

**Repo:** `../training-calculator-backup`, branch `feature/run-workouts` from `development`.

**Files:** Create `internal/store/migrations/0006_run_workouts.sql`; modify `internal/model/model.go`, `internal/store/postgres.go`, `internal/store/postgres_test.go` (resetDB + new test), `internal/httpapi/contract_test.go` (push literal + assertions), `README.md`.

**Interfaces produced:**
```go
type RunWorkout struct {
	StartedAt     int64           `json:"started_at"`
	EndedAt       int64           `json:"ended_at"`
	ActivityType  string          `json:"activity_type"`
	RouteTag      string          `json:"route_tag"`
	DistanceM     float64         `json:"distance_m"`
	DurationS     int64           `json:"duration_s"`
	AvgPaceSPerKm *float64        `json:"avg_pace_s_per_km"`
	MaxSpeedMps   float64         `json:"max_speed_mps"`
	Splits        json.RawMessage `json:"splits"`
	Points        json.RawMessage `json:"points"`
	UpdatedAt     int64           `json:"updated_at"`
}
```
`Dataset.RunWorkouts []RunWorkout` (json `run_workouts`, non-nil in `NewEmptyDataset`; `Splits`/`Points` default to `[]` when empty — marshal helper below). Tombstone entity `"run_workout"`.

- [ ] **Step 1:** Branch; failing store test `TestUpsertRunWorkouts_LWWAndTombstones` in `postgres_test.go` mirroring `TestUpsertBodyWeights_LWWAndTombstones` exactly, using key rows:
```go
	run := model.RunWorkout{StartedAt: 1720000000000, EndedAt: 1720001800000, ActivityType: "running",
		RouteTag: "lake loop", DistanceM: 5210.4, DurationS: 1712, MaxSpeedMps: 4.9,
		Splits: json.RawMessage(`[{"km":1,"seconds":331}]`), Points: json.RawMessage(`[[60.1699,24.9384,1720000000000]]`), UpdatedAt: 10}
```
assert: insert → older ignored → newer wins (change `DistanceM`) → tombstone `{"run_workout","1720000000000",30}` deletes → older resurrect blocked → skip rows with `StartedAt == 0` → per-user isolation. Run: `go test ./internal/store/ -run TestUpsertRunWorkouts -v` → FAIL (undefined model.RunWorkout).
- [ ] **Step 2:** Migration `0006_run_workouts.sql`:
```sql
-- +goose Up
CREATE TABLE run_workouts (
    user_id           bigint      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    started_at        bigint      NOT NULL,
    ended_at          bigint      NOT NULL,
    activity_type     text        NOT NULL,
    route_tag         text        NOT NULL DEFAULT '',
    distance_m        double precision NOT NULL DEFAULT 0,
    duration_s        bigint      NOT NULL DEFAULT 0,
    avg_pace_s_per_km double precision,
    max_speed_mps     double precision NOT NULL DEFAULT 0,
    splits            jsonb       NOT NULL DEFAULT '[]',
    points            jsonb       NOT NULL DEFAULT '[]',
    client_updated_at bigint      NOT NULL DEFAULT 0,
    updated_at        timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, started_at)
);
```
- [ ] **Step 3:** Model (struct above + Dataset field + NewEmptyDataset). Store: `upsertRunWorkouts(ctx, q, userID, runs)` mirroring `upsertBodyWeights` — skip `StartedAt == 0`; `tombstonedAfter(..., "run_workout", strconv.FormatInt(r.StartedAt, 10), r.UpdatedAt)`; INSERT ... ON CONFLICT (user_id, started_at) DO UPDATE all columns WHERE `client_updated_at < EXCLUDED.client_updated_at`; pass `[]byte(r.Splits)`/`[]byte(r.Points)` (nil → `[]byte("[]")`). LoadDataset block (before body_weights): `SELECT started_at, ended_at, activity_type, route_tag, distance_m, duration_s, avg_pace_s_per_km, max_speed_mps, splits, points, client_updated_at ... ORDER BY started_at`, scan splits/points into `[]byte` → `json.RawMessage`. `UpsertDataset`: call after hiit workouts loop. `applyTombstone`: `case "run_workout":` — parse key like the `workout` case, `DELETE FROM run_workouts WHERE user_id=$1 AND started_at=$2 AND client_updated_at<$3`. resetDB TRUNCATE gains `run_workouts`.
- [ ] **Step 4:** Test passes; `go build ./... && go vet ./... && go test ./...` green. Commit `Add run_workouts entity with per-user LWW sync (migration 0006)`.
- [ ] **Step 5:** Contract test: extend the `push` literal with
```
	  "run_workouts":[{"started_at":1717002000000,"ended_at":1717003800000,"activity_type":"running","route_tag":"lake loop","distance_m":5210.4,"duration_s":1712,"avg_pace_s_per_km":328.6,"max_speed_mps":4.9,"splits":[{"km":1,"seconds":331}],"points":[[60.1699,24.9384,1717002000000],[60.1710,24.9400,1717002060000]]}]
```
and assert `Len==1`, `ActivityType=="running"`, `RouteTag=="lake loop"`, points survive round-trip (`require.JSONEq(t, "[[60.1699,24.9384,1717002000000],[60.171,24.94,1717002060000]]", string(got.RunWorkouts[0].Points))`). README: retitle v3.1 section `### Contract v3.1 (migrations 0005_body_weights.sql, 0006_run_workouts.sql)` and add the run_workouts bullet (wire shape + only-finished-runs + tombstone key note). Full suite green; commit `Pin run_workouts wire contract; document in v3.1`; merge to `development`; retest.

---

### Task 2: App — `RunTracker` engine (TDD, pure Kotlin)

**Repo:** app, branch `feature/run-workouts` from `development`.

**Files:** Create `app/src/main/java/fi/okko/training_calculator/run/RunTracker.kt`; Test `app/src/test/java/fi/okko/training_calculator/run/RunTrackerTest.kt`.

**Interfaces produced (exact):**
```kotlin
package fi.okko.training_calculator.run

data class RawFix(val latDeg: Double, val lonDeg: Double, val epochMs: Long, val accuracyM: Float)
data class TrackPoint(val latDeg: Double, val lonDeg: Double, val epochMs: Long)
data class RunSplit(val km: Int, val seconds: Int)

class RunTracker(
    private val maxAccuracyM: Float = 25f,
    private val maxSpeedMps: Double = 10.0,
    private val minMoveFloorM: Double = 5.0
) {
    val points: List<TrackPoint>            // accepted points, in order
    val distanceM: Double                   // accumulated haversine distance
    val maxObservedSpeedMps: Double         // max per accepted segment
    fun offer(fix: RawFix): Boolean         // true when accepted as a new track point
    fun resetAnchor()                       // after pause/recovery: next fix starts a new segment (no distance jump)
    fun seed(existing: List<TrackPoint>, existingDistanceM: Double)  // recovery: preload, then resetAnchor()
    fun currentPaceSecPerKm(nowMs: Long): Double?   // from segments ending within the last 30 s; null if no movement
    fun splits(): List<RunSplit>            // moving-time seconds per completed km (linear interpolation at boundaries)
    fun simplified(toleranceM: Double = 5.0): List<TrackPoint>  // Douglas-Peucker over points
}
```
Internal rules — `offer`: reject accuracy > maxAccuracyM; first accepted fix becomes the anchor (no distance); reject when implied speed from the last accepted point > maxSpeedMps (unless anchor was reset); accept only when haversine distance ≥ `max(minMoveFloorM, accuracyM / 2.0)`; on accept, record a segment `(meters, millis)` (skipped when the anchor was just reset), update distance/maxObservedSpeed, store the point. Haversine with R = 6371000.0. Douglas-Peucker uses perpendicular distance in meters via an equirectangular approximation (adequate at 5 m tolerance).

- [ ] **Step 1:** Write `RunTrackerTest` — failing (class absent). Test list with exact expectations (use a helper `fix(lat, lon, tSec, acc = 5f)`; ~0.0001° lat ≈ 11.1 m):
  - `rejects_low_accuracy_fixes`: `offer(fix(60.0, 24.0, 0, 30f))` → false, points empty.
  - `first_good_fix_anchors_without_distance`: one accepted fix → points.size 1, distanceM 0.0.
  - `accumulates_straight_line_distance`: fixes at lat 60.0000/60.0002/60.0004 (t = 0/10/20 s) → distanceM within 43.0..46.0 (2 × ~22.2 m).
  - `rejects_teleports`: after anchor at (60.0, 24.0, t=0), `offer(fix(60.01, 24.0, 10))` (~1112 m in 10 s > 10 m/s) → false.
  - `standstill_jitter_adds_nothing`: anchor, then 5 fixes within 3 m (lat 60.00002) → all false, distance 0.
  - `pause_reset_prevents_distance_jump`: anchor at A, accept B (+22 m), `resetAnchor()`, offer C 500 m away at +600 s → accepted (true), but distanceM unchanged from before C, and no segment recorded (currentPace null at that time).
  - `splits_interpolate_km_boundaries`: synthesize constant 3 m/s northward (fix every 10 s, Δlat 0.00027 ≈ 30 m) for 400 fixes (~12 km… use 40 fixes ≈ 1.2 km) → `splits()` == `[RunSplit(1, 333)]` ± 5 s tolerance (assert `abs(seconds - 333) <= 5`).
  - `current_pace_uses_rolling_window`: constant 3 m/s → after 60 s, `currentPaceSecPerKm(lastT)` within 320.0..347.0 (1000/3 ≈ 333).
  - `simplification_drops_collinear_points`: 20 collinear points → `simplified(5.0).size == 2`; an L-shaped path keeps the corner (size == 3).
- [ ] **Step 2:** Run `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.run.RunTrackerTest"` → compile FAIL. Implement `RunTracker.kt` per the interface + rules above (haversine, segments as `private data class Segment(val meters: Double, val millis: Long, val endEpochMs: Long)`, splits walk segments accumulating meters/millis and interpolate the fraction of the segment that crosses each km boundary, currentPace sums segments with `endEpochMs >= nowMs - 30_000`). Rerun → PASS.
- [ ] **Step 3:** Commit `Add RunTracker GPS engine with noise filtering`.

---

### Task 3: App — DB v13, `RunRepository`, open-session guard, XML backup

**Files:** Modify `TrainingDbHelper.kt` (v13 + `createRunTables`), `Models.kt`, `SyncMeta.kt` (`const val RUN_WORKOUT = "run_workout"` + test), `WorkoutRepository.hasOpenSession()` (add `OR EXISTS(SELECT 1 FROM run_workouts WHERE ended_at IS NULL)`), `SettingsDataService` TABLES_DELETE_ORDER (+`run_points`, `run_workouts` before `body_weights`), `XmlBackupService` (3 lists: backup/insert order `run_workouts` then `run_points`; delete order `run_points` then `run_workouts`; `convertTypes` branches converting id/started_at/ended_at/duration_s to Long, distance_m/avg_pace_s_per_km/max_speed_mps/lat/lon to Double via `toDoubleOrNull()`, seq/t to Long — updated_at omitted as always), `TrainingApp.kt` (`val runRepository by lazy { RunRepository(dbHelper) }`). Create `data/RunRepository.kt`.

**Schema (v13 upgrade branch + onCreate):**
```sql
CREATE TABLE run_workouts (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    started_at INTEGER NOT NULL UNIQUE,
    ended_at INTEGER,
    activity_type TEXT NOT NULL DEFAULT 'running',
    route_tag TEXT NOT NULL DEFAULT '',
    distance_m REAL NOT NULL DEFAULT 0,
    duration_s INTEGER NOT NULL DEFAULT 0,
    avg_pace_s_per_km REAL,
    max_speed_mps REAL NOT NULL DEFAULT 0,
    splits_json TEXT NOT NULL DEFAULT '[]',
    updated_at INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE run_points (
    run_id INTEGER NOT NULL REFERENCES run_workouts(id) ON DELETE CASCADE,
    seq INTEGER NOT NULL,
    lat REAL NOT NULL,
    lon REAL NOT NULL,
    t INTEGER NOT NULL,
    PRIMARY KEY (run_id, seq)
);
```

**Interfaces produced (`Models.kt` + repository):**
```kotlin
data class RunSummary(
    val id: Long, val startedAtMillis: Long, val endedAtMillis: Long?, val activityType: String,
    val routeTag: String, val distanceM: Double, val durationS: Long,
    val avgPaceSPerKm: Double?, val maxSpeedMps: Double, val splitsJson: String, val updatedAtMillis: Long
)
data class OpenRun(val id: Long, val startedAtMillis: Long, val activityType: String, val routeTag: String,
    val durationS: Long, val pointCount: Int)

class RunRepository(private val dbHelper: TrainingDbHelper) {
    fun startRun(activityType: String, routeTag: String, startedAtMillis: Long = System.currentTimeMillis()): Long
    fun appendPoints(runId: Long, points: List<TrackPoint>, fromSeq: Int)   // INSERT OR REPLACE rows seq = fromSeq..
    fun flushProgress(runId: Long, durationS: Long, distanceM: Double)      // UPDATE open run (no updated_at stamp)
    fun finishRun(runId: Long, endedAtMillis: Long, routeTag: String, distanceM: Double, durationS: Long,
        avgPaceSPerKm: Double?, maxSpeedMps: Double, splitsJson: String, simplifiedPoints: List<TrackPoint>): Boolean
        // sets ended_at + stats, stamps updated_at = now, DELETEs all run_points and re-inserts the simplified list
    fun discardRun(runId: Long)                                             // DELETE, no tombstone (open runs never synced)
    fun findOpenRun(): OpenRun?                                             // newest ended_at IS NULL
    fun loadPoints(runId: Long): List<TrackPoint>
    fun getRunHistory(fromMillis: Long, toMillis: Long): List<RunSummary>   // finished only, DESC
    fun updateRouteTag(runId: Long, routeTag: String)                       // stamps updated_at
    fun deleteRun(runId: Long)                                              // finished delete + tombstone startedAtKey
    fun distinctRouteTags(): List<String>                                   // finished, non-empty, case-insensitively deduped (keep first spelling), sorted
    fun getRunStats(range: DateRange): RunStats                             // data class RunStats(val totalRuns: Int, val totalDistanceM: Double, val totalDurationS: Long)
    fun getWeeklyDistance(range: DateRange): List<Pair<Long, Double>>       // (local Monday 00:00 weekStartMillis, meters), ascending
    fun getRunsByTag(routeTag: String): List<RunSummary>                    // finished, case-insensitive tag match, ASC by started_at
    fun exportFinishedRuns(): List<Pair<RunSummary, List<TrackPoint>>>
    fun applyRemoteRun(startedAt: Long, endedAt: Long, activityType: String, routeTag: String, distanceM: Double,
        durationS: Long, avgPaceSPerKm: Double?, maxSpeedMps: Double, splitsJson: String,
        points: List<TrackPoint>, updatedAtMillis: Long): Boolean
        // missing → insert; existing → replace only when strictly newer AND finished locally (transaction: delete+reinsert)
}
```
Weekly bucketing uses `java.util.Calendar` set to Monday 00:00 local. `TrackPoint` comes from the `run` package (import in data files — acceptable one-way dependency, `run` package is pure Kotlin).

- [ ] **Steps:** SyncMetaTest constant assert first (fails) → add constant → schema + repository + guards + backup + wiring → `./gradlew assembleDebug :app:testDebugUnitTest` green → commit `Add run_workouts tables (DB v13) and RunRepository`.

---

### Task 4: App — sync contract wiring for runs (TDD)

**Files:** `sync/SyncContract.kt`, `sync/RestApiSyncService.kt`, `TrainingApp.kt`, tests `SyncContractTest.kt`.

**Interfaces produced:**
```kotlin
data class SyncRunSplitDto(val km: Int, val seconds: Int)
data class SyncRunPointDto(val lat: Double, val lon: Double, val t: Long)
data class SyncRunWorkoutDto(
    val startedAt: Long, val endedAt: Long, val activityType: String, val routeTag: String,
    val distanceM: Double, val durationS: Long, val avgPaceSPerKm: Double?, val maxSpeedMps: Double,
    val splits: List<SyncRunSplitDto>, val points: List<SyncRunPointDto>, val updatedAt: Long
)
```
`SyncDataset.runWorkouts: List<SyncRunWorkoutDto>` (before `bodyWeights`). JSON: `run_workouts` array; points serialized as `JSONArray` of `[lat, lon, t]` arrays (`JSONArray().put(p.lat).put(p.lon).put(p.t)`); parse with `optJSONArray` loops (`getJSONArray(i)` → `getDouble(0)/getDouble(1)/getLong(2)`); `avg_pace_s_per_km` written only when non-null, parsed via `if (has(...)) optDouble(...) else null`. Splits as `[{km, seconds}]` objects.

`RestApiSyncService`: constructor appends `private val runRepository: RunRepository? = null`; `buildSyncDataset` maps `exportFinishedRuns()` (splitsJson parsed to DTOs via `JSONArray(splitsJson)`); `applySyncDataset` step (after body weights): skip `startedAt <= 0`, skip if `isTombstonedAfter(db, SyncMeta.RUN_WORKOUT, SyncMeta.startedAtKey(r.startedAt), r.updatedAt)`, then `runRepository.applyRemoteRun(...)`, counting into new `importedRunWorkouts` stat; `applyRemoteTombstone` branch:
```kotlin
                SyncMeta.RUN_WORKOUT ->
                    t.key.toLongOrNull()?.let { startedAt ->
                        db.execSQL(
                            "DELETE FROM run_workouts WHERE started_at = ? AND updated_at < ? AND ended_at IS NOT NULL",
                            arrayOf<Any>(startedAt, t.deletedAt)
                        )
                    }
```
`RestImportStats.importedRunWorkouts` / `RestUploadStats.uploadedRunWorkouts` fields; `pushedStats` gains `uploadedRunWorkouts = local.runWorkouts.size`. `TrainingApp` passes `runRepository` into the service constructor.

- [ ] **Steps:** SyncContractTest: `fullDataset()` gains a full `runWorkouts` entry (with one split, two points, one null-pace variant covered by `avgPaceSPerKm = null` in a second list element) + new test `missing_run_workouts_array_parses_to_empty_list`; run (compile fail) → implement → all unit tests green → commit `Sync run workouts through contract v3.1`.

---

### Task 5: App — dependencies, manifest, `RunSessionHolder`, `RunSessionService`

**Files:** Modify `gradle/libs.versions.toml`, `app/build.gradle.kts`, `AndroidManifest.xml`; create `run/RunSessionHolder.kt`, `run/RunSessionService.kt`.

- [ ] **Step 1: Deps.** Catalog: versions `playServicesLocation = "21.3.0"`, `osmdroid = "6.1.20"`; libraries `play-services-location = { group = "com.google.android.gms", name = "play-services-location", version.ref = "playServicesLocation" }`, `osmdroid = { group = "org.osmdroid", name = "osmdroid-android", version.ref = "osmdroid" }`. Module deps: `implementation(libs.play.services.location)`, `implementation(libs.osmdroid)`.
- [ ] **Step 2: Manifest.** Add permissions `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `FOREGROUND_SERVICE_LOCATION`; service:
```xml
        <service
            android:name=".run.RunSessionService"
            android:exported="false"
            android:foregroundServiceType="location" />
```
- [ ] **Step 3: Holder + state.** `RunSessionHolder.kt`:
```kotlin
enum class RunSessionStatus { RUNNING, PAUSED, FINISHED, DISCARDED }
data class RunSessionState(
    val runId: Long, val activityType: String, val routeTag: String, val startedAtMillis: Long,
    val status: RunSessionStatus, val activeSeconds: Long, val distanceM: Double,
    val currentPaceSecPerKm: Double?, val avgPaceSecPerKm: Double?
)
object RunSessionHolder {
    var state by mutableStateOf<RunSessionState?>(null)
    fun acknowledgeTerminal() { if (state?.status != RunSessionStatus.RUNNING && state?.status != RunSessionStatus.PAUSED) state = null }
}
```
- [ ] **Step 4: Service.** Copy the `HiitSessionService` skeleton exactly (companion `start(context, activityType: String, routeTag: String)` with `EXTRA_ACTIVITY_TYPE`/`EXTRA_ROUTE_TAG`, `pause/resume/finish/discard` command helpers, `CHANNEL_ID = "run_session"`, `NOTIFICATION_ID = 1002`, channel name "Run tracking", `startForegroundCompat` with `ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION`, `START_REDELIVER_INTENT`, wake lock tag `training_calculator:run_session` acquired with a **4-hour** timeout). Differences from HIIT:
  - Members: `private var tracker: RunTracker? = null`, `runId`, `startedAtMillis`, `activityType`, `routeTag`, `activeSeconds: Long`, `paused: Boolean`, `lastPersistedSeq: Int`, `fusedClient: FusedLocationProviderClient`, `tickerJob: Job?`.
  - `ACTION_START`: post placeholder notification; if redelivered and `runRepository.findOpenRun()` returns a run → adopt it: load `val pts = runRepository.loadPoints(open.id)`, compute their total haversine distance with a small service-local helper, then `tracker = RunTracker().apply { seed(pts, computedDistance); resetAnchor() }`; `activeSeconds = open.durationS`; else `runId = runRepository.startRun(activityType, routeTag)`. Then `requestLocationUpdates()` + `startTicker()` + publish RUNNING.
  - Location: `LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).build()`; callback (main looper) → when not paused, `tracker.offer(RawFix(loc.latitude, loc.longitude, loc.time, loc.accuracy))`; permission check with `try/catch SecurityException` → on failure publish DISCARDED with a message path and stop (UI guarantees the permission before starting, this is belt-and-braces).
  - Ticker (1 s coroutine, `SystemClock.elapsedRealtime()` anchored via `HiitTimer.elapsedWholeSeconds` catch-up): when not paused increment `activeSeconds` by elapsed whole seconds; every tick publish state (`distanceM = tracker.distanceM`, `currentPaceSecPerKm = tracker.currentPaceSecPerKm(System.currentTimeMillis())`, `avgPaceSecPerKm = if (distance > 0) activeSeconds / (distance/1000) else null`); every 10th tick persist: `appendPoints(runId, tracker.points, lastPersistedSeq)` (only new tail), `flushProgress(runId, activeSeconds, tracker.distanceM)`; update the notification every 15 s or on each completed km (`setContentTitle("Running — 5.2 km")`, `setUsesChronometer(true).setWhen(startWallClockAnchoredToActiveTime)` — simpler: `setContentText("%.2f km · %s".format(km, formatPace(avg))))` with plain text updated on the 15 s cadence).
  - `ACTION_PAUSE`: `paused = true`; `fusedClient.removeLocationUpdates(cb)`; publish PAUSED. `ACTION_RESUME`: `paused = false`; `tracker.resetAnchor()`; re-request updates; publish RUNNING.
  - `ACTION_FINISH` (coroutine): stop ticker + location; compute `splitsJson` from `tracker.splits()` (`JSONArray` of `{"km","seconds"}`), `avgPace`, `maxSpeed = tracker.maxObservedSpeedMps`, `simplified = tracker.simplified(5.0)`; `withContext(Dispatchers.IO) { runRepository.finishRun(...); restApiSyncService.syncAll() }` (best-effort, result ignored); publish FINISHED; `stopSession()`.
  - `ACTION_DISCARD`: stop everything; `withContext(Dispatchers.IO) { runRepository.discardRun(runId) }`; publish DISCARDED; `stopSession()`.
  - Repos via `(application as TrainingApp).runRepository` / `.restApiSyncService`.
- [ ] **Step 5:** `./gradlew assembleDebug` green; commit `Add RunSessionService location foreground service`.

---

### Task 6: App — Workout-tab Run mode (setup → live → summary), permission flow, map view

**Files:** Modify `workout/WorkoutViewModel.kt` (WorkoutMode enum + run state/actions), `workout/WorkoutScreen.kt` (toggle + `RunContent`), `MainActivity.kt` (holder mirror + call site); create `run/RunMapView.kt`.

- [ ] **Step 1: ViewModel.** `WorkoutMode` gains `RUN`. UiState gains: `activeRunState: RunSessionState? = null`, `runSetupType: String = "running"`, `runSetupTag: String = ""`, `runTagOptions: List<String> = emptyList()`, `lastCompletedRun: RunSummaryUi? = null` where `data class RunSummaryUi(val runId: Long, val summary: RunSummary, val points: List<TrackPoint>)`, `completedRunWorkoutVersion: Int = 0`, `runSessionMessage: String? = null`. Actions: `onRunTypeChanged(String)`, `onRunTagChanged(String)`, `refreshRunTags()` (IO → `runRepository.distinctRouteTags()`), `startRun()` (guard `isAnyWorkoutActive`/active run; `RunSessionService.start(context, runSetupType, runSetupTag.trim())`), `pauseRun()/resumeRun()/finishRun()/discardRun()` → service commands, `onRunSessionStateChanged(state)` — RUNNING/PAUSED mirror into `activeRunState`; FINISHED → `RunSessionHolder.acknowledgeTerminal()`, load summary+points on IO (`getRunHistory` newest / `loadPoints`), set `lastCompletedRun`, bump `completedRunWorkoutVersion`; DISCARDED → acknowledge + message. `dismissRunSummary()` clears `lastCompletedRun`. `updateRunTag(runId, tag)` (IO + reload summary). WorkoutViewModel constructor gains `runRepository: RunRepository` → update `AppViewModelFactory` (+ constructor param + MainActivity construction).
- [ ] **Step 2: Screen.** Toggle modes list gains `WorkoutMode.RUN to "Run"`. `RunContent(uiState, callbacks...)`:
  - **Setup** (no active run, no lastCompletedRun): running|walking `SingleChoiceSegmentedButtonRow`; route-tag `ExposedDropdownMenuBox`-style — reuse `ReadOnlyDropdownPicker` for existing tags + an `OutlinedTextField` for a new tag (text field wins when non-blank); Start button with the permission gate:
```kotlin
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants -> if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) onStartRun()
                  else onRunPermissionDenied() }
    Button(onClick = {
        val ctx = localContext
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) onStartRun()
        else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }) { ... "Start run" }
```
    (`onRunPermissionDenied` sets `runSessionMessage = "Location permission is required to track a run."`)
  - **Live** (`activeRunState` RUNNING/PAUSED): big numbers Column — elapsed `formatDuration(activeSeconds)` in `displayMedium`, distance `"%.2f km"`, current pace + avg pace (`formatPace(sec)` helper `"5:31 /km"` or "—"); buttons Pause/Resume + Finish + Discard (confirm dialog).
  - **Summary** (`lastCompletedRun != null`): `RunMapView(points)` (250 dp), stat rows (distance, time, avg pace, max speed), splits table (from splitsJson), tag editor (`OutlinedTextField` + Save via `onUpdateRunTag`), Done button → `dismissRunSummary()`.
- [ ] **Step 3: Map.** `run/RunMapView.kt`:
```kotlin
@Composable
fun RunMapView(points: List<TrackPoint>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier,
        factory = {
            org.osmdroid.config.Configuration.getInstance().userAgentValue = context.packageName
            org.osmdroid.views.MapView(it).apply {
                setTileSource(org.osmdroid.tileprovider.tilesource.TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
            }
        },
        update = { map ->
            map.overlays.clear()
            if (points.size >= 2) {
                val geo = points.map { p -> org.osmdroid.util.GeoPoint(p.latDeg, p.lonDeg) }
                map.overlays.add(org.osmdroid.views.overlay.Polyline(map).apply { setPoints(geo); outlinePaint.strokeWidth = 8f })
                map.overlays.add(org.osmdroid.views.overlay.Marker(map).apply { position = geo.first(); title = "Start" })
                map.overlays.add(org.osmdroid.views.overlay.Marker(map).apply { position = geo.last(); title = "End" })
                map.post { map.zoomToBoundingBox(org.osmdroid.util.BoundingBox.fromGeoPoints(geo).increaseByScale(1.2f), false) }
            }
            map.invalidate()
        }
    )
}
```
- [ ] **Step 4: MainActivity.** Mirror effect `LaunchedEffect(RunSessionHolder.state) { workoutViewModel.onRunSessionStateChanged(RunSessionHolder.state) }`; refresh effect `LaunchedEffect(workoutViewModel.uiState.completedRunWorkoutVersion) { if (>0) { statsViewModel.refreshStats(); historyViewModel.refreshHistory() } }`; `composable(Route.WORKOUT)` call-site gains the new callbacks; Workout-tab `LaunchedEffect(Unit)` also calls `workoutViewModel.refreshRunTags()`.
- [ ] **Step 5:** Build + unit tests green; commit `Add Run mode with live tracking UI and summary map`.

---

### Task 7: App — History + Stats for runs; merge

**Files:** `history/HistoryViewModel.kt` (+`HistoryItem.Run(val run: RunSummary)`, load via `runRepository.getRunHistory` merged into `mergedHistory`, delete branch `is HistoryItem.Run -> runRepository.deleteRun(target.id)`, `runTagEdit` state + `updateRunTag`), `history/HistoryScreen.kt` (Run card: type label "Run"/"Walk", date, distance km, duration, avg pace, tag chip; buttons Show map (expand → `RunMapView` 220 dp + splits rows, points loaded lazily via new uiState `runPoints: Map<Long, List<TrackPoint>>` + `onToggleRunMap(runId)`), Edit tag (dialog with text field), Delete), `stats/StatsViewModel.kt` (uiState `runStats: RunStats?`, `weeklyRunDistance: List<Pair<Long, Double>>`, `routeTags: List<String>`, `selectedRouteTag: String?`, `routeAttempts: List<RunSummary>`; loaded in `refreshStats`; `onRouteTagSelected(tag)` reloads attempts), `stats/StatsScreen.kt` (`StatsTab.RUN` labeled "Run" + `RunTabContent` mirroring `HiitTabContent`: Overview SectionCard (runs, total km, total time), weekly-distance vico column/line chart (`FloatEntry(index, km)`), Route stats SectionCard — tag `ReadOnlyDropdownPicker`, best time + latest vs best `StatRow`s, attempts duration line chart (`FloatEntry(index, durationMinutes)`), attempt list rows date + time + pace), `AppViewModelFactory`/`MainActivity` (HistoryViewModel + StatsViewModel gain `runRepository`; call sites updated).

- [ ] **Steps:** implement → `./gradlew assembleDebug :app:testDebugUnitTest lint` green → commit `Show runs in History and Stats with route-tag stats` → merge `feature/run-workouts` → `development` → rerun unit tests.

---

### Task 8: Webapp — contract, store mutations, chart helpers (TDD)

**Repo:** webapp, branch `feature/run-workouts` from `development`.

**Files:** `src/sync/contract.js` (`RUN_WORKOUT: 'run_workout'`, `run_workouts: []`), `src/stores/dataset.js`:
```js
    // ── run workouts ──
    updateRunWorkout(startedAt, patch) {
      const idx = this.data.run_workouts.findIndex((w) => w.started_at === startedAt)
      if (idx < 0) return
      this.data.run_workouts.splice(idx, 1, { ...this.data.run_workouts[idx], ...patch, updated_at: Date.now() })
      this._markDirty()
    },
    deleteRunWorkout(startedAt) {
      this.data.run_workouts = this.data.run_workouts.filter((w) => w.started_at !== startedAt)
      recordTombstone(this.data.tombstones, ENTITY.RUN_WORKOUT, startedAtKey(startedAt), Date.now())
      this._markDirty()
    },
```
`src/charts.js`:
```js
/** Weekly run distance (km) — same {labels, values} shape as weeklyVolume. */
export function weeklyRunDistance(runWorkouts, sinceMs, nowMs) { /* bucket distance_m/1000 by weekStart, 1-decimal round */ }

/** Attempts for a route tag (case-insensitive), ascending by time: [{started_at, duration_s, distance_m, avg_pace_s_per_km}] */
export function routeAttempts(runWorkouts, tag) { ... }

/** Distinct route tags, case-insensitively deduped, first spelling kept. */
export function routeTags(runWorkouts) { ... }
```
Tests: dataset tests (update stamps + tombstone by startedAtKey, mirroring the existing workout tests) + new `src/__tests__/charts.test.js` covering `weeklyRunDistance` bucketing, `routeAttempts` case-insensitive filter + sort, `routeTags` dedup.

- [ ] **Steps:** failing tests → implement → `npx vitest run` green → commit `Add run-workout store mutations and chart helpers`.

---

### Task 9: Webapp — History run cards with Leaflet map, Stats sections, deploy; merge

**Files:** `package.json` (+`"leaflet": "^1.9.4"`, `npm install`), `src/main.js` (+`import 'leaflet/dist/leaflet.css'`), create `src/components/RunMap.vue`:
```vue
<template><div ref="el" style="height: 260px; width: 100%"></div></template>
<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
import L from 'leaflet'
const props = defineProps({ points: { type: Array, required: true } }) // [[lat, lon, t], ...]
const el = ref(null)
let map
onMounted(() => {
  map = L.map(el.value)
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    attribution: '&copy; OpenStreetMap contributors', maxZoom: 19,
  }).addTo(map)
  const latlngs = props.points.map(([lat, lon]) => [lat, lon])
  if (latlngs.length >= 2) {
    const line = L.polyline(latlngs, { weight: 4 }).addTo(map)
    L.marker(latlngs[0]).addTo(map).bindPopup('Start')
    L.marker(latlngs[latlngs.length - 1]).addTo(map).bindPopup('End')
    map.fitBounds(line.getBounds().pad(0.15))
  } else map.setView([60.17, 24.94], 12)
  setTimeout(() => map.invalidateSize(), 50)  // expansion items mount at zero height
})
onBeforeUnmount(() => map?.remove())
</script>
```
(Leaflet default marker icons break under bundlers — set `L.Icon.Default` image paths via imports of `leaflet/dist/images/*.png` at the top of the component, the standard vite fix; if marker assets fight the bundler, drop markers and keep the polyline — the map stays functional.)

`src/pages/HistoryPage.vue`: type filter options `['All', 'Strength', 'HIIT', 'Run']`; `all` gains `dataset.data.run_workouts.map((w) => ({ ...w, kind: 'run' }))`; filter branch; header icon `directions_run`; `headerFor` run branch `` `${cap(item.activity_type)} — ${(item.distance_m / 1000).toFixed(2)} km${item.route_tag ? ' · ' + item.route_tag : ''}` ``; run expansion card: stat line (duration, avg pace `formatPace`, max speed), tag `q-input` + save via `dataset.updateRunWorkout(started_at, { route_tag })`, splits `q-markup-table`, `<RunMap :points="item.points" />` (render map only when expanded: wrap card content in the expansion item's default slot — Quasar mounts it lazily, plus the `invalidateSize` fallback); `confirmDelete` run branch → `dataset.deleteRunWorkout`.

`src/pages/StatsPage.vue`: two new cards — "Run distance per week (km)" (category-axis line, `weeklyRunDistance`, color `YELLOW`) and "Route progression" (tag `q-select` from `routeTags`, duration-minutes line over attempts with `xAxis: type 'time'` using `[started_at, minutes]` pairs, best-time + attempt-count caption, attempts `q-markup-table` date/time/pace with best row highlighted via `text-positive`).

- [ ] **Steps:** implement → `npx vitest run && npm run build` green → deploy `rm -rf ../training-calculator-backup/webapp-dist/* && cp -r dist/* ../training-calculator-backup/webapp-dist/` → commit `Show run workouts in History and Stats with route maps` → merge to `development` → retest.

---

### Task 10: Manual E2E checklist (deferred to device time)

1. `docker compose up -d --build` in the backend (migration 0006 + new webapp).
2. Real outdoor walk ≥ 10 min, screen off, phone pocketed → distance/pace sane, notification live.
3. Kill the app mid-run → reopen → session continues (recovery), finish → map + splits.
4. Finish → run appears in webapp History with the route on the map; edit tag on web → syncs back to phone.
5. Two tagged attempts on the same route → route stats show best/latest on both clients.
6. Delete a run on web → gone from phone after sync (tombstone).
