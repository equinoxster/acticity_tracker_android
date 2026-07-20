# Training Calculator — Design Document

| | |
|---|---|
| **Status** | Living document |
| **Last updated** | 2026-06-14 |
| **Applies to** | `fi.okko.training_calculator`, app versionName `1.0` |
| **Audience** | Developers and contributors |

This document describes *what the app does* and *how it is designed*. It is derived from the implemented code; where the older `README.md` and the code disagree, the code is authoritative.

---

## 1. Overview

Training Calculator is an Android app for logging and analyzing personal strength-training and HIIT (high-intensity interval training) workouts. It is fully local-first: all data lives in an on-device SQLite database and works with no network. Optional sync lets a user back up and share their data with their own SMB file share or a self-hosted REST API.

The app is a single-user, single-device tool with no accounts, no analytics, and no third-party backend.

### 1.1 Goals

- Fast, low-friction logging of strength sets (move, reps, weight) during a workout.
- Reusable **templates** so common workouts can be started in one tap.
- A first-class **HIIT mode** with a live, timed interval session.
- Rich **statistics** and trends that turn the logged history into useful feedback.
- **Own-your-data** portability: full export/import and sync the user fully controls.

### 1.2 Non-goals

- Multi-user accounts, social features, or a hosted cloud service.
- A coaching/AI program generator.
- Real-time multi-device conflict resolution (sync is last-writer / merge-missing, not CRDT).

---

## 2. Platform & technology

| Concern | Choice |
|---|---|
| Language | Kotlin 2.2.10 |
| UI | Jetpack Compose, Material 3 |
| Min / target / compile SDK | 24 / 36 / 36 |
| Java level | 11 |
| Build | Gradle (Kotlin DSL), single module `:app`, version catalog `gradle/libs.versions.toml` |
| Persistence | Android SQLite via a hand-written `SQLiteOpenHelper` (no Room) |
| Charts | Vico (`vico-compose`, `vico-compose-m3`) |
| SMB sync | smbj (`com.hierynomus:smbj`) |
| Secure storage | `androidx.security.crypto` (EncryptedSharedPreferences) |
| Permissions | `INTERNET` (sync), `VIBRATE` (HIIT phase cues) |

---

## 3. Architecture

The app uses **MVVM with hand-rolled dependency injection**. There is deliberately no Room, Hilt/Dagger, or `StateFlow`/`LiveData`; those roles are filled by simple, explicit equivalents.

```
┌──────────────────────────────────────────────────────────────┐
│  UI  (Jetpack Compose, stateless screens)                      │
│  WorkoutScreen · TemplateManagementScreen · MoveManagementScreen│
│  HistoryScreen · StatsScreen · SettingsScreen                  │
└───────────────▲───────────────────────────┬───────────────────┘
        uiState  │ (Compose snapshot state)   │ callbacks
┌───────────────┴───────────────────────────▼───────────────────┐
│  ViewModels  (hold immutable UiState, orchestrate, run IO)     │
│  Workout · Moves · History · Stats · Settings                  │
└───────────────▲───────────────────────────┬───────────────────┘
                │                            │
┌───────────────┴──────────┐   ┌─────────────▼──────────────────┐
│  Repositories            │   │  Sync services                  │
│  MoveRepository          │   │  XmlBackupService               │
│  WorkoutRepository       │   │  SmbSyncService                 │
└───────────────▲──────────┘   │  RestApiSyncService             │
                │              └─────────────┬──────────────────┘
┌───────────────┴───────────────────────────▼───────────────────┐
│  SQLite  (TrainingDbHelper · training_tracker.db)              │
└────────────────────────────────────────────────────────────────┘
```

### 3.1 Composition root & dependency injection

`MainActivity.TrainingTrackerApp()` is the single composition root. On first composition it constructs every dependency once:

- `TrainingDbHelper`
- `MoveRepository`, `WorkoutRepository`
- `XmlBackupService`, `SmbSyncService`, `RestApiSyncService`, `SyncSettingsStore`, `SettingsDataService`
- a single `AppViewModelFactory` that wires those into the five ViewModels

