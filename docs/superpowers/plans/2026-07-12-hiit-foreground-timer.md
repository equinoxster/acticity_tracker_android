# HIIT Foreground-Service Timer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move the HIIT session timer out of `WorkoutViewModel` into a foreground service so timing, vibration + sound cues, the notification, and completion all keep working with the screen off or the app swiped away.

**Architecture:** A pure-Kotlin `HiitSessionEngine` owns phase progression and cue events; `HiitSessionService` (foreground, `specialUse` type, partial wake lock) hosts it, fires cues via `HiitCuePlayer`, updates a chronometer-countdown notification, and writes the completed workout to the DB itself. The service publishes state through `HiitSessionHolder` (`mutableStateOf`), which `MainActivity` mirrors into `WorkoutViewModel.uiState` — the HIIT session UI renders unchanged. A new `TrainingApp : Application` composition root gives the service repository access.

**Tech Stack:** Kotlin 2.2.10, Jetpack Compose, raw-SQL SQLite via `TrainingDbHelper`, JUnit 4 JVM unit tests. No new dependencies.

**Spec:** `docs/superpowers/specs/2026-07-12-hiit-foreground-timer-design.md`

## Global Constraints

- minSdk 24, targetSdk/compileSdk 36, Java 11, AGP 9.2.1, Kotlin 2.2.10.
- No new Gradle dependencies. `core-ktx` stays at 1.10.1 — it has no `ServiceCompat.startForeground(service, id, notification, type)`, so the service guards the API-34 `startForeground` overload by hand.
- Commit messages: human-authored style, NO `Co-Authored-By`/"Generated with" trailers (repo CLAUDE.md rule). Commit after every task.
- Unit test command: `./gradlew :app:testDebugUnitTest --tests "<class>"` (the bare `test` task rejects `--tests` on this AGP).
- Branch: `feature/hiit-foreground-timer` (exists, spec committed). Merge to `development` when done; do not push, do not delete branches.
- Cross-screen refresh stays on the version-counter mechanism (`completedHiitWorkoutVersion`, `discardedWorkoutVersion`) — never reach across ViewModels.
- Repository calls stay off the main thread (`withContext(Dispatchers.IO)`).

**Deliberate deviations from the spec (approved rationale):**
1. The holder→ViewModel mirror `LaunchedEffect` lives in `MainActivity.TrainingTrackerApp()` (always composed while the app is open), not in `WorkoutScreen` — otherwise a session finishing while the user is on another tab would never bump `completedHiitWorkoutVersion`.
2. Entering a ≤3 s phase emits only `PhaseChange` (the distinct 0-cue), not an extra `CountdownTick` — both fire at the same instant and would double-sound. The spec's intent (warning before a short phase ends) is preserved by the boundary cue itself.
3. `POST_NOTIFICATIONS` is requested in `MainActivity.onCreate` when missing (not lazily at first HIIT start) — the ViewModel can't launch permission prompts, and this guarantees the grant exists before any session.

---

### Task 1: `TrainingApp` composition root

Pure refactor, no behavior change: singletons move from `MainActivity`'s composition into an `Application` subclass so a Service can reach them.

**Files:**
- Create: `app/src/main/java/fi/okko/training_calculator/TrainingApp.kt`
- Modify: `app/src/main/AndroidManifest.xml` (add `android:name` on `<application>`)
- Modify: `app/src/main/java/fi/okko/training_calculator/MainActivity.kt:82-115` (consume singletons)

**Interfaces:**
- Produces: `TrainingApp` with public vals `dbHelper`, `moveRepository`, `workoutRepository`, `regimeRepository`, `backupService`, `smbSyncService`, `syncSettingsStore`, `settingsDataService`, `restApiSyncService` — Tasks 4–5 use `(application as TrainingApp).workoutRepository` etc.

- [ ] **Step 1: Create `TrainingApp.kt`**

```kotlin
package fi.okko.training_calculator

import android.app.Application
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.RegimeRepository
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.settings.SettingsDataService
import fi.okko.training_calculator.settings.SyncSettingsStore
import fi.okko.training_calculator.sync.RestApiSyncService
import fi.okko.training_calculator.sync.SmbSyncService
import fi.okko.training_calculator.sync.XmlBackupService

/**
 * Application-level composition root. The single shared TrainingDbHelper (and the
 * repositories over it) must be reachable from both MainActivity and
 * HiitSessionService, so they live here instead of inside the Activity's composition.
 */
class TrainingApp : Application() {
    val dbHelper: TrainingDbHelper by lazy { TrainingDbHelper(this) }
    val moveRepository: MoveRepository by lazy { MoveRepository(dbHelper) }
    val workoutRepository: WorkoutRepository by lazy { WorkoutRepository(dbHelper) }
    val regimeRepository: RegimeRepository by lazy { RegimeRepository(dbHelper) }
    val backupService: XmlBackupService by lazy { XmlBackupService(this, dbHelper) }
    val smbSyncService: SmbSyncService by lazy { SmbSyncService(backupService) }
    val syncSettingsStore: SyncSettingsStore by lazy { SyncSettingsStore(this) }
    val settingsDataService: SettingsDataService by lazy { SettingsDataService(dbHelper) }
    val restApiSyncService: RestApiSyncService by lazy {
        RestApiSyncService(syncSettingsStore, moveRepository, workoutRepository)
    }
}
```

- [ ] **Step 2: Register it in the manifest**

In `AndroidManifest.xml`, add to the `<application>` element:

```xml
    <application
        android:name=".TrainingApp"
        android:allowBackup="true"
        ...
```

- [ ] **Step 3: Consume the singletons in `MainActivity`**

Replace the `dbHelper`/`moveRepository`/`workoutRepository`/`regimeRepository`/`factory` `remember` blocks at `MainActivity.kt:83-115` with:

```kotlin
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as TrainingApp
    val factory = remember(app) {
        AppViewModelFactory(
            moveRepository = app.moveRepository,
            workoutRepository = app.workoutRepository,
            regimeRepository = app.regimeRepository,
            backupService = app.backupService,
            smbSyncService = app.smbSyncService,
            syncSettingsStore = app.syncSettingsStore,
            settingsDataService = app.settingsDataService,
            restApiSyncService = app.restApiSyncService
        )
    }
```

Remove the now-unused imports in `MainActivity.kt`: `TrainingDbHelper`, `MoveRepository`, `WorkoutRepository`, `RegimeRepository`, `SettingsDataService`, `SyncSettingsStore`, `RestApiSyncService`, `SmbSyncService`, `XmlBackupService` (keep any still referenced elsewhere in the file — check with the compiler, e.g. `RegimeSlotKind` stays).

- [ ] **Step 4: Build and run unit tests**

