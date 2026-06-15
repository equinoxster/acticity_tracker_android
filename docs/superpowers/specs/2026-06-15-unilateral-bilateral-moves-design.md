# Unilateral / Bilateral Moves — Design

**Date:** 2026-06-15
**Status:** Approved design, pending spec review
**Scope:** Android app (`fi.okko.training_calculator`) + Go backup server (`../training-calculator-backup`)

## 1. Summary

Moves can be **bilateral** (both limbs work at once, e.g. back squat) or **unilateral**
(one limb at a time, e.g. Bulgarian split squat). A move's laterality is chosen when
creating/editing the move; the default is **bilateral**.

For a unilateral move, a single *set* is performed on each side: you log the **left**
side, then the **right** side, and that pair is one set. Stats account for this — a
left+right pair counts as one set, strength PRs are measured per single side, and
training volume sums both sides. A new **left/right imbalance view** surfaces
asymmetry between sides.

## 2. Decisions (from brainstorming)

| Decision | Choice |
| --- | --- |
| Laterality default | Bilateral |
| Where set | Move create/edit editor |
| Logging UX (unilateral) | Auto-alternating Left/Right toggle; log Left → flip to Right → log Right → set complete → back to Left |
| Set counting | A Left+Right pair = **one** set |
| Strength PRs (heaviest weight, est. 1RM) | **Per single side** |
| Training volume / total reps | **Sum both sides** |
| Single-side sets | **Allowed** (no forced pairing) |
| Asymmetry | **Add L/R imbalance view** |
| Templates / copy mode | **Plan per set** (one planned row = one set per side; copy mode waits for both sides before advancing) |
| History on bilateral→unilateral switch | **Rewrite**: split each existing `BOTH` set into Left+Right at the same reps/weight |
| History on unilateral→bilateral switch | **No rewrite** (lossless; old sided entries kept, new sets are `BOTH`) |
| Sync | Propagate through XML backup, REST contract, and the Go backup server |

## 3. Data model

### 3.1 Enums (`data/Models.kt`)

```kotlin
enum class Laterality { BILATERAL, UNILATERAL }
enum class MoveSide { BOTH, LEFT, RIGHT }
```

- `MoveItem` gains `val laterality: Laterality = Laterality.BILATERAL`.
- `WorkoutEntryItem` gains `val side: MoveSide = MoveSide.BOTH`.

### 3.2 Schema (`data/TrainingDbHelper.kt`)

Bump `DB_VERSION` **6 → 7**.

- `moves`: add `laterality TEXT NOT NULL DEFAULT 'BILATERAL'`.
- `workout_entries`: add `side TEXT NOT NULL DEFAULT 'BOTH'`.

`onCreate` adds both columns to the table definitions. `onUpgrade` adds an
`oldVersion < 7` branch:

```sql
ALTER TABLE moves ADD COLUMN laterality TEXT NOT NULL DEFAULT 'BILATERAL';
ALTER TABLE workout_entries ADD COLUMN side TEXT NOT NULL DEFAULT 'BOTH';
```

Defaults make this a purely additive migration: existing moves become bilateral and
existing entries become `BOTH`.

### 3.3 The "set" identity

A **set** is the distinct pair `(workout_set_id, set_no)`. For bilateral moves this
equals the row count (one entry per set). For unilateral moves a Left and a Right entry
**share** `set_no` within the group, so the pair counts once. This definition is applied
consistently anywhere "sets" are counted (see §6).

## 4. Move editor (`moves/`)

### 4.1 UI (`MoveManagementScreen.kt`)

Add a third radio group under "Legs / Push / Pull?", titled **"Sides"**:

- "Both at once" → `Laterality.BILATERAL` (default)
- "One side at a time" → `Laterality.UNILATERAL`

`MoveRow` shows a small "One side at a time" label when `laterality == UNILATERAL`
(alongside the existing height/group labels).

### 4.2 State & VM (`MovesViewModel.kt`)

