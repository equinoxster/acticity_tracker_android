# Time-Tracked Moves Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let a move be tracked by TIME (seconds per set, no reps/weight) instead of WEIGHT, end-to-end across editor, logging, history, templates, stats, and sync.

**Architecture:** A new per-move `TrackingMode` enum (WEIGHT default / TIME) stored on `moves`. A new `duration_seconds` column on `workout_entries` and `workout_template_entries` holds the per-set seconds for TIME moves (reps=0, weight=0 for those rows). UI conditionally swaps the reps/weight inputs for a single Seconds input based on the move's mode. Mode is locked once a move has been used in any workout.

**Tech Stack:** Kotlin, Jetpack Compose (Material3), raw-SQL `SQLiteOpenHelper`, manual MVVM (immutable `uiState` snapshot state).

## Global Constraints

- minSdk 24, target/compileSdk 36, Java 11, Kotlin 2.2.10.
- No Room / Hilt / StateFlow — follow the hand-written MVVM + version-counter refresh patterns.
- Repository calls are synchronous SQLite; ViewModels wrap them in `viewModelScope.launch { withContext(Dispatchers.IO) { ... } }`.
- Commit messages: no agent attribution, human-author voice. Commit often (one per task).
- Branch: `feature/time-tracked-moves` (already created off `development`). Do not push; do not delete branches.
- When code and README disagree, code wins — but update README's REST contract for new fields.

---

### Task 1: Domain model + duration formatter (TDD)

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/Models.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/ui/common/Formatters.kt`
- Test: `app/src/test/java/fi/okko/training_calculator/ui/common/FormattersTest.kt` (create)

**Interfaces:**
- Produces: `enum class TrackingMode { WEIGHT, TIME }`; `MoveItem.trackingMode: TrackingMode`; `WorkoutEntryItem.durationSeconds: Int`; `WorkoutTemplateEntry.durationSeconds: Int`; `MoveStats.trackingMode`, `MoveStats.totalDurationSeconds: Int?`, `MoveStats.longestHoldSeconds: Int?`; `fun formatSetDuration(seconds: Int): String`.

- [ ] **Step 1: Write the failing test** in `FormattersTest.kt`:

```kotlin
package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {
    @Test fun formats_seconds_under_a_minute() = assertEquals("45 s", formatSetDuration(45))
    @Test fun formats_zero() = assertEquals("0 s", formatSetDuration(0))
    @Test fun clamps_negative_to_zero() = assertEquals("0 s", formatSetDuration(-5))
    @Test fun formats_minutes_and_seconds() = assertEquals("1:30", formatSetDuration(90))
    @Test fun formats_exact_minute() = assertEquals("1:00", formatSetDuration(60))
}
```

- [ ] **Step 2: Run it, expect FAIL** (`formatSetDuration` unresolved):

`./gradlew test --tests "fi.okko.training_calculator.ui.common.FormattersTest"`

- [ ] **Step 3: Implement `formatSetDuration`** in `Formatters.kt` (append):

```kotlin
fun formatSetDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return if (safe < 60) "$safe s" else "%d:%02d".format(safe / 60, safe % 60)
}
```

- [ ] **Step 4: Add model changes** in `Models.kt`:
  - Add `enum class TrackingMode { WEIGHT, TIME }` near the other enums.
  - `MoveItem`: add `val trackingMode: TrackingMode = TrackingMode.WEIGHT`.
  - `WorkoutEntryItem`: add `val durationSeconds: Int = 0`.
  - `WorkoutTemplateEntry`: add `val durationSeconds: Int = 0`.
  - `MoveStats`: add `val trackingMode: TrackingMode = TrackingMode.WEIGHT`, `val totalDurationSeconds: Int? = null`, `val longestHoldSeconds: Int? = null`.

- [ ] **Step 5: Run tests, expect PASS.** Then commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/data/Models.kt \
        app/src/main/java/fi/okko/training_calculator/ui/common/Formatters.kt \
        app/src/test/java/fi/okko/training_calculator/ui/common/FormattersTest.kt
git commit -m "Add TrackingMode model + formatSetDuration helper"
```

---