Run: `./gradlew assembleDebug :app:testDebugUnitTest`
Expected: BUILD SUCCESSFUL, all existing tests pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/TrainingApp.kt app/src/main/AndroidManifest.xml app/src/main/java/fi/okko/training_calculator/MainActivity.kt
git commit -m "Move composition root into TrainingApp application class"
```

---

### Task 2: `HiitSessionEngine` (TDD)

Pure-Kotlin session engine; logic moves nearly verbatim from `WorkoutViewModel`. This task only ADDS files — the ViewModel keeps its own copy until Task 5, so the app stays green throughout.

**Files:**
- Create: `app/src/main/java/fi/okko/training_calculator/hiit/HiitSessionEngine.kt`
- Test: `app/src/test/java/fi/okko/training_calculator/hiit/HiitSessionEngineTest.kt`

**Interfaces:**
- Consumes: `HiitPhaseType`, `HiitTemplateRound` from `data/Models.kt`.
- Produces (used by Tasks 3–5):
  - `data class HiitPhasePlan(phaseType: HiitPhaseType, roundIndex: Int?, moveId: Long?, moveName: String?, durationSeconds: Int)`
  - `fun buildHiitPhasePlans(warmupSeconds: Int, rounds: List<HiitTemplateRound>, cooldownSeconds: Int): List<HiitPhasePlan>`
  - `enum class HiitSessionStatus { RUNNING, FINISHED, CANCELLED }`
  - `sealed interface HiitCueEvent { CountdownTick; PhaseChange; Finished }` (data objects)
  - `data class HiitSessionState(status, workoutId: Long, templateId: Long, templateName: String, startedAtMillis: Long, phaseType: HiitPhaseType?, moveName: String?, nextMoveName: String?, nextPhaseType: HiitPhaseType?, nextPhaseMoveName: String?, nextPhaseDurationSeconds: Int?, roundIndex: Int?, roundCount: Int, phaseRemainingSeconds: Int, totalRemainingSeconds: Int)`
  - `class HiitSessionEngine(workoutId, templateId, templateName, startedAtMillis, phases)` with `tick(): List<HiitCueEvent>`, `fastForward(seconds: Int)`, `state(status = RUNNING): HiitSessionState`, `elapsedPhasePlans(): List<HiitPhasePlan>`, `fullPhasePlans(): List<HiitPhasePlan>`, `isFinished: Boolean`, `totalPlannedSeconds: Int`, public vals `workoutId/templateId/templateName/startedAtMillis`

- [ ] **Step 1: Write the failing tests**

Create `app/src/test/java/fi/okko/training_calculator/hiit/HiitSessionEngineTest.kt`:

```kotlin
package fi.okko.training_calculator.hiit