- `MovesUiState` gains `selectedLaterality: Laterality = Laterality.BILATERAL`.
- New handler `onLateralityChange(Laterality)`.
- `startEditing`, `showCreateEditor`, `cancelEditing`, and the `saveMove` reset branch
  set/clear `selectedLaterality`.
- `saveMove` passes `selectedLaterality` to the repository.

### 4.3 Repository (`data/MoveRepository.kt`)

- `getMoves` selects `COALESCE(m.laterality, 'BILATERAL')` and parses into
  `MoveItem.laterality`.
- `addMove`, `updateMove`, `addMoveIfNotExists` take a laterality parameter and write
  the `laterality` column.
- `updateMove` triggers the history rewrite when laterality transitions
  bilateral→unilateral (see §8).

## 5. Workout logging UX (`workout/`)

### 5.1 State (`WorkoutViewModel.kt`)

- `WorkoutUiState` gains `selectedSide: MoveSide = MoveSide.LEFT`.
- Derived helper: the selected move is unilateral when
  `moves.firstOrNull { it.id == selectedMoveId }?.laterality == UNILATERAL`.
- Selecting a move resets `selectedSide = LEFT`.
- New handler `onSelectSide(MoveSide)` to allow manual override.

### 5.2 Screen (`WorkoutScreen.kt`)

When the selected move is unilateral, render a Left/Right `SingleChoiceSegmentedButtonRow`
above the reps/weight row. The primary button label becomes **"Log LEFT" / "Log RIGHT"**
(reuses the existing add-set button). Bilateral moves are unchanged (no toggle; the
button stays "Add set").

### 5.3 Logging flow (`addSetEntry`)

`addSetEntry` passes `selectedSide` (or `BOTH` for bilateral) to the repository, then
auto-advances:

- Just logged **Left** → `selectedSide = RIGHT`, clear reps, keep weight prefill (the
  existing "prefill from last entry weight" already supplies the left's weight — natural
  for matching sides).
- Just logged **Right** → `selectedSide = LEFT`, clear reps (next set begins).
- Bilateral → unchanged.

The user may tap the toggle at any time to override (supports all-left-then-all-right or
single-side sets, which are allowed).

### 5.4 Set numbering (`data/WorkoutRepository.addWorkoutEntry`)

`addWorkoutEntry` gains a `side: MoveSide` parameter. The group selection
(`workout_sets`) is unchanged: it still appends to the current group when the previous
entry is the same move. `set_no` assignment:

- `BOTH` or `LEFT` → **new set**: `set_no = MAX(set_no) + 1` in the group.
- `RIGHT` → **join the current set**: reuse the `set_no` of the latest entry in the
  group **iff** that latest entry is a lone `LEFT` (its `set_no` has no `RIGHT` yet);
  otherwise start a new set.

The auto-alternating flow always yields clean `L,R` pairs. Odd orders (e.g. two Lefts in
a row) degrade gracefully into single-side sets rather than corrupting data.

## 6. Set & stats semantics (`data/WorkoutRepository.kt`)

Apply the §3.3 set identity everywhere sets are counted:

- **`getMoveStats.totalSets`** — `COUNT(DISTINCT workout_set_id, set_no)` (was
  `COUNT(*)` of entries). Group via `COUNT(DISTINCT ws.id || '-' || we.set_no)` or an
  equivalent grouped subquery.
- **`getWorkoutStats`** — `totalSets`, `avg/max/min MoveSetsPerWorkout` use distinct
  `(workout_set_id, set_no)` instead of entry count.
- **`getWorkoutHistory` → `WorkoutSummary.setCount`** — distinct sets, not entry count.
- **Active workout header** — "Logged sets (N)" counts distinct `(moveIdx, setNo)` among
  `uiState.entries`, not `entries.size`.

Already correct (no change needed):