### Task 2: Database schema + migration

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt`

**Interfaces:**
- Produces: `moves.tracking_mode TEXT DEFAULT 'WEIGHT'`, `workout_entries.duration_seconds INTEGER DEFAULT 0`, `workout_template_entries.duration_seconds INTEGER DEFAULT 0`; `DB_VERSION = 8`.

- [ ] **Step 1:** Bump `private const val DB_VERSION = 7` → `8`.

- [ ] **Step 2:** Add `onUpgrade` branch after the `oldVersion < 7` block:

```kotlin
if (oldVersion < 8) {
    db.execSQL("ALTER TABLE moves ADD COLUMN tracking_mode TEXT NOT NULL DEFAULT 'WEIGHT'")
    db.execSQL("ALTER TABLE workout_entries ADD COLUMN duration_seconds INTEGER NOT NULL DEFAULT 0")
    db.execSQL("ALTER TABLE workout_template_entries ADD COLUMN duration_seconds INTEGER NOT NULL DEFAULT 0")
}
```

- [ ] **Step 3:** Add the columns to `onCreate` table definitions:
  - `moves`: add line `tracking_mode TEXT NOT NULL DEFAULT 'WEIGHT'` (after `laterality`).
  - `workout_entries`: add `duration_seconds INTEGER NOT NULL DEFAULT 0` (after `side`).
  - `workout_template_entries`: add `duration_seconds INTEGER NOT NULL DEFAULT 0` (after `weight`).

- [ ] **Step 4:** Build to verify schema compiles: `./gradlew assembleDebug`. Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt
git commit -m "DB v8: add tracking_mode and duration_seconds columns"
```

---

### Task 3: MoveRepository — read/write tracking_mode, used-move lock

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/MoveRepository.kt`

**Interfaces:**
- Consumes: `TrackingMode`, `MoveItem.trackingMode`.
- Produces: `addMove(..., trackingMode: TrackingMode = TrackingMode.WEIGHT)`; `updateMove(..., trackingMode: TrackingMode = TrackingMode.WEIGHT)` that rejects a mode change on a used move; `getMoves` populates `trackingMode`; `addMoveIfNotExists(..., trackingMode: String = "WEIGHT")`. New `MoveSaveResult.TrackingModeLocked` data object (add to `Models.kt` sealed interface).

- [ ] **Step 1:** In `Models.kt`, add to `sealed interface MoveSaveResult`: `data object TrackingModeLocked : MoveSaveResult`.

- [ ] **Step 2:** `getMoves` — add `COALESCE(m.tracking_mode, 'WEIGHT') as tracking_mode` to the SELECT (index 8), read it, and set `trackingMode = try { TrackingMode.valueOf(cursor.getString(8)) } catch (_: Exception) { TrackingMode.WEIGHT }` in the `MoveItem(...)`.

- [ ] **Step 3:** `addMove` — add `trackingMode: TrackingMode = TrackingMode.WEIGHT` param and `put("tracking_mode", trackingMode.name)` in the ContentValues.

- [ ] **Step 4:** `updateMove` — add `trackingMode` param. Before writing, fetch the current mode and the used-flag; if the move is used (`isMoveUsed(db, moveId)`) and `trackingMode` differs from current, return `MoveSaveResult.TrackingModeLocked` (no write). Otherwise `put("tracking_mode", trackingMode.name)`. Add a private `currentTrackingMode(db, moveId)` mirroring `currentLaterality`.

- [ ] **Step 5:** `addMoveIfNotExists` — add `trackingMode: String = "WEIGHT"` param and `put("tracking_mode", trackingMode)`.

- [ ] **Step 6:** Build (`./gradlew assembleDebug`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/data/MoveRepository.kt \
        app/src/main/java/fi/okko/training_calculator/data/Models.kt
git commit -m "MoveRepository: persist tracking_mode, lock mode on used moves"
```

---

