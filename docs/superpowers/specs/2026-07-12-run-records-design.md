# Run Best-Time Records (1/3/5/10 km) — Design

Date: 2026-07-12. Repos: app, backend, webapp.

## Goal

Track the user's best times over 1, 3, 5 and 10 km, computed from GPS **running** workouts (treadmill never checked — user requirement; walking also excluded so walk times don't pollute run records — flagged to the user as a one-line change if unwanted). Checked when a workout finishes; records are stored and synced.

## Computation

From a finished run's stored per-km `splits`: the best k-km time is the minimum sum of any **k consecutive splits** (k ∈ {1,3,5,10}); a run is eligible for k only when it has ≥ k full splits. Deterministic from synced data, so every device computes identical values.

## Storage & sync — contract v4 → v4.1 (additive)

- App (DB v17 → 18): `run_records(distance_km INTEGER PRIMARY KEY, seconds INTEGER NOT NULL, run_started_at INTEGER NOT NULL, updated_at INTEGER NOT NULL DEFAULT 0)` — one row per distance.
- Sync doc: `"run_records": [{"distance_km": 5, "seconds": 1591, "run_started_at": ..., "updated_at": ...}]`; strict LWW per `distance_km`; tombstone entity `run_record`, key = decimal distance ("5"). Backend migration `0014_run_records.sql` (PK (user_id, distance_km)), model, upsert/load/tombstone, contract test, README v4.1.

## Record lifecycle (app owns it; webapp is display-only)

- **On finish** (`RunSessionService` after `finishRun`): `RunRepository.updateRecordsAfterRun(runId)` — for each k, if the run's best k-window beats (or first sets) the record, upsert with `run_started_at = run.startedAt`, stamp now. Only `activity_type == "running"`.
- **Backfill**: `ensureRecordsBackfilled()` (called from Stats refresh) computes records from all existing finished runs when `run_records` is empty but eligible runs exist — devices converge because inputs are the synced runs.
- **On run delete** (app): any record whose `run_started_at` matches the deleted run is recomputed from the remaining runs (row deleted + tombstoned when nothing qualifies). Webapp deletions don't recompute (display-only client); the next app-side recompute/backfill corrects it.
- XML backup: `run_records` exported/imported like other tables (updated_at omitted per convention). Local reset wipes it.

## UI

- **App**: Run summary card shows "New record — 5 km 26:31" lines when this run's `run_started_at` owns any record. Stats → Run gains a "Best times" card (1/3/5/10 km + time + date; em dash when unset).
- **Webapp**: same "Best times" card in the run section (from the synced doc; `types.ts` + `emptyDataset` gain `run_records`).

## Out of scope

Sub-km GPS-window optimality (splits granularity is the contract), per-activity record sets, manual record editing.