All ViewModels are resolved through that one factory. Adding a ViewModel or dependency means editing both `MainActivity` and `AppViewModelFactory`.

### 3.2 State management

Each ViewModel exposes exactly one immutable state object:

```kotlin
data class WorkoutUiState( ... )
var uiState by mutableStateOf(WorkoutUiState())
    private set
```

Screens read `viewModel.uiState` directly (Compose observes the snapshot). State changes are made by reassigning a `copy(...)`. There is no observable stream type; Compose recomposition *is* the observation mechanism.

### 3.3 Threading

Repositories perform **synchronous** SQLite calls. ViewModels keep them off the main thread with the standard pattern:

```kotlin
viewModelScope.launch {
    val data = withContext(Dispatchers.IO) { repository.read() }
    uiState = uiState.copy(... = data)
}
```

### 3.4 Cross-screen refresh ("version counter" pattern)

ViewModels are independent and never observe each other. When one screen changes data another screen displays, the producer bumps an incrementing counter inside its own `uiState` — e.g. `completedWorkoutVersion`, `completedHiitWorkoutVersion`, `templateSavedVersion`, `dataReloadVersion`. `MainActivity` watches those counters with `LaunchedEffect` and calls the appropriate `refresh*()` methods on the *other* ViewModels.

Examples:
- Finishing a workout → `completedWorkoutVersion++` → MainActivity refreshes History, Moves, Stats.
- "Save workout as template" in History → `templateSavedVersion++` → Workout's template list refreshes.
- Any local-data mutation in Settings (import / wipe / seed) → `dataReloadVersion++` → every ViewModel refreshes.

This is the canonical way to propagate changes; new features should use it rather than reaching across ViewModels.

### 3.5 Navigation

`navigation/Route.kt` holds string route constants. `MainActivity` hosts a single `NavHost` with `WORKOUT` as the start destination. Five destinations appear in the bottom navigation bar; **Settings** is reached from a top-bar icon.

| Route | Screen | Purpose |
|---|---|---|
| `workout` | WorkoutScreen | Log an active workout (standard or HIIT) |
| `templates` | TemplateManagementScreen | Create/edit standard & HIIT templates |
| `moves` | MoveManagementScreen | Manage the exercise catalog |
| `history` | HistoryScreen | Browse / edit / copy past workouts |
| `stats` | StatsScreen | Statistics and trends |
| `settings` | SettingsScreen | Backup, sync, data tools |

Each destination's `composable` triggers a `LaunchedEffect(Unit)` refresh on entry.

---

## 4. Domain model

### 4.1 Core concepts

- **Move** — an exercise definition (e.g. "Back Squat"). Has a unique, case-insensitive name plus classification: `MovementHeight` (`UPPER` / `LOWER`) and `MovementGroup` (`LEGS` / `PUSH` / `PULL`), a free-text `weightNote`, and an enabled flag.
- **Workout** — a single training session with a start time, end time, and duration.
- **Workout move** — *within* a workout, a contiguous run of sets of the same move. Stored as a `workout_sets` row and surfaced in the UI as `Move #`.
- **Set / entry** — one performed set (`reps` × `weight`) inside a workout move, numbered `Set #`. Stored as a `workout_entries` row.
- **Template** — a reusable, named plan of move/reps/weight rows used to start a workout quickly.
- **HIIT template / HIIT workout** — a timed interval plan (warmup, rounds of work/rest, cooldown) and a recorded execution of one.

> **Naming caveat:** the table named `workout_sets` does **not** store individual sets — it stores the *grouping* of a move within a workout. The individual sets live in `workout_entries`. This indirection is what powers automatic grouping and weight auto-fill (§5.1).

### 4.2 Relational schema

Database `training_tracker.db`, `DB_VERSION = 6`, foreign keys enabled. `TrainingDbHelper` is the authoritative schema definition.