- **Strength PRs** — `heaviestWeight = MAX(weight)`, `maxLoadPerSet = MAX(reps*weight)`,
  `bestEstimatedOneRepMax = MAX(weight*(1+reps/30))` are computed per individual entry,
  so they are inherently **per single side**.
- **Volume / reps** — `totalVolume = SUM(reps*weight)` and `totalReps = SUM(reps)` sum
  every entry, so they **sum both sides**.

`bodyweightEntryCount` continues counting individual bodyweight entries (both sides);
acceptable and unchanged.

## 7. Asymmetry / L-R imbalance view (`stats/`)

### 7.1 Models (`data/Models.kt`)

```kotlin
data class MoveSideStats(
    val side: MoveSide,            // LEFT or RIGHT
    val totalSets: Int,
    val totalReps: Int,
    val heaviestWeight: Double?,
    val bestEstimatedOneRepMax: Double?,
    val totalVolume: Double
)

data class MoveAsymmetry(
    val moveId: Long,
    val moveName: String,
    val left: MoveSideStats,
    val right: MoveSideStats,
    val strongerSide: MoveSide?,    // null when balanced or insufficient data
    val imbalancePercent: Double?   // stronger relative to weaker, e.g. 8.0 = +8%
)
```

### 7.2 Query (`data/WorkoutRepository.getMoveAsymmetry(dateRange)`)

Returns one `MoveAsymmetry` per unilateral move that has logged history in range.
Aggregates per `side` (LEFT vs RIGHT), reusing the date-range filter pattern.

**Imbalance basis** (chosen per move):

1. If both sides have any weighted entries (`weight > 0`) → compare `bestEstimatedOneRepMax`.
2. Else (bodyweight) → compare `totalReps`.

`imbalancePercent = (stronger − weaker) / weaker * 100`. Requires ≥1 set on **each**
side; otherwise `strongerSide = null`, `imbalancePercent = null` ("not enough data").

### 7.3 UI (`StatsScreen.kt` / `StatsViewModel.kt`)

For each unilateral move with history, show an asymmetry card: Left vs Right metrics
side by side, plus a summary line such as "Right 8% stronger" or "Balanced" /
"Not enough data". `StatsUiState` gains `asymmetries: List<MoveAsymmetry>`, populated in
the existing stats refresh.

## 8. History conversion on laterality change

Triggered from `MoveRepository.updateMove` when laterality transitions
**bilateral → unilateral** for a move that has logged entries.

### 8.1 Behaviour

In a single transaction, for every `workout_entries` row of this move (joined through
`workout_sets.move_id`) where `side = 'BOTH'`:

1. Update the existing row to `side = 'LEFT'`.
2. Insert a sibling row with `side = 'RIGHT'` and identical
   `workout_set_id, set_no, reps, weight, performed_at`.

Because Left and Right share `set_no`, **set counts stay unchanged**. The move's
historical **volume and total reps double** (both sides now counted) and per-side PRs are
unchanged — this is the intended "both sides did the set at the saved reps and weight"
semantics.

### 8.2 Confirmation

If the move already has logged sets, the editor shows a confirmation dialog before
saving the switch to unilateral, explaining that past sets will be updated so both sides
are recorded. (`MovesUiState` gains a pending-confirmation field; `MovesViewModel` gates
the save on confirmation.)

### 8.3 Reverse direction

**unilateral → bilateral does not rewrite history.** Existing `LEFT`/`RIGHT` entries are
kept as-is (lossless); only newly logged sets use `BOTH`. The asymmetry view simply stops
showing for a move once it is bilateral. Flipping laterality back and forth is therefore
not perfectly reversible (the one-way split persists); this is acceptable and is called
out in the confirmation copy.

## 9. Templates & copy mode (`workout/`)

Templates and `workout_template_entries` stay **side-agnostic**: one planned row = one set
per side. No template-editor schema or UI changes.

In copy mode (`isCopyModeActive`), when the planned move is unilateral the planned entry
is **not** consumed until both sides are logged:

- Log Left → keep the same `remainingTemplateEntries.first()`, flip `selectedSide` to
  Right, keep the planned reps/weight prefilled.
- Log Right → advance to the next planned entry (existing `drop(1)` behaviour).

Bilateral planned moves advance after a single log, as today.

## 10. History & edit display (`history/`)

- `getWorkoutEntries` returns `side`; the workout-history detail and the active-workout
  `LoggedSetCard` show an "L" / "R" marker for non-`BOTH` entries (bilateral entries are
  rendered exactly as today). A unilateral set displays its Left and Right as two rows
  sharing the same "Set #".
- **Edit-workout dialog** (`HistoryViewModel` / `HistoryScreen`): `EditableWorkoutEntry`
  carries `side`, shown as a read-only label per row. Reps/weight editing and the
  delete/restore toggle work unchanged. Deleting one side leaves an allowed single-side
  set. **Side reassignment in edit is out of scope.**
- History "set count" uses distinct sets (§6), consistent with stats.

## 11. Sync — XML backup (`sync/XmlBackupService.kt`)

- **Export** uses `SELECT * FROM <table>`, so the new `moves.laterality` and
  `workout_entries.side` columns are exported automatically.
- **Import** maps columns explicitly per table in `convertTypes`; add:
  - `moves`: `converted.put("laterality", values.getAsString("laterality") ?: "BILATERAL")`
  - `workout_entries`: `converted.put("side", values.getAsString("side") ?: "BOTH")`

  The defaults keep older backups (without these columns) importing cleanly.

## 12. Sync — REST contract (Android `sync/`)

### 12.1 Upload (`RestApiSyncService.kt`)

- Workout entry JSON (≈ lines 88–94): add `put("side", e.side.name)`.
- Move JSON in both the per-workout move section and upload-all (≈ lines 154–158 and
  203–207): add `put("laterality", move.laterality.name)`.

### 12.2 Pull / merge (`RestApiSyncService.kt`)

- Moves parse (≈ line 342): `laterality = m.optString("laterality", "BILATERAL")` passed
  to `addMoveIfNotExists`.
- Workout entry parse (≈ lines 427–432): `side = e.optString("side", "BOTH")`.
- `RemoteImportModels.RemoteWorkoutEntry` gains `val side: String = "BOTH"`.
- `WorkoutRepository.insertWorkoutFromRemote` writes `side` into the reconstructed
  `workout_entries` rows (preserving shared `set_no` for L/R pairs).

### 12.3 README

Update the REST contract section in the Android `README.md`: document `laterality` on the
move object and `side` on the workout entry object, with defaults.

## 13. Go backup server (`../training-calculator-backup`)

The Go server stores `workouts.entries` as **JSONB**, so the entry `side` field is
persisted automatically once it is on the struct. Only `moves.laterality` needs a real
column.

### 13.1 Model (`internal/model/model.go`)

- `Move`: add `Laterality string \`json:"laterality"\``.
- `WorkoutEntry`: add `Side string \`json:"side"\``.

### 13.2 Migration (`internal/store/migrations/0002_laterality.sql`)

```sql
-- +goose Up
ALTER TABLE moves ADD COLUMN laterality text NOT NULL DEFAULT 'BILATERAL';

-- +goose Down
ALTER TABLE moves DROP COLUMN laterality;
```

(No entries migration — `entries` is JSONB and `side` rides inside it.)

### 13.3 Store (`internal/store/postgres.go`)

- Moves upsert: add `laterality` to the `INSERT INTO moves (...)` column list, the
  `VALUES`/args, and the `ON CONFLICT ... DO UPDATE SET` clause.
- Moves select/scan: add `laterality` to the `SELECT` and the `rows.Scan(...)`.

### 13.4 Handlers / contract

`handlers.go` passes datasets through unchanged; entry `side` flows via JSONB. Verify
GET/POST round-trip the new fields. Update the Go repo `README.md` contract section.

### 13.5 Tests

