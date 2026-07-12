# Treadmill Mode & Run Stats Breakdown — Design

Date: 2026-07-12
Repos: app (this repo), backend `../training-calculator-backup` (docs only), webapp `../training-calculator-web`

## Goal

Add **treadmill** as a third run/walk activity: duration-only (no GPS, no location permission), with an optional user-entered distance at the finish. Extend the existing Run stats tab (app + webapp) with a per-activity breakdown (Running / Walking / Treadmill).

## Decisions (user-approved)

- Treadmill records **duration only**; user may enter distance (km) on the summary card after finishing.
- **No route tag** for treadmill — tags mean GPS routes; treadmill sessions are untagged and therefore already excluded from route stats.
- Run stats gain a per-activity breakdown; treadmill distance counts in totals and the weekly chart when entered.
- Full webapp parity (history rendering + stats breakdown).

## No schema or contract change

`run_workouts.activity_type` is free text (`'running'`/`'walking'` today; `'treadmill'` is a new value), `route_tag` defaults to `''`, `distance_m` defaults to `0`. The sync `run_workout` entity carries all of this verbatim — backend and contract are untouched except README notes that `activity_type` may be `treadmill`. Convention: **`distance_m = 0` on a treadmill session means "no distance entered"** and displays as "—".

## App

### Setup card (WorkoutScreen)

- Segmented control becomes **Running | Walking | Treadmill**.
- Treadmill selected → route-tag field hidden, button label "Start treadmill", start does **not** go through the location-permission launcher; the session starts immediately.

### RunSessionService

- Manifest: `android:foregroundServiceType="location|specialUse"` plus `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="treadmill_timer"/>` (same pattern as HiitSessionService). `FOREGROUND_SERVICE_SPECIAL_USE` permission is already declared.
- START intent already carries the activity type. For treadmill the service:
  - calls `startForeground` with `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` (GPS sessions keep `..._LOCATION`),
  - never creates the `FusedLocationProviderClient` / requests updates,
  - keeps everything else: notification with elapsed time, ticker, 10 s progress flush, pause/resume, START_REDELIVER_INTENT recovery (recovery reads `activity_type` from the open run and again skips location), finish → `finishRun` + best-effort sync.
- Finish on a treadmill run: `distance_m = 0`, `avg_pace_s_per_km = NULL`, `max_speed_mps = 0`, `splits_json = '[]'`, no points.

### Active & summary cards

- ActiveRunCard, treadmill: elapsed time only (no distance / pace / GPS-status rows). Pause / Resume / Finish / Discard unchanged.
- RunSummaryCard, treadmill: duration + optional **"Distance (km)"** field + Save. Save → `RunRepository.updateRunDistance(runId, distanceM)`: sets `distance_m`, recomputes `avg_pace_s_per_km = duration_s / km`, stamps `updated_at = now`, bumps the completed-run version counter, best-effort sync. Dismissing without saving keeps distance 0. Parsing reuses the existing decimal-input helper; invalid/empty input disables Save.

### RunRepository

- `updateRunDistance(runId, distanceM)` as above.
- `getRunStats(range)`: avg-pace math now counts only sessions with `distance_m > 0` — pace = SUM(duration where distance > 0) / SUM(distance). Counts/total time still include all sessions.
- New `getActivityBreakdown(range): List<ActivityStats>` — `activity_type, COUNT(*), SUM(distance_m), SUM(duration_s)` grouped by type, finished runs in range.

### Stats — Run tab

New **"By activity"** `SectionCard` between Overview and the weekly chart: one row per activity present (Running / Walking / Treadmill): count, distance (— when 0), total time. Weekly chart needs no change (treadmill distance 0 adds nothing; entered distance counts).

### History

Treadmill cards: "Treadmill" title, duration, distance + pace only when distance > 0 (otherwise "—"), **no** map, **no** tag chip / tag-edit action.

## Webapp

- HistoryPage: `activity_type === 'treadmill'` → "Treadmill" label, no map, no splits, no tag dialog; distance/pace shown only when `distance_m > 0`.
- StatsPage run section: "By activity" breakdown (same columns as app); overall avg pace switches to the distance>0 rule.
- `charts.js`: `activityBreakdown(runs)` helper + Vitest cases (mixed activities, treadmill without distance excluded from pace, weekly chart unaffected).

## Backend

README only: `activity_type` values now `running | walking | treadmill`; treadmill rows have empty `points`/`splits` and possibly `distance_m = 0`.

## Testing

- App JVM: repository-free logic is thin; breakdown/pace rules covered via webapp-mirrored helper tests plus an instrumented-style manual pass. `RunTrackerTest` untouched (treadmill never invokes the tracker).
- Webapp Vitest: `activityBreakdown` + pace-rule tests.
- Manual on device: start treadmill with location permission **revoked** (must work), screen off 10+ min, finish, enter 5.0 km, pace appears, syncs; webapp history shows Treadmill card without map.

## Out of scope

- Editing treadmill distance later from History, treadmill incline/speed programs, tags on treadmill, indoor-run step counting.