```mermaid
erDiagram
    moves ||--o{ workout_sets : "performed as"
    moves ||--o{ workout_template_entries : "planned in"
    moves ||--o{ hiit_template_rounds : "used in"
    workouts ||--o{ workout_sets : contains
    workout_sets ||--o{ workout_entries : contains
    workout_templates ||--o{ workout_template_entries : contains
    hiit_templates ||--o{ hiit_template_rounds : contains
    hiit_templates ||--o{ hiit_workouts : "executed as"
    hiit_workouts ||--o{ hiit_workout_phases : contains

    moves {
        int id PK
        text name "UNIQUE, COLLATE NOCASE"
        int is_enabled
        text movement_height "UPPER|LOWER"
        text movement_group "LEGS|PUSH|PULL"
        text weight_note
    }
    workouts {
        int id PK
        int started_at
        int ended_at
        int duration_seconds
    }
    workout_sets {
        int id PK
        int workout_id FK
        int move_id FK
        int move_index
    }
    workout_entries {
        int id PK
        int workout_set_id FK
        int set_no
        int reps
        real weight
        int performed_at
    }
    workout_templates {
        int id PK
        text name "UNIQUE, COLLATE NOCASE"
        int created_at
    }
    workout_template_entries {
        int id PK
        int template_id FK
        int move_index
        int set_no
        int move_id FK
        int reps
        real weight
    }
    hiit_templates {
        int id PK
        text name "UNIQUE, COLLATE NOCASE"
        int warmup_seconds
        int cooldown_seconds
        int created_at
    }
    hiit_template_rounds {
        int id PK
        int template_id FK
        int round_index
        int move_id FK
        int activity_seconds
        int rest_seconds
    }
    hiit_workouts {
        int id PK
        int template_id FK
        int started_at
        int ended_at
        int duration_seconds
        int warmup_seconds
        int cooldown_seconds
        int round_count
        int total_activity_seconds
        int total_rest_seconds
    }
    hiit_workout_phases {
        int id PK
        int hiit_workout_id FK
        int phase_index
        text phase_type "WARMUP|WORK|REST|COOLDOWN"
        int round_index
        int move_id
        int duration_seconds
    }
```

**Referential rules**
- A move referenced by any workout/template/round uses `ON DELETE RESTRICT` — a *used* move cannot be deleted (only disabled).
- Owning rows cascade: deleting a workout deletes its sets and entries; deleting a template deletes its entries/rounds; deleting a HIIT workout deletes its phases.
- Names of moves and templates are unique case-insensitively (`COLLATE NOCASE`).

**Migrations** are versioned in `TrainingDbHelper.onUpgrade` (e.g. v5 added the HIIT tables, v6 added `moves.weight_note`). Schema changes must bump `DB_VERSION` and add an `onUpgrade` branch.

---

## 5. Feature design

### 5.1 Workout logging (standard)

The Workout screen drives an active session via `WorkoutViewModel`. A workout can be started:
- **empty**, then moves/sets added one at a time;
- **from a template** (pre-populated planned sets); or
- **as a copy of a past workout** from History.

While logging, the user selects a move and enters reps + weight to add a set. Two behaviors make this fast:

- **Automatic move grouping.** `WorkoutRepository.addWorkoutEntry` appends the new set to the *current* workout move if its move matches the previous entry; otherwise it opens a new workout move (incrementing `move_index`). Sets within a group are numbered by `set_no`.
- **Weight auto-fill.** When the selected move equals the previous entry's move, the weight field pre-fills from the last set (still editable). This is gated by `WorkoutSetPlanner.shouldReusePreviousSet`.

**Copy mode.** Starting from history pre-fills and *locks* the moves while leaving reps/weight editable, so the user repeats a session with adjusted load. `addExtraSetInCopyMode()` inserts additional sets mid-session, and once the copied entries are done the workout continues as a normal free-form session.

Elapsed time runs from start to end; `endWorkout()` stamps `ended_at` and computes `duration_seconds`. A workout can also be discarded.

### 5.2 Templates

`TemplateManagementScreen` (Templates tab, also backed by `WorkoutViewModel`) supports creating, editing, and deleting reusable plans. The editor builds a draft list of move/reps/weight rows that can be added, duplicated, reordered, and removed. Saving handles name collisions via `TemplateUpsertResult.NameConflict`, which prompts the user to overwrite.

