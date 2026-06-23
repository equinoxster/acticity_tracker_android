# Workout Regime / Calendar Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let the user define, save, start, and follow a multi-loop "regime" — an ordered sequence of strength/HIIT templates spaced by configurable day gaps — with an adaptive timeline as the app's landing screen.

**Architecture:** New `regime/` feature package (Screen + ViewModel) following the existing stateless-screen + `mutableStateOf` UiState MVVM pattern. New `data/RegimeRepository` for all regime SQL plus a pure, JVM-testable `data/RegimeSchedule` object for the adaptive due-date math. New tables in `TrainingDbHelper` (DB_VERSION 8 → 9). Wiring through `Route`, `AppViewModelFactory`, and `MainActivity` (new first tab + start destination + cross-screen refresh).

**Tech Stack:** Kotlin 2.2.10, Jetpack Compose Material3, raw-SQL `SQLiteOpenHelper`, JUnit (JVM unit tests under `app/src/test`).

## Global Constraints

- Package root `fi.okko.training_calculator`. minSdk 24, Java 11.
- No Room/Hilt/StateFlow. ViewModels expose one `var uiState by mutableStateOf(...)  private set`; update via `uiState = uiState.copy(...)`.
- Repository SQLite calls are synchronous; ViewModels wrap them in `viewModelScope.launch { withContext(Dispatchers.IO) { ... } }`.
- All timestamps stored as `INTEGER` millis. Foreign keys enabled.
- Cross-screen refresh via incrementing version counters watched by `LaunchedEffect` in `MainActivity`.
- Commit messages: no agent attribution. Small, self-contained commits. Branch `feature/workout-regime-calendar` (already created).
- Repositories return sealed result types instead of throwing.

---

### Task 1: Pure schedule logic + unit tests (`RegimeSchedule`)

This is the adaptive-scheduling heart and the only fully JVM-unit-testable piece. TDD it first.

**Files:**
- Create: `app/src/main/java/fi/okko/training_calculator/data/RegimeSchedule.kt`
- Test: `app/src/test/java/fi/okko/training_calculator/data/RegimeScheduleTest.kt`

**Interfaces — Produces:**
```kotlin
object RegimeSchedule {
    const val DAY_MILLIS: Long
    sealed interface Advance {
        data class Next(val loop: Int, val slotIndex: Int, val dueAtMillis: Long) : Advance
        data object Completed : Advance
    }
    data class ProjectedPosition(val loop: Int, val slotIndex: Int, val dueAtMillis: Long)
    fun startOfDay(millis: Long, tz: TimeZone = TimeZone.getDefault()): Long
    fun addDays(dayStartMillis: Long, days: Int, tz: TimeZone = TimeZone.getDefault()): Long
    fun advance(currentLoop: Int, currentSlotIndex: Int, slotGapDays: List<Int>,
                totalLoops: Int, loopGapDays: Int, completionDayMillis: Long,
                tz: TimeZone = TimeZone.getDefault()): Advance
    fun project(currentLoop: Int, currentSlotIndex: Int, currentDueAtMillis: Long,
                slotGapDays: List<Int>, totalLoops: Int, loopGapDays: Int,
                tz: TimeZone = TimeZone.getDefault()): List<ProjectedPosition>
}
```

Scheduling rules: slot `i>0` due = prev completion + `slotGapDays[i]`; last slot of a non-final loop → next loop slot 0 due = completion + `loopGapDays`; past last slot of last loop → `Completed`. `slotGapDays[0]` is unused (first slot of loop 1 is the start date; subsequent loops use `loopGapDays`). All due dates are start-of-day millis.

- [ ] **Step 1: Write failing tests.**

