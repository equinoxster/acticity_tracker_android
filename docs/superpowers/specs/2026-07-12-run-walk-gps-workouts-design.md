# Running/Walking GPS Workouts — Design

**Date:** 2026-07-12
**Status:** Approved (pending spec review)
**Repos affected:**
- this repo (Android app)
- `../training-calculator-backup` (Go backend)
- `../training-calculator-web` (Quasar webapp)

## Goal

A new workout type: running/walking tracked with the phone's GPS. Measures
time, distance, speed/pace and the route; keeps tracking with the screen off
(phone in pocket); shows the route on a map when finished; handles GPS noise;
syncs finished runs (including the route) so the webapp can show them too.
Runs can carry a **route tag** — same tag means same route — enabling
per-route history stats.

## Decisions (user-confirmed)

- Map stack: **OpenStreetMap** — osmdroid on Android, Leaflet on the web.
  No API keys.
- Location source: **FusedLocationProviderClient**
  (`play-services-location`) — the phone runs standard Android with Play
  services. ~1 s update interval, high-accuracy priority.
- Live screen shows **numbers only** (map appears on the finish/summary
  screen and in History).
- **Full route syncs** to the server as part of the sync document.
- Second of the three new features → app **DB_VERSION 13**, backend
  migration **0006**.

## Tracking service (screen-off correctness)

`RunSessionService`, modeled directly on the proven `HiitSessionService`
pattern:

- Foreground service, manifest `android:foregroundServiceType="location"`.
  Permissions added: `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`,
  `FOREGROUND_SERVICE_LOCATION`. Runtime fine-location permission is
  requested when the user starts a run; denial blocks starting with an
  explanatory message. Background-location permission is NOT needed — the
  service starts while the app is in the foreground.
- Actions: START (type + optional route tag), PAUSE, RESUME, FINISH,
  DISCARD. Partial wake lock while running. Swipe-away keeps tracking.
- Notification: chronometer elapsed time + current distance, updated on
  each accepted kilometer or ~30 s; new channel "Run tracking".
- Crash/kill recovery: the open run row and its accepted points are
  persisted incrementally (every ~10 s); `START_REDELIVER_INTENT` restarts
  the service, which reloads the open run and continues.
- UI state published via a `RunSessionHolder` (Compose `mutableStateOf`),
  same mechanism as `HiitSessionHolder`.

## GPS noise handling — `RunTracker` engine