Templates can also be created directly from a completed workout via History's "Save as template".

### 5.3 HIIT mode

HIIT is a distinct `WorkoutMode` available within the same Workout/Templates screens.

- **HIIT templates** define `warmup_seconds`, a sequence of rounds (each: a move, `activity_seconds`, `rest_seconds`), and `cooldown_seconds`. The round editor supports "copy previous round".
- A HIIT workout can only be started **from a saved HIIT template**.
- The **live session** view shows total time remaining, the current phase, the current move, remaining phase time, and the next move. The last three seconds of a phase are cued by vibration plus a short beep.
- On completion the run is persisted as a `hiit_workouts` row plus a `hiit_workout_phases` timeline (typed `WARMUP` / `WORK` / `REST` / `COOLDOWN`) with denormalized totals (`round_count`, `total_activity_seconds`, `total_rest_seconds`) for cheap stats.

### 5.4 Moves (exercise catalog)

`MoveManagementScreen` / `MovesViewModel` manage the catalog:
- Create and edit moves with name, height, group, and weight note (capped length).
- **Delete only if never used**; used moves can only be disabled. When delete is blocked, a dialog offers to disable instead.
- Case-insensitive duplicate prevention.
- A session-only "show disabled" filter (not persisted); disabled rows render dimmed.
- Validation and duplicate outcomes flow back as `MoveSaveResult` / `MoveDeleteResult` rather than exceptions.

A "seed default moves" action (Settings) can populate a starter catalog.

### 5.5 History

`HistoryScreen` / `HistoryViewModel` browse completed workouts:
- A **month-paged** list (previous/next month). `HistoryItem` is a sealed type unifying standard and HIIT entries.
- Expand a workout to see `Move # / Set #` details.
- **Edit in place** via `EditableWorkoutEntry`: change reps/weight per set or mark sets for deletion; `confirmEdit()` persists through `updateWorkoutEntry` / `deleteWorkoutEntry` and cleans up any now-orphaned workout-move rows.
- **Copy** a workout into a new session (jumps to the Workout tab).
- **Save as template**.
- **Delete** with confirmation.

### 5.6 Statistics

`StatsScreen` / `StatsViewModel` present three tabs and a date-range selector (`DateRange`: all-time, last 30 days, last 90 days). All aggregation is done in SQL by `WorkoutRepository`; the ViewModel only chooses range/tab and manages selection.

- **Workouts tab** (`getWorkoutStats`): totals and averages — workout count, average/max duration, average/max weight per workout (bodyweight entries excluded from the weight average), distribution of workout-moves / sets / unique-moves per workout, total and per-workout training volume, days since last workout, average gap between workouts, and an average **movement composition** (the upper/lower and legs/push/pull balance, from `MoveComposition`).
- **Moves tab** (`getMoveStats`, `getMoveTrendPoints`): pick a move to see workouts-using, total reps/sets, heaviest weighted set, greatest per-set load (`reps × weight`), total volume, bodyweight-entry count, an **estimated one-rep max**, and a Vico trend chart of reps / set number / weight over time. If the selected move has no data in range, the first available move is auto-selected with an inline notice.
- **HIIT tab** (`getHiitWorkoutStats`, `getHiitMoveStats`): HIIT workout count, average/max duration and round counts, average warmup/cooldown, total activity vs rest time, and per-move HIIT usage (work phases, work time, rest time).

A related **progressive-overload hint** (`getMoveOverloadHint`: average sets, reps/set, and weight for a move) is available to suggest the next session's targets.

### 5.7 Settings & data tools

`SettingsScreen` / `SettingsViewModel` cover:
- **XML export / import** (full snapshot; import is a full overwrite — see §6.1).
- **SMB sync** configuration and manual/auto sync.
- **REST API sync** configuration, per-workout auto-upload, pull-merge, push-all, and push-all-moves.
- **Local data tools**: wipe all training data, seed default moves.
- Reset stored credentials.