```kotlin
package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class RegimeScheduleTest {
    private val utc = TimeZone.getTimeZone("UTC")
    // 2026-06-22 00:00:00 UTC (a Monday)
    private val day0 = 1_781_136_000_000L
    private val gaps = listOf(0, 2, 1) // slot0 unused, slot1 +2, slot2 +1
    private fun d(n: Int) = day0 + n * RegimeSchedule.DAY_MILLIS

    @Test fun advance_within_loop_uses_next_slot_gap() {
        val r = RegimeSchedule.advance(1, 0, gaps, 4, 3, day0, utc)
        assertEquals(RegimeSchedule.Advance.Next(1, 1, d(2)), r)
    }

    @Test fun advance_second_to_third_uses_that_gap() {
        val r = RegimeSchedule.advance(1, 1, gaps, 4, 3, d(2), utc)
        assertEquals(RegimeSchedule.Advance.Next(1, 2, d(3)), r)
    }

    @Test fun advance_loop_boundary_uses_loop_gap_and_bumps_loop() {
        val r = RegimeSchedule.advance(1, 2, gaps, 4, 3, d(3), utc)
        assertEquals(RegimeSchedule.Advance.Next(2, 0, d(6)), r)
    }

    @Test fun advance_past_last_slot_last_loop_completes() {
        val r = RegimeSchedule.advance(4, 2, gaps, 4, 3, d(40), utc)
        assertEquals(RegimeSchedule.Advance.Completed, r)
    }

    @Test fun advance_is_adaptive_to_late_completion() {
        // completed slot0 one day late (day1) -> slot1 due day1+2 = day3
        val r = RegimeSchedule.advance(1, 0, gaps, 4, 3, d(1), utc)
        assertEquals(RegimeSchedule.Advance.Next(1, 1, d(3)), r)
    }

    @Test fun project_lists_current_plus_remaining_in_order() {
        val p = RegimeSchedule.project(1, 0, day0, gaps, 2, 3, utc)
        // loop1: s0 d0, s1 d2, s2 d3 ; loop2: s0 d6, s1 d8, s2 d9
        assertEquals(6, p.size)
        assertEquals(RegimeSchedule.ProjectedPosition(1, 0, d(0)), p[0])
        assertEquals(RegimeSchedule.ProjectedPosition(2, 0, d(6)), p[3])
        assertEquals(RegimeSchedule.ProjectedPosition(2, 2, d(9)), p[5])
    }

    @Test fun start_of_day_zeroes_time() {
        val noon = day0 + 12 * 60 * 60 * 1000L
        assertEquals(day0, RegimeSchedule.startOfDay(noon, utc))
    }
}
```

- [ ] **Step 2: Run, verify they fail to compile/fail.** Run: `./gradlew test --tests "fi.okko.training_calculator.data.RegimeScheduleTest"` — Expected: FAIL (unresolved `RegimeSchedule`).
- [ ] **Step 3: Implement `RegimeSchedule.kt`** exactly per the Interfaces block and rules above (`advance` branches on `currentSlotIndex < slotGapDays.size - 1` then `currentLoop < totalLoops`; `project` seeds with the current position then loops `advance` feeding each due date back in as the next completion day until `Completed`). Use `java.util.Calendar` for `startOfDay`/`addDays`.
- [ ] **Step 4: Run, verify pass.** Run: same command — Expected: PASS (7 tests).
- [ ] **Step 5: Commit.** `git add app/src/main/java/.../data/RegimeSchedule.kt app/src/test/...; git commit -m "Add adaptive regime schedule logic with unit tests"`

---

### Task 2: DTOs and result types (`Models.kt`)

**Files:** Modify: `app/src/main/java/fi/okko/training_calculator/data/Models.kt` (append).

**Interfaces — Produces:** `RegimeSlotKind`, `RegimeStatus`, `RegimeSlot`, `RegimeTemplate`, `RegimeTemplateItem`, `RegimeSlotView`, `ActiveRegime`, `RegimeLogEntry`, `ProjectedSlot`, `RegimeTimeline`, `RegimeTemplateUpsertResult`, `StartRegimeResult`.

- [ ] **Step 1: Append the types** (exact definitions):