import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.HiitTemplateRound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HiitSessionEngineTest {

    private fun phase(
        type: HiitPhaseType,
        duration: Int,
        round: Int? = null,
        moveName: String? = null,
        moveId: Long? = null
    ) = HiitPhasePlan(type, round, moveId, moveName, duration)

    private fun engine(phases: List<HiitPhasePlan>) =
        HiitSessionEngine(
            workoutId = 7L,
            templateId = 3L,
            templateName = "Intervals",
            startedAtMillis = 1000L,
            phases = phases
        )

    private val twoRoundPlan = listOf(
        phase(HiitPhaseType.WARMUP, 10, moveName = "Warmup"),
        phase(HiitPhaseType.WORK, 20, round = 1, moveName = "Burpees", moveId = 1L),
        phase(HiitPhaseType.REST, 10, round = 1, moveName = "Burpees", moveId = 1L),
        phase(HiitPhaseType.WORK, 20, round = 2, moveName = "Squats", moveId = 2L),
        phase(HiitPhaseType.COOLDOWN, 10, moveName = "Cooldown")
    )

    @Test
    fun initial_state_reflects_first_phase_and_totals() {
        val state = engine(twoRoundPlan).state()
        assertEquals(HiitSessionStatus.RUNNING, state.status)
        assertEquals(7L, state.workoutId)
        assertEquals(HiitPhaseType.WARMUP, state.phaseType)
        assertEquals(10, state.phaseRemainingSeconds)
        assertEquals(70, state.totalRemainingSeconds)
        assertEquals("Burpees", state.nextMoveName)
        assertEquals(HiitPhaseType.WORK, state.nextPhaseType)
        assertEquals("Burpees", state.nextPhaseMoveName)
        assertEquals(20, state.nextPhaseDurationSeconds)
        assertEquals(2, state.roundCount)
        assertNull(state.roundIndex)
    }

    @Test
    fun tick_counts_down_without_cues_above_three_seconds() {
        val e = engine(twoRoundPlan)
        val cues = e.tick()
        assertTrue(cues.isEmpty())
        assertEquals(9, e.state().phaseRemainingSeconds)
        assertEquals(69, e.state().totalRemainingSeconds)
    }

    @Test
    fun countdown_ticks_fire_at_three_two_one() {
        val e = engine(listOf(phase(HiitPhaseType.WORK, 5, round = 1, moveName = "Burpees")))
        assertTrue(e.tick().isEmpty())                                    // 5 -> 4
        assertEquals(listOf(HiitCueEvent.CountdownTick), e.tick())        // 4 -> 3
        assertEquals(listOf(HiitCueEvent.CountdownTick), e.tick())        // 3 -> 2
        assertEquals(listOf(HiitCueEvent.CountdownTick), e.tick())        // 2 -> 1
    }

    @Test
    fun phase_boundary_fires_distinct_phase_change_cue_and_loads_next_phase() {
        val e = engine(
            listOf(
                phase(HiitPhaseType.WORK, 1, round = 1, moveName = "Burpees"),
                phase(HiitPhaseType.REST, 10, round = 1, moveName = "Burpees")
            )
        )
        val cues = e.tick()                                               // 1 -> 0: boundary
        assertEquals(listOf(HiitCueEvent.PhaseChange), cues)
        assertEquals(HiitPhaseType.REST, e.state().phaseType)
        assertEquals(10, e.state().phaseRemainingSeconds)
        assertFalse(e.isFinished)
    }

    @Test
    fun final_boundary_fires_finished_cue_and_further_ticks_are_noops() {
        val e = engine(listOf(phase(HiitPhaseType.WORK, 2, round = 1, moveName = "Burpees")))
        e.tick()                                                          // 2 -> 1 (tick cue)
        assertEquals(listOf(HiitCueEvent.Finished), e.tick())             // 1 -> 0: session over
        assertTrue(e.isFinished)
        assertEquals(0, e.state().totalRemainingSeconds)
        assertTrue(e.tick().isEmpty())
        assertTrue(e.isFinished)
    }

    @Test
    fun total_remaining_decrements_continuously_across_phase_boundaries() {
        val e = engine(
            listOf(
                phase(HiitPhaseType.WORK, 2, round = 1, moveName = "A"),
                phase(HiitPhaseType.WORK, 3, round = 2, moveName = "B")
            )
        )
        e.tick()
        e.tick()                                                          // crosses boundary
        assertEquals(3, e.state().totalRemainingSeconds)
        assertEquals(3, e.state().phaseRemainingSeconds)
    }

    @Test
    fun elapsed_phase_plans_truncate_current_phase_to_elapsed_seconds() {
        val e = engine(twoRoundPlan)
        repeat(13) { e.tick() }   // warmup(10) done, 3s into first work phase
        val elapsed = e.elapsedPhasePlans()
        assertEquals(2, elapsed.size)
        assertEquals(10, elapsed[0].durationSeconds)
        assertEquals(HiitPhaseType.WORK, elapsed[1].phaseType)
        assertEquals(3, elapsed[1].durationSeconds)
    }

    @Test
    fun elapsed_phase_plans_drop_current_phase_when_nothing_elapsed() {
        val e = engine(twoRoundPlan)
        repeat(10) { e.tick() }   // exactly at warmup -> work boundary
        val elapsed = e.elapsedPhasePlans()
        assertEquals(1, elapsed.size)
        assertEquals(HiitPhaseType.WARMUP, elapsed[0].phaseType)
    }

    @Test
    fun elapsed_phase_plans_return_full_plan_when_finished() {
        val e = engine(listOf(phase(HiitPhaseType.WORK, 1, round = 1, moveName = "A")))
        e.tick()
        assertEquals(1, e.elapsedPhasePlans().size)
        assertEquals(1, e.elapsedPhasePlans()[0].durationSeconds)
    }

    @Test
    fun fast_forward_lands_in_the_correct_phase() {
        val e = engine(twoRoundPlan)
        e.fastForward(15)         // warmup(10) + 5s of work #1
        val state = e.state()
        assertEquals(HiitPhaseType.WORK, state.phaseType)
        assertEquals(15, state.phaseRemainingSeconds)
        assertEquals(55, state.totalRemainingSeconds)
    }

    @Test
    fun fast_forward_past_the_end_finishes_and_stops() {
        val e = engine(twoRoundPlan)
        e.fastForward(1000)
        assertTrue(e.isFinished)
        assertEquals(0, e.state().totalRemainingSeconds)
    }

    @Test
    fun next_move_preview_prefers_future_work_then_cooldown() {
        val e = engine(twoRoundPlan)
        repeat(30) { e.tick() }   // warmup + work#1 done, at start of rest
        assertEquals("Squats", e.state().nextMoveName)
        repeat(30) { e.tick() }   // in cooldown now
        assertNull(e.state().nextMoveName)
    }

    @Test
    fun state_with_terminal_status_carries_ids_for_bookkeeping() {
        val e = engine(twoRoundPlan)
        val state = e.state(HiitSessionStatus.FINISHED)
        assertEquals(HiitSessionStatus.FINISHED, state.status)
        assertEquals(7L, state.workoutId)
    }

    @Test
    fun build_hiit_phase_plans_skips_zero_duration_warmup_cooldown_and_rest() {
        val rounds = listOf(
            HiitTemplateRound(roundIndex = 1, moveId = 1L, moveName = "Burpees", activitySeconds = 30, restSeconds = 15),
            HiitTemplateRound(roundIndex = 2, moveId = 2L, moveName = "Squats", activitySeconds = 30, restSeconds = 0)
        )
        val phases = buildHiitPhasePlans(warmupSeconds = 0, rounds = rounds, cooldownSeconds = 0)
        assertEquals(3, phases.size)
        assertEquals(HiitPhaseType.WORK, phases[0].phaseType)
        assertEquals(HiitPhaseType.REST, phases[1].phaseType)
        assertEquals(HiitPhaseType.WORK, phases[2].phaseType)
    }

    @Test
    fun build_hiit_phase_plans_includes_warmup_rests_and_cooldown() {
        val rounds = listOf(
            HiitTemplateRound(roundIndex = 1, moveId = 1L, moveName = "Burpees", activitySeconds = 30, restSeconds = 15)
        )
        val phases = buildHiitPhasePlans(warmupSeconds = 60, rounds = rounds, cooldownSeconds = 45)
        assertEquals(
            listOf(HiitPhaseType.WARMUP, HiitPhaseType.WORK, HiitPhaseType.REST, HiitPhaseType.COOLDOWN),
            phases.map { it.phaseType }
        )
        assertEquals("Warmup", phases.first().moveName)
        assertEquals("Cooldown", phases.last().moveName)
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.hiit.HiitSessionEngineTest"`
Expected: FAILURE — compilation errors, `HiitSessionEngine`/`HiitPhasePlan` unresolved.

- [ ] **Step 3: Implement the engine**

Create `app/src/main/java/fi/okko/training_calculator/hiit/HiitSessionEngine.kt`:

```kotlin
package fi.okko.training_calculator.hiit

import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.HiitTemplateRound

/** One planned phase of a HIIT session. Moved from WorkoutViewModel.HiitPhasePlan. */
data class HiitPhasePlan(
    val phaseType: HiitPhaseType,
    val roundIndex: Int?,
    val moveId: Long?,
    val moveName: String?,
    val durationSeconds: Int
)

fun buildHiitPhasePlans(
    warmupSeconds: Int,
    rounds: List<HiitTemplateRound>,
    cooldownSeconds: Int
): List<HiitPhasePlan> {
    val phases = mutableListOf<HiitPhasePlan>()
    if (warmupSeconds > 0) {
        phases += HiitPhasePlan(
            phaseType = HiitPhaseType.WARMUP,
            roundIndex = null,
            moveId = null,
            moveName = "Warmup",
            durationSeconds = warmupSeconds
        )
    }
    rounds.forEach { round ->
        phases += HiitPhasePlan(
            phaseType = HiitPhaseType.WORK,
            roundIndex = round.roundIndex,
            moveId = round.moveId,
            moveName = round.moveName,
            durationSeconds = round.activitySeconds
        )
        if (round.restSeconds > 0) {
            phases += HiitPhasePlan(
                phaseType = HiitPhaseType.REST,
                roundIndex = round.roundIndex,
                moveId = round.moveId,
                moveName = round.moveName,
                durationSeconds = round.restSeconds
            )
        }
    }
    if (cooldownSeconds > 0) {
        phases += HiitPhasePlan(
            phaseType = HiitPhaseType.COOLDOWN,
            roundIndex = null,
            moveId = null,
            moveName = "Cooldown",
            durationSeconds = cooldownSeconds
        )
    }
    return phases
}

enum class HiitSessionStatus { RUNNING, FINISHED, CANCELLED }

/** Cues the service turns into vibration + sound. The 3-2-1-0 pattern: three
 *  CountdownTicks, then PhaseChange (or Finished on the last boundary) IS the 0. */
sealed interface HiitCueEvent {
    data object CountdownTick : HiitCueEvent
    data object PhaseChange : HiitCueEvent
    data object Finished : HiitCueEvent
}

data class HiitSessionState(
    val status: HiitSessionStatus,
    val workoutId: Long,
    val templateId: Long,
    val templateName: String,
    val startedAtMillis: Long,
    val phaseType: HiitPhaseType?,
    val moveName: String?,
    val nextMoveName: String?,
    val nextPhaseType: HiitPhaseType?,
    val nextPhaseMoveName: String?,
    val nextPhaseDurationSeconds: Int?,
    val roundIndex: Int?,
    val roundCount: Int,
    val phaseRemainingSeconds: Int,
    val totalRemainingSeconds: Int
)

/**
 * Owns a running HIIT session: phase list, current index, remaining seconds.
 * Pure Kotlin so phase timing and cue emission are unit-testable; the service
 * supplies the clock (one tick() per elapsed whole second) and the side effects.
 */
class HiitSessionEngine(
    val workoutId: Long,
    val templateId: Long,
    val templateName: String,
    val startedAtMillis: Long,
    private val phases: List<HiitPhasePlan>
) {
    init {
        require(phases.isNotEmpty()) { "HIIT session needs at least one phase." }
    }

    val totalPlannedSeconds: Int = phases.sumOf { it.durationSeconds }

    private val roundCount: Int = phases.mapNotNull { it.roundIndex }.distinct().size

    private var phaseIndex = 0
    private var phaseRemainingSeconds = phases.first().durationSeconds
    private var totalRemainingSeconds = totalPlannedSeconds

    var isFinished = false
        private set

    fun tick(): List<HiitCueEvent> {
        if (isFinished) return emptyList()
        phaseRemainingSeconds -= 1
        totalRemainingSeconds = (totalRemainingSeconds - 1).coerceAtLeast(0)
        if (phaseRemainingSeconds > 0) {
            return if (phaseRemainingSeconds <= 3) listOf(HiitCueEvent.CountdownTick) else emptyList()
        }
        phaseIndex += 1
        val next = phases.getOrNull(phaseIndex)
        return if (next == null) {
            isFinished = true
            listOf(HiitCueEvent.Finished)
        } else {
            phaseRemainingSeconds = next.durationSeconds
            listOf(HiitCueEvent.PhaseChange)
        }
    }

    /** Replay [seconds] ticks without side effects — service restart recovery. */
    fun fastForward(seconds: Int) {
        repeat(seconds) {
            if (isFinished) return
            tick()
        }
    }

    fun state(status: HiitSessionStatus = HiitSessionStatus.RUNNING): HiitSessionState {
        val current = if (isFinished) null else phases.getOrNull(phaseIndex)
        val next = if (isFinished) null else phases.getOrNull(phaseIndex + 1)
        return HiitSessionState(
            status = status,
            workoutId = workoutId,
            templateId = templateId,
            templateName = templateName,
            startedAtMillis = startedAtMillis,
            phaseType = current?.phaseType,
            moveName = current?.moveName,
            nextMoveName = nextMovePreview(),
            nextPhaseType = next?.phaseType,
            nextPhaseMoveName = next?.moveName,
            nextPhaseDurationSeconds = next?.durationSeconds,
            roundIndex = current?.roundIndex,
            roundCount = roundCount,
            phaseRemainingSeconds = if (isFinished) 0 else phaseRemainingSeconds,
            totalRemainingSeconds = totalRemainingSeconds
        )
    }

    private fun nextMovePreview(): String? {
        val future = phases.drop(phaseIndex + 1)
        val futureWork = future.firstOrNull { it.phaseType == HiitPhaseType.WORK }
        if (futureWork != null) return futureWork.moveName
        return future.firstOrNull { it.phaseType == HiitPhaseType.COOLDOWN }?.moveName
    }

    /**
     * The plan truncated to what actually ran: phases before the current one completed
     * in full, the current phase counts only its elapsed seconds (dropped when none
     * elapsed), and later phases never started.
     */
    fun elapsedPhasePlans(): List<HiitPhasePlan> {
        if (isFinished) return phases
        val current = phases.getOrNull(phaseIndex) ?: return phases
        val completed = phases.take(phaseIndex)
        val elapsedSeconds = (current.durationSeconds - phaseRemainingSeconds)
            .coerceIn(0, current.durationSeconds)
        return if (elapsedSeconds > 0) completed + current.copy(durationSeconds = elapsedSeconds) else completed
    }

    fun fullPhasePlans(): List<HiitPhasePlan> = phases
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.hiit.HiitSessionEngineTest"`
Expected: BUILD SUCCESSFUL, 15 tests pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/hiit/HiitSessionEngine.kt app/src/test/java/fi/okko/training_calculator/hiit/HiitSessionEngineTest.kt
git commit -m "Add pure-Kotlin HIIT session engine with 3-2-1-0 cue events"
```

---

### Task 3: `HiitSessionHolder` + `HiitCuePlayer`

The state bridge and the cue side effects. No unit tests (thin Android wrappers, no logic worth mocking) — verified by compilation here and on-device in Task 6.

**Files:**
- Create: `app/src/main/java/fi/okko/training_calculator/hiit/HiitSessionHolder.kt`
- Create: `app/src/main/java/fi/okko/training_calculator/hiit/HiitCuePlayer.kt`

**Interfaces:**
- Consumes: `HiitSessionState`, `HiitSessionStatus`, `HiitCueEvent` from Task 2.
- Produces:
  - `object HiitSessionHolder { var state: HiitSessionState?; fun acknowledgeTerminal() }` — service writes, `MainActivity`/ViewModel read (Tasks 4–5).
  - `class HiitCuePlayer(context: Context) { fun play(cue: HiitCueEvent, scope: CoroutineScope); fun release() }` — Task 4.

- [ ] **Step 1: Create `HiitSessionHolder.kt`**

```kotlin
package fi.okko.training_calculator.hiit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Process-wide bridge between HiitSessionService and the UI. The service writes on the
 * main thread; MainActivity observes via snapshot state and mirrors into
 * WorkoutViewModel.uiState. Terminal states (FINISHED/CANCELLED) stay until the
 * ViewModel acknowledges them or a new session overwrites them — if the app is closed,
 * the stale value is harmless and dies with the process.
 */
object HiitSessionHolder {
    var state by mutableStateOf<HiitSessionState?>(null)

    fun acknowledgeTerminal() {
        if (state?.status != HiitSessionStatus.RUNNING) {
            state = null
        }
    }
}
```

- [ ] **Step 2: Create `HiitCuePlayer.kt`**

```kotlin
package fi.okko.training_calculator.hiit

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Vibration + sound for HIIT cues. Tones play on STREAM_MUSIC at max generator volume
 * with transient-may-duck audio focus so playing music dips under the beep — the old
 * STREAM_NOTIFICATION/volume-80 beep was inaudible over music. Degrades to
 * vibration-only when the tone generator can't be created, and sound-only without a
 * vibrator.
 */
class HiitCuePlayer(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager: AudioManager? = appContext.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator? = appContext.getSystemService(Vibrator::class.java)
    private val toneGenerator: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 100)
    } catch (e: RuntimeException) {
        null
    }

    private val focusRequest: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
        } else {
            null
        }

    fun play(cue: HiitCueEvent, scope: CoroutineScope) {
        val tone: Int
        val toneMillis: Int
        val vibratePattern: LongArray
        when (cue) {
            HiitCueEvent.CountdownTick -> {
                tone = ToneGenerator.TONE_PROP_BEEP
                toneMillis = 200
                vibratePattern = longArrayOf(0, 120)
            }
            HiitCueEvent.PhaseChange -> {
                tone = ToneGenerator.TONE_PROP_BEEP2
                toneMillis = 450
                vibratePattern = longArrayOf(0, 150, 100, 150)
            }
            HiitCueEvent.Finished -> {
                tone = ToneGenerator.TONE_CDMA_ABBR_ALERT
                toneMillis = 800
                vibratePattern = longArrayOf(0, 600)
            }
        }
        vibrate(vibratePattern)
        val generator = toneGenerator ?: return
        scope.launch {
            requestFocus()
            try {
                generator.startTone(tone, toneMillis)
                delay(toneMillis + 100L)
            } finally {
                abandonFocus()
            }
        }
    }

    private fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    private fun requestFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.requestAudioFocus(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    fun release() {
        toneGenerator?.release()
    }
}
```

- [ ] **Step 3: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/hiit/HiitSessionHolder.kt app/src/main/java/fi/okko/training_calculator/hiit/HiitCuePlayer.kt
git commit -m "Add HIIT session state holder and duck-aware cue player"
```