### Task 4: Move editor UI — Track-by selector + lock feedback

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/moves/MovesViewModel.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/moves/MoveManagementScreen.kt`

**Interfaces:**
- Consumes: `MoveRepository.addMove/updateMove` (with `trackingMode`), `MoveSaveResult.TrackingModeLocked`.
- Produces: `MovesUiState.selectedTrackingMode`; `onTrackingModeChange(TrackingMode)`.

- [ ] **Step 1:** `MovesUiState` — add `val selectedTrackingMode: TrackingMode = TrackingMode.WEIGHT`. Add `fun onTrackingModeChange(mode: TrackingMode) { uiState = uiState.copy(selectedTrackingMode = mode) }` (mirror `onLateralityChange`).

- [ ] **Step 2:** Thread `selectedTrackingMode`: set it in `startEditing(move)` (`= move.trackingMode`), reset to `TrackingMode.WEIGHT` in the create/cancel resets (same places `selectedLaterality` resets), and pass it to `addMove(...)` / `updateMove(...)`. Handle `MoveSaveResult.TrackingModeLocked` by surfacing an inline error (e.g. `inlineError = "Can't change tracking type on a move that's already been used."`).

- [ ] **Step 3:** `MoveManagementScreen.kt` — add a "Track by:" RadioButton pair below the "Sides?" block, mirroring lines 157–173. Disable / lock it when `uiState.editingMoveId != null` and the move is used: pass an `isTrackingModeLocked: Boolean` flag (derive in the screen from the edited `MoveItem.isUsed`, or read from uiState) and set `enabled = !locked` on the RadioButtons, with a caption "Locked — move already used" when locked. Hide the Weight-note field when `selectedTrackingMode == TrackingMode.TIME`.

```kotlin
Text("Track by:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(
            selected = uiState.selectedTrackingMode == TrackingMode.WEIGHT,
            enabled = !trackingModeLocked,
            onClick = { onTrackingModeChange(TrackingMode.WEIGHT) }
        )
        Text("Weight")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(
            selected = uiState.selectedTrackingMode == TrackingMode.TIME,
            enabled = !trackingModeLocked,
            onClick = { onTrackingModeChange(TrackingMode.TIME) }
        )
        Text("Time (seconds)")
    }
}
```

- [ ] **Step 4:** Wire the new callback/flag through the `MoveManagementScreen(...)` call site (its composable signature + `MainActivity`/screen wiring). Build (`./gradlew assembleDebug`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/moves/
git commit -m "Move editor: Track-by selector with used-move lock"
```

---

### Task 5: WorkoutRepository — log + read + auto-fill duration

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt`

**Interfaces:**
- Consumes: `WorkoutEntryItem.durationSeconds`.
- Produces: `addWorkoutEntry(..., durationSeconds: Int = 0)`; `updateWorkoutEntry(entryId, reps, weight, durationSeconds)`; `getWorkoutEntries` populates `durationSeconds`; `getLastEntryInfoForWorkout` exposes prior duration (extend `LastEntryInfo` with `durationSeconds: Int = 0`).

- [ ] **Step 1:** `addWorkoutEntry` (line 63) — add `durationSeconds: Int = 0` param; `put("duration_seconds", durationSeconds)` in the entry ContentValues (line ~84). Weight auto-fill for prior set is unchanged for weight moves.

- [ ] **Step 2:** `getWorkoutEntries` (line 166) — add `we.duration_seconds` to the SELECT, read it into `durationSeconds = cursor.getInt(<newIndex>)` in the `WorkoutEntryItem(...)`.

- [ ] **Step 3:** `updateWorkoutEntry` (line 198) — add `durationSeconds: Int = 0` param and `put("duration_seconds", durationSeconds)`.

- [ ] **Step 4:** `LastEntryInfo` (Models.kt) — add `val durationSeconds: Int = 0`. `getLastEntryInfoForWorkout` (line 91) — select and populate `we.duration_seconds`.

- [ ] **Step 5:** Build (`./gradlew assembleDebug`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt \
        app/src/main/java/fi/okko/training_calculator/data/Models.kt
git commit -m "WorkoutRepository: persist and read per-set duration_seconds"
```

---