```kotlin
enum class RegimeSlotKind { STRENGTH, HIIT }
enum class RegimeStatus { ACTIVE, COMPLETED }

data class RegimeSlot(val slotIndex: Int, val kind: RegimeSlotKind, val templateId: Long, val gapDays: Int)
data class RegimeTemplate(val id: Long, val name: String, val totalLoops: Int, val loopGapDays: Int, val createdAtMillis: Long)
data class RegimeTemplateItem(val template: RegimeTemplate, val slots: List<RegimeSlot>)

data class RegimeSlotView(
    val slotIndex: Int, val kind: RegimeSlotKind,
    val templateId: Long?,            // null when snapshotted template was later deleted
    val templateName: String, val gapDays: Int
)

data class ActiveRegime(
    val id: Long, val name: String, val totalLoops: Int, val loopGapDays: Int,
    val startedAtMillis: Long, val currentLoop: Int, val currentSlotIndex: Int,
    val currentSlotDueAtMillis: Long, val status: RegimeStatus,
    val inProgressKind: RegimeSlotKind?, val inProgressLabel: String?,
    val inProgressWorkoutId: Long?, val inProgressHiitWorkoutId: Long?,
    val slots: List<RegimeSlotView>
)

data class RegimeLogEntry(
    val id: Long, val loopNo: Int, val slotIndex: Int, val fulfilledKind: RegimeSlotKind,
    val workoutId: Long?, val hiitWorkoutId: Long?, val label: String, val completedAtMillis: Long
)

data class ProjectedSlot(
    val loopNo: Int, val slotIndex: Int, val kind: RegimeSlotKind,
    val templateName: String, val templateId: Long?, val projectedDueAtMillis: Long
)

data class RegimeTimeline(
    val activeRegime: ActiveRegime,
    val completed: List<RegimeLogEntry>,
    val current: ProjectedSlot?,
    val upcoming: List<ProjectedSlot>
)

sealed interface RegimeTemplateUpsertResult {
    data class Saved(val regimeTemplateId: Long) : RegimeTemplateUpsertResult
    data class NameConflict(val conflictingId: Long, val conflictingName: String) : RegimeTemplateUpsertResult
    data object EmptyName : RegimeTemplateUpsertResult
    data object EmptySlots : RegimeTemplateUpsertResult
    data object NotFound : RegimeTemplateUpsertResult
    data object Failed : RegimeTemplateUpsertResult
}

sealed interface StartRegimeResult {
    data class Started(val activeRegimeId: Long) : StartRegimeResult
    data object AlreadyActive : StartRegimeResult
    data object TemplateNotFound : StartRegimeResult
    data object Failed : StartRegimeResult
}
```

- [ ] **Step 2: Verify compile.** Run: `./gradlew compileDebugKotlin` — Expected: BUILD SUCCESSFUL.
- [ ] **Step 3: Commit.** `git commit -am "Add regime data models and result types"`

---

### Task 3: Schema migration (`TrainingDbHelper` 8 → 9)

**Files:** Modify: `app/src/main/java/.../data/TrainingDbHelper.kt`.

- [ ] **Step 1:** Change `DB_VERSION = 8` → `9`.
- [ ] **Step 2:** Add to `onUpgrade` (after the `oldVersion < 8` block):
```kotlin
if (oldVersion < 9) {
    createRegimeTables(db)
}
```
- [ ] **Step 3:** Call `createRegimeTables(db)` from `onCreate` (after `createHiitTables(db)`).
- [ ] **Step 4:** Add `private fun createRegimeTables(db: SQLiteDatabase)` creating the five tables exactly as in the design spec (`regime_templates`, `regime_template_slots`, `active_regime`, `active_regime_slots`, `regime_log`) — note `active_regime` also has `in_progress_label TEXT` (nullable). Add indexes:
```sql
CREATE INDEX idx_regime_template_slots_template_id ON regime_template_slots(regime_template_id);
CREATE INDEX idx_active_regime_slots_regime_id ON active_regime_slots(active_regime_id);
CREATE INDEX idx_regime_log_regime_id ON regime_log(active_regime_id);
```
- [ ] **Step 5: Verify build + install upgrades cleanly.** Run: `./gradlew assembleDebug` — Expected: BUILD SUCCESSFUL.
- [ ] **Step 6: Commit.** `git commit -am "Add regime tables, bump DB_VERSION to 9"`

---

### Task 4: `RegimeRepository` — regime template CRUD

**Files:** Create: `app/src/main/java/.../data/RegimeRepository.kt`.