---

### Task 4: `HiitSessionService` + repository lookup + manifest wiring

The foreground service itself. Also adds `WorkoutRepository.findOpenHiitWorkout()` (needed for restart recovery) and all manifest permissions/declarations.

**Files:**
- Create: `app/src/main/java/fi/okko/training_calculator/hiit/HiitSessionService.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt` (add `OpenHiitWorkout` + `findOpenHiitWorkout()` near `isHiitWorkoutOpen`, `WorkoutRepository.kt:131`)
- Modify: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: Task 1 `TrainingApp` accessors; Task 2 engine API; Task 3 holder + cue player; existing `WorkoutRepository` HIIT methods (`startHiitWorkout`, `getHiitTemplates`, `getHiitTemplateRounds`, `getHiitWorkoutStartMillis`, `completeHiitWorkout`, `deleteHiitWorkout`, `HiitWorkoutPhaseRecord`); `RestApiSyncService.uploadHiitWorkout(workoutId)`; `HiitTimer.elapsedWholeSeconds`.
- Produces (used by Task 5): companion helpers `HiitSessionService.start(context, templateId)`, `.finishEarly(context)`, `.cancel(context)`, `.stopSilent(context)`; `WorkoutRepository.findOpenHiitWorkout(): OpenHiitWorkout?` with `data class OpenHiitWorkout(workoutId: Long, templateId: Long, startedAtMillis: Long)`.

