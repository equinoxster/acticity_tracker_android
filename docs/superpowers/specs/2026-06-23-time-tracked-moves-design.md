# Design: time-tracked moves

**Date:** 2026-06-23
**Status:** Approved for planning

## Summary

A move gains a **tracking mode** — `WEIGHT` (default, today's behavior) or `TIME`. A
TIME move is logged as **seconds per set, with no reps and no weight**. The mode is a
per-move property selected in the move editor, styled like the existing "Sides?"
(laterality) control.

This is a full vertical slice: move editor, ad-hoc workout logging, the logged-set
display, history detail + edit dialog, templates (planned seconds), time-specific
stats, and XML + REST sync round-trip.

HIIT is **not** touched — it is already seconds-based and lives in a separate flow.

## Goals

- Mark any move as tracked by WEIGHT or TIME.
- Log a TIME move as seconds per set (no reps, no weight).
- Show TIME sets correctly everywhere weight sets show today (active workout, history
  detail, history edit dialog).
- Support TIME moves in templates (planned seconds) and the planner.
- Show meaningful per-move stats for TIME moves; suppress weight-only metrics for them.
- Round-trip the new data through XML backup and the REST API.

## Non-goals (out of scope)

- HIIT changes.
- Duration trend charts on the Stats screen.
- Per-side (L/R) duration asymmetry / imbalance cards.
- Bulk-converting or migrating existing moves.

## Data model & migration

### Enum + DTOs (`data/Models.kt`)

- New enum `TrackingMode { WEIGHT, TIME }`.
- `MoveItem` gains `trackingMode: TrackingMode = TrackingMode.WEIGHT`.
- `WorkoutEntryItem` gains `durationSeconds: Int = 0`.
- `WorkoutTemplateEntry` gains `durationSeconds: Int = 0`.
- `MoveStats` gains `trackingMode: TrackingMode = TrackingMode.WEIGHT`,
  `totalDurationSeconds: Int? = null`, `longestHoldSeconds: Int? = null`.

### Storage decision

The per-set seconds value is stored in a **new dedicated column**, not by reusing the
existing `weight` column.

- **Chosen (A):** add `duration_seconds INTEGER NOT NULL DEFAULT 0` to
  `workout_entries` and `workout_template_entries`. A TIME entry stores
  `reps = 0, weight = 0, duration_seconds = N`. A WEIGHT entry stores
  `duration_seconds = 0`. Clean separation; existing `SUM(weight)` / volume / 1RM
  queries naturally skip TIME moves (their weight is 0). Mirrors how the HIIT tables
  already carry their own `duration_seconds`.
- **Rejected (B):** reuse the `weight` REAL column to hold seconds for TIME moves. The
  column's meaning would depend on a join to the move's mode, poisoning every weight
  aggregation. Maintenance trap.

### Schema migration (`data/TrainingDbHelper.kt`)

- Bump `DB_VERSION` **7 → 8**.
- Add an `onUpgrade` branch (`if (oldVersion < 8)`):
  - `ALTER TABLE moves ADD COLUMN tracking_mode TEXT NOT NULL DEFAULT 'WEIGHT'`
  - `ALTER TABLE workout_entries ADD COLUMN duration_seconds INTEGER NOT NULL DEFAULT 0`
  - `ALTER TABLE workout_template_entries ADD COLUMN duration_seconds INTEGER NOT NULL DEFAULT 0`
- Add the same three columns to the corresponding `onCreate` table definitions.

## Move editor (`moves/MoveManagementScreen.kt` + `moves/MovesViewModel.kt`)

- New RadioButton pair **"Track by: Weight / Time"**, styled exactly like the existing
  "Sides?" laterality control.
- `MovesUiState` gains `selectedTrackingMode: TrackingMode = TrackingMode.WEIGHT`;
  add `onTrackingModeChange(...)`; wire through `startEditing` and the create/cancel
  resets like `selectedLaterality`.
- The "Weight note" field is shown only for WEIGHT moves.
- `MoveRepository.addMove` / `updateMove` gain a `trackingMode` param; `getMoves`
  SELECT reads/parses the `tracking_mode` column (with `COALESCE(... , 'WEIGHT')` and a
  safe `valueOf` fallback), exactly like `laterality`.

### Changing mode on a used move — **block**

If a move has already been used in any workout, **changing its tracking mode is
blocked** (the control is disabled / the save is rejected with an inline message).
Rationale: switching WEIGHT↔TIME re-interprets the meaning of already-logged numbers,
which is more destructive than the laterality switch. "Used" reuses the existing
`is_used` check (`EXISTS(SELECT 1 FROM workout_sets ...)`). Tracking mode is freely
editable on a move that has never been used.

## Workout logging UX (`workout/WorkoutScreen.kt` + `workout/WorkoutViewModel.kt`)

- When the selected move is TIME: hide the Reps and Weight fields; show a single
  **"Seconds"** field (numeric keyboard).
- `WorkoutUiState` gains `durationInput: String = ""`; add `onDurationChanged(...)`.
- The "reuse previous set" auto-fill (today copies the previous same-move weight)
  applies to **seconds** for TIME moves — reuse the same `WorkoutSetPlanner`
  decision, just populating `durationInput`.
- `WorkoutRepository.addWorkoutEntry` gains `durationSeconds: Int = 0`. The
  consecutive same-move grouping into `workout_sets` and the `set_no` logic are
  unchanged. For TIME entries it inserts `reps = 0, weight = 0, duration_seconds = N`.

## Display (logged set, history detail, edit dialog)

- Add a small `formatSetDuration(seconds: Int): String` helper to
  `ui/common/Formatters.kt` (e.g. `"60 s"`).
- `LoggedSetCard` (in `WorkoutScreen.kt`) and the history detail render TIME entries as
  the formatted duration instead of `"$reps × $weight kg"`. The unilateral side prefix
  ("L "/"R ") still applies.
- The history **edit dialog** shows a Seconds field instead of reps/weight when the
  entry's move is TIME.

## Templates (`workout/TemplateManagementScreen.kt` + template upsert in `WorkoutRepository`)

- Template entries store planned seconds for TIME moves
  (`workout_template_entries.duration_seconds`).
- The template editor shows a Seconds field instead of reps/weight when the move is
  TIME.
- Loading a TIME-move template entry into a workout pre-fills `durationInput`.

## Stats (`stats/StatsScreen.kt` + stats queries in `WorkoutRepository`)

- The per-move stats query also computes `SUM(duration_seconds)` →
  `totalDurationSeconds` and `MAX(duration_seconds)` → `longestHoldSeconds`, and the
  query carries the move's `tracking_mode`.
- For a TIME move, the Stats tab shows: **total time, longest single hold, total sets,
  # workouts used**, and **suppresses** the weight metrics (heaviest weight, training
  volume, estimated 1RM) and the weight-progression chart.