Pure Kotlin, no Android dependencies, unit-tested with synthetic fixes
(mirrors `HiitSessionEngine`'s role). Input:
`RawFix(latDeg, lonDeg, epochMs, accuracyM)`. Rules:

- Drop fixes with reported accuracy worse than **25 m**.
- Warm-up: distance measurement starts from the first accepted fix; nothing
  accumulates before that.
- Teleport rejection: drop a fix whose implied speed from the last accepted
  point exceeds **10 m/s** (36 km/h).
- Standstill jitter: a fix only becomes a new track point (and adds
  distance) when it is at least `max(5 m, accuracy / 2)` from the last
  accepted point — standing still never creeps the odometer.
- Distance: haversine between accepted points. Current pace: rolling 30 s
  window. Also tracked: average pace (active time / distance), max speed,
  per-km splits `{km, seconds}`.
- Pause/resume: paused intervals add no time and no distance; fixes during
  pause are ignored. `duration_s` = active seconds only.
- On finish, the route is simplified with **Douglas-Peucker, 5 m
  tolerance**, before persisting/syncing.

## Route tags

- Optional free-text tag on a run ("lake loop"). Chosen at start from a
  dropdown of previously used tags or typed new; editable on the summary
  screen and later in History detail (edits stamp `updated_at` → LWW).
- Stored as typed (trimmed); grouping/matching is case-insensitive.
- No separate tag table — the tag list is `SELECT DISTINCT` over runs.

## App UI

- **Workout tab:** "Run / Walk" entry beside HIIT → setup (running |
  walking toggle, optional route tag) → live screen: big elapsed time,
  distance, current pace, average pace; Pause/Resume, Finish, Discard
  (confirm). Discard deletes the open run without a tombstone (open runs
  never sync).
- **Summary screen (on finish):** osmdroid map with the route polyline +
  start/end markers, stats (distance, time, avg pace, max speed), splits
  table, tag editor.
- **History tab:** run cards (type icon, date, distance, time, avg pace,
  tag chip) with a detail view = same map + stats + splits; tag edit;
  delete (tombstone).
- **Stats tab, running section:** weekly distance chart (vico) + totals
  (runs, km); **route stats:** route-tag picker → attempt count, best time,
  latest vs best, line chart of duration across attempts by date, attempt
  list. Untagged runs count in totals but not in route stats.

## Data & sync

- App tables (`DB_VERSION` 12 → 13):
  - `run_workouts (id INTEGER PRIMARY KEY, started_at INTEGER NOT NULL UNIQUE, ended_at INTEGER, activity_type TEXT NOT NULL CHECK (activity_type IN ('running','walking')), route_tag TEXT, distance_m REAL NOT NULL DEFAULT 0, duration_s INTEGER NOT NULL DEFAULT 0, avg_pace_s_per_km REAL, max_speed_mps REAL NOT NULL DEFAULT 0, splits_json TEXT NOT NULL DEFAULT '[]', in_progress INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL DEFAULT 0)`
  - `run_points (run_id INTEGER NOT NULL REFERENCES run_workouts(id) ON DELETE CASCADE, seq INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, t INTEGER NOT NULL, PRIMARY KEY (run_id, seq))`
- New `RunRepository` (open/append-points/finish/discard, list, tag update,
  delete + tombstone, `*FromRemote` LWW helpers, distinct tags), wired via
  `TrainingApp` + `AppViewModelFactory`. XML backup includes both tables.
- Sync document (contract v3.1) gains:
  `"run_workouts": [{"started_at": ..., "ended_at": ..., "activity_type": "running", "route_tag": "lake loop", "distance_m": 5210.4, "duration_s": 1712, "avg_pace_s_per_km": 328.6, "max_speed_mps": 4.9, "splits": [{"km": 1, "seconds": 331}], "points": [[60.1699, 24.9384, 1770000000000], ...], "updated_at": ...}]`
  Only finished runs sync. Tombstone entity `"run_workout"`, key = decimal
  `started_at` (same convention as workouts). Typical payload 50–200 KB per
  run after simplification.
- Backend migration `0006_run_workouts.sql`:
  `run_workouts (user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE, started_at bigint NOT NULL, ended_at bigint, activity_type text NOT NULL, route_tag text, distance_m double precision NOT NULL, duration_s bigint NOT NULL, avg_pace_s_per_km double precision, max_speed_mps double precision NOT NULL, splits jsonb NOT NULL DEFAULT '[]', points jsonb NOT NULL DEFAULT '[]', client_updated_at bigint NOT NULL, PRIMARY KEY (user_id, started_at))`
  Standard LWW upsert + dataset load + tombstones. Tests: LWW, tombstone,
  isolation, round-trip with points intact.

## Webapp

- Dataset store: `run_workouts` in `emptyDataset`,
  `updateRunWorkout` (tag/fields edit, stamps), `deleteRunWorkout`
  (tombstone); Vitest coverage.
- History page: "Run" type filter; run cards expand to a **Leaflet** map
  (OSM tiles) with the polyline + stats + splits; tag edit; delete.
- Stats page: weekly running distance chart; route-tag select → progression
  chart (duration across attempts) + attempt table with best-time highlight.
- New deps: `leaflet` (no plugin wrapper needed — mount in `onMounted`).

## Testing

- `RunTrackerTest` (JVM): accuracy gate, teleport rejection, standstill
  drift, distance/pace/splits math, pause semantics, Douglas-Peucker output.
- Manual E2E: real outdoor walk with screen off ≥ 10 min; kill-app-mid-run
  recovery; sync → route visible in webapp; route tag stats over ≥ 2
  attempts.

## Out of scope

- Live map while tracking; elevation stats; auto-pause; audio pace cues;
  GPX export; offline map tiles (summary map needs network).
