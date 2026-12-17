# Workout

## Purpose

Active workout logging plus workout templates and HIIT (template authoring and live timed sessions). Backs both the **Workout** and **Templates** screens.

## Ownership

- `WorkoutViewModel.kt` — the app's largest ViewModel (~1.4k lines); owns three concerns: standard logging, workout templates, and HIIT (templates + live workout).
- `WorkoutScreen.kt` — the Workout tab UI.
- `TemplateManagementScreen.kt` — the Templates screen under More (both standard and HIIT template editors).
- `WorkoutSetPlanner.kt` — pure helpers for set completion, weight reuse, and previous-loop references.

## Local Contracts

- Offer MoveVideoButton for the current free, planned or HIIT move when a link resolves. Playback leaves workout state and timers alone.
- One `WorkoutViewModel` instance is shared by the Workout and Templates screens; all its callbacks are wired in `MainActivity`. Screens are stateless.
- `WorkoutMode.STANDARD` vs `HIIT` toggles in-screen. HIIT workouts start only from a saved HIIT template; standard workouts start empty, from a template, or as a copy of a history workout.
- Idle strength and HIIT link to Templates when none are saved. Templates defaults to strength when opened from Run, without changing the workout mode. Confirm deletion of the selected template before calling the ViewModel.
- Copy-from-history mode prefills and locks moves while reps/weight stay editable; `addExtraSetInCopyMode()` inserts extra sets mid-workout. Weight auto-fills from the previous entry for the same move (`WorkoutSetPlanner.shouldReusePreviousSet`).
- Unilateral sets allow either side first. Select the opposite side after logging; advance a planned set only when both sides of the saved set are logged.
- Active HIIT shows the current loop number on the same line as Work/Rest, using the session's one-based round index; warm-up and cool-down omit it.
- Workout logging and strength/HIIT template move fields use the shared searchable picker; existing copy-mode selection locks still apply.
- Show Create new move directly on the strength screen before and during workouts. Save to Moves, select during free logging, and explain the substitution before replacing remaining planned sets. Preserve logged sets.
- Completing a workout bumps `completedWorkoutVersion` / `completedHiitWorkoutVersion` (consumed by `MainActivity` to refresh History/Moves/Stats) and triggers REST auto-upload via `RestApiSyncService` (injected here).
- Run starts are delegated to `RunSessionService`; a fresh run enters a 5-second countdown state before active tracking and this mirrored state must be treated as an active session in `WorkoutUiState`. **Run finish loading:** `finishRun()` immediately switches the Workout tab to `isLoadingRunSummary = true` with `runLoadingStep = "Saving run data…"` before delegating to the service; when `onRunSessionStateChanged()` receives `FINISHED`, it advances the UI through `"Loading run summary…"`, `"Loading GPS points…"`, `"Processing records…"`, and map/finalization loading, then fills `lastCompletedRun`. Any load failure is caught into `runLoadingError`; `dismissRunLoadingError()` clears the loader and leaves a fallback message that the saved run can still be reviewed from History.
- Template save/HIIT-template save handle name conflicts via `TemplateUpsertResult` / `HiitTemplateUpsertResult`, surfacing an overwrite prompt (`PendingTemplateOverwrite` / `PendingHiitTemplateOverwrite`).
- Persistence and stats stay in `data/WorkoutRepository`; this package holds UI state and orchestration only.

## Verification

`TrainingSetupUiTest`, `WorkoutCopyFlowInstrumentedTest`, `WorkoutScreenCopyModeUiTest` in `app/src/androidTest` (`./gradlew connectedAndroidTest`).
