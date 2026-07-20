# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A single-module Android app (`fi.okko.training_calculator`) for tracking strength and HIIT workouts. Kotlin + Jetpack Compose (Material3), local SQLite storage, optional sync to an SMB share or a REST API. No backend lives in this repo.

- minSdk 24, target/compileSdk 36, Java 11, AGP 9.2.1, Kotlin 2.2.10
- Dependencies declared in `gradle/libs.versions.toml` (version catalog). Notable: `smbj` (SMB sync), `vico` (charts), `androidx.security.crypto` (encrypted prefs).

## Git commits

Do not add agent attribution to commit messages. No `Co-Authored-By: Claude ...`, no "Generated with Claude Code" trailers, no tool/model signatures. Write the commit message as the human author.
Commit often. Each commit should be a small, self-contained change that can be easily reviewed and reverted if necessary. If you need to make a large change, break it up into multiple commits with clear messages. Do not push.

Use branch names that reflect the feature or bug being worked on, e.g. `feature/definition-system` or `bugfix/save-corruption`. Do not use generic branch names like `claude-code` or `agent-branch`.
branch from development and after finishing, merge to it. Do not
delete branches.

## Commands

```bash
./gradlew assembleDebug          # Build debug APK
./gradlew test                   # JVM unit tests (app/src/test)
./gradlew lint                   # Android lint
./gradlew connectedAndroidTest   # Instrumented tests — needs a device/emulator

# Single unit test class / method — the bare `test` task rejects --tests on this AGP
# version; use the variant task:
./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.sync.SmbSyncServiceTest"
./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.sync.SmbSyncServiceTest.build_smb_url_uses_host_and_user_inputs"
```

Run the app itself from Android Studio (Run ▶) onto a device/emulator. Unit tests are sparse — most logic lives in ViewModels/repositories that depend on Android `Context`, so it is exercised via instrumented tests under `app/src/androidTest`.

## Architecture

MVVM with manual dependency injection. There is no Room, no Hilt/Dagger, no StateFlow — those roles are filled by hand-written equivalents, which is the main thing to understand before editing.

**Composition root.** `MainActivity.TrainingTrackerApp()` builds everything: it creates `TrainingDbHelper`, the repositories, the sync services, and the single `AppViewModelFactory`, then resolves all ViewModels through that factory. To add a ViewModel or change a dependency, edit both `MainActivity` and `AppViewModelFactory` (`app/src/main/java/.../AppViewModelFactory.kt`).

**ViewModel state.** Each ViewModel exposes one immutable `data class XxxUiState` via `var uiState by mutableStateOf(XxxUiState())`. Screens read `viewModel.uiState` directly (Compose observes the snapshot state). Update state by reassigning `uiState = uiState.copy(...)` — there is no `StateFlow`/`LiveData`.

**Threading.** Repositories do synchronous SQLite calls. ViewModels keep them off the main thread with `viewModelScope.launch { withContext(Dispatchers.IO) { ... } }`. Keep that pattern when adding repository calls.

**Cross-screen refresh.** ViewModels are independent and don't observe each other. Instead, a ViewModel bumps an incrementing counter in its `uiState` (e.g. `completedWorkoutVersion`, `completedHiitWorkoutVersion`, `templateSavedVersion`, `dataReloadVersion`), and `MainActivity` watches those counters with `LaunchedEffect` and calls `refresh*()` on the *other* ViewModels. So: finishing a workout → bump version → MainActivity refreshes History/Moves/Stats. When you add an action that changes data another screen shows, wire it through this version-counter mechanism rather than reaching across ViewModels.

**Navigation.** String routes in `navigation/Route.kt`, one `NavHost` in `MainActivity`. Five bottom-bar tabs (Workout, Templates, Moves, History, Stats) plus Settings reached from the top-bar icon. Each `composable` has a `LaunchedEffect(Unit)` that refreshes its ViewModel on entry.

Feature packages each pair a `*Screen.kt` (Compose UI, stateless — takes `uiState` + callbacks) with a `*ViewModel.kt`: `workout/` (also owns Templates + HIIT), `moves/`, `history/`, `stats/`, `settings/`. Shared formatting in `ui/common/Formatters.kt`, theme in `ui/theme/`.

## Data layer (`data/`)

- **`TrainingDbHelper`** — raw-SQL `SQLiteOpenHelper`, DB `training_tracker.db`, **`DB_VERSION = 9`**, foreign keys enabled. This is the source of truth for the schema; bump `DB_VERSION` and add an `onUpgrade` branch when changing it (existing branches show the migration pattern).
- **`MoveRepository`** — move CRUD, enable/disable, used-checks.
- **`WorkoutRepository`** — the large one (~1.6k lines): workouts, entries, templates, HIIT templates/workouts/phases, history, edits, and all stats queries. Most data work goes here.
- **`Models.kt`** — every DTO and the `sealed interface` result types (`MoveSaveResult`, `TemplateUpsertResult`, `HiitTemplateUpsertResult`, etc.). Repositories return these instead of throwing.

**Key domain modeling (non-obvious naming).** A `workout_sets` row is *not* one set — it represents one "workout move": a grouping of consecutive entries for the same move within a workout, ordered by `move_index`. The actual individual sets (reps × weight) are rows in `workout_entries`, numbered by `set_no` within their group. The UI shows this as `Move # / Set #`. `WorkoutRepository.addWorkoutEntry` automatically appends to the current group if the move matches the previous entry, otherwise it opens a new group — this is what makes consecutive same-move logging stay together and weight auto-fill from the previous entry.

## Sync layer (`sync/` + `settings/`)

- `XmlBackupService` — full DB export/import as XML. **Import is full-overwrite** of local tables.
- `SmbSyncService` — uploads/downloads XML backups over SMB (smbj). URL build/parse logic is the part with unit-test coverage. Keeps the 3 newest timestamped backups.
- `RestApiSyncService` — per-workout upload plus pull-merge and upload-all. Auth header `X-Api-Key`. The full REST contract (endpoints + JSON shapes) is documented in `README.md` — keep that section in sync when changing it.
- `SyncSettingsStore` — credentials in EncryptedSharedPreferences (with plaintext fallback). `SettingsDataService` handles local data reset / default-move seeding.

Requires `INTERNET` (sync) and `VIBRATE` (HIIT phase cueing) permissions.

## Repo cruft — do not be misled

- The stale repo-root `AppViewModelFactory.kt` duplicate and the legacy `data/TrainingRepository.kt` monolith were deleted after being verified unreferenced. The real factory is `app/src/main/java/fi/okko/training_calculator/AppViewModelFactory.kt`; repository work goes in `MoveRepository` + `WorkoutRepository` (+ `RegimeRepository`).
- `README.md` is detailed and useful for the feature list and REST contract, but parts have drifted from the code (e.g. its SQLite schema section omits the `movement_height` / `movement_group` / `weight_note` columns on `moves`, and SMB host is now user-configurable rather than fixed). When code and README disagree, the code wins.
