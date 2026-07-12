# Treadmill Mode & Run Stats Breakdown Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Treadmill as a third run activity — duration-only, no GPS/location permission, optional distance entered at finish — plus a per-activity breakdown in the app and webapp run stats.

**Architecture:** Treadmill sessions are ordinary `run_workouts` rows (`activity_type='treadmill'`, no points, `distance_m=0` until the user enters one). `RunSessionService` gains a dual foreground type (`location|specialUse`) and skips all location plumbing for treadmill; everything else (notification, ticker, flush, recovery, finish→sync) is shared. No schema or sync-contract change.

**Tech Stack:** Kotlin/Compose + raw SQLite; Vue3/Quasar/Vitest. Backend: README note only.

## Global Constraints

- Spec: `docs/superpowers/specs/2026-07-12-treadmill-run-stats-design.md`.
- Git rules as in the Body plan (no attribution, no push, keep branches, explicit staging). App branch `feature/treadmill-mode` from `development`; webapp branch `feature/treadmill-webapp`.
- Convention: **`distance_m = 0` means "no distance entered"**, displays as "—"; avg-pace math only counts sessions with `distance_m > 0`.
- Treadmill sessions have `route_tag = ''` always (excluded from route stats automatically).
- Verify: app `./gradlew assembleDebug :app:testDebugUnitTest lint`; webapp `npx vitest run && npm run build` + redeploy to `webapp-dist`.

---

### Task 1: App — RunRepository (distance update, pace rule, breakdown)

**Files:** Modify `data/RunRepository.kt`.

**Interfaces produced:**
- `data class ActivityStats(val activityType: String, val count: Int, val totalDistanceM: Double, val totalDurationS: Long)`
- `RunStats` gains `paceDistanceM: Double, paceDurationS: Long` (pace numerator/denominator over distance>0 sessions only).
- `fun updateRunDistance(runId: Long, distanceM: Double): Boolean` — sets distance, recomputes `avg_pace_s_per_km = duration_s / (distanceM/1000)` (NULL when distance ≤ 0), stamps `updated_at = now`. Returns false for distanceM < 0 or missing/unfinished run.
- `fun getActivityBreakdown(range: DateRange): List<ActivityStats>` — finished runs in range grouped by `activity_type`, ordered running, walking, treadmill, then others.

- [ ] `getRunStats` SQL adds `COALESCE(SUM(CASE WHEN distance_m > 0 THEN distance_m END),0), COALESCE(SUM(CASE WHEN distance_m > 0 THEN duration_s END),0)`.
- [ ] Build green, commit `Add treadmill-aware run aggregates and distance update`.

### Task 2: App — RunSessionService dual FGS type, no GPS for treadmill

**Files:** Modify `run/RunSessionService.kt`, `app/src/main/AndroidManifest.xml`.

- [ ] Manifest: run service `android:foregroundServiceType="location|specialUse"` + child `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="treadmill_timer" />` (same pattern as the HIIT service block).
- [ ] Service: `private val isTreadmill get() = activityType == "treadmill"`. In `ACTION_START`, read the type extra **before** `startForegroundCompat` and pass it: `startForegroundCompat(notification, treadmill = type == "treadmill")`; `startForegroundCompat` uses `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` for treadmill, `..._LOCATION` otherwise. Guard `requestLocationUpdates()`/`stopLocationUpdates()`/`tracker?.resetAnchor()` with `if (isTreadmill) return`-style checks (ACTION_RESUME must not request updates; the SecurityException-discard path can never fire for treadmill). Recovery via `findOpenRun` adopts `open.activityType` — after adoption the same guards apply. Tracker still instantiated (never fed points → distance 0, empty splits/points; `finishSession` works unchanged). Notification label: "Treadmill".
- [ ] Build green, commit `Run treadmill sessions without location (specialUse FGS)`.

### Task 3: App — Workout UI (setup 3-way, active numbers, summary distance input)

**Files:** Modify `workout/WorkoutScreen.kt`, `workout/WorkoutViewModel.kt`.

- [ ] Setup card: options `listOf("running" to "Running", "walking" to "Walking", "treadmill" to "Treadmill")`; when treadmill: hide the route-tag field, button text "Start treadmill", and the start click bypasses the location-permission launcher (call `onStartRun()` directly — check how the launcher wraps it). Active card label append "Treadmill"; for treadmill show elapsed time only (hide distance/pace/GPS rows). Summary card: "Treadmill finished"; when `summary.activityType == "treadmill"`, add an optional "Distance (km)" `OutlinedTextField` (decimal keyboard, parsed via the existing decimal parser used for weights) + "Save distance" button → new `WorkoutViewModel.saveTreadmillDistance(km: Double)` calling `runRepository.updateRunDistance(summary.id, km * 1000)` + best-effort sync + bump `completedRunWorkoutVersion`; hide the tag editor for treadmill.
- [ ] ViewModel: `onStartRun` treadmill path skips permission requirement; summary state must carry the run id (check `RunSummary` already has `id`).
- [ ] Build + tests green, commit `Add treadmill mode to the workout flow`.

### Task 4: App — History + Stats

**Files:** Modify `history/HistoryScreen.kt` (+ `HistoryViewModel` if labels live there), `stats/StatsScreen.kt`, `stats/StatsViewModel.kt`.

- [ ] History run card: title "Treadmill" when `activityType == "treadmill"`; distance/pace shown only when `distanceM > 0` (else "—"); no map section, no tag chip/edit for treadmill.
- [ ] Stats Run tab: new "By activity" `SectionCard` between Overview and the weekly chart — one `StatRow` per `ActivityStats` (label Running/Walking/Treadmill; value like `"3 · 12.4 km · 1 h 42 min"`, distance "—" when 0). Overview avg pace switches to `paceDurationS / (paceDistanceM/1000)` (dash when no distance). `StatsUiState` gains `activityBreakdown: List<ActivityStats>`; `refreshStats` loads it.
- [ ] Build + tests + lint green, commit `Show per-activity run breakdown; treadmill-aware history`, merge `feature/treadmill-mode` → `development`, re-verify.

### Task 5: Webapp — charts helper + History/Stats rendering

**Files:** Modify `src/charts.js`, `src/__tests__/charts.test.js`, `src/pages/HistoryPage.vue`, `src/pages/StatsPage.vue`; backend `README.md` note.

**Interfaces produced:** `activityBreakdown(runWorkouts, sinceMs) -> [{activity, count, distanceKm, durationS}]` ordered running/walking/treadmill; overall pace helpers respect distance>0.

- [ ] TDD: charts test — mixed runs incl. treadmill-without-distance (counts in count/duration, adds 0 km); then implement `activityBreakdown` (reuse `inRange`).
- [ ] HistoryPage: treadmill label "Treadmill", no map/splits/tag-edit, distance/pace only when `distance_m > 0`.
- [ ] StatsPage run card: "By activity" rows from `activityBreakdown`; avg-pace displays skip zero-distance sessions (check what the run section shows today and adjust).
- [ ] Backend README: `activity_type` now `running | walking | treadmill` (treadmill: empty points/splits, possibly `distance_m = 0`). Commit backend on `development` directly (docs only).
- [ ] `npx vitest run` + `npm run build` green; redeploy `dist/*` → `../training-calculator-backup/webapp-dist/`; commit webapp, merge `feature/treadmill-webapp` → `development`, re-verify.