**Interfaces — Produces (this task's subset):**
```kotlin
class RegimeRepository(private val dbHelper: TrainingDbHelper) {
    fun getRegimeTemplates(): List<RegimeTemplate>
    fun getRegimeTemplateItem(id: Long): RegimeTemplateItem?
    fun upsertRegimeTemplate(id: Long?, name: String, totalLoops: Int, loopGapDays: Int,
        slots: List<RegimeSlot>, overwriteOnNameConflict: Boolean): RegimeTemplateUpsertResult
    fun deleteRegimeTemplate(id: Long): Boolean
}
```

- [ ] **Step 1:** Implement following `WorkoutRepository.upsertTemplate`/`getTemplates` patterns: trim+validate name (`EmptyName`), require ≥1 slot (`EmptySlots`), name-conflict detection against `regime_templates.name` (NOCASE) returning `NameConflict` unless `overwriteOnNameConflict` (then update in place: delete old slots, reinsert). Insert slots into `regime_template_slots` with `slot_index = position`, `template_kind = kind.name`, `gap_days`. Use a transaction (`db.beginTransaction()/setTransactionSuccessful()/endTransaction()`).
- [ ] **Step 2:** `getRegimeTemplates` → ordered by name; `getRegimeTemplateItem` joins slots ordered by `slot_index`; `deleteRegimeTemplate` → `db.delete` (CASCADE removes slots), return rows>0.
- [ ] **Step 3: Verify compile.** Run: `./gradlew compileDebugKotlin` — Expected: SUCCESS.
- [ ] **Step 4: Commit.** `git commit -am "Add RegimeRepository regime-template CRUD"`

---

### Task 5: `RegimeRepository` — start / advance / timeline / end

**Files:** Modify: `data/RegimeRepository.kt`. Uses `RegimeSchedule` (Task 1).

**Interfaces — Produces:**
```kotlin
fun getActiveRegime(): ActiveRegime?                        // the single active_regime row (+slots), or null
fun startRegime(regimeTemplateId: Long, startDayMillis: Long): StartRegimeResult
fun endRegime()                                             // delete active_regime (CASCADE)
fun beginFulfillment(kind: RegimeSlotKind, label: String)  // set in_progress_kind+label, clear ids
fun recordInProgressWorkoutId(workoutId: Long)
fun recordInProgressHiitWorkoutId(workoutId: Long)
fun onWorkoutCompleted(workoutId: Long, completedAtMillis: Long): Boolean
fun onHiitWorkoutCompleted(workoutId: Long, completedAtMillis: Long): Boolean
fun getTimeline(): RegimeTimeline?                          // assembled view for the screen
```

- [ ] **Step 1: `startRegime`.** If a row exists in `active_regime` → `AlreadyActive`. Load `getRegimeTemplateItem`; if missing → `TemplateNotFound`. In a transaction: insert `active_regime` (`name`,`total_loops`,`loop_gap_days` snapshotted; `started_at = startDayMillis`; `current_loop=1`, `current_slot_index=0`, `current_slot_due_at = RegimeSchedule.startOfDay(startDayMillis)`, `status='ACTIVE'`, in_progress columns NULL). For each slot insert `active_regime_slots` snapshotting `template_kind`, `template_id`, and `template_name` (look up the strength/HIIT template name now), `gap_days`. Return `Started(id)`.
- [ ] **Step 2: `getActiveRegime`.** Read the single `active_regime` row + its `active_regime_slots` (ordered). For each snapshot slot, set `templateId = null` if that template no longer exists (query `workout_templates`/`hiit_templates` by id+kind) — drives "Start scheduled" disabled state. Map status/kind enums by `valueOf`.
- [ ] **Step 3: `beginFulfillment` / `recordInProgress*`.** Simple `UPDATE active_regime SET ...`. `beginFulfillment` sets `in_progress_kind`, `in_progress_label`, clears both ids. `recordInProgressWorkoutId` sets `in_progress_workout_id` (only when `in_progress_kind='STRENGTH'`). HIIT analogous.
- [ ] **Step 4: `onWorkoutCompleted(workoutId, completedAt)`.** Load active regime. If `inProgressKind==STRENGTH && inProgressWorkoutId==workoutId`: in a transaction insert a `regime_log` row (`loop_no=currentLoop`, `slot_index=currentSlotIndex`, `fulfilled_kind='STRENGTH'`, `workout_id=workoutId`, `label=inProgressLabel ?: slot name`, `completed_at=completedAt`); compute `RegimeSchedule.advance(currentLoop, currentSlotIndex, slots.map{gapDays}, totalLoops, loopGapDays, completedAt)`; on `Next` UPDATE current_loop/current_slot_index/current_slot_due_at and clear in_progress; on `Completed` set `status='COMPLETED'` and clear in_progress. Return true. Else return false (no advance). HIIT analogous (`onHiitWorkoutCompleted`, matches `inProgressHiitWorkoutId`, kind HIIT).
- [ ] **Step 5: `getTimeline`.** If no active regime → null. `completed = getRegimeLog(id)` ordered by `completed_at`. If `status==COMPLETED` → `current=null, upcoming=emptyList()`. Else project: `RegimeSchedule.project(currentLoop, currentSlotIndex, currentSlotDueAt, slots.map{gapDays}, totalLoops, loopGapDays)`; map each `ProjectedPosition` to a `ProjectedSlot` using `slots[slotIndex]` for kind/name/templateId; first element is `current`, rest are `upcoming`. `endRegime` → `db.delete("active_regime", null, null)`.
- [ ] **Step 6:** Add private `getRegimeLog(activeRegimeId: Long): List<RegimeLogEntry>`.
- [ ] **Step 7: Verify compile.** Run: `./gradlew compileDebugKotlin` — Expected: SUCCESS.
- [ ] **Step 8: Commit.** `git commit -am "Add RegimeRepository start/advance/timeline/end logic"`

---

### Task 6: Hook workout completion linkage into `WorkoutViewModel`

**Files:** Modify: `app/src/main/java/.../workout/WorkoutViewModel.kt`.

**Interfaces — Produces:** `WorkoutUiState.lastCompletedWorkoutId: Long?`, `WorkoutUiState.lastCompletedHiitWorkoutId: Long?`.

- [ ] **Step 1:** Add `val lastCompletedWorkoutId: Long? = null` and `val lastCompletedHiitWorkoutId: Long? = null` to `WorkoutUiState` (near `completedWorkoutVersion`).
- [ ] **Step 2:** In `endWorkout()` `uiState.copy(...)` at line ~1162 (where `completedWorkoutVersion` bumps), also set `lastCompletedWorkoutId = workoutId`.
- [ ] **Step 3:** In **every** place that bumps `completedHiitWorkoutVersion` (`endHiitWorkout()` ~1240 and the auto-complete path ~1408), also set `lastCompletedHiitWorkoutId = workoutId`.
- [ ] **Step 4: Verify compile.** Run: `./gradlew compileDebugKotlin` — Expected: SUCCESS.
- [ ] **Step 5: Commit.** `git commit -am "Expose last completed workout ids for regime linkage"`

---

### Task 7: `RegimeViewModel` + `RegimeUiState`

**Files:** Create: `app/src/main/java/.../regime/RegimeViewModel.kt`.

**Interfaces — Consumes:** `RegimeRepository` (all), `WorkoutRepository.getTemplates()/getHiitTemplates()`.
**Produces:** `RegimeUiState`, `RegimeViewModel` with the functions listed below.

`RegimeUiState` fields:
```kotlin
data class RegimeUiState(
    val timeline: RegimeTimeline? = null,           // null = no active regime
    val regimeTemplates: List<RegimeTemplate> = emptyList(),
    val strengthTemplates: List<WorkoutTemplate> = emptyList(),
    val hiitTemplates: List<HiitTemplate> = emptyList(),
    // start-regime dialog
    val isStartPickerOpen: Boolean = false,
    val startPickerTemplateId: Long? = null,
    val startPickerDateMillis: Long? = null,        // chosen start day
    // create/edit regime template editor
    val isEditorOpen: Boolean = false,
    val editingRegimeTemplateId: Long? = null,
    val editorName: String = "",
    val editorTotalLoops: String = "1",
    val editorLoopGapDays: String = "1",
    val editorSlots: List<RegimeSlotDraft> = emptyList(),
    val pendingOverwriteName: String? = null,       // name-conflict prompt
    // substitution dialog
    val isSubstitutePickerOpen: Boolean = false,
    // misc
    val isEndRegimeConfirmOpen: Boolean = false,
    val message: String? = null,
    val launchWorkoutVersion: Int = 0,              // bumped to ask MainActivity to navigate to Workout
    val launchKind: RegimeSlotKind? = null,         // STRENGTH/HIIT for the pending launch
    val launchTemplateId: Long? = null,             // template to start; null = unguided
    val regimeChangedVersion: Int = 0               // bumped when regime advances/starts/ends
)

data class RegimeSlotDraft(val kind: RegimeSlotKind, val templateId: Long?, val gapDays: String)
```

Functions (all repo calls on `Dispatchers.IO`, then `uiState = uiState.copy(...)`):
- `refresh()` — reload `timeline`, `regimeTemplates`, `strengthTemplates`, `hiitTemplates`.
- Start picker: `openStartPicker()`, `onStartPickerTemplateChanged(id)`, `onStartPickerDateChanged(millis)`, `dismissStartPicker()`, `confirmStartRegime()` (calls `startRegime`, handles `AlreadyActive`/`TemplateNotFound` → `message`, else refresh + bump `regimeChangedVersion`).
- Editor: `openEditorForCreate()`, `openEditorForEdit(id)` (loads `getRegimeTemplateItem` into drafts), `closeEditor()`, `onEditorNameChanged`, `onEditorTotalLoopsChanged`, `onEditorLoopGapChanged`, `addEditorSlot()`, `removeEditorSlot(index)`, `moveEditorSlotUp(index)`, `moveEditorSlotDown(index)`, `onEditorSlotKindChanged(index, kind)`, `onEditorSlotTemplateChanged(index, templateId)`, `onEditorSlotGapChanged(index, gap)`, `saveEditor(overwrite: Boolean = false)` (validate, map drafts→`RegimeSlot` with `slotIndex=position`; parse ints with fallbacks; handle `NameConflict`→`pendingOverwriteName`, `EmptyName`/`EmptySlots`→`message`; on `Saved` close + refresh), `dismissOverwrite()`.
- Launch (today's slot): `startScheduled()` (uses `timeline.current`: `beginFulfillment(kind, templateName)`, set `launchKind`/`launchTemplateId=current.templateId`, bump `launchWorkoutVersion`), `openSubstitutePicker()`/`dismissSubstitutePicker()`, `startSubstitute(kind, templateId, label)`, `startUnguided()` (`beginFulfillment(STRENGTH,"Unguided workout")`, `launchKind=STRENGTH`, `launchTemplateId=null`, bump). All call `beginFulfillment` first.
- Linkage: `recordInProgressWorkoutId(id)`, `recordInProgressHiitWorkoutId(id)`, `onWorkoutCompleted(id, atMillis)` (call repo; if advanced → refresh + bump `regimeChangedVersion`), `onHiitWorkoutCompleted(id, atMillis)`.
- End: `requestEndRegime()`, `dismissEndRegime()`, `confirmEndRegime()` (calls `endRegime`, refresh, bump).
- Delete template: `deleteRegimeTemplate(id)`.

- [ ] **Step 1:** Implement the ViewModel + state per above.
- [ ] **Step 2: Verify compile.** Run: `./gradlew compileDebugKotlin` — Expected: SUCCESS.
- [ ] **Step 3: Commit.** `git commit -am "Add RegimeViewModel and RegimeUiState"`

---

### Task 8: `RegimeCreateScreen` (create/edit a regime template)

**Files:** Create: `app/src/main/java/.../regime/RegimeCreateScreen.kt`. Stateless `@Composable` taking `uiState: RegimeUiState` + callbacks (matching the editor functions in Task 7).

- [ ] **Step 1:** Build a scrollable `Column` (follow `TemplateManagementScreen` editor patterns): name `OutlinedTextField`; `total loops` and `loop gap (days)` numeric fields; a reorderable list of slot rows — each row: a kind toggle (Strength/HIIT `SegmentedButton` or `FilterChip` pair), a template dropdown (`ExposedDropdownMenuBox` populated from `strengthTemplates` or `hiitTemplates` by kind), a `gap days` numeric field, up/down/remove `IconButton`s; an "Add slot" button; Save/Cancel. Show the name-conflict overwrite `AlertDialog` when `pendingOverwriteName != null`. Disable Save when name blank or no slots. The first slot shows its gap field labelled "(start day)" and disabled/ignored, since slot 0's gap is unused.
- [ ] **Step 2: Verify build.** Run: `./gradlew assembleDebug` — Expected: SUCCESS.
- [ ] **Step 3: Commit.** `git commit -am "Add regime template create/edit screen"`

---

### Task 9: `RegimeScreen` (timeline / landing)

**Files:** Create: `app/src/main/java/.../regime/RegimeScreen.kt`. Stateless, takes `uiState` + callbacks.

- [ ] **Step 1:** Three states driven by `uiState.timeline`:
  - **No active regime** (`timeline == null`): empty-state card — "No active regime", buttons **Start a regime** (opens start picker; disabled if `regimeTemplates` empty with a hint) and **Create regime** (opens editor). Below, a list of saved `regimeTemplates` each with edit/delete/start actions.
  - **Active** (`timeline != null && status==ACTIVE`): header `"Loop ${currentLoop} of ${totalLoops}"`; a `LazyColumn`: completed `RegimeLogEntry`s (label + `formatDateTime(completedAtMillis)`, tappable → `onOpenWorkout(workoutId/hiitWorkoutId)`), then a prominent **Today** card for `timeline.current` (template name + kind chip + due date; buttons **Start** [disabled when `current.templateId==null`], **Substitute**, **Unguided**), then `upcoming` projected slots (faint, with projected dates and loop dividers when `loopNo` changes). An overflow action **End regime** (confirm dialog).
  - **Completed** (`status==COMPLETED`): "🎉 Regime complete" summary + the completed log; buttons **Start new** and **End regime**.
  - Start-picker dialog: regime-template dropdown + a date picker (`androidx.compose.material3.DatePicker`/`DatePickerDialog`, default today) → `onStartPickerDateChanged`/`confirmStartRegime`. Substitute dialog: list strength + HIIT templates → `startSubstitute`.
- [ ] **Step 2: Verify build.** Run: `./gradlew assembleDebug` — Expected: SUCCESS.
- [ ] **Step 3: Commit.** `git commit -am "Add regime timeline screen"`

---

### Task 10: Wiring — Route, Factory, MainActivity

**Files:** Modify: `navigation/Route.kt`, `AppViewModelFactory.kt`, `MainActivity.kt`.

**Interfaces — Consumes:** everything above.

- [ ] **Step 1: `Route.kt`** — add `const val REGIME = "regime"`.
- [ ] **Step 2: `AppViewModelFactory.kt`** — add ctor params `regimeRepository: RegimeRepository` (and reuse `workoutRepository`); add branch `modelClass.isAssignableFrom(RegimeViewModel::class.java) -> RegimeViewModel(regimeRepository, workoutRepository) as T`. Import the new types.
- [ ] **Step 3: `MainActivity.kt` — construction.** Build `val regimeRepository = remember { RegimeRepository(TrainingDbHelper(context.applicationContext)) }`; pass it into `AppViewModelFactory(...)`; add `val regimeViewModel: RegimeViewModel = viewModel(factory = factory)`.
- [ ] **Step 4: `MainActivity.kt` — start destination + tab.** Change `NavHost(startDestination = Route.WORKOUT)` → `Route.REGIME`. Prepend `TopLevelDestination(Route.REGIME, "Regime", Icons.Filled.CalendarMonth)` to `bottomBarDestinations`; add `Route.REGIME to "Regime"` to `routeTitles`. Import `Icons.Filled.CalendarMonth`.
- [ ] **Step 5: `MainActivity.kt` — composables.** Add `composable(Route.REGIME)` with `LaunchedEffect(Unit) { regimeViewModel.refresh() }` rendering `RegimeScreen(...)`. Add a `composable("regime_create")` (or reuse a flag) rendering `RegimeCreateScreen(...)`; open it by navigating when editor requested. (Simplest: keep editor inline on the regime screen via `isEditorOpen`, rendering `RegimeCreateScreen` instead of the timeline when `uiState.isEditorOpen` — avoids a new route. Choose this.)
- [ ] **Step 6: `MainActivity.kt` — launch + linkage wiring.**
  - In `RegimeScreen`'s launch callbacks, after the VM updates state, watch `regimeViewModel.uiState.launchWorkoutVersion`:
    ```kotlin
    LaunchedEffect(regimeViewModel.uiState.launchWorkoutVersion) {
        if (regimeViewModel.uiState.launchWorkoutVersion > 0) {
            val s = regimeViewModel.uiState
            when {
                s.launchKind == RegimeSlotKind.HIIT && s.launchTemplateId != null ->
                    workoutViewModel.startHiitWorkoutFromTemplate(s.launchTemplateId!!)
                s.launchTemplateId != null -> workoutViewModel.startWorkoutFromTemplate(s.launchTemplateId!!)
                else -> workoutViewModel.startWorkout()
            }
            navController.navigate(Route.WORKOUT)
        }
    }
    ```
  - Record in-progress ids once the workout becomes active:
    ```kotlin
    LaunchedEffect(workoutViewModel.uiState.activeWorkoutId) {
        val id = workoutViewModel.uiState.activeWorkoutId
        if (id != null) regimeViewModel.recordInProgressWorkoutId(id)
    }
    LaunchedEffect(workoutViewModel.uiState.activeHiitWorkoutId) {
        val id = workoutViewModel.uiState.activeHiitWorkoutId
        if (id != null) regimeViewModel.recordInProgressHiitWorkoutId(id)
    }
    ```
    (The repo guards: it only stores the id when `in_progress_kind` matches, so non-regime workouts are ignored.)
  - Advance on completion — extend the existing watchers:
    ```kotlin
    LaunchedEffect(workoutViewModel.uiState.completedWorkoutVersion) {
        if (workoutViewModel.uiState.completedWorkoutVersion > 0) {
            historyViewModel.refreshHistory(); movesViewModel.refreshMoves()
            workoutViewModel.uiState.lastCompletedWorkoutId?.let {
                regimeViewModel.onWorkoutCompleted(it, System.currentTimeMillis())
            }
        }
    }
    LaunchedEffect(workoutViewModel.uiState.completedHiitWorkoutVersion) {
        if (workoutViewModel.uiState.completedHiitWorkoutVersion > 0) {
            statsViewModel.refreshStats(); historyViewModel.refreshHistory()
            workoutViewModel.uiState.lastCompletedHiitWorkoutId?.let {
                regimeViewModel.onHiitWorkoutCompleted(it, System.currentTimeMillis())
            }
        }
    }
    ```
  - Also add `regimeViewModel.refresh()` to the `dataReloadVersion` watcher.
- [ ] **Step 7: Verify build + lint.** Run: `./gradlew assembleDebug lint` — Expected: BUILD SUCCESSFUL.
- [ ] **Step 8: Commit.** `git commit -am "Wire regime screen as landing tab with workout linkage"`

---

### Task 11: Final verification

- [ ] **Step 1:** `./gradlew test` — all unit tests (incl. `RegimeScheduleTest`) pass.
- [ ] **Step 2:** `./gradlew assembleDebug lint` — clean build.
- [ ] **Step 3:** Manual smoke (Android Studio Run): create a regime template (mixed strength+HIIT slots, gaps, 2 loops); start it today; verify timeline shows Today card; Start scheduled → finish workout → regime advances and next due date = today + gap; Substitute and Unguided paths advance too; End regime returns to empty state.
- [ ] **Step 4: Commit** any fixups.

## Self-Review

- **Spec coverage:** create view → Tasks 7/8; view current regime (timeline, landing) → Tasks 7/9/10; select templates + variable gaps + loop gap + loop count → Tasks 2/4/8; one active regime → `startRegime` `AlreadyActive` (Task 5); save regime template + start on chosen day → start picker (Tasks 7/9) + `startRegime(startDayMillis)`; start today's workout (scheduled/substitute/unguided) + linkage/advance → Tasks 5/6/7/10; adaptive scheduling → Task 1; mixed kinds → `RegimeSlotKind` throughout; snapshot → Task 5 Step 1; no in-place edit / no archive / no skip → reflected (no such code paths). Covered.
- **Placeholder scan:** none.
- **Type consistency:** `RegimeSlotKind`/`RegimeStatus`, `beginFulfillment`, `recordInProgressWorkoutId`, `onWorkoutCompleted(id, atMillis)`, `lastCompletedWorkoutId`, `launchWorkoutVersion` used consistently across Tasks 2/5/6/7/10.