### Task 6: Active workout logging UX + display

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt`

**Interfaces:**
- Consumes: `addWorkoutEntry(..., durationSeconds)`, selected move's `trackingMode`, `formatSetDuration`.
- Produces: `WorkoutUiState.durationInput`, `onDurationChanged(String)`; the selected move's mode exposed in uiState (e.g. `selectedMoveTrackingMode`).

- [ ] **Step 1:** `WorkoutUiState` — add `val durationInput: String = ""` and a way to know the selected move's mode (`val selectedMoveTrackingMode: TrackingMode = TrackingMode.WEIGHT`, set when a move is selected). Add `fun onDurationChanged(value: String)`.

- [ ] **Step 2:** When a move is selected, set `selectedMoveTrackingMode` from the chosen `MoveItem`. For TIME moves, auto-fill `durationInput` from the previous same-move entry's `durationSeconds` (reuse the existing `WorkoutSetPlanner.shouldReusePreviousSet` decision, populating `durationInput` instead of `weightInput`).

- [ ] **Step 3:** In the add-entry handler, branch on mode: TIME → parse `durationInput` to Int seconds (validate > 0, else inline error) and call `addWorkoutEntry(..., reps = 0, weight = 0.0, durationSeconds = secs)`; WEIGHT → unchanged. Clear `durationInput` after add.

- [ ] **Step 4:** `WorkoutScreen.kt` (input row ~384) — when `selectedMoveTrackingMode == TIME`, render a single "Seconds" `OutlinedTextField` (Number keyboard) bound to `durationInput`/`onDurationChanged` instead of the Reps+Weight row.

- [ ] **Step 5:** `LoggedSetCard` (~530) — when the entry is a TIME entry (`durationSeconds > 0` / move mode), show `formatSetDuration(durationSeconds)` with the L/R side prefix instead of `"$reps × $weight kg"`. Pass `durationSeconds` (and a mode/`isTime` flag) into the card.

- [ ] **Step 6:** Build (`./gradlew assembleDebug`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt \
        app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt
git commit -m "Workout logging: seconds input + duration display for TIME moves"
```

---

### Task 7: History detail + edit dialog

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/history/HistoryViewModel.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/history/HistoryScreen.kt`

**Interfaces:**
- Consumes: `WorkoutEntryItem.durationSeconds`, `updateWorkoutEntry(..., durationSeconds)`, `formatSetDuration`. History entries must know the move's mode — carry it on the entry rows (the detail already loads `WorkoutEntryItem`; determine TIME via `durationSeconds > 0` for display, and look up the move's `trackingMode` for the edit dialog input choice).

- [ ] **Step 1:** History detail rendering — display TIME entries as `formatSetDuration(durationSeconds)` (with L/R prefix), weight entries unchanged.

- [ ] **Step 2:** Edit dialog — when editing a TIME entry, show a single Seconds field instead of reps/weight; on save call `updateWorkoutEntry(entryId, reps = 0, weight = 0.0, durationSeconds = secs)`. Add the needed `durationInput` field + callback to the History edit state.

- [ ] **Step 3:** Build (`./gradlew assembleDebug`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/history/
git commit -m "History: show and edit TIME entries as seconds"
```

---

### Task 8: Templates — planned seconds

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/TemplateManagementScreen.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt` (template VM logic lives here per CLAUDE.md)

**Interfaces:**
- Consumes: `WorkoutTemplateEntry.durationSeconds`.
- Produces: template upsert/read round-trips `duration_seconds`; template editor shows Seconds for TIME moves; loading a TIME template entry prefills `durationInput`.

- [ ] **Step 1:** `WorkoutRepository`:
  - `getTemplateEntries` (574) and `getWorkoutTemplateEntries` (523) — add `wte.duration_seconds` / `we.duration_seconds` to SELECTs and populate `durationSeconds`.
  - `upsertTemplate` (969, ~1035) and `saveWorkoutAsTemplate` (928, ~956) — `put("duration_seconds", entry.durationSeconds)` when inserting template entries.

- [ ] **Step 2:** `TemplateManagementScreen` — when the entry's move is TIME, show a Seconds field instead of reps/weight; persist into `WorkoutTemplateEntry.durationSeconds` (reps/weight = 0). The editor needs each move's `trackingMode` — it already has the move list; map by `moveId`.

- [ ] **Step 3:** Loading a template into a workout — for a TIME entry, prefill `durationInput` (and skip reps/weight) using `durationSeconds`.

- [ ] **Step 4:** Build (`./gradlew assembleDebug`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt \
        app/src/main/java/fi/okko/training_calculator/workout/TemplateManagementScreen.kt \
        app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt
git commit -m "Templates: planned seconds for TIME moves"
```