- [ ] **Step 1: Add the open-session lookup to `WorkoutRepository`**

Insert directly after `isHiitWorkoutOpen` (`WorkoutRepository.kt:139`):

```kotlin
    data class OpenHiitWorkout(
        val workoutId: Long,
        val templateId: Long,
        val startedAtMillis: Long
    )

    /** Newest HIIT workout row without an end timestamp; the service adopts it when
     *  Android restarts the process mid-session. */
    fun findOpenHiitWorkout(): OpenHiitWorkout? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            """
            SELECT id, template_id, started_at
            FROM hiit_workouts
            WHERE ended_at IS NULL
            ORDER BY started_at DESC
            LIMIT 1
            """.trimIndent(),
            null
        ).use { cursor ->
            return if (cursor.moveToFirst()) {
                OpenHiitWorkout(
                    workoutId = cursor.getLong(0),
                    templateId = cursor.getLong(1),
                    startedAtMillis = cursor.getLong(2)
                )
            } else {
                null
            }
        }
    }
```

- [ ] **Step 2: Create `HiitSessionService.kt`**

```kotlin
package fi.okko.training_calculator.hiit

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import fi.okko.training_calculator.MainActivity
import fi.okko.training_calculator.R
import fi.okko.training_calculator.TrainingApp
import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.workout.HiitTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service that owns a running HIIT session. The ViewModel only validates
 * and sends intents; this service creates the DB row, ticks the engine on the
 * monotonic clock, fires cues, keeps the notification current, and records the
 * completed workout even when the Activity is long gone.
 */
class HiitSessionService : Service() {

    companion object {
        private const val ACTION_START = "fi.okko.training_calculator.hiit.action.START"
        private const val ACTION_FINISH_EARLY = "fi.okko.training_calculator.hiit.action.FINISH_EARLY"
        private const val ACTION_CANCEL = "fi.okko.training_calculator.hiit.action.CANCEL"
        private const val ACTION_STOP_SILENT = "fi.okko.training_calculator.hiit.action.STOP_SILENT"
        private const val EXTRA_TEMPLATE_ID = "template_id"
        private const val CHANNEL_ID = "hiit_session"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TAG = "training_calculator:hiit_session"
        private const val WAKE_LOCK_SLACK_MILLIS = 5 * 60 * 1000L

        fun start(context: Context, templateId: Long) {
            val intent = Intent(context, HiitSessionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_TEMPLATE_ID, templateId)
            ContextCompat.startForegroundService(context, intent)
        }

        fun finishEarly(context: Context) = sendCommand(context, ACTION_FINISH_EARLY)
        fun cancel(context: Context) = sendCommand(context, ACTION_CANCEL)
        fun stopSilent(context: Context) = sendCommand(context, ACTION_STOP_SILENT)

        private fun sendCommand(context: Context, action: String) {
            context.startService(Intent(context, HiitSessionService::class.java).setAction(action))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: HiitSessionEngine? = null
    private var tickJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var cuePlayer: HiitCuePlayer? = null

    private val workoutRepository get() = (application as TrainingApp).workoutRepository
    private val restApiSyncService get() = (application as TrainingApp).restApiSyncService

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cuePlayer = HiitCuePlayer(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // startForegroundService demands a startForeground call within seconds;
                // post a placeholder before any DB work.
                startForegroundCompat(buildStartingNotification())
                val templateId = intent.getLongExtra(EXTRA_TEMPLATE_ID, -1L)
                val redelivered = flags and START_FLAG_REDELIVERY != 0
                if (engine == null && templateId > 0) {
                    startSession(templateId, redelivered)
                } else if (engine == null) {
                    stopSession()
                }
            }
            ACTION_FINISH_EARLY -> {
                val e = engine
                if (e != null) scope.launch { finishSession(e, e.elapsedPhasePlans()) }
            }
            ACTION_CANCEL -> {
                val e = engine
                if (e != null) scope.launch { cancelSession(e) }
            }
            ACTION_STOP_SILENT -> {
                tickJob?.cancel()
                HiitSessionHolder.state = null
                stopSession()
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun startSession(templateId: Long, redelivered: Boolean) {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val template = workoutRepository.getHiitTemplates().firstOrNull { it.id == templateId }
                val rounds = workoutRepository.getHiitTemplateRounds(templateId)
                if (template == null || rounds.isEmpty()) return@withContext null
                val adopted = if (redelivered) {
                    workoutRepository.findOpenHiitWorkout()?.takeIf { it.templateId == templateId }
                } else {
                    null
                }
                if (redelivered && adopted == null) return@withContext null
                val workoutId = adopted?.workoutId ?: workoutRepository.startHiitWorkout(templateId)
                val startedAt = adopted?.startedAtMillis
                    ?: workoutRepository.getHiitWorkoutStartMillis(workoutId)
                    ?: System.currentTimeMillis()
                SessionSeed(
                    workoutId = workoutId,
                    startedAtMillis = startedAt,
                    templateName = template.name,
                    phases = buildHiitPhasePlans(template.warmupSeconds, rounds, template.cooldownSeconds)
                )
            }
            if (loaded == null || loaded.phases.isEmpty()) {
                stopSession()
                return@launch
            }
            val newEngine = HiitSessionEngine(
                workoutId = loaded.workoutId,
                templateId = templateId,
                templateName = loaded.templateName,
                startedAtMillis = loaded.startedAtMillis,
                phases = loaded.phases
            )
            if (redelivered) {
                newEngine.fastForward(
                    HiitTimer.elapsedWholeSeconds(loaded.startedAtMillis, System.currentTimeMillis())
                )
            }
            engine = newEngine
            if (newEngine.isFinished) {
                // The whole plan elapsed while the process was dead.
                finishSession(newEngine, newEngine.fullPhasePlans())
                return@launch
            }
            acquireWakeLock(newEngine.totalPlannedSeconds)
            HiitSessionHolder.state = newEngine.state()
            updateNotification(newEngine.state())
            startTicking(newEngine)
        }
    }

    private data class SessionSeed(
        val workoutId: Long,
        val startedAtMillis: Long,
        val templateName: String,
        val phases: List<HiitPhasePlan>
    )

    private fun startTicking(e: HiitSessionEngine) {
        tickJob?.cancel()
        tickJob = scope.launch {
            // Anchor to the monotonic clock: delay(1000) overshoots slightly and stops
            // in Doze; ticking by whole elapsed seconds keeps timing honest and
            // catches up after throttling.
            var anchor = SystemClock.elapsedRealtime()
            while (!e.isFinished) {
                delay(1000)
                val ticks = HiitTimer.elapsedWholeSeconds(anchor, SystemClock.elapsedRealtime())
                anchor += ticks * 1000L
                if (ticks == 0) continue
                var lastCues: List<HiitCueEvent> = emptyList()
                var phaseChanged = false
                repeat(ticks) {
                    if (!e.isFinished) {
                        val cues = e.tick()
                        if (cues.isNotEmpty()) lastCues = cues
                        if (cues.any { it != HiitCueEvent.CountdownTick }) phaseChanged = true
                    }
                }
                // After a catch-up burst only the final tick's cues play — a
                // machine-gun replay of missed beeps helps nobody.
                lastCues.forEach { cue -> cuePlayer?.play(cue, scope) }
                if (e.isFinished) {
                    finishSession(e, e.fullPhasePlans())
                    return@launch
                }
                HiitSessionHolder.state = e.state()
                if (phaseChanged) updateNotification(e.state())
            }
        }
    }

    private suspend fun finishSession(e: HiitSessionEngine, phases: List<HiitPhasePlan>) {
        tickJob?.cancel()
        val records = phases.mapIndexed { index, phase ->
            WorkoutRepository.HiitWorkoutPhaseRecord(
                phaseIndex = index + 1,
                phaseType = phase.phaseType,
                roundIndex = phase.roundIndex,
                moveId = phase.moveId,
                durationSeconds = phase.durationSeconds
            )
        }
        withContext(Dispatchers.IO) {
            workoutRepository.completeHiitWorkout(
                workoutId = e.workoutId,
                templateId = e.templateId,
                startedAtMillis = e.startedAtMillis,
                endedAtMillis = System.currentTimeMillis(),
                phases = records
            )
            restApiSyncService.uploadHiitWorkout(e.workoutId)
        }
        HiitSessionHolder.state = e.state(HiitSessionStatus.FINISHED)
        stopSession()
    }

    private suspend fun cancelSession(e: HiitSessionEngine) {
        tickJob?.cancel()
        withContext(Dispatchers.IO) {
            workoutRepository.deleteHiitWorkout(e.workoutId)
        }
        HiitSessionHolder.state = e.state(HiitSessionStatus.CANCELLED)
        stopSession()
    }

    private fun stopSession() {
        engine = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        tickJob?.cancel()
        scope.cancel()
        releaseWakeLock()
        cuePlayer?.release()
        cuePlayer = null
        super.onDestroy()
    }

    // --- wake lock ---

    private fun acquireWakeLock(totalPlannedSeconds: Int) {
        releaseWakeLock()
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = try {
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                acquire(totalPlannedSeconds * 1000L + WAKE_LOCK_SLACK_MILLIS)
            }
        } catch (e: RuntimeException) {
            null // Non-fatal: monotonic catch-up still keeps timing honest.
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    // --- notification ---

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "HIIT session",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = "Live phase and countdown for a running HIIT workout"
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun baseNotificationBuilder(): NotificationCompat.Builder {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.icon)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
    }

    private fun buildStartingNotification(): android.app.Notification =
        baseNotificationBuilder()
            .setContentTitle("Starting HIIT workout…")
            .build()

    private fun updateNotification(state: HiitSessionState) {
        val notification = baseNotificationBuilder()
            .setContentTitle(notificationTitle(state))
            .setContentText(notificationText(state))
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis() + state.phaseRemainingSeconds * 1000L)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
    }

    private fun notificationTitle(state: HiitSessionState): String {
        val phaseLabel = phaseLabel(state.phaseType, state.moveName)
        val round = state.roundIndex?.let { " · Round $it/${state.roundCount}" } ?: ""
        return phaseLabel + round
    }

    private fun notificationText(state: HiitSessionState): String {
        val nextType = state.nextPhaseType ?: return "Last phase"
        val label = phaseLabel(nextType, state.nextPhaseMoveName)
        return "Next: $label (${state.nextPhaseDurationSeconds} s)"
    }

    private fun phaseLabel(type: HiitPhaseType?, moveName: String?): String = when (type) {
        HiitPhaseType.WARMUP -> "Warmup"
        HiitPhaseType.WORK -> if (moveName != null) "Work — $moveName" else "Work"
        HiitPhaseType.REST -> "Rest"
        HiitPhaseType.COOLDOWN -> "Cooldown"
        null -> "HIIT workout"
    }
}
```

