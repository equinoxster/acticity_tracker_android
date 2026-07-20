# Workout

## Purpose

Active workout logging plus workout templates and HIIT (template authoring and live timed sessions). Backs both the **Workout** and **Templates** tabs.

## Ownership

- `WorkoutViewModel.kt` — the app's largest ViewModel (~1.4k lines); owns three concerns: standard logging, workout templates, and HIIT (templates + live workout).
- `WorkoutScreen.kt` — the Workout tab UI.
- `TemplateManagementScreen.kt` — the Templates tab UI (both standard and HIIT template editors).
- `WorkoutSetPlanner.kt` — tiny pure helper (`shouldReusePreviousSet`).

## Local Contracts

- One `WorkoutViewModel` instance is shared by the Workout and Templates tabs; all its callbacks are wired in `MainActivity`. Screens are stateless.
- `WorkoutMode.STANDARD` vs `HIIT` toggles in-screen. HIIT workouts start only from a saved HIIT template; standard workouts start empty, from a template, or as a copy of a history workout.
- Copy-from-history mode prefills and locks moves while reps/weight stay editable; `addExtraSetInCopyMode()` inserts extra sets mid-workout. Weight auto-fills from the previous entry for the same move (`WorkoutSetPlanner.shouldReusePreviousSet`).
- Completing a workout bumps `completedWorkoutVersion` / `completedHiitWorkoutVersion` (consumed by `MainActivity` to refresh History/Moves/Stats) and triggers REST auto-upload via `RestApiSyncService` (injected here).
- Run starts are delegated to `RunSessionService`; a fresh run enters a 5-second countdown state before active tracking and this mirrored state must be treated as an active session in `WorkoutUiState`. **Run finish loading:** `onRunSessionStateChanged()` when `FINISHED`: sets `isLoadingRunSummary = true`, clears error, then loops through steps ("Saving run data…" → "Loading GPS points…" → "Processing records…" → "Preparing map…") as it loads the summary, points, and records; any IO exception is caught, stored in `runLoadingError`, and displayed with a Dismiss button; normal completion sets `lastCompletedRun` and `isLoadingRunSummary = false`.
- Template save/HIIT-template save handle name conflicts via `TemplateUpsertResult` / `HiitTemplateUpsertResult`, surfacing an overwrite prompt (`PendingTemplateOverwrite` / `PendingHiitTemplateOverwrite`).
- Persistence and stats stay in `data/WorkoutRepository`; this package holds UI state and orchestration only.

## Verification

`WorkoutCopyFlowInstrumentedTest`, `WorkoutScreenCopyModeUiTest` in `app/src/androidTest` (`./gradlew connectedAndroidTest`).