Update fixtures/assertions that pin the move/entry shape:
`model_test.go`, `handlers_test.go`, `contract_test.go`, `postgres_test.go`. Add coverage
asserting `laterality` and entry `side` survive a POST→GET round-trip (defaults applied
when omitted).

### 13.6 Plan / design docs

Update `docs/backup-server-design.md` and `docs/backup-server-implementation-plan.md` in
the Android repo (the backup-server plans) to reflect the `laterality` column, the
`0002` migration, and the `side` field in the entries JSON.

## 14. File touch list

**Android — `app/src/main/java/fi/okko/training_calculator/`**

- `data/Models.kt` — enums; `MoveItem.laterality`; `WorkoutEntryItem.side`; `MoveSideStats`; `MoveAsymmetry`.
- `data/TrainingDbHelper.kt` — `DB_VERSION = 7`; column adds; `onUpgrade`.
- `data/MoveRepository.kt` — laterality read/write; history-rewrite on switch.
- `data/WorkoutRepository.kt` — `addWorkoutEntry(side)`; set-numbering; `getWorkoutEntries` side; set-count fixes in `getMoveStats`/`getWorkoutStats`/`getWorkoutHistory`; `getMoveAsymmetry`; `insertWorkoutFromRemote` side.
- `data/RemoteImportModels.kt` — `RemoteWorkoutEntry.side`.
- `moves/MovesViewModel.kt`, `moves/MoveManagementScreen.kt` — laterality control + confirm dialog.
- `workout/WorkoutViewModel.kt`, `workout/WorkoutScreen.kt` — side toggle, logging flow, copy-mode pairing, set-count header.
- `history/HistoryViewModel.kt`, `history/HistoryScreen.kt` — side display in detail + edit.
- `stats/StatsViewModel.kt`, `stats/StatsScreen.kt` — asymmetry cards.
- `sync/XmlBackupService.kt` — import mapping.
- `sync/RestApiSyncService.kt` — upload/pull side & laterality.
- `README.md` — REST contract.

**Go — `../training-calculator-backup/`**

- `internal/model/model.go`, `internal/store/migrations/0002_laterality.sql`,
  `internal/store/postgres.go`, tests, `README.md`.

**Docs**

- `docs/backup-server-design.md`, `docs/backup-server-implementation-plan.md`.

## 15. Testing strategy

- **Android unit (JVM)** — set-numbering logic and any pure helpers extractable from the
  repository; URL-style tests already exist for sync. Most repository logic needs
  instrumented tests (Android `Context`).
- **Android instrumented** — migration 6→7 keeps data; bilateral→unilateral history split
  produces L+R pairs at the same reps/weight with shared `set_no`; `getMoveStats.totalSets`
  counts a pair once; asymmetry computed correctly for weighted and bodyweight moves;
  single-side set handling.
- **Go** — `go test ./...`; round-trip tests for `laterality` and entry `side` including
  defaults when omitted; migration applies cleanly.

## 16. Out of scope

- Side reassignment when editing past entries.
- Cross-move imbalance dashboards / aggregate asymmetry scoring.
- Auto-balancing or programming suggestions.
- A first-class "all left, then all right" logging mode (the manual toggle permits it,
  without guaranteed pairing).
- Perfectly reversible laterality switching (forward split is one-way).

## 17. Risks & notes

- **Volume/reps doubling** on bilateral→unilateral switch is intentional but changes
  historical numbers; the confirmation dialog must make this clear.
- The set-count redefinition (§6) is the broadest ripple; it must be applied uniformly or
  unilateral and bilateral set counts become inconsistent across screens.
- REST/Go are additive (defaults everywhere), so mixed-version clients/servers interoperate:
  an old client omits the fields and the server/back applies `BILATERAL`/`BOTH`.
- Consecutive-same-move grouping is unchanged: logging Left, switching to a different move,
  then logging Right later opens a new group (existing limitation). The auto-alternating
  flow logs L then R back-to-back, so this is not hit in normal use.