- [ ] **Step 3: Declare permissions and the service in the manifest**

`AndroidManifest.xml` — add after the existing `<uses-permission>` lines:

```xml
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```

Inside `<application>`, after the `<activity>` element:

```xml
        <service
            android:name=".hiit.HiitSessionService"
            android:exported="false"
            android:foregroundServiceType="specialUse">
            <property
                android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="interval_timer" />
        </service>
```

- [ ] **Step 4: Build and run all unit tests**

Run: `./gradlew assembleDebug :app:testDebugUnitTest`
Expected: BUILD SUCCESSFUL, all tests pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/hiit/HiitSessionService.kt app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt app/src/main/AndroidManifest.xml
git commit -m "Add HIIT foreground service with wake lock, cues, and countdown notification"
```

---

### Task 5: Rewire ViewModel, MainActivity, and WorkoutScreen to the service

Deletes the ViewModel's HIIT engine copy, mirrors service state into `uiState`, routes finish/cancel through service intents, requests the notification permission, and removes the UI-layer cue code.

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/AppViewModelFactory.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/MainActivity.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt`

**Interfaces:**
- Consumes: Task 3 `HiitSessionHolder`, Task 4 service companions, Task 2 `HiitSessionState`/`HiitSessionStatus`.
- Produces: `WorkoutViewModel.onHiitSessionStateChanged(state: HiitSessionState?)` — called from `MainActivity`'s mirror effect. `WorkoutViewModel` gains constructor param `appContext: Context? = null`.