---

### Task 9: Stats — time-specific per-move metrics

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/stats/StatsScreen.kt`

**Interfaces:**
- Consumes: `MoveStats.trackingMode/totalDurationSeconds/longestHoldSeconds`, `formatSetDuration`.
- Produces: `getMoveStats` populates the three new `MoveStats` fields.

- [ ] **Step 1:** `getMoveStats` (319) — add `COALESCE(m.tracking_mode, 'WEIGHT')`, `SUM(we.duration_seconds)` → total duration, `MAX(we.duration_seconds)` → longest hold to the query; populate `trackingMode`, `totalDurationSeconds`, `longestHoldSeconds` on each `MoveStats`. (Weight metrics stay; for TIME moves they are 0 and the UI hides them.)

- [ ] **Step 2:** `StatsScreen` per-move card — when `trackingMode == TIME`, render **total time** (`formatSetDuration(totalDurationSeconds)`), **longest hold** (`formatSetDuration(longestHoldSeconds)`), **total sets**, **# workouts used**; hide heaviest weight, volume, 1RM and the weight-progression chart. Weight moves render exactly as today.

- [ ] **Step 3:** Build (`./gradlew assembleDebug`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt \
        app/src/main/java/fi/okko/training_calculator/stats/StatsScreen.kt
git commit -m "Stats: time-specific metrics for TIME moves"
```

---

### Task 10: Sync round-trip + README

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/XmlBackupService.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/RestApiSyncService.kt`
- Modify: `README.md`

**Interfaces:**
- Consumes: `MoveItem.trackingMode`, entry `durationSeconds`.

- [ ] **Step 1:** `XmlBackupService` import column mapping:
  - `moves` branch (~line 184) — `converted.put("tracking_mode", values.getAsString("tracking_mode") ?: "WEIGHT")`.
  - `workout_entries` branch (~203) — `converted.put("duration_seconds", values.getAsString("duration_seconds")?.toIntOrNull() ?: 0)`.
  - `workout_template_entries` branch (~219) — same `duration_seconds` default 0.
  (Export is generic `SELECT *`; no export change needed.)

- [ ] **Step 2:** `RestApiSyncService`:
  - Move serialization (the 3 `put("laterality", ...)` spots, ~159/210/parse ~349) — add `put("tracking_mode", m.trackingMode.name)` on upload and `trackingMode = TrackingMode.valueOf(m.optString("tracking_mode", "WEIGHT"))` (safe fallback) on parse.
  - Workout entry upload + pull-merge — add `duration_seconds` to the entry JSON and parse it back (default 0).

- [ ] **Step 3:** `README.md` — update the REST contract section: add `tracking_mode` to the move JSON and `duration_seconds` to workout/template entry JSON.

- [ ] **Step 4:** Build + run unit tests (`./gradlew assembleDebug test`). Commit:

```bash
git add app/src/main/java/fi/okko/training_calculator/sync/ README.md
git commit -m "Sync: round-trip tracking_mode and duration_seconds; update REST contract"
```

---

### Task 11: Final verification

- [ ] **Step 1:** `./gradlew test` — all JVM unit tests pass.
- [ ] **Step 2:** `./gradlew lint` — no new errors introduced by these changes.
- [ ] **Step 3:** `./gradlew assembleDebug` — clean build.
- [ ] **Step 4:** Manual smoke (device/emulator, by the user or via instrumented run): create a TIME move → log seconds → see "N s" in active list and history → add it to a template → check Stats shows total time / longest hold → export+import XML round-trips the mode and seconds.

## Self-Review

- **Spec coverage:** model (T1), migration (T2), repo persistence (T3, T5), editor + used-move block (T3/T4), logging UX + display (T6), history detail + edit (T7), templates (T8), time stats (T9), sync + README (T10), verification (T11). All spec sections mapped.
- **Placeholders:** none — each task names exact files, columns, and signatures.
- **Type consistency:** `TrackingMode`, `durationSeconds: Int`, `duration_seconds` column, `formatSetDuration(Int): String`, `MoveSaveResult.TrackingModeLocked`, `LastEntryInfo.durationSeconds` used consistently across tasks.