- Overall `WorkoutStats` needs no change — TIME entries contribute weight/reps = 0, so
  volume and weight aggregates are unaffected; a TIME set still counts as a set.
- L/R imbalance cards remain weight-only (duration asymmetry is out of scope).

## Sync round-trip

- `moves.tracking_mode`: mirror the `laterality` handling — add to the `moves` import
  column mapping in `XmlBackupService` (default `'WEIGHT'`) and to the three
  serialize/parse spots in `RestApiSyncService` (default `"WEIGHT"`).
- `workout_entries.duration_seconds` and `workout_template_entries.duration_seconds`:
  XML export is generic (`SELECT *`) so export is already covered; add the column to
  the **explicit import column mappings** for both tables in `XmlBackupService`
  (default `0`). Add the field to the per-workout upload and the pull-merge in
  `RestApiSyncService`.
- Update the REST contract section of `README.md` to include the new fields.

## Testing

- JVM unit test for `formatSetDuration`.
- JVM unit test for any pure mode-branching helper extracted (e.g. duration auto-fill
  decision) if it can be isolated from `Context`.
- The remaining flows (logging, templates, stats, sync) follow the project's existing
  instrumented-test approach under `app/src/androidTest`.

## Files touched (summary)

- `data/Models.kt` — enum + DTO fields.
- `data/TrainingDbHelper.kt` — `DB_VERSION` 8, migration + `onCreate` columns.
- `data/MoveRepository.kt` — `tracking_mode` in add/update/select.
- `data/WorkoutRepository.kt` — `durationSeconds` in `addWorkoutEntry`, template
  upsert, entry reads, and the per-move stats query.
- `moves/MovesViewModel.kt`, `moves/MoveManagementScreen.kt` — mode selector + used-move block.
- `workout/WorkoutViewModel.kt`, `workout/WorkoutScreen.kt` — seconds input + display.
- `history/HistoryViewModel.kt`, `history/HistoryScreen.kt` — detail + edit dialog.
- `workout/TemplateManagementScreen.kt` (+ template VM/upsert) — seconds in templates.
- `stats/StatsScreen.kt` (+ stats queries) — time-specific stats.
- `ui/common/Formatters.kt` — `formatSetDuration`.
- `sync/XmlBackupService.kt`, `sync/RestApiSyncService.kt`, `README.md` — round-trip.