- [ ] **Step 1: `WorkoutViewModel` — constructor, imports, and start flow**

Constructor becomes:

```kotlin
class WorkoutViewModel(
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository,
    private val restApiSyncService: RestApiSyncService? = null,
    private val appContext: Context? = null
) : ViewModel() {
```

Add imports: `android.content.Context`, `fi.okko.training_calculator.hiit.HiitSessionHolder`, `fi.okko.training_calculator.hiit.HiitSessionService`, `fi.okko.training_calculator.hiit.HiitSessionState`, `fi.okko.training_calculator.hiit.HiitSessionStatus`.

Replace `startHiitWorkoutFromTemplate` (`WorkoutViewModel.kt:983-1041`) with:

```kotlin
    fun startHiitWorkoutFromTemplate(templateId: Long) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(hiitSessionMessage = "Finish the current workout before starting a HIIT workout.")
            return
        }
        val context = appContext ?: return

        viewModelScope.launch {
            val rounds = withContext(Dispatchers.IO) {
                workoutRepository.getHiitTemplateRounds(templateId)
            }
            if (rounds.isEmpty()) {
                uiState = uiState.copy(hiitSessionMessage = "Selected HIIT template has no rounds.")
                return@launch
            }
            uiState = uiState.copy(selectedWorkoutMode = WorkoutMode.HIIT, hiitSessionMessage = null)
            // The service owns the session from here: it creates the DB row, ticks the
            // engine, and publishes state through HiitSessionHolder.
            HiitSessionService.start(context, templateId)
        }
    }
```

- [ ] **Step 2: `WorkoutViewModel` — mirror callback**

Add after `refreshEntries()` (`WorkoutViewModel.kt:245`):

```kotlin
    /**
     * Mirror of HiitSessionHolder into uiState, driven by a LaunchedEffect in
     * MainActivity (always composed, unlike WorkoutScreen — a session finishing while
     * another tab is open must still bump the version counters).
     */
    fun onHiitSessionStateChanged(state: HiitSessionState?) {
        when (state?.status) {
            null -> {
                // Stop-silent or acknowledged terminal: drop mirrored session state,
                // preserving whatever message the initiator set.
                if (uiState.activeHiitWorkoutId != null) {
                    uiState = uiState.clearedHiitSession()
                }
            }
            HiitSessionStatus.RUNNING -> {
                uiState = uiState.copy(
                    selectedWorkoutMode = WorkoutMode.HIIT,
                    activeHiitWorkoutId = state.workoutId,
                    activeHiitTemplateId = state.templateId,
                    activeHiitWorkoutStartMillis = state.startedAtMillis,
                    activeHiitTemplateName = state.templateName,
                    hiitCurrentPhaseType = state.phaseType,
                    hiitCurrentMoveName = state.moveName,
                    hiitNextMoveName = state.nextMoveName,
                    hiitCurrentRoundIndex = state.roundIndex,
                    hiitPhaseRemainingSeconds = state.phaseRemainingSeconds,
                    hiitTotalRemainingSeconds = state.totalRemainingSeconds
                )
            }
            HiitSessionStatus.FINISHED -> {
                HiitSessionHolder.acknowledgeTerminal()
                uiState = uiState.clearedHiitSession().copy(
                    hiitSessionMessage = "HIIT workout completed.",
                    completedHiitWorkoutVersion = uiState.completedHiitWorkoutVersion + 1,
                    lastCompletedHiitWorkoutId = state.workoutId,
                    selectedWorkoutMode = WorkoutMode.HIIT
                )
                refreshHiitTemplates()
            }
            HiitSessionStatus.CANCELLED -> {
                HiitSessionHolder.acknowledgeTerminal()
                uiState = uiState.clearedHiitSession().copy(
                    hiitSessionMessage = "HIIT workout discarded.",
                    selectedWorkoutMode = WorkoutMode.HIIT,
                    discardedWorkoutVersion = uiState.discardedWorkoutVersion + 1,
                    hasPendingDiscardNotice = true
                )
                refreshHiitTemplates()
            }
        }
    }
```

- [ ] **Step 3: `WorkoutViewModel` — route end/discard/validate through the service**

In `endWorkout()` (`WorkoutViewModel.kt:1195-1199`), replace the HIIT branch:

```kotlin
    fun endWorkout() {
        if (uiState.activeHiitWorkoutId != null) {
            appContext?.let { HiitSessionService.finishEarly(it) }
            return
        }
        ...
```

In `discardWorkout()` (`WorkoutViewModel.kt:1219-1223`), replace the HIIT branch:

```kotlin
    fun discardWorkout() {
        if (uiState.activeHiitWorkoutId != null) {
            appContext?.let { HiitSessionService.cancel(it) }
            return
        }
        ...
```

In `validateActiveWorkout()` (`WorkoutViewModel.kt:1250-1271`), after `if (stillOpen) return@launch` add:

```kotlin
            if (hiitWorkoutId != null) {
                appContext?.let { HiitSessionService.stopSilent(it) }
            }
```

(the rest of the existing clearing logic stays; `hiitPhasePlans`/`hiitPhaseIndex` lines are deleted in Step 4).

- [ ] **Step 4: `WorkoutViewModel` — delete the in-ViewModel HIIT engine**

Delete entirely:
- fields `hiitPhasePlans`, `hiitPhaseIndex` (`WorkoutViewModel.kt:155-156`) and every remaining reference to them (`validateActiveWorkout`, all deleted functions below)
- `data class HiitPhasePlan` (`WorkoutViewModel.kt:188-194`)
- `endHiitWorkout()` (`WorkoutViewModel.kt:1273-1276`)
- `finishHiitWorkout(...)` (`WorkoutViewModel.kt:1278-1308`)
- `discardHiitWorkout()` (`WorkoutViewModel.kt:1310-1327`)
- `tickHiitSession()`, `loadCurrentHiitPhaseOrFinish(...)`, `finalizeHiitWorkoutFromTimer()` (`WorkoutViewModel.kt:1405-1448`)
- `buildHiitPhasePlans(...)`, `elapsedHiitPhasePlans()`, `buildHiitPhaseRecords(...)`, `nextHiitMovePreview(...)` (`WorkoutViewModel.kt:1479-1554`)
- the field `hiitCueTickVersion` from `WorkoutUiState` (`WorkoutViewModel.kt:84`) and its uses (all inside deleted functions)

Replace `startTimer()` (`WorkoutViewModel.kt:1376-1403`) with the strength-only loop:

```kotlin
    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (uiState.activeWorkoutId != null) {
                uiState = uiState.copy(nowMillis = System.currentTimeMillis())
                delay(1000)
            }
        }
    }
```

Remove the now-unused `android.os.SystemClock` import. Keep `HiitTimer` where it is (`workout/HiitTimer.kt`) — the service uses it.

- [ ] **Step 5: `AppViewModelFactory` — pass the application context**

Add constructor param and pass it through:

```kotlin
class AppViewModelFactory(
    private val appContext: Context,
    private val moveRepository: MoveRepository,
    ...
```

```kotlin
            modelClass.isAssignableFrom(WorkoutViewModel::class.java) ->
                WorkoutViewModel(moveRepository, workoutRepository, restApiSyncService, appContext) as T
```

Add import `android.content.Context`.

- [ ] **Step 6: `MainActivity` — factory arg, mirror effect, notification permission**

In `TrainingTrackerApp()`, pass the context into the factory:

```kotlin
    val factory = remember(app) {
        AppViewModelFactory(
            appContext = app,
            moveRepository = app.moveRepository,
            ...
```

Add the mirror effect next to the existing version-counter effects (after `MainActivity.kt:146`):

```kotlin
    // Mirror the service-owned HIIT session into the WorkoutViewModel. Lives here, not
    // in WorkoutScreen: a session finishing while another tab is open must still bump
    // completedHiitWorkoutVersion.
    LaunchedEffect(HiitSessionHolder.state) {
        workoutViewModel.onHiitSessionStateChanged(HiitSessionHolder.state)
    }
```

Add import `fi.okko.training_calculator.hiit.HiitSessionHolder`.

In `MainActivity.onCreate`, request the notification permission when missing (imports: `android.Manifest`, `android.content.pm.PackageManager`, `android.os.Build`, `androidx.activity.result.contract.ActivityResultContracts`):

```kotlin
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The HIIT foreground service posts the phase/countdown notification; ask up
        // front so the grant exists before the first session.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            ...
```

- [ ] **Step 7: `WorkoutScreen` — remove the UI-layer cue code**

Delete `WorkoutScreen.kt:86-104` (`val context = LocalContext.current`, the `toneGenerator` remember + `DisposableEffect`, and the cue `LaunchedEffect`). Delete the imports that become unused: `android.media.AudioManager`, `android.media.ToneGenerator`, `android.os.Build`, `android.os.VibrationEffect`, `android.os.Vibrator`, and — if nothing else in the file uses them — `DisposableEffect`, `LocalContext`, `LaunchedEffect` (verify with the compiler; `LaunchedEffect` may be used elsewhere in the file).

- [ ] **Step 8: Build and run all unit tests**

Run: `./gradlew assembleDebug :app:testDebugUnitTest`
Expected: BUILD SUCCESSFUL, all tests pass (engine tests + `HiitTimerTest` + sync tests).

- [ ] **Step 9: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt app/src/main/java/fi/okko/training_calculator/AppViewModelFactory.kt app/src/main/java/fi/okko/training_calculator/MainActivity.kt app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt
git commit -m "Drive HIIT sessions from the foreground service; mirror state into the UI"
```

---

### Task 6: Verification and merge

- [ ] **Step 1: Full build, unit tests, lint**

Run: `./gradlew assembleDebug :app:testDebugUnitTest lint`
Expected: BUILD SUCCESSFUL; lint reports no new errors (warnings acceptable if pre-existing).

- [ ] **Step 2: Manual on-device checklist** (needs a physical device — emulators mute tones and fake Doze):

1. Start a HIIT session → notification appears immediately with phase + live countdown + "Next: …".
2. Turn the screen off for ≥2 phases → cues (vibration + audible beep) fire on time; turning the screen on shows the session at the correct phase.
3. Play music (headphones), screen off → beeps clearly audible, music ducks briefly. 3-2-1 ticks sound alike; the 0-cue at each phase boundary sounds distinct; session end sounds distinct again.
4. Swipe the app from recents mid-session → notification + cues continue; reopen the app → Workout tab shows the live session.
5. Let a session finish with the app closed → workout appears in History on next launch.
6. Finish-early and Discard buttons → session stops, notification disappears, message shown; History shows the truncated workout / no workout respectively.

- [ ] **Step 3: Merge to development** (repo rule: branch from development, merge back, keep the branch)

```bash
git checkout development
git merge --no-ff feature/hiit-foreground-timer -m "Merge feature/hiit-foreground-timer: HIIT survives screen-off via foreground service"
```
