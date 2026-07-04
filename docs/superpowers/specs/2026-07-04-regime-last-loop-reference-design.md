# Regime workouts: "last loop" reference for progressive overload

| | |
|---|---|
| **Status** | Approved design — ready for implementation plan |
| **Date** | 2026-07-04 |
| **Branch** | `feature/regime-last-loop-reference` (off `development`) |
| **Applies to** | `fi.okko.training_calculator` |

## 1. Goal

When a user performs a **strength** workout that was launched from a regime slot, pre-fill and display, for each set they are about to log, the reps × weight they did **the last time they performed the same exercise + set number in the previous loop of this regime**. This gives the user a concrete baseline to beat, supporting progressive overload.

If the comparison is not "like-for-like" (a substituted session on either side, first loop, or a new exercise), no reference is shown and today falls back to existing behavior.

### 1.1 Non-goals

- No changes to HIIT slots (no reps/weight to compare).
- No changes to normal (non-regime) template starts or copy-from-history.
- No coaching logic / automatic progression suggestions (e.g. auto +2.5 kg). We surface the last number and pre-fill it; the user decides the increment. (Consistent with the app's stated "no coaching/AI program generator" non-goal.)
- No move-level substitution. "Substitution" in this app means swapping today's whole scheduled template for another template.

## 2. Background (current behavior)

A **regime** is a scheduling layer over ordinary workouts. It does not store reps/weight. A regime template is an ordered list of **slots**, each pointing at a `workout_templates` (STRENGTH) or `hiit_templates` (HIIT) row. A **loop** is one full pass through all slots, repeated `total_loops` times.

Running a strength slot calls `WorkoutViewModel.startWorkoutFromTemplate(templateId)`, which launches an ordinary **copy-mode** workout: the template is loaded into `remainingTemplateEntries` and the reps/weight fields are pre-filled from the template's planned values. Reps/weight are stored in the standard `workouts` / `workout_sets` / `workout_entries` tables. The workout screen is entirely regime-agnostic.

On completion, `RegimeRepository.advanceFulfilled` writes a `regime_log` row linking the regime position (`loop_no`, `slot_index`) to the resulting `workout_id`, then advances the cursor.

**Key gap:** `regime_log` records *which workout* fulfilled a slot but not *which template* it ran, so today we cannot distinguish a scheduled session from a substituted one after the fact. Detecting like-for-like requires storing that.

Relevant code:
- `data/RegimeRepository.kt` — `beginFulfillment` (~239), `advanceFulfilled` (~381), `getRegimeLog` (~509), `readActiveRegime` (~440).
- `data/TrainingDbHelper.kt` — `createRegimeTables()` (~198), `active_regime` (~227), `regime_log` (~263), `DB_VERSION = 9` (~283).
- `regime/RegimeViewModel.kt` — `launchFulfillment` (~185), `RegimeLaunchRequest` (~29).
- `workout/WorkoutViewModel.kt` — `startWorkoutFromTemplate` (~914), copy-mode pre-fill points (945–946, 1122–1153, 1337–1338), `WorkoutUiState` (~34).
- `workout/WorkoutScreen.kt` — copy-mode plan preview + input fields (~324–451).
- `MainActivity.kt` — regime→workout launch handoff (~151–188), completion bridge (~128–146).

## 3. Design decisions (locked)

| Decision | Choice |
|---|---|
| **Match key** | `move_id` + `set_no` (side-aware). "Back Squat, set 2" last loop → "Back Squat, set 2" today. Robust to move reordering. |
| **Placement** | A read-only caption by the reps/weight input fields ("Last loop: 8 × 60 kg"). |
| **Pre-fill** | Yes — pre-fill reps/weight fields from last loop's actual values (still editable), overriding the template's planned values for regime sets that have a reference. |
| **Substitution** | Strict / like-for-like: only reference a previous session that ran the **same template** as today. Requires tracking each session's performed template id. |
| **Scoping** | Per **slot position + template**. Two slots that reuse one template stay distinct. |
| **Fallback** (no reference) | Keep existing behavior: pre-fill from the template's planned value. Only regime sets with a real last-loop match are overridden. |

## 4. Data model changes

Bump `DB_VERSION` **9 → 10**. Add two nullable columns:

- `active_regime.in_progress_template_id INTEGER` — the template id of the currently-armed slot fulfillment. Set in `beginFulfillment`; carried alongside the existing `in_progress_workout_id`.
- `regime_log.fulfilled_template_id INTEGER` — the template id that actually fulfilled the slot. Written in `advanceFulfilled` from `active_regime.in_progress_template_id`.

Both nullable so unguided workouts (no template) and pre-v10 rows are represented as `NULL` = "no template known" = no reference.

### 4.1 Migration

Add an `onUpgrade` branch for `oldVersion < 10`:
```sql
ALTER TABLE active_regime ADD COLUMN in_progress_template_id INTEGER;
ALTER TABLE regime_log    ADD COLUMN fulfilled_template_id  INTEGER;
```
(Existing rows get `NULL`, matching the intended "no reference for old data" semantics.)

### 4.2 Backup round-trip

`XmlBackupService` serializes/deserializes the regime tables. Add the two new columns to the `active_regime` and `regime_log` export/import so backups round-trip. Import must tolerate their absence in older XML (treat missing as `NULL`).

## 5. Reference lookup (regime side)

New capability: given the current regime position and the template about to be launched, find the previous loop's like-for-like session and build a per-set reference map.

**Step 1 — find the source workout id.** In `RegimeRepository`, add a query used at launch time:
```sql
SELECT workout_id FROM regime_log
WHERE active_regime_id     = :activeRegimeId
  AND slot_index           = :currentSlotIndex     -- per-slot scoping
  AND fulfilled_kind       = 'STRENGTH'
  AND fulfilled_template_id = :todaysTemplateId     -- like-for-like
  AND loop_no              < :currentLoop
  AND workout_id IS NOT NULL
ORDER BY loop_no DESC
LIMIT 1;
```
Returns the most recent prior loop's workout for this slot that ran the same template. `NULL`/no row → no reference.

This single predicate implements the substitution rule with no extra flags:
- First loop → no prior rows → none.
- Today scheduled A, last loop scheduled A → match.
- Today scheduled A, last loop substituted to B → no prior A → none.
- Today substituted to B, last loop scheduled A → no prior B → none.
- Today substituted to B, last loop also B → match (user repeated the substitute).
- Unguided (template id null) → `fulfilled_template_id = NULL` won't equal a real id → none.

**Step 2 — build the reference map.** In `WorkoutRepository`, add a reader that turns a `workoutId` into `Map<key, RepsWeight>` where `key = (moveId, setNo, side)` and value = `(reps, weight)`. Reuse the existing per-entry read shape (`getWorkoutEntries` returns `move_id`, `set_no`, `side`, `reps`, `weight`) or a lean dedicated query.

**Step 3 — thread it into the launch.** `RegimeViewModel.launchFulfillment` (STRENGTH branch only) computes the map before starting the workout and attaches it to `RegimeLaunchRequest`. `MainActivity` passes it into `startWorkoutFromTemplate(templateId, lastLoopReference)`.

## 6. Workout side (pre-fill + hint)

- `WorkoutViewModel.startWorkoutFromTemplate` gains an optional `lastLoopReference: Map<key, RepsWeight>? = null`, stored on `WorkoutUiState`. Default `null` → all existing callers unchanged.
- At each copy-mode pre-fill point (initial load 945–946; post-log same-move / next-entry 1128–1129 / 1152–1153; L/R alternation 1337–1338), before using `planned.reps` / `planned.weight`, look up the current planned `(moveId, setNo, side)` in the reference. If present, pre-fill from it; else fall back to the planned template value (current behavior).
  - Side handling: look up `(moveId, setNo, selectedSide)`; if absent, fall back to `(moveId, setNo, BOTH)`; else no reference.
- Add a derived UI value (e.g. `WorkoutUiState.lastLoopHint: RepsWeight?`) for the current planned set, computed at the same points. `WorkoutScreen` renders it as a read-only caption near the input fields — "Last loop: 8 × 60 kg" — shown only when non-null. This keeps the baseline visible even after the user edits the field.

## 7. Edge cases & known limitations

- **Discarded workout** (started, not completed): no `regime_log` row is ever written, so it never becomes a reference. Correct.
- **Same move used twice in one template** (two groups): `(moveId, setNo)` can collide. Fall back to the first match / template value. Rare; documented limitation. (Because we are strictly like-for-like same-template, move order is stable between loops, so this is the only structural ambiguity.)
- **Pre-v10 sessions**: `fulfilled_template_id IS NULL`, so they never match a real template id → no reference until a fresh loop is logged post-migration. Acceptable graceful degradation.
- **Unilateral / time-tracked moves**: reference is side-aware for unilateral. Time-tracked moves log seconds, not reps/weight — out of scope for the reference (leave those untouched).

## 8. Testing

- **JVM unit test**: extract the lookup predicate / map-building where `Context`-free and assert the like-for-like selection (matching vs substituted vs first-loop). Follow the `RegimeScheduleTest` style for pure logic.
- **Instrumented test** (`WorkoutRepository` / regime suite):
  - Log loop 1 for a slot; advance to loop 2 same template → assert the reference map equals loop 1's per-set values.
  - Substitute the slot in loop 2 → assert empty reference.
  - First loop → assert empty reference.
- **Migration**: assert v9→v10 upgrade adds the columns without data loss (existing regime instrumented coverage as a template).

## 9. Files touched (anticipated)

- `data/TrainingDbHelper.kt` — `DB_VERSION`, `createRegimeTables()`, `onUpgrade` v10 branch.
- `data/RegimeRepository.kt` — `beginFulfillment`, `advanceFulfilled`, new previous-loop lookup, read mappers.
- `data/WorkoutRepository.kt` — new reference-map reader.
- `data/Models.kt` — small value type for the reference (e.g. `LastLoopSet`), map key type, `RegimeLaunchRequest` extension.
- `regime/RegimeViewModel.kt` — compute + attach the reference in `launchFulfillment`.
- `MainActivity.kt` — pass the reference through the launch handoff.
- `workout/WorkoutViewModel.kt` — `startWorkoutFromTemplate` param, `WorkoutUiState`, copy-mode pre-fill overrides, `lastLoopHint`.
- `workout/WorkoutScreen.kt` — render the "Last loop" caption.
- `sync/XmlBackupService.kt` — round-trip the two new columns.
- Tests as in §8.