Any operation that changes local data bumps `dataReloadVersion` so the whole app refreshes.

---

## 6. Sync & portability

All sync is **opt-in and user-hosted** — the user supplies the server. Failures are non-fatal warnings (no background retry queue) with reason-specific hints (auth, access denied, DNS, timeout, unreachable).

### 6.1 XML backup (`XmlBackupService`)

Serializes the entire database to a single XML document (and back), to/from a content `Uri` or a byte array. **Import replaces local tables wholesale** — it is a restore, not a merge. Operations return `Result<…>`.

### 6.2 SMB sync (`SmbSyncService`)

Uploads/downloads timestamped XML backups to an SMB share via smbj. The host, username, folder, and password are user-configured; URL build/parse and backup-filename handling are pure, unit-tested helpers. **Retention** keeps the three newest backups and deletes older ones. Results are modeled as `NetworkSyncResult` with a `SyncFailureReason`. Auto-sync runs after XML export/import; manual sync is also available. The last successful sync time is shown in local time.

### 6.3 REST API sync (`RestApiSyncService`)

For users running a self-hosted endpoint. Authentication is the header `X-Api-Key`. Base URL and the workout upload path suffix are user-configured.

| Operation | Request |
|---|---|
| Upload one workout | `POST <baseUrl><workoutPostPathSuffix>` (`type: standard` or `type: hiit`) |
| Pull & merge | `GET <baseUrl>/sync` → imports only rows missing locally |
| Push everything | `POST <baseUrl>/sync` (moves, templates, workouts, HIIT) |
| Push all moves | `POST <baseUrl>/moves` |

The **pull is a merge that imports only what is missing** (existence checks such as `workoutExistsByStartedAt`, `templateExistsByName`), so re-pulling is idempotent and non-destructive. Completed standard and HIIT workouts auto-upload. Import payloads are mapped through `data/RemoteImportModels.kt`. The full JSON contract is documented in `README.md`; keep it in sync when the contract changes.

### 6.4 Credential storage

`SyncSettingsStore` persists SMB and REST credentials plus last-sync timestamps in `EncryptedSharedPreferences` (with a plaintext fallback if encryption is unavailable).

---

## 7. Cross-cutting concerns

- **Error handling.** Repositories and services return typed results (`sealed interface`/`Result`) rather than throwing across layers; the UI maps these to messages and dialogs.
- **Security & privacy.** No accounts, no telemetry. Data stays on-device unless the user configures their own sync target. Credentials are encrypted at rest.
- **Time.** Timestamps are epoch milliseconds; durations are seconds. Display formatting is centralized in `ui/common/Formatters.kt`.
- **Theming.** Material 3 theme in `ui/theme/`.

---

## 8. Testing

- **Unit tests** (`app/src/test`) cover pure logic, notably `SmbSyncServiceTest` (URL build/parse, filename/retention helpers).
- **Instrumented tests** (`app/src/androidTest`) exercise the Android-`Context`-dependent layers: `WorkoutRepositoryInstrumentedTest`, plus workout copy-flow and copy-mode UI tests.

Because most logic sits in ViewModels/repositories that need a real `Context`, the instrumented suite is where behavioral coverage lives.

---

## 9. Known limitations & technical debt

- Sync is single-target and last-writer-wins / merge-missing; concurrent edits across devices are not reconciled.
- The legacy monolithic `data/TrainingRepository.kt` (responsibilities split into `MoveRepository` + `WorkoutRepository`) has been deleted.
- The stale repo-root `AppViewModelFactory.kt` duplicate has been deleted; the real factory is inside the source package.
- `README.md` has drifted from the code in places (e.g. its schema omits the `moves` classification/weight-note columns; the SMB host is user-configurable, not fixed). The code and this document are authoritative.

---

## 10. Possible future directions

These are not committed work — they follow naturally from the current design:

- Wider unit-test coverage by extracting `Context`-free logic from repositories.
- Configurable progressive-overload targets surfaced directly in the Workout screen.
- Optional per-set rest timers for standard workouts.
- Conflict-aware sync (versioned rows) if multi-device use becomes common.
